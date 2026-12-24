/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.prices

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.view.View
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.BillingController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.tgnet.tl.TL_stars
import org.telegram.ui.ActionBar.Theme
import kotlin.math.roundToInt

/** The prices of a gift collection on one scale: the lowest, the average, the last sale and this gift. */
class GiftScale(context: Context, info: TL_stars.UniqueStarGiftValueInfo, resources: Theme.ResourcesProvider?) : View(context) {

    private class Mark(val name: String, val price: Long, val text: String)

    private val accent = Theme.getColor(Theme.key_featuredStickers_addButton, resources)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(11f).toFloat()
        color = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2, resources)
    }
    private val value = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(12f).toFloat()
        typeface = AndroidUtilities.bold()
        color = Theme.getColor(Theme.key_dialogTextBlack, resources)
    }
    private val own = info.value
    private val marks = ArrayList<Mark>()

    init {
        fun add(name: Int, price: Long) {
            if (price > 0) marks.add(Mark(getString(name), price, BillingController.getInstance().formatCurrency(price, info.currency)))
        }
        add(R.string.NgramGiftFloor, info.floor_price)
        add(R.string.NgramGiftAverage, info.average_price)
        add(R.string.NgramGiftLast, info.last_sale_price)
        add(R.string.NgramGiftThis, info.value)
        marks.sortBy { it.price }
        contentDescription = marks.joinToString { it.name + " " + it.text }
    }

    override fun onMeasure(width: Int, height: Int) = setMeasuredDimension(MeasureSpec.getSize(width), dp(66f))

    override fun onDraw(canvas: Canvas) {
        if (marks.size < 2) return
        val step = width / marks.size.toFloat()
        val y = height / 2f
        line.strokeWidth = dp(3f).toFloat()
        line.strokeCap = Paint.Cap.ROUND
        line.color = accent and 0xFFFFFF or 0x33000000
        canvas.drawLine(step / 2, y, width - step / 2, y, line)
        for ((index, mark) in marks.withIndex()) {
            val x = step * (index + .5f)
            line.color = accent
            canvas.drawCircle(x, y, dp(if (mark.price == own) 6f else 4f).toFloat(), line)
            label(canvas, mark.text, x, y - dp(13f), value, step)
            label(canvas, mark.name, x, y + dp(22f), title, step)
        }
    }

    private fun label(canvas: Canvas, text: String, x: Float, y: Float, paint: TextPaint, room: Float) {
        val short = android.text.TextUtils.ellipsize(text, paint, room - dp(4f), android.text.TextUtils.TruncateAt.END).toString()
        canvas.drawText(short, x - paint.measureText(short) / 2, y, paint)
    }

    companion object {
        /** "12 % above the lowest price"; null when there is nothing to compare. */
        @JvmStatic
        fun difference(info: TL_stars.UniqueStarGiftValueInfo): String? {
            if (info.floor_price <= 0 || info.value <= 0) return null
            val percent = ((info.value / info.floor_price.toDouble() - 1) * 100).roundToInt()
            return if (percent >= 0) formatString(R.string.NgramGiftAbove, percent) else formatString(R.string.NgramGiftBelow, -percent)
        }
    }
}
