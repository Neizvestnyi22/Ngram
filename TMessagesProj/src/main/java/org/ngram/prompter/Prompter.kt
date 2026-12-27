/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.prompter

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.provider.Settings
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import org.ngram.glass.Spring
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.AndroidUtilities.dpf2
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import java.text.BreakIterator
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * A black surface that grows out of the camera of the phone while a round video is recorded. The text moves up in it, and
 * the lines that have been read are pulled into the camera, so the eyes stay on it.
 */
@SuppressLint("ViewConstructor")
class Prompter private constructor(context: Context, private val script: String) : View(context) {

    /** A piece of a line that flies on its own: a letter, or a word where the letters are joined. */
    private class Piece(val from: Int, val to: Int, val x: Float, val width: Float)

    private val ink = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = -1
        textSize = dpf2(18f)
        typeface = AndroidUtilities.bold()
    }
    private val black = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF000000.toInt()
        setShadowLayer(dpf2(14f), 0f, dpf2(4f), 0x40000000)
    }
    private val button = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF262626.toInt() }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFDDDDDD.toInt()
        strokeWidth = dpf2(2f)
        strokeCap = Paint.Cap.ROUND
    }
    private val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFDDDDDD.toInt()
        textSize = dpf2(13f)
        typeface = AndroidUtilities.bold()
        textAlign = Paint.Align.CENTER
    }
    private val fade = Paint()

    private val wide = Spring(260f, 24f)
    private val high = Spring(230f, 21f)
    private val shown = Spring(160f, 26f)
    private val dim = Spring(200f, 28f)

    private var layout: StaticLayout? = null
    private var pieces: List<List<Piece>> = emptyList()
    private val surface = RectF()
    private val hole = RectF()
    private val closeButton = RectF()
    private val speedButton = RectF()
    private val shape = Path()

    /** Where the text has been moved to, in pixels, and how fast it goes now. */
    private var offset = 0f
    private var pace = 0f
    private var reading = 0f
    private var fast = false
    private var paused = false
    private var held = false
    private var open = false
    private var waited = 0f
    private var lastFrame = 0L
    private var gone: (() -> Unit)? = null

    /** The user has asked the phone for less motion. */
    private val calm = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

    init {
        contentDescription = getString(R.string.NgramPrompter)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    // the places of everything

    private val pitch get() = dpf2(24f)
    private val top get() = maxOf(hole.bottom + dpf2(6f), surfaceTop() + dpf2(26f))
    private fun surfaceTop() = dpf2(8f)

    /** How high the open surface is with the space around it: the round picture stands below. */
    private fun fullHeight() = top - surfaceTop() + LINES * pitch + dpf2(56f)

    val space get() = (surfaceTop() + fullHeight() + dpf2(8f)).toInt()

    /** The camera of the phone: a cutout in the middle if there is one, otherwise a place above the edge. */
    private fun findHole() {
        val cutout = if (android.os.Build.VERSION.SDK_INT >= 28) (parent as? View)?.rootWindowInsets?.displayCutout else null
        val middle = width / 2f
        val at = cutout?.boundingRects?.firstOrNull { it.top == 0 && it.left < middle && it.right > middle }
        if (at != null) hole.set(at) else hole.set(middle - dpf2(50f), -dpf2(34f), middle + dpf2(50f), 0f)
        // even a small camera grows out of something that can be seen
        if (hole.width() < dpf2(40f)) hole.inset(-(dpf2(40f) - hole.width()) / 2f, 0f)
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        super.onSizeChanged(w, h, oldW, oldH)
        if (w == 0) return
        findHole()
        val space = minOf(w - dp(24f), dp(420f)) - dp(96f)
        val new = StaticLayout.Builder.obtain(script, 0, script.length, ink, maxOf(dp(120f), space)).setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false).build()
        // the same words stay in the reading zone when the width changes
        layout?.let { old ->
            val line = old.getLineForOffset(old.getLineStart(line(old)))
            offset = new.getLineForOffset(old.getLineStart(line)) * pitch
        }
        layout = new
        reading = (new.lineCount * pitch / seconds()).coerceIn(dpf2(6f), dpf2(40f))
        pieces = List(new.lineCount) { cut(new, it) }
    }

    /** How long it takes to say the script aloud: about 150 words a minute. */
    private fun seconds(): Float {
        var letters = 0f
        for (c in script) letters += when {
            Character.isIdeographic(c.code) -> 3.5f
            c in ".!?…\n" -> 6f
            c in ",;:—" -> 3f
            else -> 1f
        }
        return maxOf(1f, letters / 14.5f)
    }

    private fun line(layout: StaticLayout) = (offset / pitch).toInt().coerceIn(0, layout.lineCount - 1)

    private fun cut(layout: StaticLayout, line: Int): List<Piece> {
        val from = layout.getLineStart(line)
        val to = layout.getLineVisibleEnd(line)
        if (to <= from) return emptyList()
        val text = script.substring(from, to)
        // letters that change their form next to each other are not torn apart
        val joined = layout.getParagraphDirection(line) == Layout.DIR_RIGHT_TO_LEFT || text.any { Character.UnicodeBlock.of(it).let { block -> block == Character.UnicodeBlock.ARABIC || block == Character.UnicodeBlock.HEBREW || block == Character.UnicodeBlock.DEVANAGARI } }
        val breaks = if (joined) BreakIterator.getWordInstance() else BreakIterator.getCharacterInstance()
        breaks.setText(text)
        val all = ArrayList<Piece>()
        var at = breaks.first()
        var next = breaks.next()
        while (next != BreakIterator.DONE) {
            if (text.substring(at, next).isNotBlank()) {
                val a = layout.getPrimaryHorizontal(from + at)
                val wide = ink.measureText(script, from + at, from + next)
                all.add(Piece(from + at, from + next, if (layout.isRtlCharAt(from + at)) a - wide else a, wide))
            }
            at = next
            next = breaks.next()
        }
        return all
    }

    // what moves

    private fun step() {
        val now = System.nanoTime()
        val time = if (lastFrame == 0L) 0f else ((now - lastFrame) / 1e9f).coerceAtMost(.05f)
        lastFrame = now
        waited += time
        // first wider, then higher; back the other way round
        if (open) {
            wide.target = 1f
            if (waited > .07f) high.target = 1f
        } else {
            high.target = 0f
            if (high.value < .5f) wide.target = 0f
        }
        shown.target = if (open && high.value > .7f) 1f else 0f
        dim.target = if (paused) 1f else 0f
        var moving = false
        for (spring in arrayOf(wide, high, shown, dim)) {
            if (calm) spring.snap(spring.target) else if (spring.step(time)) moving = true
        }
        // the speed changes softly, so the text never jerks
        val run = open && !paused && !held && waited > START
        val want = if (run) reading * (if (fast) 1.5f else 1f) else 0f
        pace += (want - pace) * (1f - exp(-time * 7f))
        if (!run && pace < 1f) pace = 0f
        val end = ((layout?.lineCount ?: 1) - 1) * pitch
        if (!held) offset = (offset + pace * time).coerceIn(0f, maxOf(0f, end))
        if (!open && high.value < .02f && wide.value < .02f) {
            val done = gone ?: return
            gone = null
            post(done)
            return
        }
        if (moving || pace > 0 || run && offset < end || open && waited <= START || !open) postInvalidateOnAnimation() else lastFrame = 0L
    }

    private fun wake() {
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        step()
        val layout = layout ?: return
        val broad = minOf(width - dpf2(24f), dpf2(420f))
        val w = AndroidUtilities.lerp(hole.width(), broad, wide.value)
        val h = AndroidUtilities.lerp(hole.height(), fullHeight(), high.value)
        val y = AndroidUtilities.lerp(hole.top, surfaceTop(), wide.value.coerceIn(0f, 1f))
        surface.set(width / 2f - w / 2f, y, width / 2f + w / 2f, y + h)
        val round = minOf(h / 2f, AndroidUtilities.lerp(hole.height() / 2f, dpf2(44f), high.value.coerceIn(0f, 1f)))
        canvas.drawRoundRect(surface, round, round, black)
        val alpha = shown.value.coerceIn(0f, 1f)
        if (alpha <= 0f) return
        canvas.save()
        shape.rewind()
        shape.addRoundRect(surface, round, round, Path.Direction.CW)
        canvas.clipPath(shape)
        drawText(canvas, layout, alpha)
        drawButtons(canvas, alpha)
        canvas.restore()
    }

    private fun drawText(canvas: Canvas, layout: StaticLayout, alpha: Float) {
        val left = width / 2f - layout.width / 2f
        val rise = (1f - alpha) * dpf2(14f)
        val bottom = top + LINES * pitch
        val light = alpha * (1f - .5f * dim.value.coerceIn(0f, 1f))
        for (i in 0 until layout.lineCount) {
            val y = top + i * pitch - offset + rise
            if (y > bottom || y < top - 2.2f * pitch) continue
            val base = y + (pitch - (ink.descent() - ink.ascent())) / 2f - ink.ascent()
            // how far the line has gone out of the reading zone: 0 not yet, 1 gone
            val out = (top + rise - y) / (1.7f * pitch)
            if (out <= 0f) {
                ink.alpha = (255 * light).toInt()
                canvas.drawText(script, layout.getLineStart(i), layout.getLineVisibleEnd(i), left + layout.getLineLeft(i), base, ink)
            } else if (calm) {
                ink.alpha = (255 * light * (1f - 2f * out).coerceAtLeast(0f)).toInt()
                canvas.drawText(script, layout.getLineStart(i), layout.getLineVisibleEnd(i), left + layout.getLineLeft(i), base, ink)
            } else {
                pull(canvas, pieces[i], left, base, out, light)
            }
        }
        // the last line comes out of the dark
        if (fade.shader == null || fadeAt != bottom) {
            fadeAt = bottom
            fade.shader = LinearGradient(0f, bottom - pitch * 1.1f, 0f, bottom - pitch * .1f, 0, 0xFF000000.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(surface.left, bottom - pitch * 1.1f, surface.right, surface.bottom, fade)
    }

    private var fadeAt = 0f

    /** The middle of the line goes first, the ends follow; every piece turns towards the camera, gets smaller and darker. */
    private fun pull(canvas: Canvas, line: List<Piece>, left: Float, base: Float, out: Float, light: Float) {
        val middle = width / 2f
        val half = maxOf(1f, line.maxOfOrNull { abs(left + it.x + it.width / 2f - middle) } ?: 1f)
        val goalY = maxOf(hole.bottom, surface.top + dpf2(4f))
        for (piece in line) {
            val x = left + piece.x + piece.width / 2f
            val far = abs(x - middle) / half
            val own = ((out * 1.75f - .75f * far)).coerceIn(0f, 1f)
            val go = own * own * (3f - 2f * own)
            if (go >= 1f) continue
            // along a bow: up at first and to the middle later
            val side = go * go
            val px = AndroidUtilities.lerp(x, middle, side) + (x - middle) * .12f * sin(go * Math.PI).toFloat()
            val py = AndroidUtilities.lerp(base, goalY, go)
            val scale = 1f - .75f * go
            ink.alpha = (255 * light * (1f - go) * (1f - .25f * go)).toInt()
            canvas.save()
            canvas.translate(px, py)
            canvas.rotate((middle - x) / half * -16f * go)
            canvas.scale(scale, scale)
            canvas.drawText(script, piece.from, piece.to, -piece.width / 2f, 0f, ink)
            canvas.restore()
        }
    }

    private fun drawButtons(canvas: Canvas, alpha: Float) {
        val size = dpf2(28f)
        val y = surface.bottom - dpf2(20f) - size
        closeButton.set(surface.left + dpf2(20f), y, surface.left + dpf2(20f) + size, y + size)
        speedButton.set(surface.right - dpf2(20f) - dpf2(46f), y, surface.right - dpf2(20f), y + size)
        button.alpha = (255 * alpha).toInt()
        stroke.alpha = (255 * alpha).toInt()
        label.alpha = (255 * alpha).toInt()
        canvas.drawRoundRect(closeButton, size / 2, size / 2, button)
        canvas.drawRoundRect(speedButton, size / 2, size / 2, button)
        val cross = dpf2(4.5f)
        val cx = closeButton.centerX()
        val cy = closeButton.centerY()
        canvas.drawLine(cx - cross, cy - cross, cx + cross, cy + cross, stroke)
        canvas.drawLine(cx - cross, cy + cross, cx + cross, cy - cross, stroke)
        val px = speedButton.centerX()
        if (paused) {
            canvas.drawLine(px - dpf2(3f), cy - dpf2(4.5f), px - dpf2(3f), cy + dpf2(4.5f), stroke)
            canvas.drawLine(px + dpf2(3f), cy - dpf2(4.5f), px + dpf2(3f), cy + dpf2(4.5f), stroke)
        } else {
            canvas.drawText(if (fast) "1.5×" else "1×", px, cy - (label.descent() + label.ascent()) / 2f, label)
        }
    }

    // the fingers

    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // everything outside of it belongs to the recorder
                if (!open || shown.value < .5f || !surface.contains(event.x, event.y)) return false
                downX = event.x
                downY = event.y
                lastY = event.y
            }
            MotionEvent.ACTION_MOVE -> {
                if (!held && abs(event.y - downY) > slop) {
                    held = true
                    lastY = event.y
                }
                if (held) {
                    val end = ((layout?.lineCount ?: 1) - 1) * pitch
                    offset = (offset - (event.y - lastY)).coerceIn(0f, maxOf(0f, end))
                    lastY = event.y
                    wake()
                }
            }
            MotionEvent.ACTION_UP -> {
                if (held) held = false else press(downX, downY)
                wake()
            }
            MotionEvent.ACTION_CANCEL -> {
                held = false
                wake()
            }
        }
        return true
    }

    private fun press(x: Float, y: Float) {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        val more = dpf2(10f)
        fun near(place: RectF) = x > place.left - more && x < place.right + more && y > place.top - more && y < place.bottom + more
        when {
            near(closeButton) -> close()
            near(speedButton) && !paused -> fast = !fast
            else -> paused = !paused
        }
    }

    // from outside

    fun open() {
        if (open) return
        open = true
        gone = null
        waited = 0f
        lastFrame = 0L
        wake()
    }

    /** Goes back into the camera; the place in the text is kept. */
    fun fold(then: (() -> Unit)? = null) {
        open = false
        lastFrame = 0L
        gone = then ?: {}
        wake()
    }

    fun close() = fold { (parent as? ViewGroup)?.removeView(this) }

    companion object {
        private const val LINES = 3

        /** Seconds from the beginning to the first movement of the text. */
        private const val START = 1.2f

        /** Puts the surface over everything in the window. */
        @JvmStatic
        fun show(activity: Activity, script: String): Prompter? {
            val window = activity.window?.decorView as? ViewGroup ?: return null
            val text = script.trim()
            if (text.isEmpty()) return null
            val view = Prompter(activity, text)
            window.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            view.post { view.open() }
            return view
        }
    }
}
