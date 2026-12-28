/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.ui.Cards
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.ProfileActivity
import java.text.DateFormatSymbols
import kotlin.math.max

/** Who writes in a chat, when and what, and which posts were liked best. Counted on the phone. */
class NumbersActivity(private val chat: Long) : BasePreferencesActivity() {
    private var numbers: Numbers? = null
    private var order = Numbers.Order.REACTIONS
    private var emoji = ""
    private var shown = 10
    private var people: List<Numbers.Person> = emptyList()
    private var posts: List<Pair<Numbers.Post, Int>> = emptyList()

    override fun getTitle(): String = getString(R.string.FtNumbers)

    private fun read(depth: Int) = ServerWork.start(this, getString(R.string.FtNumbers)) {
        val peer = messagesController.getInputPeer(chat)
        val found = Numbers(chat)
        var before = 0
        var seen = 0
        while (seen < depth) {
            val page = ask { TLRPC.TL_messages_getHistory().apply { this.peer = peer; limit = 100; offset_id = before } } as TLRPC.messages_Messages
            if (page.messages.isEmpty()) break
            page.messages.forEach(found::add)
            AndroidUtilities.runOnUIThread {
                messagesController.putUsers(page.users, false)
                messagesController.putChats(page.chats, false)
            }
            seen += page.messages.size
            before = page.messages.last().id
            say(formatString(R.string.NgramNumbersRead, seen))
            if (before <= 1 || page is TLRPC.TL_messages_messages) break
        }
        AndroidUtilities.runOnUIThread {
            numbers = found
            listView?.adapter?.update(true)
        }
        if (found.total == 0) getString(R.string.NgramTracesNothing) else null
    }

