/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.guard

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject
import org.ngram.admin.Admin
import org.ngram.admin.Board
import org.ngram.core.Sealed
import org.ngram.look.Club
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.DialogObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.UserConfig
import java.security.PrivateKey
import java.security.PublicKey

/**
 * Reports to the author of Ngram. They go through the open group, but locked: everybody sees that something was sent, and
 * only the phone of the author can read about whom and what. Nothing happens by itself however many reports there are.
 */
object Reports {
    /** [dialog] is what the sender claims: the name has to be checked before anything is done to it. */
    class Report(val id: Int, val from: Long, val name: String, val dialog: Long, val title: String, val username: String?, val kind: Guard.Kind, val words: String, val date: Int)

    private const val DAY = 86_400_000L
    private const val MOST_A_DAY = 10
    private val NAME = Regex("[A-Za-z][A-Za-z0-9_]{3,31}")
    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_reports", Context.MODE_PRIVATE) }

    private fun readers(): List<PublicKey> = Board.seals.mapNotNull(Envelope::reader)

    /** Whether there is a way to the author: a group, and a key to lock with. */
    val there get() = Club.place != null && Board.seals.isNotEmpty()

    enum class Refusal { ALREADY, TOO_MANY }

    /** One report about somebody in a day, and not too many in all. */
    fun refusal(account: Int, dialog: Long): Refusal? {
        val user = UserConfig.getInstance(account).clientUserId
        val now = System.currentTimeMillis()
        val sent = store.all.filterKeys { it.startsWith("sent_${user}_") }.mapValues { it.value as? Long ?: 0 }.filterValues { now - it in 0 until DAY }
        return if ("sent_${user}_$dialog" in sent) Refusal.ALREADY else if (sent.size >= MOST_A_DAY) Refusal.TOO_MANY else null
    }

    fun send(account: Int, dialog: Long, kind: Guard.Kind, words: String, done: (Club.Result) -> Unit) {
        val readers = readers()
        val user = UserConfig.getInstance(account).clientUserId
        if (readers.isEmpty() || user == 0L) return done(Club.Result.REFUSED)
        val about = MessagesController.getInstance(account).getUserOrChat(dialog)
        val text = write(dialog, about?.let { DialogObject.getName(it) }.orEmpty(), about?.let { DialogObject.getPublicUsername(it) }, kind, words)
        Club.sendSealed(account, { Envelope.seal(text, readers, user) }) { result ->
            if (result == Club.Result.DONE) store.edit {
                val now = System.currentTimeMillis()
                for ((key, at) in store.all) if (key.startsWith("sent_") && now - (at as? Long ?: 0) !in 0 until DAY) remove(key)
                putLong("sent_${user}_$dialog", now)
            }
            done(result)
        }
    }

    internal fun write(dialog: Long, title: String, username: String?, kind: Guard.Kind, words: String): String =
        JSONObject().put("d", dialog).put("t", title.take(100)).put("k", kind.name).put("w", words.trim().take(Guard.MOST_WORDS)).apply { if (!username.isNullOrEmpty()) put("n", username) }.toString()

    /** Any other letter to the author, by the same way. */
    internal fun letter(account: Int, text: String, sent: (Int) -> Unit = {}, done: (Club.Result) -> Unit) {
        val readers = readers()
        val user = UserConfig.getInstance(account).clientUserId
        if (readers.isEmpty() || user == 0L) return done(Club.Result.REFUSED)
        Club.sendSealed(account, { Envelope.seal(text, readers, user) }, sent, done)
    }

    // for the author

    /** All that this phone can open. Runs apart from the screen. */
    internal fun letters(account: Int): List<Pair<Club.Entry, String>> {
        val (secret, open) = keys() ?: return emptyList()
        val muted = org.ngram.admin.Requests.muted
        return Club.sealedNow(account).filter { it.from !in muted }.mapNotNull { entry -> Envelope.open(entry.text, secret, open, entry.from)?.let { entry to it } }
    }

    internal fun clean(text: String, most: Int) = text.filter { it == '\n' || !it.isISOControl() && it !in '\u202A'..'\u202E' && it !in '\u2066'..'\u2069' }.trim().take(most)

