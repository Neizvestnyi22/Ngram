/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.content.Context
import android.graphics.Canvas
import android.graphics.ComposeShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.AndroidUtilities.dpf2
import org.telegram.ui.ActionBar.Theme

/** The screen as a light for round videos in any colour: one, several around the edge, or slowly turning. */
object FlashColors {
    class Set(val id: String, val colors: IntArray)

    val SETS = listOf(
        Set("usual", intArrayOf()),
        Set("rose", intArrayOf(0xffff5c8a.toInt())),
        Set("violet", intArrayOf(0xff9b6bff.toInt())),
        Set("blue", intArrayOf(0xff3d8bff.toInt())),
        Set("mint", intArrayOf(0xff3fe0a8.toInt())),
        Set("lime", intArrayOf(0xffb8f13a.toInt())),
        Set("orange", intArrayOf(0xffff8f2e.toInt())),
        Set("red", intArrayOf(0xffff3b3b.toInt())),
        Set("sunset", intArrayOf(0xffff5f6d.toInt(), 0xffffc371.toInt(), 0xffff7eb3.toInt())),
        Set("ocean", intArrayOf(0xff2e9cff.toInt(), 0xff38f9d7.toInt(), 0xff6a6bff.toInt())),
        Set("neon", intArrayOf(0xffff2ec4.toInt(), 0xff27e0ff.toInt())),
        Set("rainbow", intArrayOf(0xffff4d4d.toInt(), 0xffffb52e.toInt(), 0xfff4f03a.toInt(), 0xff43e36b.toInt(), 0xff34b6ff.toInt(), 0xffb25cff.toInt())),
    )

    var chosen: Set
        get() = ExtraConfig.text("flash_colors", "usual").let { id -> SETS.firstOrNull { it.id == id } } ?: SETS[0]
        set(value) {
            ExtraConfig.put("flash_colors", value.id)
            current = value
        }

    /** Seconds for a full turn; 0 stands still. */
    var turn: Int
        get() = ExtraConfig.int("flash_turn", 8)
        set(value) {
            ExtraConfig.put("flash_turn", value)
            seconds = value
        }

    private var current: Set? = null
    private var seconds = -1
    private val place = Matrix()

    @JvmStatic
    fun on() = Features.on(Feature.FLASH_COLORS) && (current ?: chosen.also { current = it }).colors.isNotEmpty()

    @JvmStatic
    fun turns(): Boolean {
        if (seconds < 0) seconds = turn
        return seconds > 0 && (current ?: chosen).colors.size > 1
    }

    /** The colours seen through [shape], which is transparent in the middle. */
    @JvmStatic
    fun mix(shape: Shader, width: Int, height: Int): Shader {
        val colors = (current ?: chosen).colors
        // the ring has to close: the first colour again, also when there is only one
        val sweep = SweepGradient(width / 2f, height * .4f, colors + colors[0], null)
        if (turns()) {
            place.setRotate(SystemClock.uptimeMillis() % (seconds * 1000L) * 360f / (seconds * 1000L), width / 2f, height * .4f)
            sweep.setLocalMatrix(place)
        }
        return ComposeShader(sweep, shape, PorterDuff.Mode.DST_IN)
    }

    /** A row of circles for the menu that a long press on the light opens. */
    class Row(context: Context, private val changed: Runnable) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dpf2(2f)
            color = Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader)
        }

        override fun onMeasure(width: Int, height: Int) = setMeasuredDimension(MeasureSpec.getSize(width), dp((SETS.size + 5) / 6 * 44 + 12f))

        /** Six in a line, over the whole width of the card. */
        private val step get() = (width - dpf2(24f)) / 6

        override fun onDraw(canvas: Canvas) {
            SETS.forEachIndexed { i, set ->
                val x = dpf2(12f) + step * (i % 6 + .5f)
                val y = dpf2(6 + 22 + i / 6 * 44f)
                paint.shader = null
                when (set.colors.size) {
                    0 -> paint.color = 0xfffff3c4.toInt()
                    1 -> paint.color = set.colors[0]
                    else -> paint.shader = SweepGradient(x, y, set.colors + set.colors[0], null)
                }
                canvas.drawCircle(x, y, dpf2(12f), paint)
                if (set === chosen) canvas.drawCircle(x, y, dpf2(15f), ring)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.action == MotionEvent.ACTION_UP) {
                val column = ((event.x - dp(12f)) / step).toInt().coerceIn(0, 5)
                SETS.getOrNull(((event.y - dp(6f)) / dp(44f)).toInt().coerceAtLeast(0) * 6 + column)?.let {
                    chosen = it
                    invalidate()
                    changed.run()
                }
            }
            return true
        }
    }
}
