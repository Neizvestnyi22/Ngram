/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.ngram.admin.Board
import org.ngram.admin.ReadyBadge
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.PickSheet
import org.telegram.messenger.FileLoader
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MediaController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.Components.BulletinFactory
import java.io.File

/** A sign the user puts beside somebody's name for themselves: colleague, friend, seller. Kept on this phone, shown to nobody else. */
object Marks {
    private var kept: Map<Long, Long>? = null

    private fun all() = kept ?: ExtraConfig.text("marks").split(' ').mapNotNull { one -> one.split(':').takeIf { it.size == 2 }?.let { (it[0].toLongOrNull() ?: return@mapNotNull null) to (it[1].toLongOrNull() ?: 0) } }.toMap().also { kept = it }

    /** Asked for every name that is drawn: a look into a table. */
    @JvmStatic
    fun of(dialog: Long): ReadyBadge? {
        val all = all()
        return if (all.isEmpty() || !Features.on(Feature.MARKS)) null else all[dialog]?.let { ReadyBadge.of(it) }
    }

    /** A badge given in Ngram is seen by everybody and stays in its place. */
    @JvmStatic
    fun on(dialog: Long) = Features.on(Feature.MARKS) && dialog != 0L && Board.badge(dialog) == null

    /** Grows with every change: a list that was hidden meanwhile sees that its rows are old. */
    @JvmField
    var changes = 0

    private fun set(dialog: Long, mark: Long?) {
        changes++
        kept = if (mark == null) all() - dialog else all() + (dialog to mark)
        ExtraConfig.put("marks", kept!!.entries.joinToString(" ") { "${it.key}:${it.value}" })
        for (account in 0 until org.telegram.messenger.UserConfig.MAX_ACCOUNT_COUNT) if (org.telegram.messenger.UserConfig.getInstance(account).isClientActivated) NotificationCenter.getInstance(account).let {
            it.postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_NAME or MessagesController.UPDATE_MASK_EMOJI_STATUS)
            it.postNotificationName(NotificationCenter.dialogsNeedReload)
        }
    }

    @JvmStatic
    fun choose(screen: BaseFragment, dialog: Long) {
        val context = screen.parentActivity ?: return
        fun pick() = PickSheet(context, screen.resourceProvider, getString(R.string.NgramMarkChoose), ReadyBadge.entries.map { PickSheet.Choice(it.words, it.number) { it.drawable() } }) { set(dialog, it[0].value as Long) }.show()
        if (of(dialog) == null) pick() else org.telegram.ui.ActionBar.AlertDialog.Builder(context, screen.resourceProvider).setTitle(getString(R.string.FtMarks)).setMessage(getString(R.string.NgramMarkInfo))
            .setPositiveButton(getString(R.string.NgramMarkOther)) { _, _ -> pick() }.setNegativeButton(getString(R.string.Delete)) { _, _ -> set(dialog, null) }.show()
    }
}

/** A post as a text file that keeps its bold words, links, quotes and code. */
object PostFile {
    @JvmStatic
    fun on(message: MessageObject) = Features.on(Feature.POST_FILE) && !message.messageOwner?.message.isNullOrBlank() && !message.messageOwner.noforwards &&
        !MessagesController.getInstance(message.currentAccount).isPeerNoForwards(message.dialogId) && !org.telegram.messenger.DialogObject.isEncryptedDialog(message.dialogId)

    fun text(text: String, entities: List<TLRPC.MessageEntity>): String {
        val marks = ArrayList<Triple<Int, Int, String>>() // place, order, what
        fun around(e: TLRPC.MessageEntity, before: String, after: String) {
            var from = e.offset
            var to = (e.offset + e.length).coerceAtMost(text.length)
            // "**word **" is not bold: the spaces stay outside
            while (from < to && text[from].isWhitespace()) from++
            while (to > from && text[to - 1].isWhitespace()) to--
            if (from >= to) return
            marks.add(Triple(from, 1_000_000 - e.length, before))
            marks.add(Triple(to, -1_000_000 + e.length, after))
        }
        val quotes = ArrayList<IntRange>()
        for (e in entities) when (e) {
            is TLRPC.TL_messageEntityBold -> around(e, "**", "**")
            is TLRPC.TL_messageEntityItalic -> around(e, "_", "_")
            is TLRPC.TL_messageEntityStrike -> around(e, "~~", "~~")
            is TLRPC.TL_messageEntityCode -> around(e, "`", "`")
            is TLRPC.TL_messageEntityPre -> around(e, "\n```${e.language.orEmpty()}\n", "\n```\n")
            is TLRPC.TL_messageEntityTextUrl -> around(e, "[", "](${e.url})")
            is TLRPC.TL_messageEntityBlockquote -> quotes.add(e.offset until (e.offset + e.length))
            else -> {}
        }
        // at one place what ends goes before what begins, and the longer one stays outside
        marks.sortWith(compareBy({ it.first }, { if (it.second < 0) 0 else 1 }, { if (it.second < 0) it.second else it.second }))
        val out = StringBuilder()
        var next = 0
        for (i in 0..text.length) {
            if ((i == 0 || text[i - 1] == '\n') && quotes.any { i in it }) out.append("> ")
            while (next < marks.size && marks[next].first == i) out.append(marks[next++].third)
            if (i < text.length) out.append(text[i])
        }
        return out.toString()
    }

    @JvmStatic
    fun save(screen: BaseFragment, message: MessageObject) {
        val context = screen.parentActivity ?: return
        val owner = message.messageOwner ?: return
        val chat = MessagesController.getInstance(message.currentAccount).getChat(-message.dialogId)
        val name = chat?.title.orEmpty()
        val link = org.telegram.messenger.ChatObject.getPublicUsername(chat)?.let { "https://t.me/$it/${message.id}" }
        val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date(owner.date * 1000L))
        val page = listOfNotNull(name.takeIf { it.isNotEmpty() }?.let { "# $it" }, listOfNotNull(day, link).joinToString(" · "), text(owner.message, owner.entities.orEmpty())).joinToString("\n\n") + "\n"
        val file = File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), "post_${message.id}.md")
        try {
            file.writeText(page)
        } catch (e: java.io.IOException) {
            BulletinFactory.of(screen).createErrorBulletin(getString(R.string.ErrorOccurred)).show()
            return
        }
        MediaController.saveFile(file.path, context, 2, (name.ifEmpty { "post" }.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().take(40).ifEmpty { "post" }) + " $day ${message.id}.md", "text/markdown") {
            file.delete()
            BulletinFactory.of(screen).createDownloadBulletin(BulletinFactory.FileType.UNKNOWN).show()
        }
    }
}
