/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.cooldown

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.text.TextPaint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.AndroidUtilities.dpf2
import kotlin.math.hypot
import kotlin.math.min
import kotlin.random.Random

/** A duck looks out of one of four holes for a moment, eight times. */
class DuckGame(context: Context, private val finished: (Int) -> Unit) : View(context) {

    private val sky = Paint()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val duck = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val count = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = AndroidUtilities.bold()
        color = -1
    }
    private val frame = Path()
    private val ground = Path()
    private val oval = RectF()
    private val stars = List(26) { Triple(Random.nextFloat(), Random.nextFloat() * .4f, .6f + Random.nextFloat()) }

    private val results = ArrayList<Boolean>()
    private var running = false
    private var beganAt = 0L
    private var hole = -1
    private var shownAt = 0L
    private var hitAt = 0L
    private var missed = -1

    private val next: Runnable = Runnable { show() }
    private val late: Runnable = Runnable { end(false) }

    fun start() {
        stop()
        results.clear()
        running = true
        beganAt = SystemClock.uptimeMillis()
        AndroidUtilities.runOnUIThread(next, 3000)
        invalidate()
    }

    fun stop() {
        running = false
        hole = -1
        missed = -1
        AndroidUtilities.cancelRunOnUIThread(next)
        AndroidUtilities.cancelRunOnUIThread(late)
    }

    private fun show() {
        if (!running) return
        missed = -1
        hitAt = 0
        val last = hole
        do hole = Random.nextInt(4) while (hole == last)
        shownAt = SystemClock.uptimeMillis()
        AndroidUtilities.runOnUIThread(late, LOOK)
        invalidate()
    }

    private fun end(caught: Boolean) {
        AndroidUtilities.cancelRunOnUIThread(late)
        results.add(caught)
        if (caught) hitAt = SystemClock.uptimeMillis() else missed = hole
        if (results.size == ROUNDS) {
            AndroidUtilities.runOnUIThread({
                if (running) {
                    stop()
                    invalidate()
                    finished(results.count { it })
                }
            }, 600)
        } else {
            AndroidUtilities.runOnUIThread(next, 500 + Random.nextLong(700))
        }
        invalidate()
    }

    private fun x(index: Int) = width * (if (index % 2 == 0) .28f else .72f)
    private fun y(index: Int) = height * (if (index < 2) .56f else .86f)

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && running && hole >= 0 && hitAt == 0L && missed < 0) {
            // a tap at a wrong place is a miss too, or all the holes could be tapped at once
            val hit = hypot(event.x - x(hole), event.y - y(hole) + dp(22f)) < dp(46f)
            performHapticFeedback(if (hit) HapticFeedbackConstants.KEYBOARD_TAP else HapticFeedbackConstants.LONG_PRESS)
            end(hit)
        }
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        sky.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(0xFF141B3C.toInt(), 0xFF2C3A6B.toInt(), 0xFF3F5B8C.toInt()), null, Shader.TileMode.CLAMP)
        frame.rewind()
        frame.addRoundRect(0f, 0f, w.toFloat(), h.toFloat(), dpf2(20f), dpf2(20f), Path.Direction.CW)
        ground.rewind()
        ground.moveTo(0f, h * .42f)
        ground.quadTo(w * .3f, h * .32f, w * .6f, h * .41f)
        ground.quadTo(w * .82f, h * .47f, w.toFloat(), h * .38f)
        ground.lineTo(w.toFloat(), h.toFloat())
        ground.lineTo(0f, h.toFloat())
        ground.close()
        duck.textSize = dpf2(52f)
        count.textSize = dpf2(64f)
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        canvas.save()
        canvas.clipPath(frame)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), sky)
        paint.color = 0xCCFFFFFF.toInt()
        for ((x, y, size) in stars) canvas.drawCircle(width * x, height * y, dpf2(size), paint)
        paint.color = 0xFFFFF1C4.toInt()
        canvas.drawCircle(width * .84f, height * .15f, dpf2(17f), paint)
        paint.color = 0xFF1F3B34.toInt()
        canvas.drawPath(ground, paint)

        for (index in 0 until 4) {
            val x = x(index)
            val y = y(index)
            oval.set(x - dpf2(46f), y - dpf2(13f), x + dpf2(46f), y + dpf2(13f))
            paint.color = if (index == missed) 0xFFE5484D.toInt() else 0xFF0C1A17.toInt()
            canvas.drawOval(oval, paint)
            if (index != hole || !running) continue
            val out = when {
                hitAt != 0L -> 1f - min(1f, (now - hitAt) / 260f)
                missed >= 0 -> 0f
                else -> min(1f, (now - shownAt) / 110f)
            }
            if (out <= 0f) continue
            canvas.save()
            canvas.clipRect(x - dpf2(60f), y - dpf2(90f), x + dpf2(60f), y + dpf2(5f))
            if (hitAt != 0L) canvas.rotate(-24f * (1f - out), x, y)
            canvas.drawText("🦆", x, y + dpf2(56f) * (1f - out), duck)
            canvas.restore()
        }

        if (running && results.isEmpty() && now - beganAt < 3000) {
            canvas.drawText((3 - (now - beganAt) / 1000).toString(), width / 2f, height * .34f, count)
        }
        val step = dpf2(16f)
        for (index in 0 until ROUNDS) {
            paint.color = when (results.getOrNull(index)) {
                true -> 0xFF4CD07D.toInt()
                false -> 0xFFE5484D.toInt()
                null -> 0x55FFFFFF
            }
            canvas.drawCircle(dpf2(20f) + step * index, dpf2(20f), dpf2(4.5f), paint)
        }
        canvas.restore()
        if (running) postInvalidateOnAnimation()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stop()
    }

    companion object {
        const val ROUNDS = 8
        const val TO_WIN = 6
        private const val LOOK = 620L
    }
}
