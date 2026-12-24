/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.chat

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.FileLog
import org.telegram.messenger.LiteMode
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** The messages on the screen fall into a black hole when the history of a chat is cleared. */
class BlackHole private constructor(context: Context, private val picture: Bitmap, private val holeX: Float, private val holeY: Float) : View(context) {

    private val mesh = FloatArray((COLUMNS + 1) * (ROWS + 1) * 2)
    private val image = Paint(Paint.FILTER_BITMAP_FLAG)
    private val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt() }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val radius = dp(34f).toFloat()
    private var time = 0f

    init {
        val colors = intArrayOf(0xFFFFF3D6.toInt(), 0xFFFFB45C.toInt(), 0xFFFF6A3D.toInt(), 0xFFFFD9A0.toInt(), 0xFFFFF3D6.toInt())
        ring.shader = SweepGradient(holeX, holeY, colors, null)
        glow.shader = RadialGradient(holeX, holeY, radius * 2.6f, intArrayOf(0x99FF9A4A.toInt(), 0x33FF6A3D, 0), floatArrayOf(.3f, .6f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val open = ease(time / .16f) * (1f - ease((time - .84f) / .16f))
        val far = hypot(maxOf(holeX, width - holeX), maxOf(holeY, height - holeY))
        var i = 0
        for (row in 0..ROWS) for (column in 0..COLUMNS) {
            val dx = width * column / COLUMNS.toFloat() - holeX
            val dy = height * row / ROWS.toFloat() - holeY
            // what is nearer falls first, and everything turns around the hole on its way
            val fall = ((time - .08f) / .74f * 1.7f - hypot(dx, dy) / far * .7f).coerceIn(0f, 1f).pow(2.4f)
            val turn = fall * 1.9f
            val left = 1f - fall
            mesh[i++] = holeX + (dx * cos(turn) - dy * sin(turn)) * left
            mesh[i++] = holeY + (dx * sin(turn) + dy * cos(turn)) * left
        }
        if (time < .84f && !picture.isRecycled) canvas.drawBitmapMesh(picture, COLUMNS, ROWS, mesh, 0, null, 0, image)
        if (open <= 0f) return
        canvas.save()
        canvas.scale(open, open, holeX, holeY)
        canvas.drawCircle(holeX, holeY, radius * 2.6f, glow)
        canvas.drawCircle(holeX, holeY, radius, hole)
        canvas.rotate(time * 540f, holeX, holeY)
        ring.strokeWidth = dp(3f).toFloat()
        canvas.drawCircle(holeX, holeY, radius, ring)
        canvas.restore()
    }

    private fun ease(value: Float): Float {
        val t = value.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    override fun onTouchEvent(event: MotionEvent) = true

    private fun run(parent: ViewGroup) {
        val animator = ValueAnimator.ofFloat(0f, 1f)
        animator.duration = 1150
        animator.interpolator = LinearInterpolator()
        animator.addUpdateListener {
            time = it.animatedValue as Float
            invalidate()
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                parent.post {
                    parent.removeView(this@BlackHole)
                    picture.recycle()
                }
            }
        })
        animator.start()
    }

    companion object {
        private const val COLUMNS = 16
        private const val ROWS = 28

        /** Call before the messages leave [list]. */
        @JvmStatic
        fun play(parent: ViewGroup?, list: View?) {
            if (parent == null || list == null || !list.isShown || list.width == 0 || list.height == 0) return
            if (!Features.on(Feature.BLACK_HOLE) || !LiteMode.isEnabled(LiteMode.FLAGS_CHAT)) return
            val picture = try {
                // half the size is enough for a picture that moves all the time
                Bitmap.createBitmap(list.width / 2, list.height / 2, Bitmap.Config.ARGB_8888).also {
                    val canvas = Canvas(it)
                    canvas.scale(.5f, .5f)
                    list.draw(canvas)
                }
            } catch (e: Throwable) {
                FileLog.e(e)
                return
            }
            val view = BlackHole(parent.context, picture, list.width / 2f, min(list.height * .3f, dp(220f).toFloat()))
            parent.addView(view, ViewGroup.LayoutParams(list.width, list.height))
            view.translationX = list.x
            view.translationY = list.y
            try {
                list.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)
            } catch (ignore: Exception) {
            }
            view.run(parent)
        }
    }
}
