/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.content.Context
import androidx.core.content.edit
import org.ngram.clips.Offer
import org.ngram.clips.Offers
import org.ngram.guard.Reports
import org.ngram.look.Club
import org.ngram.look.Wish
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig

/** One thing that waits for the author: what it is, who has sent it and when. */
internal class Request(
    val kind: Kind, val date: Int, val people: List<Who>, val offer: Offer? = null, val reports: List<Reports.Report> = emptyList(), val wish: Wish.Letter? = null, val note: Club.Entry? = null,
) {
    /** [words] is what this very person has said. */
    class Who(val id: Long, val name: String, val date: Int, val words: String)

    enum class Kind(val title: Int, val icon: Int) {
        CHANNEL(R.string.NgramRequestsChannels, R.drawable.msg_channel), TOPIC(R.string.NgramRequestsTopics, R.drawable.msg_edit), REPORT(R.string.NgramGuardReports, R.drawable.msg_report),
        WISH(R.string.NgramRequestsWishes, R.drawable.msg_premium_badge), NOTE(R.string.NgramRequestsNotes, R.drawable.msg_log)
    }

    val key get() = kind.name + (offer?.key ?: wish?.id ?: note?.id ?: reports.firstOrNull()?.dialog ?: "")
}

/** Everything that people send to the author of Ngram, in one list. */
internal object Requests {
    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_requests", Context.MODE_PRIVATE) }

    /** From them nothing is taken any more. Only this phone knows it. */
    var muted: Set<Long>
        get() = store.getStringSet("muted", null).orEmpty().mapNotNullTo(HashSet()) { it.toLongOrNull() }
        set(value) = store.edit { putStringSet("muted", value.mapTo(HashSet()) { it.toString() }) }

    /** How many waited at the last look. */
    var count: Int
        get() = store.getInt("count", 0)
        private set(value) = store.edit { putInt("count", value) }

    /** Null when the group could not be asked. */
    fun load(account: Int, done: (List<Request>?) -> Unit) {
        if (org.telegram.messenger.BuildConfig.NGRAM_DEMO && org.ngram.debug.Demo.on()) return done(org.ngram.debug.DemoLooks.requests())
        Vault.queue.postRunnable {
            val all = try {
                now(account)
            } catch (e: Exception) {
                FileLog.e(e)
                null
            }
            all?.let { count = it.size }
            AndroidUtilities.runOnUIThread { done(all) }
        }
    }

    private fun now(account: Int): List<Request> {
        val letters = Reports.letters(account)
        val self = UserConfig.getInstance(account).clientUserId
        val notes = if (Club.place == null) emptyList() else Club.notes(account).filter { it.from != self && !Reports.isOver(it.id) && it.from !in muted }
        return gather(Offers.waiting(letters), Reports.waiting(letters), letters.mapNotNull { (entry, text) -> if (Reports.isOver(entry.id)) null else Wish.read(entry, text) }, notes)
    }

    /** One card for each thing, however many people have written about it; the newest first. */
    fun gather(offers: List<Offer>, reports: List<Reports.Report>, wishes: List<Wish.Letter>, notes: List<Club.Entry>): List<Request> =
        (offers.map { one ->
            Request(if (one.kind == Offer.Kind.CHANNEL || one.kind == Offer.Kind.BAD) Request.Kind.CHANNEL else Request.Kind.TOPIC, one.date, one.voices.map { Request.Who(it.from, it.name, it.date, Offers.words(it.topics)) }, offer = one)
        } + reports.groupBy { it.dialog }.values.map { some ->
            val sorted = some.sortedByDescending { it.date }
            Request(Request.Kind.REPORT, sorted[0].date, sorted.distinctBy { it.from }.map { Request.Who(it.from, it.name, it.date, it.words) }, reports = sorted)
        } + wishes.map { Request(Request.Kind.WISH, it.date, listOf(Request.Who(it.from, it.name, it.date, it.words)), wish = it) } +
            notes.map { Request(Request.Kind.NOTE, it.date, listOf(Request.Who(it.from, it.name, it.date, it.text)), note = it) }).sortedByDescending { it.date }

    /** What people ask for and nobody has told the author of yet. Runs apart from the screen. */
    fun fresh(account: Int): List<Wish.Letter> {
        if (!Reports.reads) return emptyList()
        val seen = store.getInt("seen", 0)
        val all = Reports.letters(account).filter { it.first.id > seen }.mapNotNull { (entry, text) -> Wish.read(entry, text) }.sortedBy { it.id }
        all.lastOrNull()?.let { last -> store.edit { putInt("seen", last.id) } }
        return all
    }

    fun over(left: Int) {
        count = left
    }
}
