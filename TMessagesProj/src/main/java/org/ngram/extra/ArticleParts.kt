/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.telegram.messenger.AccountInstance
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.SendMessageChatArguments
import org.telegram.messenger.SendMessagesHelper
import org.telegram.tgnet.SerializedData
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_iv
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.iv.RichEditorLimits
import org.telegram.ui.iv.RichMessageButtonUsers
import org.telegram.ui.iv.RichTextStyle
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** An article that is longer than Telegram takes in one message goes as several, one after another. */
object ArticleParts {
    internal class Room(val length: Int, val blocks: Int, val media: Int, val depth: Int, val columns: Int) {
        fun without(text: TL_iv.RichText?) = Room(length - RichTextStyle.plainOf(text).length, blocks - 1, media, depth - 1, columns)
    }

    private fun room(account: Int) = MessagesController.getInstance(account).config.run {
        Room(richMessageLengthLimit.get(), richMessageMaxBlocks.get(), richMessageMaxMedia.get(), richMessageMaxDepth.get(), richMessageMaxTableCols.get())
    }

    /** Where each message costs stars, nothing is divided: several would cost more than the user agreed to. */
    @JvmStatic
    fun may(account: Int, dialog: Long) = MessagesController.getInstance(account).getSendPaidMessagesStars(dialog) <= 0

    @JvmStatic
    fun divisible(account: Int, blocks: ArrayList<TL_iv.PageBlock>) = split(blocks, room(account)) != null

    /** Sends [blocks] in parts, or returns false if they fit into one message or cannot be divided. */
    @JvmStatic
    fun send(
        account: AccountInstance, blocks: ArrayList<TL_iv.PageBlock>, photos: List<TLRPC.Photo>?, documents: List<TLRPC.Document>?, rtl: Boolean, dialog: Long,
        reply: MessageObject?, topic: MessageObject?, quote: ChatActivity.ReplyQuote?, notify: Boolean, date: Int, repeat: Int,
        arguments: SendMessageChatArguments?, effect: Long, mono: Long, stars: Long,
    ): Boolean {
        val number = account.currentAccount
        val room = room(number)
        if (stars > 0 || fits(blocks, room) || !may(number, dialog)) return false
        val parts = split(blocks, room)?.takeIf { it.size > 1 } ?: return false
        parts.forEachIndexed { index, part ->
            val said = mentioned(part)
            SendMessagesHelper.prepareSendingArticle(
                account, part, ArrayList(photos.orEmpty().filter { it.id in said }), ArrayList(documents.orEmpty().filter { it.id in said }), RichMessageButtonUsers.collect(number, part),
                rtl, dialog, if (index == 0) reply else topic, topic, if (index == 0) quote else null, notify, date, repeat, arguments, if (index == 0) effect else 0, mono, 0,
            )
        }
        AndroidUtilities.runOnUIThread({ BulletinFactory.global()?.createSimpleBulletin(R.raw.chats_infotip, formatString(R.string.NgramArticleParts, parts.size))?.show() }, 500)
        return true
    }

    /** Numbers of photos and files that stand in [part]: only those go with it. */
    private fun mentioned(part: List<TL_iv.PageBlock>): Set<Long> {
        val data = SerializedData()
        part.forEach { it.serializeToStream(data) }
        val bytes = ByteBuffer.wrap(data.toByteArray()).order(ByteOrder.LITTLE_ENDIAN)
        return (0..bytes.limit() - 8 step 4).mapTo(HashSet()) { bytes.getLong(it) }
    }

    private class Size(val length: Int, val blocks: Int, val media: Int)

    private fun size(block: TL_iv.PageBlock) = RichEditorLimits.measure(arrayListOf(block), media(block)).let { Size(it.length, it.blocks, it.media) }

    private fun media(block: TL_iv.PageBlock?): Int = when (block) {
        is TL_iv.pageBlockPhoto, is TL_iv.pageBlockVideo, is TL_iv.pageBlockAudio, is TL_iv.pageBlockDocument -> 1
        is TL_iv.pageBlockCollage -> block.items.sumOf(::media)
        is TL_iv.pageBlockSlideshow -> block.items.sumOf(::media)
        is TL_iv.pageBlockDetails -> block.blocks.sumOf(::media)
        is TL_iv.pageBlockBlockquoteBlocks -> block.blocks.sumOf(::media)
        is TL_iv.pageBlockList -> block.items.sumOf { (it as? TL_iv.TL_pageListItemBlocks)?.blocks?.sumOf(::media) ?: 0 }
        is TL_iv.pageBlockOrderedList -> block.items.sumOf { (it as? TL_iv.TL_pageListOrderedItemBlocks)?.blocks?.sumOf(::media) ?: 0 }
        else -> 0
    }

    private fun fits(blocks: List<TL_iv.PageBlock>, room: Room) = RichEditorLimits.measure(ArrayList(blocks), blocks.sumOf(::media)).run {
        length <= room.length && this.blocks <= room.blocks && media <= room.media && depth <= room.depth && tableCols <= room.columns
    }

    internal fun split(blocks: List<TL_iv.PageBlock>, room: Room): List<ArrayList<TL_iv.PageBlock>>? {
        if (room.length < 1 || room.blocks < 1) return null
        val parts = pack(blocks.flatMap { cut(it, room) }, room, ::size)
        for (i in 0 until parts.size - 1) {
            // a heading stays with what it is about
            val last = parts[i].last()
            if (heading(last) && parts[i].size > 1 && fits(listOf(last) + parts[i + 1], room)) parts[i + 1].add(0, parts[i].removeAt(parts[i].size - 1))
        }
        return parts.takeIf { it.all { part -> fits(part, room) } }
    }

