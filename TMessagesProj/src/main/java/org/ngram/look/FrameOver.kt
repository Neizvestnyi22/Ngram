/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.View
import android.view.ViewTreeObserver

/** What stands round the picture in a profile. It lies over the header and not in the picture, so nothing of it is cut off. */
@SuppressLint("ViewConstructor")
class FrameOver(context: Context, private val picture: View, private val now: Now) : View(context), ViewTreeObserver.OnPreDrawListener {
    interface Now {
        fun dialog(): Long
        fun stories(): Boolean
        fun radius(): Float

        /** 1 while the picture stands in its place, 0 when it has become the whole width or went away. */
        fun open(): Float
    }

    private var was = 0

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(this)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(this)
        super.onDetachedFromWindow()
    }

    /** The picture is moved and scaled in many places; here it is only looked where it is now. */
    override fun onPreDraw(): Boolean {
        val seen = (((picture.x.toBits() * 31 + picture.y.toBits()) * 31 + picture.scaleX.toBits()) * 31 + now.open().toBits()) * 31 + (picture.alpha.toBits() xor picture.visibility)
        if (seen != was) {
            was = seen
            invalidate()
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val open = now.open()
        val look = Looks.of(now.dialog()) ?: return
        if (open <= .02f || picture.visibility != VISIBLE || picture.width == 0) return
        val saved = canvas.save()
        canvas.translate(picture.x, picture.y)
        canvas.scale(picture.scaleX, picture.scaleY)
        val size = picture.width.toFloat()
        val room = LookHooks.room(now.dialog(), now.stories(), 1f)
        val whole = Looks.frame(now.dialog())?.room ?: 1f
        // with a ring of stories the picture keeps its size and the frame grows
        val grown = if (room == 1f) 1 / whole else 1f
        canvas.scale(grown, grown, size / 2, size / 2)
        val again = LookHooks.moving(canvas, 0f, 0f, size, now.radius(), look, ((open - .35f) / .65f).coerceIn(0f, 1f) * picture.alpha)
        canvas.restoreToCount(saved)
        if (again) postInvalidateDelayed(Scene.step)
    }
}
