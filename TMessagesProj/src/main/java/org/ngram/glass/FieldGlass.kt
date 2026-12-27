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
    private val field: Field,
) : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {

    interface Field {
        /** How much of the field is seen: it gives way to other panels. */
        fun shownPart(): Float
        fun clipApart(): Boolean
        /** The width of the button at the right, in pixels. */
        fun rightWidth(): Int
        fun onApart(clip: Float)
    }

    private val clip = Spring(420f, 30f)
    private var shown = -1f
    private var rightWidth = 0
    private var frame = 0L
    private val bounds = Rect()

    init {
        for (glass in arrayOf(left, right)) {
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
        var changed = false
        if (!clip.still) {
            if (IosStyle.moves()) clip.step(if (frame == 0L) 0.008f else (now - frame) / 1000f) else clip.snap(clip.target)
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
        if (changed) {
            field.onApart(clip.value.coerceIn(0f, 1f))
            host.invalidate()
        }
        return true
    }

    /** What is left for the glass of the field itself. */
    fun leftPart() = dp(SIDE + GAP) * clip.value * shown.coerceAtLeast(0f)
    fun rightPart() = (rightWidth + dp(GAP)) * shown.coerceAtLeast(0f)

    fun draw(canvas: Canvas, width: Int, bottom: Int) {
        if (shown <= 0.01f) return
        val edge = dp(EDGE)
        val side = dp(SIDE)
        val top = bottom - side - edge * 2
        val part = clip.value.coerceIn(0f, 1f) * shown
        if (part > 0.01f) {
            // it comes out of the field and goes back into it
            val shift = ((1f - part) * dp(GAP + SIDE / 2f)).roundToInt()
            bounds.set(shift, top, shift + side + edge * 2, bottom)
            left.bounds = bounds
            left.alpha = (255 * part).roundToInt()
            left.draw(canvas)
        }
        bounds.set(width - rightWidth - edge * 2, top, width, bottom)
        right.bounds = bounds
        right.alpha = (255 * shown).roundToInt()
        right.draw(canvas)
    }

    fun updateColors() {
        left.updateColors()
        right.updateColors()
    }

    companion object {
        const val SIDE = 48f
        const val GAP = 6f
        private const val EDGE = 7f
    }
}
