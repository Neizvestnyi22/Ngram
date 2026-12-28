/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.ui.ActionBar.Theme
import kotlin.math.abs

/** The wave of a recording with two handles; what lies between them is taken. */
@SuppressLint("ViewConstructor")
class WaveRange(context: Context, private val length: Long, private val changed: (Long, Long) -> Unit) : View(context) {
    private var wave = IntArray(0)
    private var from = 0L
    private var to = length
    private var held = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(13f).toFloat() }

    fun set(wave: IntArray, from: Long, to: Long) {
        this.wave = wave
        this.from = from
        this.to = to
        invalidate()
    }

    private val side get() = dp(24f).toFloat()
    private fun place(at: Long) = side + (width - side * 2) * at / length.coerceAtLeast(1)

    override fun onMeasure(width: Int, height: Int) = setMeasuredDimension(MeasureSpec.getSize(width), dp(124f))

    override fun onDraw(canvas: Canvas) {
        val accent = Theme.getColor(Theme.key_featuredStickers_addButton)
        val middle = dp(52f).toFloat()
        val high = dp(36f).toFloat()
        val step = (width - side * 2) / wave.size.coerceAtLeast(1)
        val a = place(from)
        val b = place(to)
        paint.color = accent
        wave.forEachIndexed { i, one ->
            val x = side + step * (i + .5f)
            paint.alpha = if (x in a..b) 255 else 70
            val h = (high * one / 255f).coerceAtLeast(dp(1f).toFloat())
            canvas.drawRoundRect(x - step * .33f, middle - h, x + step * .33f, middle + h, step, step, paint)
        }
        paint.alpha = 255
        for (x in floatArrayOf(a, b)) {
            canvas.drawRoundRect(x - dp(1.5f), middle - high - dp(6f), x + dp(1.5f), middle + high + dp(6f), dp(2f).toFloat(), dp(2f).toFloat(), paint)
            canvas.drawCircle(x, middle + high + dp(6f), dp(7f).toFloat(), paint)
        }
        text.color = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2)
        text.textAlign = Paint.Align.LEFT
        canvas.drawText(clock(from), side, height - dp(8f).toFloat(), text)
        text.textAlign = Paint.Align.RIGHT
        canvas.drawText(clock(to), width - side, height - dp(8f).toFloat(), text)
        text.textAlign = Paint.Align.CENTER
        text.color = accent
        canvas.drawText(clock(to - from), width / 2f, height - dp(8f).toFloat(), text)
    }

    private fun clock(ms: Long) = AndroidUtilities.formatShortDuration((ms / 1000).toInt()) + "." + ms % 1000 / 100

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val a = abs(event.x - place(from))
                val b = abs(event.x - place(to))
                held = if (minOf(a, b) > dp(30f)) 0 else if (a < b) 1 else 2
                if (held == 0) return false
                parent.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val at = ((event.x - side) / (width - side * 2) * length).toLong().coerceIn(0, length)
                if (held == 1) from = at.coerceAtMost((to - SHORTEST).coerceAtLeast(0)) else to = at.coerceAtLeast((from + SHORTEST).coerceAtMost(length))
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> changed(from, to)
        }
        return true
    }

    private companion object {
        const val SHORTEST = 500L
    }
}
