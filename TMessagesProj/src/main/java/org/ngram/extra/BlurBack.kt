/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.ImageReceiver
import org.telegram.messenger.Utilities
import kotlin.math.max

/** Behind a photo that does not fill the screen: the same photo, large, dark and out of focus instead of black. */
class BlurBack(private val image: () -> ImageReceiver) {
    private var from: Bitmap? = null
    private var small: Bitmap? = null
    private var before: Bitmap? = null
    private var since = 0L
    private val source = Rect()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** True: it is still changing from one picture to the next, so draw again. */
    fun draw(canvas: Canvas, bounds: Rect, alpha: Int): Boolean {
        if (alpha == 0 || !Features.on(Feature.BLUR_VIEWER)) return false
        val now = image().run { bitmap ?: thumbBitmap }
        if (now != null && now !== from && !now.isRecycled && now.width > 1 && now.height > 1) {
            from = now
            // so small that it costs nothing, and stretching it blurs it once more
            val scale = SIDE / max(now.width, now.height).toFloat()
            val next = Bitmap.createBitmap(max(1, (now.width * scale).toInt()), max(1, (now.height * scale).toInt()), Bitmap.Config.ARGB_8888)
            Canvas(next).drawBitmap(now, null, Rect(0, 0, next.width, next.height), paint.also { it.alpha = 255 })
            Utilities.stackBlurBitmap(next, 4)
            before = small
            small = next
            since = System.currentTimeMillis()
        }
        val part = ((System.currentTimeMillis() - since) / TIME).coerceIn(0f, 1f)
        before?.let { fill(canvas, it, bounds, alpha) }
        small?.let { fill(canvas, it, bounds, (alpha * part).toInt()) }
        canvas.drawColor((alpha * 120 / 255) shl 24)
        if (part < 1f) return true
        before = null
        return false
    }

    private fun fill(canvas: Canvas, picture: Bitmap, bounds: Rect, alpha: Int) {
        val wide = bounds.width() * picture.height > bounds.height() * picture.width
        val w = if (wide) picture.width else max(1, picture.height * bounds.width() / max(1, bounds.height()))
        val h = if (wide) max(1, picture.width * bounds.height() / max(1, bounds.width())) else picture.height
        source.set((picture.width - w) / 2, (picture.height - h) / 2, (picture.width + w) / 2, (picture.height + h) / 2)
        paint.alpha = alpha
        canvas.drawBitmap(picture, source, bounds, paint)
    }

    private companion object {
        const val SIDE = 48f
        const val TIME = 220f
    }
}
