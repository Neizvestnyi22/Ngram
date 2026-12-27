/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.glass

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View
import org.telegram.messenger.AndroidUtilities.dp

/** The picture of the chat on the button of its menu, as iOS has it: the hidden view of the header draws it, stories and all. */
class AvatarIcon(private val avatar: View) : Drawable() {

    override fun draw(canvas: Canvas) {
        val side = avatar.width
        if (side <= 0) return
        val scale = bounds.width() / side.toFloat()
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(scale, scale)
        avatar.draw(canvas)
        canvas.restore()
    }

    override fun getIntrinsicWidth() = dp(40f)
    override fun getIntrinsicHeight() = dp(40f)
    override fun setAlpha(alpha: Int) = Unit

    /** The icons of the header are tinted, a picture is not. */
    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
