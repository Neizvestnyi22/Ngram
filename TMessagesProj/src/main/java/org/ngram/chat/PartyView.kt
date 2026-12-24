/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.Components.CubicBezierInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * A mirror ball over the chat, with beams and spots of light. Only this phone shows it.
 * A tap on the ball changes the colours, a swipe spins it, holding it ends the party.
 *
 * The ball repeats itself after a turn by one mirror, so a few pictures made once are enough for any turn.
 */
class PartyView(context: Context) : View(context) {

    private val radius = dp(38f).toFloat()
    private var ball: Array<Bitmap>? = null
    private var spot: Bitmap? = null
    private val spots = List(22) { floatArrayOf(Random.nextFloat() * 360f, Random.nextFloat(), .5f + Random.nextFloat(), Random.nextFloat()) }
    private val beam = Path()
    private val beamPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val cord = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9AA3AD.toInt()
        strokeWidth = dp(1.5f).toFloat()
    }
    private val glint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val target = RectF()
    private var palette = 0
    private var shaders: Array<Shader>? = null
    private var turn = 0f
    private var speed = IDLE
    private var last = 0L
    private var shown = 0f
    private var running = false
    private var leaving = false
    private var downX = 0f
    private var downTime = 0L
    private var held = false
    private val hold = Runnable {
        held = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        end()
    }

    init {
        contentDescription = getString(R.string.FtParty)
    }

    fun start() {
        running = true
        last = 0
        invalidate()
    }

    fun stop() {
        running = false
    }

    fun end() {
        if (leaving) return
        leaving = true
        animate().alpha(0f).setDuration(260).setInterpolator(CubicBezierInterpolator.DEFAULT).withEndAction {
            running = false
            AndroidUtilities.removeFromParent(this)
        }.start()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ball = Array(FRAMES) { draw(it / FRAMES.toFloat()) }
        val size = dp(64f)
        spot = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8).also {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.shader = RadialGradient(size / 2f, size / 2f, size / 2f, intArrayOf(Color.BLACK, 0x99000000.toInt(), 0), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
            Canvas(it).drawCircle(size / 2f, size / 2f, size / 2f, paint)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(hold)
        running = false
        ball?.forEach { it.recycle() }
        ball = null
        spot?.recycle()
        spot = null
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        shaders = null
    }

    private fun centerX() = width / 2f
    private fun centerY() = AndroidUtilities.statusBarHeight + dp(56f) + dp(46f) + radius - (1f - CubicBezierInterpolator.EASE_OUT_BACK.getInterpolation(shown)) * dp(240f)

    /** One picture of the ball, turned by a part of a mirror. */
    private fun draw(part: Float): Bitmap {
        val size = (radius * 2).toInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = 0xFF2A2F3A.toInt()
        canvas.drawCircle(radius, radius, radius, paint)
        val path = Path()
        val gap = .08f
        fun x(lat: Double, lon: Double) = radius + (radius * .985 * cos(lat) * sin(lon)).toFloat()
        fun y(lat: Double) = radius - (radius * .985 * sin(lat)).toFloat()
        for (row in 0 until ROWS) {
            val low = -PI / 2 + PI * (row + gap) / ROWS
            val high = -PI / 2 + PI * (row + 1 - gap) / ROWS
            for (column in -COLUMNS / 4 - 1..COLUMNS / 4) {
                val left = (2 * PI * (column + part + gap) / COLUMNS).coerceIn(-PI / 2, PI / 2)
                val right = (2 * PI * (column + part + 1 - gap) / COLUMNS).coerceIn(-PI / 2, PI / 2)
                if (right <= left) continue
                val lat = (low + high) / 2
                val lon = (left + right) / 2
                val light = max(0.0, cos(lat) * sin(lon) * -.45 + sin(lat) * .6 + cos(lat) * cos(lon) * .66)
                val shine = Math.pow(light, 9.0)
                val base = (46 + 120 * light + 89 * shine).toInt().coerceIn(0, 255)
                paint.color = Color.rgb(base, (base * 1.02).toInt().coerceAtMost(255), (base * 1.1 + 8).toInt().coerceAtMost(255))
                path.rewind()
                path.moveTo(x(low, left), y(low))
                path.lineTo(x(low, right), y(low))
                path.lineTo(x(high, right), y(high))
                path.lineTo(x(high, left), y(high))
                path.close()
                canvas.drawPath(path, paint)
            }
        }
        return bitmap
    }

    override fun onDraw(canvas: Canvas) {
        val pictures = ball ?: return
        val light = spot ?: return
        val now = SystemClock.uptimeMillis()
        val passed = if (last == 0L) 16f else (now - last).coerceAtMost(48).toFloat()
        last = now
        if (shown < 1f) shown = minOf(1f, shown + passed / 700f)
        turn += speed * passed
        speed += (IDLE - speed) * minOf(1f, passed / 900f)

        val colors = PALETTES[palette]
        val x = centerX()
        val y = centerY()
        canvas.drawColor(Color.argb((70 * shown).toInt(), 6, 6, 22))

        val length = sqrt((width * width + height * height).toFloat())
        val made = shaders ?: Array<Shader>(colors.size) {
            LinearGradient(0f, 0f, 0f, length * .8f, colors[it] and 0xFFFFFF or 0x66000000, colors[it] and 0xFFFFFF, Shader.TileMode.CLAMP)
        }.also { shaders = it }
        beam.rewind()
        beam.moveTo(-radius * .1f, 0f)
        beam.lineTo(radius * .1f, 0f)
        beam.lineTo(length * .11f, length * .8f)
        beam.lineTo(-length * .11f, length * .8f)
        beam.close()
        for (i in 0 until BEAMS) {
            canvas.save()
            canvas.translate(x, y)
            canvas.rotate(sin(turn * .012f + i * 1.7f) * 62f + (i - (BEAMS - 1) / 2f) * 12f)
            beamPaint.shader = made[i % made.size]
            beamPaint.alpha = (255 * shown * (.55f + .45f * sin(turn * .05f + i * 2.1f))).toInt()
            canvas.drawPath(beam, beamPaint)
            canvas.restore()
        }

        for ((index, place) in spots.withIndex()) {
            val angle = Math.toRadians((place[0] + turn * .32f * place[2]).toDouble())
            val away = (.14f + place[1] * .86f) * length * .72f
            val sx = x + (cos(angle) * away).toFloat()
            val sy = y + (sin(angle) * away * .9).toFloat()
            val size = dp(9f + 20f * place[3])
            if (sx < -size || sy < -size || sx > width + size || sy > height + size) continue
            target.set(sx - size, sy - size * .72f, sx + size, sy + size * .72f)
            bitmapPaint.color = colors[index % colors.size]
            bitmapPaint.alpha = (150 * shown).toInt()
            canvas.drawBitmap(light, null, target, bitmapPaint)
        }

        canvas.drawLine(x, 0f, x, y - radius, cord)
        bitmapPaint.color = Color.WHITE
        val mirror = 360f / COLUMNS
        val frame = (((turn % mirror + mirror) % mirror) / mirror * FRAMES).toInt().coerceIn(0, FRAMES - 1)
        canvas.drawBitmap(pictures[frame], x - radius, y - radius, bitmapPaint)
        for (i in 0..4) {
            val wave = sin(turn * .11f + i * 1.3f)
            if (wave < .6f) continue
            glint.color = if (i % 2 == 0) Color.WHITE else colors[i % colors.size]
            glint.alpha = ((wave - .6f) / .4f * 255 * shown).toInt()
            val gx = x + radius * .62f * cos(i * 2.4f)
            val gy = y + radius * .62f * sin(i * 2.4f)
            val long = dp(9f) * wave
            glint.strokeWidth = dp(1.3f).toFloat()
            canvas.drawLine(gx - long, gy, gx + long, gy, glint)
            canvas.drawLine(gx, gy - long, gx, gy + long, glint)
        }
        if (running) postInvalidateOnAnimation()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val dx = event.x - centerX()
                val dy = event.y - centerY()
                if (leaving || dx * dx + dy * dy > radius * radius * 1.5f) return false
                downX = event.x
                downTime = event.eventTime
                held = false
                parent?.requestDisallowInterceptTouchEvent(true)
                postDelayed(hold, 500)
            }
            MotionEvent.ACTION_MOVE -> if (!held && kotlin.math.abs(event.x - downX) > dp(8f)) {
                removeCallbacks(hold)
                speed = ((event.x - downX) / dp(60f)).coerceIn(-1.2f, 1.2f)
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(hold)
                if (!held && kotlin.math.abs(event.x - downX) <= dp(8f)) performClick()
            }
            MotionEvent.ACTION_CANCEL -> removeCallbacks(hold)
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        palette = (palette + 1) % PALETTES.size
        shaders = null
        speed = .5f
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        return true
    }

    companion object {
        private const val ROWS = 13
        private const val COLUMNS = 24
        private const val FRAMES = 10
        private const val BEAMS = 6
        private const val IDLE = .035f
        private val PALETTES = arrayOf(
            intArrayOf(0xFFFF3D81.toInt(), 0xFF3DA9FF.toInt(), 0xFFFFD23D.toInt(), 0xFF7B4DFF.toInt()),
            intArrayOf(0xFF27E0A3.toInt(), 0xFF2F8CFF.toInt(), 0xFFB6FF3D.toInt()),
            intArrayOf(0xFFFF7A2F.toInt(), 0xFFFF2F55.toInt(), 0xFFFFC92F.toInt()),
            intArrayOf(0xFFFFFFFF.toInt(), 0xFF9CC8FF.toInt(), 0xFFE2C8FF.toInt()),
        )

        /** Starts the party in the chat, or ends the one that is on. */
        @JvmStatic
        fun toggle(parent: ViewGroup, current: PartyView?): PartyView? {
            if (current != null && current.parent != null && !current.leaving) {
                current.end()
                return null
            }
            val view = PartyView(parent.context)
            parent.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            view.start()
            return view
        }
    }
}