    private fun heading(block: TL_iv.PageBlock) = block is TL_iv.pageBlockHeading1 || block is TL_iv.pageBlockHeading2 || block is TL_iv.pageBlockHeading3 ||
        block is TL_iv.pageBlockHeading4 || block is TL_iv.pageBlockHeading5 || block is TL_iv.pageBlockHeading6 || block is TL_iv.pageBlockHeader || block is TL_iv.pageBlockSubheader

    private fun <T> pack(things: List<T>, room: Room, size: (T) -> Size): ArrayList<ArrayList<T>> {
        val parts = ArrayList<ArrayList<T>>()
        var length = 0
        var blocks = 0
        var media = 0
        for (thing in things) {
            val more = size(thing)
            if (parts.isEmpty() || length + more.length > room.length || blocks + more.blocks > room.blocks || media + more.media > room.media) {
                parts.add(ArrayList())
                length = 0
                blocks = 0
                media = 0
            }
            parts.last().add(thing)
            length += more.length
            blocks += more.blocks
            media += more.media
        }
        return parts
    }

    /** What does not fit into one message is divided where it can be; the blocks of the editor themselves stay as they are. */
    private fun cut(block: TL_iv.PageBlock, room: Room): List<TL_iv.PageBlock> {
        if (fits(listOf(block), room)) return listOf(block)
        val less = room.without(null)
        return when (block) {
            is TL_iv.pageBlockParagraph -> texts(block.text, room.length).map { TL_iv.pageBlockParagraph().apply { text = it } }
            is TL_iv.pageBlockPreformatted -> texts(block.text, room.length).map {
                TL_iv.pageBlockPreformatted().apply {
                    text = it
                    language = block.language
                }
            }
            is TL_iv.pageBlockBlockquote -> texts(block.text, room.without(block.caption).length).map {
                TL_iv.pageBlockBlockquote().apply {
                    text = it
                    flags = block.flags
                    collapsed = block.collapsed
                    caption = block.caption
                }
            }
            is TL_iv.pageBlockBlockquoteBlocks -> split(block.blocks, room.without(block.caption))?.map {
                TL_iv.pageBlockBlockquoteBlocks().apply {
                    blocks = it
                    flags = block.flags
                    collapsed = block.collapsed
                    caption = block.caption
                }
            }
            is TL_iv.pageBlockDetails -> split(block.blocks, room.without(block.title))?.map {
                TL_iv.pageBlockDetails().apply {
                    blocks = it
                    flags = block.flags
                    open = block.open
                    title = block.title
                }
            }
            is TL_iv.pageBlockList -> pack(block.items, less) { inside(TL_iv.pageBlockList().apply { items.add(it) }) }.map {
                TL_iv.pageBlockList().apply {
                    ordered = block.ordered
                    items = it
                }
            }
            is TL_iv.pageBlockOrderedList -> {
                var next = if (block.flags and 1 != 0) block.start else if (block.reversed) block.items.size else 1
                pack(block.items, less) { inside(TL_iv.pageBlockOrderedList().apply { items.add(it) }) }.map {
                    TL_iv.pageBlockOrderedList().apply {
                        items = it
                        flags = block.flags or 1
                        reversed = block.reversed
                        type = block.type
                        start = next
                        next += if (block.reversed) -it.size else it.size
                    }
                }
            }
            is TL_iv.pageBlockTable -> if (block.rows.any { row -> row.cells.any { it.rowspan > 1 } }) null else
                pack(block.rows, room.without(block.title)) { inside(TL_iv.pageBlockTable().apply { rows.add(it) }) }.map {
                    TL_iv.pageBlockTable().apply {
                        rows = it
                        flags = block.flags
                        bordered = block.bordered
                        striped = block.striped
                        compact = block.compact
                        title = block.title
                    }
                }
            else -> null
        } ?: listOf(block)
    }

    private fun inside(block: TL_iv.PageBlock) = size(block).let { Size(it.length, it.blocks - 1, it.media) }

    private fun texts(text: TL_iv.RichText?, length: Int): List<TL_iv.RichText> {
        if (length < 1) return emptyList()
        val whole = RichTextStyle.toSpannable(text)
        return ends(whole, length).map { (from, to) -> RichTextStyle.fromSpannable(whole.subSequence(from, to)) }
    }

    /** Pieces of [text] no longer than [length]: they end with a line, else with a sentence, else with a word. */
    internal fun ends(text: CharSequence, length: Int): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        var from = 0
        while (text.length - from > length) {
            val latest = from + length
            val earliest = from + length / 2
            fun last(good: (Int) -> Boolean) = (latest downTo earliest + 1).firstOrNull(good)
            var to = last { text[it - 1] == '\n' } ?: last { text[it - 1] == ' ' && it > 1 && text[it - 2] in ".!?…" } ?: last { text[it - 1] == ' ' } ?: latest
            if (to - 1 > from && Character.isHighSurrogate(text[to - 1])) to--
            out.add(from to to)
            from = to
        }
        if (from < text.length) out.add(from to text.length)
        return out
    }
}
