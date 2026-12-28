/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject
import org.ngram.admin.Admin
import org.ngram.admin.Vault
import org.ngram.guard.Guard
import org.ngram.guard.Reports
import org.ngram.look.Club
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.ChatObject
import org.telegram.messenger.MessagesController
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Channels and topics that people offer to the author of Ngram. They go the way of the reports: through the open group, locked,
 * so that only the author can read them. The author accepts or refuses each, or lets the app accept what is beyond doubt.
 */
internal object Offers {
    private const val DAY = 86_400_000L
    private const val PAUSE = 300_000L
    private const val MOST_A_DAY = 60
    private const val MOST_IN_LETTER = 1500

    /** How many channels are looked into in one round without being asked. */
    private const val MOST_LOOKS = 8

    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_offers", Context.MODE_PRIVATE) }
    private var sending = false

    /** This is the phone of the author: what is said here is decided. */
    fun direct(account: Int) = Admin.signedIn && Admin.mine(account)

    fun there(account: Int) = direct(account) || Reports.there

    // of those who offer

    private var waiting: List<String>
        get() = store.getString("out", "").orEmpty().lines().filter { it.isNotEmpty() }
        set(value) = store.edit { putString("out", value.joinToString("\n")) }

    private fun place(line: String) = line.split(' ', limit = 3).take(2).joinToString(" ")

    /** Keeps the [line] until the next letter. Several of them go in one: a group full of letters is good for nobody. */
    fun put(line: String): Boolean {
        val day = System.currentTimeMillis() / DAY
        val today = if (store.getLong("day", 0) == day) store.getInt("count", 0) else 0
        if (today >= MOST_A_DAY) return false
        store.edit { putLong("day", day); putInt("count", today + 1) }
        waiting = waiting.filter { place(it) != place(line) } + line
        return true
    }

    fun flush(account: Int) {
        val out = waiting
        val now = System.currentTimeMillis()
        if (out.isEmpty() || sending || now - store.getLong("sent", 0) in 0 until PAUSE || !there(account) || !direct(account) && !Club.joined(account)) return
        store.edit { putLong("sent", now) }
        send(account, out) { if (it == Club.Result.DONE) waiting = waiting - out.toSet() }
    }

    fun send(account: Int, lines: List<String>, done: (Club.Result) -> Unit) {
        if (sending) return done(Club.Result.ALREADY)
        sending = true
        fun end(result: Club.Result) {
            sending = false
            done(result)
        }
        if (direct(account)) {
            val answers = Offer.gather(listOf(Offer.Letter(0, 1, 1, Picks.clean(lines.joinToString("\n")))), emptyMap()).map { Decisions.Answer(it.kind, it.name, it.post, it.votes.map { vote -> vote.first }, it.languages) }
            Admin.decide(answers) { result -> end(if (result == Admin.Result.DONE) Club.Result.DONE else if (result == Admin.Result.NO_NETWORK) Club.Result.NO_NETWORK else Club.Result.REFUSED) }
            return
        }
        val parts = ArrayDeque(Club.portions(lines, MOST_IN_LETTER))
        fun next() {
            val part = parts.removeFirstOrNull() ?: return end(Club.Result.DONE)
            Reports.letter(account, JSONObject().put("o", part).toString()) { if (it == Club.Result.DONE) next() else end(it) }
        }
        next()
    }

    // for the author

    private fun part(text: String, name: String) = try {
        JSONObject(text).optString(name)
    } catch (_: Exception) {
        ""
    }

    private fun letters(account: Int) = read(Reports.letters(account))

    private fun read(all: List<Pair<Club.Entry, String>>): List<Offer.Letter> =
        all.mapNotNull { (entry, text) ->
            val lines = part(text, "o")
            if (lines.isEmpty() || Guard.mark(entry.from) != null) null else Offer.Letter(entry.id, entry.from, entry.date, Picks.clean(lines))
        }

