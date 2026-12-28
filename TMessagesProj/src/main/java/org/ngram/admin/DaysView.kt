/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.content.Context
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.ui.ActionBar.Theme

/** A small picture of the last days: one bar for each. */
internal class DaysView(context: Context, private val values: List<Int>, resources: Theme.ResourcesProvider?) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader, resources) }
    private val empty = Paint(paint).apply { alpha = 50 }

    init {
        setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite, resources))
        contentDescription = values.joinToString()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(96f))

    override fun onDraw(canvas: Canvas) {
        if (values.isEmpty()) return
        val side = dp(21f).toFloat()
        val step = (width - side * 2) / values.size
        val low = height - dp(14f).toFloat()
        val high = low - dp(14f)
        val most = maxOf(1, values.max())
        for ((i, value) in values.withIndex()) {
            val left = side + step * i
            val size = if (value == 0) dp(2f).toFloat() else maxOf(dp(4f).toFloat(), high * value / most)
            canvas.drawRoundRect(left + step * .15f, low - size, left + step * .85f, low, dp(2f).toFloat(), dp(2f).toFloat(), if (value == 0) empty else paint)
        }
    }
}
