/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.glass

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import org.telegram.messenger.AndroidUtilities.dpf2
import kotlin.math.min

/**
 * The light on a button that is not seen through: a thin bright edge where the light comes from and a weaker one across. The
 * same light as in the lens, but cheap, so it can lie on anything.
 */
class Shine(private val radius: () -> Float) : Drawable() {
    /** Eight numbers as for a path, for a button whose corners are not all the same. */
    @JvmField
    var corners: FloatArray? = null
    private val own = FloatArray(8)
    private val path = Path()
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shape = RectF()
    private var opacity = 255
    private var version = -1

    override fun onBoundsChange(bounds: Rect) {
        version = -1
    }

    private fun prepare() {
        version = IosStyle.version
        val box = bounds
        val side = min(box.width(), box.height()).toFloat()
        edge.strokeWidth = dpf2(0.8f)
        // the light goes at the same angle over a circle and over a long button
        val x = box.exactCenterX()
        val y = box.exactCenterY()
        edge.shader = LinearGradient(
            x - side * 0.36f, y - side * 0.5f, x + side * 0.36f, y + side * 0.5f,
            intArrayOf(0x8CFFFFFF.toInt(), 0x1FFFFFFF, 0x05FFFFFF, 0x38FFFFFF), floatArrayOf(0f, 0.38f, 0.66f, 1f), Shader.TileMode.CLAMP,
        )
    }

    override fun draw(canvas: Canvas) {
        if (!IosStyle.shines() || bounds.isEmpty) return
        if (version != IosStyle.version) prepare()
        edge.alpha = (opacity * (IosStyle.light / 6f).coerceAtMost(1f)).toInt()
        shape.set(bounds)
        val round = min(radius(), min(shape.width(), shape.height()) / 2f)
        val half = edge.strokeWidth / 2f
        shape.inset(half, half)
        val all = corners
        if (all == null || all.all { it == all[0] }) return canvas.drawRoundRect(shape, round - half, round - half, edge)
        for (i in own.indices) own[i] = (min(all[i], min(shape.width(), shape.height()) / 2f + half) - half).coerceAtLeast(0f)
        path.rewind()
        path.addRoundRect(shape, own, Path.Direction.CW)
        canvas.drawPath(path, edge)
    }

    override fun setAlpha(alpha: Int) {
        opacity = alpha
        invalidateSelf()
    }

    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        /** [plate] with the light over it. */
        @JvmStatic
        fun over(plate: Drawable, radius: Float): Drawable = LayerDrawable(arrayOf(plate, Shine { radius }))
    }
}