    /** What a stranger has written is looked through before it is shown. */
    internal fun read(text: String, id: Int, from: Long, name: String, date: Int): Report? = try {
        val one = JSONObject(text)
        val dialog = one.getLong("d")
        if (dialog == 0L) null else Report(
            id, from, clean(name, 100), dialog, clean(one.optString("t"), 100).replace('\n', ' ').ifEmpty { dialog.toString() }, one.optString("n").takeIf { it.matches(NAME) },
            Guard.Kind.of(one.optString("k")), clean(one.optString("w"), Guard.MOST_WORDS), date,
        )
    } catch (_: Exception) {
        null
    }

    private fun keys(): Pair<PrivateKey, PublicKey>? = try {
        val secret = store.getString("secret", null)?.let(Sealed::open)
        val open = store.getString("reader", null)?.let(Envelope::reader)
        if (secret == null || open == null) null else Envelope.secret(secret) to open
    } catch (e: Exception) {
        org.telegram.messenger.FileLog.e(e)
        null
    }

    /** Whether this phone can read what is sent now. The private key stays on it and is written nowhere else. */
    val reads get() = store.getString("reader", null)?.let { it in Board.seals } == true && keys() != null

    /** Makes a key on this phone when there is none, and shows its open half to everybody. */
    fun begin(done: (Admin.Result) -> Unit) {
        if (keys() == null) {
            val pair = Envelope.pair()
            store.edit { putString("secret", Sealed.seal(Envelope.write(pair.private))); putString("reader", Envelope.write(pair.public)) }
        }
        Admin.addSeal(store.getString("reader", null) ?: return done(Admin.Result.FAILED), done)
    }

    /** Numbers of messages are counted in each group anew. */
    private val group get() = Club.place?.id ?: 0

    private fun gone() = store.getStringSet("done_$group", emptySet()).orEmpty()

    /** Whether the message has been answered already. */
    internal fun isOver(id: Int) = id.toString() in gone()

    /** The reports among the opened letters. */
    internal fun waiting(all: List<Pair<Club.Entry, String>>): List<Report> {
        val gone = gone()
        return all.filter { it.first.id.toString() !in gone }.mapNotNull { (entry, text) -> read(text, entry.id, entry.from, entry.name, entry.date) }
    }

    private fun read(all: List<Club.Entry>): List<Report> {
        val (secret, open) = keys() ?: return emptyList()
        val gone = gone()
        val muted = org.ngram.admin.Requests.muted
        return all.filter { it.id.toString() !in gone && it.from !in muted }.mapNotNull { entry -> Envelope.open(entry.text, secret, open, entry.from)?.let { read(it, entry.id, entry.from, entry.name, entry.date) } }
    }

    fun load(account: Int, done: (List<Report>?) -> Unit) = Club.sealed(account, ::read, done)

    /** What has come since the last look. Runs apart from the screen. */
    internal fun fresh(account: Int): List<Report> {
        if (!reads) return emptyList()
        val seen = store.getInt("seen_$group", 0)
        val all = read(Club.sealedNow(account)).filter { it.id > seen }.sortedBy { it.id }
        all.lastOrNull()?.let { last -> store.edit { putInt("seen_$group", last.id) } }
        return all
    }

    /** They are decided: they go from the group too. */
    fun close(account: Int, reports: List<Report>) = over(account, reports.map { it.id }, true)

    /** The same for any message by its number. */
    internal fun over(account: Int, ids: List<Int>, remove: Boolean) {
        store.edit { putStringSet("done_$group", (store.getStringSet("done_$group", emptySet()).orEmpty() + ids.map(Int::toString)).sortedByDescending { it.toIntOrNull() ?: 0 }.take(500).toSet()) }
        if (remove) Club.remove(account, ids)
    }

    /** The one whom the report is about, when the name in it really belongs to that number. */
    fun find(account: Int, report: Report, done: (Boolean) -> Unit) {
        val controller = MessagesController.getInstance(account)
        if (report.username == null) return done(controller.getUserOrChat(report.dialog) != null)
        controller.userNameResolver.resolve(report.username) { found -> done(found == report.dialog) }
    }
}
