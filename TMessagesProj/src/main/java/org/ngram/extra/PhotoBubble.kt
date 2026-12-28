/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.ImageReceiver
import org.telegram.messenger.MessageObject
import org.telegram.ui.ActionBar.Theme
import kotlin.math.max

/** The bubble around a photo takes the colours of the photo. One object for one cell; colours are counted once for a picture. */
class PhotoBubble {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var bitmap: Bitmap? = null
    private var colors = IntArray(0)
    private var dark = false
    private val place = Rect()

    /** What to paint over the bubble, or null when it is to stay as it is. */
    fun over(message: MessageObject?, image: ImageReceiver, bounds: Rect, alpha: Float): Paint? {
        if (message == null || message.ngramOriginal != null || !(message.isPhoto || message.isVideo) || message.isSponsored || !Features.on(Feature.PHOTO_BUBBLES)) return null
        val now = image.bitmap?.takeIf { !it.isRecycled && it.width > 8 && it.height > 8 } ?: return null
        val night = Theme.isCurrentThemeDark()
        if (now !== bitmap || night != dark) {
            bitmap = now
            dark = night
            colors = IntArray(3) { part(now, it, night) }
            place.setEmpty()
        }
        if (place != bounds) {
            place.set(bounds)
            paint.shader = LinearGradient(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(), colors, null, Shader.TileMode.CLAMP)
        }
        paint.alpha = ((if (night) .45f else .35f) * alpha * 255).toInt()
        return paint
    }

    private companion object {
        /** The average of one of three parts along the diagonal, livelier than it was and never so bright or dark that text over it is lost. */
        fun part(from: Bitmap, index: Int, night: Boolean): Int {
            var r = 0
            var g = 0
            var b = 0
            val steps = 6
            for (i in 0 until steps) for (j in 0 until steps) {
                val x = ((index + (i + .5f) / steps) / 3 * from.width).toInt()
                val y = ((index + (j + .5f) / steps) / 3 * from.height).toInt()
                val pixel = from.getPixel(x, y)
                r += Color.red(pixel)
                g += Color.green(pixel)
                b += Color.blue(pixel)
            }
            val hsv = FloatArray(3)
            Color.RGBToHSV(r / (steps * steps), g / (steps * steps), b / (steps * steps), hsv)
            if (hsv[1] > .08f) hsv[1] = (hsv[1] * 1.35f).coerceAtMost(1f)
            hsv[2] = if (night) hsv[2].coerceIn(.25f, .58f) else max(hsv[2], .55f)
            return Color.HSVToColor(hsv)
        }
    }
}