    /** Null when the group could not be asked. What GitHub has counted out of its own page comes with it. */
    fun load(account: Int, done: (List<Offer>?) -> Unit) = Vault.queue.postRunnable {
        val found = try {
            all(account)
        } catch (e: Exception) {
            org.telegram.messenger.FileLog.e(e)
            null
        }
        AndroidUtilities.runOnUIThread { done(found) }
    }

    private fun all(account: Int): List<Offer> {
        val decisions = Catalogue.decisions
        val own = if (Reports.reads) Offer.gather(letters(account), decisions.settled) else emptyList()
        val met = own.mapTo(HashSet()) { it.key }
        return own + Catalogue.waiting().filter { it.key !in met && it.key !in decisions.settled && it.name.lowercase() !in decisions.channels }
    }

    /** What has come since the last look, for a notice. Runs apart from the screen. */
    fun fresh(account: Int): List<Offer> {
        if (!Reports.reads) return emptyList()
        val seen = store.getInt("seen", 0)
        val all = Offer.gather(letters(account), Catalogue.decisions.settled).filter { it.date > seen && !(Catalogue.decisions.auto && it.agreed && it.kind != Offer.Kind.CHANNEL) }
        all.maxOfOrNull { it.date }?.let { last -> store.edit { putInt("seen", last) } }
        return all
    }

    /** The round of the author's phone: takes everything down, accepts what is beyond doubt if it may, and clears the group. */
    fun round(account: Int) {
        if (!Reports.reads) return
        val all = Reports.letters(account)
        val kept = Together.keep(all.filter { Guard.mark(it.first.from) == null }.map { (entry, text) -> Together.Heard(entry.from, entry.id, entry.date, Together.lines(part(text, "r"), part(text, "o"))) })
        val sums = all.filter { part(it.second, "r").isNotEmpty() }
        if (kept && sums.isNotEmpty()) Club.remove(account, sums.map { it.first.id })
        val letters = read(all)
        if (letters.isEmpty()) return
        if (Catalogue.decisions.auto) {
            var looks = 0
            val sure = Offer.gather(letters, Catalogue.decisions.settled).mapNotNull { offer ->
                val right = when (offer.kind) {
                    // a channel goes to everybody: several people and its own posts have to say the same
                    Offer.Kind.CHANNEL -> offer.agreed && looks++ < MOST_LOOKS && confirmed(account, offer)
                    Offer.Kind.TOPICS -> offer.agreed || looks++ < MOST_LOOKS && confirmed(account, offer)
                    else -> offer.agreed
                }
                if (right) answer(offer, offer.topics) else null
            }
            if (sure.isNotEmpty()) Admin.decideNow(sure)
        }
        val over = Offer.over(letters, Catalogue.decisions.settled)
        if (over.isNotEmpty()) Club.remove(account, over)
    }

    fun answer(offer: Offer, topics: List<ClipsTopic>?) = Decisions.Answer(offer.kind, offer.name, offer.post, topics, offer.languages)

    /** The posts of the channel say the same as the one who offers. */
    private fun confirmed(account: Int, offer: Offer): Boolean {
        val wait = CountDownLatch(1)
        var right = false
        AndroidUtilities.runOnUIThread {
            find(account, offer.name) { chat ->
                if (chat == null || !Advices.can(chat)) wait.countDown()
                else ChannelTopics.find(account, chat) { found ->
                    val first = found.topics.firstOrNull()?.first
                    right = found.sure >= 60 && first != null && offer.topics.firstOrNull().let { it == first || it?.wider == first || first.wider == it }
                    wait.countDown()
                }
            }
        }
        return wait.await(25, TimeUnit.SECONDS) && right
    }

    fun find(account: Int, name: String, done: (org.telegram.tgnet.TLRPC.Chat?) -> Unit) {
        val controller = MessagesController.getInstance(account)
        controller.userNameResolver.resolve(name) { found -> done(if (found == null || found >= 0) null else controller.getChat(-found)?.takeIf { ChatObject.isChannel(it) }) }
    }
}