    private fun number(count: Int) = LocaleController.formatNumber(count.toLong(), ' ')
    private fun part(count: Int, of: Int) = if (of == 0) "" else " · " + (count * 100 / of) + "%"
    private fun name(id: Long) = messagesController.getUserOrChat(id)?.let { DialogObject.getName(it) } ?: id.toString()

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asHeader(getString(R.string.NgramNumbersHow)))
        DEPTHS.forEachIndexed { i, it -> items.add(UItem.asButton(DEPTH + i, R.drawable.msg_stats, if (it == Int.MAX_VALUE) getString(R.string.NgramTracesWhole) else formatString(R.string.NgramTracesLast, it))) }
        items.add(UItem.asShadow(getString(R.string.NgramNumbersInfo)))
        val n = numbers?.takeIf { it.total > 0 } ?: return
        val days = max(1, (n.last - n.first) / 86400 + 1)
        items.add(UItem.asHeader(name(chat)))
        items.add(UItem.asButton(NOTHING, R.drawable.msg_message, getString(R.string.NgramNumbersAll), number(n.total)))
        items.add(UItem.asButton(NOTHING, R.drawable.msg_calendar2, getString(R.string.NgramNumbersSince), GiftDates.date(n.first)))
        items.add(UItem.asButton(NOTHING, R.drawable.msg_stats, getString(R.string.NgramNumbersPerDay), String.format(LocaleController.getInstance().currentLocale, "%.1f", n.total.toDouble() / days)))
        if (n.voiceSeconds > 0) items.add(UItem.asButton(NOTHING, R.drawable.msg_voice_unmuted, getString(R.string.NgramNumbersTalk), AndroidUtilities.formatLongDuration(n.voiceSeconds.toInt())))
        items.add(UItem.asButton(CARD, R.drawable.msg_share, getString(R.string.NgramNumbersCard)).accent())
        items.add(UItem.asShadow(null))

        items.add(UItem.asHeader(getString(R.string.NgramNumbersHours)))
        items.add(UItem.asCustom(Bars(context, n.hours, List(24) { if (it % 3 == 0) it.toString() else "" })))
        items.add(UItem.asHeader(getString(R.string.NgramNumbersDays)))
        items.add(UItem.asCustom(Bars(context, n.days, DateFormatSymbols.getInstance(LocaleController.getInstance().currentLocale).shortWeekdays.let { names -> List(7) { names[(it + 1) % 7 + 1] } })))
        items.add(UItem.asShadow(null))

        items.add(UItem.asHeader(getString(R.string.NgramNumbersKinds)))
        for (kind in Numbers.Kind.entries.sortedByDescending { n.kinds[it.ordinal] }) n.kinds[kind.ordinal].let { if (it > 0) items.add(UItem.asButton(NOTHING, kind.icon, getString(kind.title), number(it) + part(it, n.total))) }
        items.add(UItem.asShadow(null))

        people = n.people.values.sortedByDescending { it.messages }.take(30)
        if (people.size > 1) {
            items.add(UItem.asHeader(getString(R.string.NgramNumbersPeople)))
            people.forEachIndexed { i, one ->
                items.add(UItem.asFilterChat(true, one.id).apply {
                    id = PERSON + i
                    subtext = (i + 1).toString() + ". " + number(one.messages) + part(one.messages, n.total) + if (one.reactions > 0) " · ♥ " + number(one.reactions) else ""
                })
            }
            items.add(UItem.asShadow(null))
        }

        if (n.posts.isEmpty()) return
        items.add(UItem.asHeader(getString(R.string.NgramNumbersBest)))
        items.add(UItem.asButton(ORDER, R.drawable.msg_customize, getString(R.string.NgramNumbersOrder), getString(order.title)))
        if (order == Numbers.Order.REACTIONS) items.add(UItem.asButton(EMOJI, R.drawable.msg_reactions, getString(R.string.NgramReaction), emoji.ifEmpty { getString(R.string.NgramServiceAll) }))
        posts = n.best(order, emoji, shown)
        posts.forEachIndexed { i, (post, count) ->
            items.add(UItem.asButton(POST + i, R.drawable.msg_viewreplies, post.words.ifEmpty { GiftDates.date(post.date) }, number(count)))
        }
        if (posts.size == shown) items.add(UItem.asButton(MORE, R.drawable.arrow_more, getString(R.string.NgramNumbersMore)).accent())
        items.add(UItem.asShadow(null))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        val n = numbers
        when {
            item.id >= POST -> posts.getOrNull(item.id - POST)?.let { presentFragment(ChatActivity.of(chat, it.first.id)) }
            item.id >= PERSON -> people.getOrNull(item.id - PERSON)?.let { presentFragment(ProfileActivity.of(it.id)) }
            item.id >= DEPTH -> DEPTHS.getOrNull(item.id - DEPTH)?.let(::read)
            item.id == CARD && n != null -> share(n)
            item.id == MORE -> { shown += 20; listView?.adapter?.update(true) }
            item.id == ORDER -> choose(item, R.string.NgramNumbersOrder, Numbers.Order.entries.map { getString(it.title) }) { order = Numbers.Order.entries[it] }
            item.id == EMOJI && n != null -> {
                val all = n.reactions.entries.sortedByDescending { it.value }.take(24)
                choose(item, R.string.NgramReaction, listOf(getString(R.string.NgramServiceAll)) + all.map { (name, count) -> (if (name == Numbers.CUSTOM) getString(R.string.NgramNumbersPremium) else name) + "  " + number(count) }) { emoji = if (it == 0) "" else all[it - 1].key }
            }
        }
    }

    /** What the row [item] says on its right is the present choice. */
    private fun choose(item: UItem, title: Int, names: List<String>, done: (Int) -> Unit) {
        org.ngram.ui.Pick.one(context, resourceProvider, getString(title), names, names.indexOf(item.textValue?.toString())) {
            done(it)
            shown = 10
            listView?.adapter?.update(true)
        }?.show()
    }

    private fun share(n: Numbers) = Cards.share(this, card(n), "ngram_numbers")

    /** A picture with the main numbers. */
    private fun card(n: Numbers) = Cards.draw(1350) {
        write(name(chat), 58f, 150f, true)
        write(GiftDates.date(n.first) + " — " + GiftDates.date(n.last), 34f, 205f, false, 180)
        write(number(n.total), 150f, 380f, true)
        write(getString(R.string.NgramNumbersAll), 36f, 435f, false, 200)
        val most = max(1, n.hours.max())
        val step = (Cards.WIDE - 160f) / 24
        n.hours.forEachIndexed { i, it ->
            paint.alpha = if (it == most) 255 else 130
            val high = max(6f, 220f * it / most)
            canvas.drawRoundRect(80f + step * i + 5, 730f - high, 80f + step * (i + 1) - 5, 730f, 10f, 10f, paint)
            if (i % 6 == 0) write("$i:00", 26f, 772f, false, 170, 80f + step * i)
        }
        n.people.values.sortedByDescending { it.messages }.take(5).forEachIndexed { i, one ->
            val y = 880f + i * 76
            write(name(one.id), 42f, y, true, 255, 80f, 640f)
            write(number(one.messages) + part(one.messages, n.total), 38f, y, false, 210, 760f, 260f)
        }
    }

    /** Bars with names under them. */
    private class Bars(context: Context, private val counts: IntArray, private val names: List<String>) : View(context) {
        private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Theme.getColor(Theme.key_featuredStickers_addButton) }
        private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText); textSize = dp(11f).toFloat(); textAlign = Paint.Align.CENTER }
        private val most = max(1, counts.max())

        override fun onMeasure(width: Int, height: Int) = setMeasuredDimension(MeasureSpec.getSize(width), dp(120f))

        override fun onDraw(canvas: Canvas) {
            val step = (width - dp(36f)) / counts.size.toFloat()
            counts.forEachIndexed { i, count ->
                val middle = dp(18f) + step * (i + .5f)
                val bottom = height - dp(24f).toFloat()
                bar.alpha = if (count == most) 255 else 150
                canvas.drawRoundRect(middle - step * .36f, bottom - max(dp(2f).toFloat(), (height - dp(36f)) * count / most.toFloat()), middle + step * .36f, bottom, dp(3f).toFloat(), dp(3f).toFloat(), bar)
                if (names[i].isNotEmpty()) canvas.drawText(names[i], middle, height - dp(8f).toFloat(), text)
            }
        }
    }

    private companion object {
        val DEPTHS = intArrayOf(1000, 5000, 20000, Int.MAX_VALUE).toList()
        const val NOTHING = 1
        const val CARD = 2
        const val MORE = 3
        const val ORDER = 4
        const val EMOJI = 5
        const val DEPTH = 20
        const val PERSON = 1000
        const val POST = 2000
    }
}
