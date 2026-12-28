/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.content.Context
import org.ngram.update.NgramUpdater
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.BuildConfig
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig

/** Writes in the open channel about what has changed. Only the phone of the author does it, and only what is switched on. */
object News {
    enum class Kind(val title: Int) {
        VERSION(R.string.NgramNewsVersion),
        NOTICE(R.string.NgramNewsNotice),
        PAUSE(R.string.NgramNewsPause),
        WEEK(R.string.NgramNewsWeek),
    }

    private const val WEEK = 7 * 86_400_000L
    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_news", Context.MODE_PRIVATE) }

    fun on(kind: Kind) = store.getBoolean(kind.name, false)

    fun set(kind: Kind) = store.edit().putBoolean(kind.name, !on(kind)).apply()

    fun post(account: Int, title: String, text: String, done: (Admin.Result) -> Unit) {
        val place = Board.newsPlace ?: return done(Admin.Result.FAILED)
        Vault.queue.postRunnable {
            val result = try {
                Vault.post(account, place, Words(title).line(text).cut(3900), false)
                Admin.Result.DONE
            } catch (e: Vault.Refused) {
                FileLog.e(e)
                Admin.Result.NO_RIGHT
            } catch (e: Exception) {
                FileLog.e(e)
                Admin.Result.NO_NETWORK
            }
            AndroidUtilities.runOnUIThread { done(result) }
        }
    }

    fun maybe() {
        val account = UserConfig.selectedAccount
        val place = Board.newsPlace ?: return
        if (!Admin.ready || !Admin.mine(account) || Kind.entries.none(::on)) return
        val chat = MessagesController.getInstance(account).getChat(place.id) ?: return
        if (!chat.creator && chat.admin_rights?.post_messages != true) return
        val now = System.currentTimeMillis()
        if (now - store.getLong("checked", 0) in 0 until 3_600_000L) return
        store.edit().putLong("checked", now).apply()
        Vault.queue.postRunnable {
            try {
                for (words in fresh(now)) Vault.post(account, place, words.cut(3900), false)
            } catch (e: Exception) {
                FileLog.e(e)
            }
        }
    }

    /** The value kept before; null the first time, when nothing is news yet. */
    private fun swap(name: String, now: String): String? = store.getString(name, null).also { if (it != now) store.edit().putString(name, now).apply() }

    private fun fresh(now: Long): List<Words> {
        val all = ArrayList<Words>()
        val board = Board.text()?.let(Board::parse)
        if (board != null) {
            val notices = board.notices.filter { it.time <= now / 1000 && (it.until == 0L || it.until > now / 1000) }
            val told = swap("notice", (notices.maxOfOrNull { it.time } ?: 0).toString())?.toLongOrNull()
            // a notice for some versions or languages is not for everybody
            if (told != null && on(Kind.NOTICE)) notices.filter { it.time > told && it.languages.isEmpty() && it.min.isNullOrEmpty() && it.max.isNullOrEmpty() }.sortedBy { it.time }
                .mapTo(all) { Words(it.title).line(it.text).line(it.url.orEmpty()) }
            val off = board.off.keys
            val before = swap("off", off.sorted().joinToString(","))?.split(',')?.filter(String::isNotEmpty)?.toSet()
            if (before != null && before != off && on(Kind.PAUSE)) all.add(Words(getString(R.string.NgramNewsPause)).apply {
                fun names(all: Collection<String>) = all.mapNotNull { name -> org.ngram.features.Feature.entries.find { it.name == name } }.joinToString { getString(it.title) }
                row(getString(R.string.NgramServiceBroken), names(off - before))
                row(getString(R.string.NgramServiceRepaired), names(before - off))
            })
        }
        val numbers = if (on(Kind.VERSION) || on(Kind.WEEK)) Admin.counted() else null
        if (numbers != null) {
            val version = numbers.downloads.firstOrNull()?.first
            val before = version?.let { swap("version", it) }
            if (before != null && on(Kind.VERSION) && NgramUpdater.compareVersions(version, before) > 0) {
                all.add(Words(formatString(R.string.NgramNewsNewVersion, version)).line("https://github.com/${Admin.REPO}/releases/tag/v$version"))
            }
            if (on(Kind.WEEK) && now - store.getLong("week", 0) !in 0 until WEEK) {
                val total = numbers.downloads.sumOf { it.second }
                val old = store.getInt("total", -1)
                val stars = store.getInt("stars", -1)
                store.edit().putLong("week", now).putInt("total", total).putInt("stars", numbers.stars).apply()
                if (old >= 0) all.add(Words(getString(R.string.NgramNewsWeek)).row(getString(R.string.NgramAdminDownloaded), "$total (+${maxOf(0, total - old)})").row(getString(R.string.NgramAdminStars), "${numbers.stars} (${if (numbers.stars < stars) "" else "+"}${numbers.stars - stars})"))
            }
        }
        return all
    }
}
