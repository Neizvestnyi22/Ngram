/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.content.Context
import org.ngram.admin.Service
import org.ngram.admin.Words
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.ChatObject
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R

/** Once a day a word about the clips goes to the private service channel: how much was watched and what is worth a look. */
object ClipsDigest {
    private const val DAY = 86_400_000L
    private const val MOST = 5

    /** Asked when the clips are closed: the feed has something to offer then, and nothing is loaded for this. */
    fun maybe(account: Int, feed: ClipsFeed) {
        if (ClipsConfig.incognito || !Service.on(account) || !Service.wants(Service.Kind.CLIPS)) return
        val store = ApplicationLoader.applicationContext.getSharedPreferences("ngram_digest", Context.MODE_PRIVATE)
        val today = System.currentTimeMillis().let { (it + java.util.TimeZone.getDefault().getOffset(it)) / DAY }
        if (store.getLong("day$account", 0) == today) return
        val words = words(account, feed) ?: return
        store.edit().putLong("day$account", today).apply()
        Service.write(Service.Kind.CLIPS, words)
    }

    private fun words(account: Int, feed: ClipsFeed): Words? {
        val controller = MessagesController.getInstance(account)
        val taste = Taste.of(account)
        val links = feed.preview(20).filter { !taste.wasSeen(it) }.mapNotNull { clip ->
            val chat = controller.getChat(clip.channel)
            val name = ChatObject.getPublicUsername(chat) ?: return@mapNotNull null
            // one clip of a channel is enough for a day
            Triple(clip.channel, "${chat.title}: ${clip.text?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()?.take(80) ?: clip.topic?.let { getString(it.title) } ?: ""}".trimEnd(' ', ':'), "https://${controller.linkPrefix}/$name/${clip.id}")
        }.distinctBy { it.first }.take(MOST)
        val (seconds, clips) = Watched.of(account).total(1).toList()
        if (links.isEmpty() && clips == 0L) return null
        val words = Words(getString(Service.Kind.CLIPS.title))
        if (clips > 0) words.row(getString(R.string.NgramClipsStatsToday), formatString(R.string.NgramClipsStatsLine, LocaleController.formatDuration(seconds.toInt()), clips.toInt()))
        words.row(getString(R.string.NgramReportTopics), taste.bestTopics().take(5).joinToString { getString(it.title) })
        if (links.isNotEmpty()) words.head(getString(R.string.NgramClipsDigestLook))
        for ((_, title, link) in links) words.line("$title\n$link")
        return words
    }
}
