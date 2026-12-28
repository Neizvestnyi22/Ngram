/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.BillingController
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.ProfileActivity
import java.text.SimpleDateFormat
import java.util.Calendar
import kotlin.math.roundToLong

/** Where the Stars went, and when what is spent comes into the rating. */
class StarsActivity : BasePreferencesActivity() {
    private var all: List<StarsBook.Entry>? = null
    private var whole = false
    private var people: List<Long> = emptyList()

    override fun getTitle(): String = getString(R.string.FtStarsBook)

    override fun onResume() {
        super.onResume()
        if (all == null) AndroidUtilities.runOnUIThread({ read(false) }, 300)
    }

    /** The last weeks are enough for the rating; the whole history is read only when asked for. */
    private fun read(everything: Boolean) = ServerWork.start(this, getString(R.string.FtStarsBook)) {
        val now = (System.currentTimeMillis() / 1000).toInt()
        val found = StarsBook.read(this, if (everything) 0 else now - StarsBook.HOLD)
        AndroidUtilities.runOnUIThread {
            all = found
            whole = everything
            listView?.adapter?.update(true)
        }
        null
    }

    private fun stars(count: Double): String = LocaleController.formatNumber(count.roundToLong(), ' ') + " ⭐"

    private fun money(count: Double): String = "≈ " + BillingController.getInstance().formatCurrency((count * messagesController.config.starsUsdSellRate1000.get() / 1000.0).roundToLong(), "USD")

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val all = all ?: return
        val now = (System.currentTimeMillis() / 1000).toInt()
        val coming = StarsBook.coming(all, now)
        items.add(UItem.asHeader(getString(R.string.NgramRatingComing)))
        if (coming.isEmpty()) items.add(UItem.asButton(NOTHING, R.drawable.msg_recent, getString(R.string.NgramRatingNothing)))
        coming.forEachIndexed { i, one ->
            items.add(UItem.asButton(COMING + i, R.drawable.msg_recent, GiftDates.date(one.date), "+" + LocaleController.formatNumber(one.points.roundToLong(), ' ')))
        }
        items.add(UItem.asShadow(getString(R.string.NgramRatingInfo)))
        if (!whole) {
            items.add(UItem.asButton(WHOLE, R.drawable.msg_stats, getString(R.string.NgramStarsWhole)).accent())
            items.add(UItem.asShadow(getString(R.string.NgramStarsWholeInfo)))
            return
        }
        val total = all.sumOf { it.stars }
        items.add(UItem.asHeader(getString(R.string.NgramStarsTotal)))
        items.add(UItem.asButton(NOTHING, R.drawable.msg_stats, stars(total), money(total)))
        val months = all.groupBy { StarsBook.month(it.date) }.mapValues { (_, same) -> same.sumOf { it.stars } }
        if (months.size > 1) items.add(UItem.asCustom(Months(context, months)))
        items.add(UItem.asShadow(getString(R.string.NgramStarsMoneyInfo)))
        items.add(UItem.asHeader(getString(R.string.NgramStarsKinds)))
        all.groupBy { it.kind }.mapValues { (_, same) -> same.sumOf { it.stars } }.entries.sortedByDescending { it.value }.forEach { (kind, sum) ->
            items.add(UItem.asButton(NOTHING, R.drawable.msg_customize, getString(kind.title), stars(sum) + " · " + (sum * 100 / total).roundToLong() + "%"))
        }
        items.add(UItem.asShadow(null))
        val sums = all.filter { it.peer != 0L }.groupBy { it.peer }.mapValues { (_, same) -> same.sumOf { it.stars } }.entries.sortedByDescending { it.value }.take(30)
        people = sums.map { it.key }
        if (sums.isEmpty()) return
        items.add(UItem.asHeader(getString(R.string.NgramStarsPeople)))
        sums.forEachIndexed { i, (peer, sum) ->
            items.add(UItem.asButton(PERSON + i, if (peer < 0) R.drawable.msg_channel else R.drawable.msg_openprofile, messagesController.getUserOrChat(peer)?.let { DialogObject.getName(it) } ?: peer.toString(), stars(sum)))
        }
        items.add(UItem.asShadow(null))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id == WHOLE) read(true)
        else if (item.id >= PERSON) people.getOrNull(item.id - PERSON)?.let { presentFragment(ProfileActivity.of(it)) }
    }

    /** The last year, a bar a month. */
    private class Months(context: Context, private val sums: Map<Int, Double>) : View(context) {
        private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Theme.getColor(Theme.key_featuredStickers_addButton) }
        private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText); textSize = dp(11f).toFloat(); textAlign = Paint.Align.CENTER }
        private val last = StarsBook.month((System.currentTimeMillis() / 1000).toInt())
        private val shown = (last - 11..last).toList()
        private val most = shown.maxOf { sums[it] ?: 0.0 }.coerceAtLeast(1.0)
        private val names = SimpleDateFormat("LLL", LocaleController.getInstance().currentLocale).let { form ->
            shown.map { month -> form.format(Calendar.getInstance().apply { clear(); set(month / 12, month % 12, 1) }.time).take(3) }
        }

        override fun onMeasure(width: Int, height: Int) = setMeasuredDimension(MeasureSpec.getSize(width), dp(150f))

        override fun onDraw(canvas: Canvas) {
            val step = (width - dp(24f)) / 12f
            shown.forEachIndexed { i, month ->
                val sum = sums[month] ?: 0.0
                val middle = dp(12f) + step * (i + .5f)
                val high = (height - dp(48f)) * (sum / most).toFloat()
                val bottom = height - dp(24f).toFloat()
                canvas.drawRoundRect(middle - step * .3f, bottom - high.coerceAtLeast(dp(2f).toFloat()), middle + step * .3f, bottom, dp(4f).toFloat(), dp(4f).toFloat(), bar)
                canvas.drawText(names[i], middle, height - dp(8f).toFloat(), text)
                if (sum > 0) canvas.drawText(AndroidUtilities.formatWholeNumber(sum.toInt(), 0), middle, bottom - high - dp(5f), text)
            }
        }
    }

    private companion object {
        const val NOTHING = 1
        const val WHOLE = 2
        const val COMING = 100
        const val PERSON = 1000
    }
}
