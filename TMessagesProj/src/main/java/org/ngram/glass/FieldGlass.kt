/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.glass

import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The message field as iOS has it: the clip and the microphone lie on round pieces of glass of their own, which part
 * from the glass of the field and flow back into it (while a voice message is recorded, for one).
 */
class FieldGlass(
    private val host: View,
    private val left: BlurredBackgroundDrawable,
    private val right: BlurredBackgroundDrawable,
    private val above: BlurredBackgroundDrawable,
    private val field: Field,
) : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {

    interface Field {
        /** How much of the field is seen: it gives way to other panels. */
        fun shownPart(): Float
        fun clipApart(): Boolean
        /** The width of the button at the right, in pixels. */
        fun rightWidth(): Int
        fun onApart(clip: Float)

        /** A button on its own glass above the clip, and whether it is wanted now. */
        fun above(): View?
        fun aboveShown(): Boolean
    }

    private val clip = Spring(420f, 30f)
    private val up = Spring(380f, 27f)
    private var shown = -1f
    private var rightWidth = 0
    private var frame = 0L
    private var wasPressed = false
    private val bounds = Rect()

    init {
        for (glass in arrayOf(left, right, above)) {
            glass.setPadding(dp(EDGE))
            glass.setRadius(dp(SIDE / 2f).toFloat())
        }
        clip.snap(if (field.clipApart()) 1f else 0f)
        host.addOnAttachStateChangeListener(this)
        if (host.isAttachedToWindow) onViewAttachedToWindow(host)
    }

    override fun onViewAttachedToWindow(v: View) {
        host.viewTreeObserver.addOnPreDrawListener(this)
    }

    override fun onViewDetachedFromWindow(v: View) {
        host.viewTreeObserver.removeOnPreDrawListener(this)
    }

    override fun onPreDraw(): Boolean {
        val now = SystemClock.uptimeMillis()
        clip.target = if (field.clipApart()) 1f else 0f
        up.target = if (field.aboveShown()) 1f else 0f
        var changed = false
        if (!clip.still || !up.still) {
            val step = if (frame == 0L) 0.008f else (now - frame) / 1000f
            for (one in arrayOf(clip, up)) if (IosStyle.moves()) one.step(step) else one.snap(one.target)
            frame = now
            changed = true
        } else {
            frame = 0L
        }
        val seen = field.shownPart()
        val width = field.rightWidth()
        if (abs(seen - shown) > 0.001f || width != rightWidth) {
            shown = seen
            rightWidth = width
            changed = true
        }
        val wanted = if (shown > 0.01f && (up.value > 0.01f || up.target > 0f)) View.VISIBLE else View.INVISIBLE
        field.above()?.let { if (it.visibility != wanted) it.visibility = wanted }
        val pressed = LiquidTouch.busy()
        if (pressed || wasPressed) host.invalidate()
        wasPressed = pressed
        if (changed) {
            field.onApart(clip.value.coerceIn(0f, 1f))
            host.invalidate()
        }
        return true
    }

    /** What is left for the glass of the field itself. */
    fun leftPart() = dp(SIDE + GAP) * clip.value * shown.coerceAtLeast(0f)
    fun rightPart() = (rightWidth + dp(GAP)) * shown.coerceAtLeast(0f)

    fun draw(canvas: Canvas, width: Int, fieldTop: Int, bottom: Int) {
        if (shown <= 0.01f) return put(0f)
        val edge = dp(EDGE)
        val side = dp(SIDE)
        val top = bottom - side - edge * 2
        val part = clip.value.coerceIn(0f, 1f) * shown
        val risen = up.value.coerceIn(0f, 1f) * shown
        if (risen > 0.01f) {
            // it comes out of the clip; where there is no clip it stands above the field
            val overClip = bottom - side - dp(GAP)
            val overField = minOf(overClip, fieldTop + edge * 2 - dp(GAP))
            val target = overField + (overClip - overField) * clip.value.coerceIn(0f, 1f)
            val low = (bottom + (target - bottom) * up.value.coerceAtLeast(0f)).roundToInt()
            bounds.set(0, low - side - edge * 2, side + edge * 2, low)
            above.bounds = bounds
            above.alpha = (255 * risen).roundToInt()
            draw(canvas, above)
        }
        put(risen)
        if (part > 0.01f) {
            // it comes out of the field and goes back into it
            val shift = ((1f - part) * dp(GAP + SIDE / 2f)).roundToInt()
            bounds.set(shift, top, shift + side + edge * 2, bottom)
            left.bounds = bounds
            left.alpha = (255 * part).roundToInt()
            draw(canvas, left)
        }
        bounds.set(width - rightWidth - edge * 2, top, width, bottom)
        right.bounds = bounds
        right.alpha = (255 * shown).roundToInt()
        draw(canvas, right)
    }

    /** The glass swells and stretches together with the button that stands on it. */
    private fun draw(canvas: Canvas, glass: BlurredBackgroundDrawable) = LiquidTouch.draw(canvas, host, glass, dp(EDGE).toFloat(), false)

    /** The button goes with its glass. */
    private fun put(part: Float) {
        val view = field.above() ?: return
        if (part <= 0.01f) return
        if (view.alpha != part) view.alpha = part
        val x = (bounds.left + dp(EDGE)).toFloat() - view.left
        val y = (bounds.top + dp(EDGE)).toFloat() - view.top
        if (view.translationX != x) view.translationX = x
        if (view.translationY != y) view.translationY = y
    }

    fun updateColors() {
        above.updateColors()
        left.updateColors()
        right.updateColors()
    }

    companion object {
        const val SIDE = 48f
        const val GAP = 6f
        private const val EDGE = 7f
    }
}
