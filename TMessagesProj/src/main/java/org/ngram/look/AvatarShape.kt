/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.graphics.Path
import android.graphics.RectF
import com.exteragram.messenger.getAvatarCorners
import org.ngram.extra.ExtraConfig
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** The outline of avatars. The usual one is left to Telegram; the others are drawn as one path that changes only with its place. */
object AvatarShape {
    enum class Shape(val title: Int) {
        USUAL(R.string.NgramShapeUsual), SQUIRCLE(R.string.NgramShapeSquircle), COOKIE4(R.string.NgramShapeCookie), COOKIE6(R.string.NgramShapeCookie), COOKIE9(R.string.NgramShapeCookie),
        COOKIE12(R.string.NgramShapeCookie), CLOVER4(R.string.NgramShapeClover), CLOVER8(R.string.NgramShapeClover), SUN(R.string.NgramShapeSun), PENTAGON(R.string.NgramShapePentagon),
        HEXAGON(R.string.NgramShapeHexagon), DIAMOND(R.string.NgramShapeDiamond), DROP(R.string.NgramShapeDrop), LEAF(R.string.NgramShapeLeaf), ARCH(R.string.NgramShapeArch),
        HEART(R.string.NgramShapeHeart), STAR(R.string.NgramShapeStar), PIXELS(R.string.NgramShapePixels),
    }

    var shape: Shape
        get() = Shape.entries.getOrElse(ExtraConfig.int("avatar_shape", 0)) { Shape.USUAL }
        set(value) {
            ExtraConfig.put("avatar_shape", value.ordinal)
            kept = value
            version++
        }

    private var kept: Shape? = null

    /** Goes up when the shape changes, so that what has been counted for the old one is thrown away. */
    @JvmField
    var version = 0

    private fun now(): Shape = if (!Features.on(Feature.AVATAR_SHAPES)) Shape.USUAL else kept ?: shape.also { kept = it }

    /** Only where the picture stands with its usual roundness: the profile that opens to the full width smooths it out by itself. */
    @JvmStatic
    fun fits(width: Float, height: Float, radius: Float): Boolean =
        now() != Shape.USUAL && abs(width - height) < 2f && radius > 0 && abs(getAvatarCorners(width, true) - radius) <= 2f

    @JvmStatic
    fun into(path: Path, rect: RectF) = draw(now(), path, rect)

    fun draw(shape: Shape, path: Path, rect: RectF) {
        path.rewind()
        val r = rect.width() / 2
        val x = rect.centerX()
        val y = rect.centerY()
        fun corners(a: Float, b: Float, c: Float, d: Float) = path.addRoundRect(rect, floatArrayOf(a * r, a * r, b * r, b * r, c * r, c * r, d * r, d * r), Path.Direction.CW)
        when (shape) {
            Shape.USUAL -> path.addCircle(x, y, r, Path.Direction.CW)
            Shape.SQUIRCLE -> round(path, x, y, r) { a -> (abs(cos(a)).pow(4) + abs(sin(a)).pow(4)).pow(-.25f) }
            Shape.COOKIE4 -> round(path, x, y, r) { a -> .93f - .09f * cos(4 * a) }
            Shape.COOKIE6 -> round(path, x, y, r) { a -> .93f + .07f * cos(6 * a) }
            Shape.COOKIE9 -> round(path, x, y, r) { a -> .94f + .06f * cos(9 * a) }
            Shape.COOKIE12 -> round(path, x, y, r) { a -> .955f + .045f * cos(12 * a) }
            Shape.CLOVER4 -> round(path, x, y, r) { a -> .74f + .36f * abs(sin(2 * a)).pow(.6f) }
            Shape.CLOVER8 -> round(path, x, y, r) { a -> .82f + .18f * abs(cos(4 * a)).pow(.7f) }
            Shape.SUN -> round(path, x, y, r) { a -> .9f + .1f * abs(1 - (a / (PI.toFloat() / 8)).mod(2f)) }
            Shape.PENTAGON -> round(path, x, y + r * .05f, r) { a -> corner(a, 5) }
            Shape.HEXAGON -> round(path, x, y, r) { a -> corner(a, 6) }
            Shape.DIAMOND -> round(path, x, y, r) { a -> corner(a, 4) }
            Shape.DROP -> corners(1f, 1f, .15f, 1f)
            Shape.LEAF -> corners(1f, .2f, 1f, .2f)
            Shape.ARCH -> corners(1f, 1f, .3f, .3f)
            Shape.STAR -> round(path, x, y + r * .04f, r) { a -> .84f + .16f * cos(5 * a) + .04f * cos(10 * a) }
            Shape.HEART -> {
                fun p(px: Float, py: Float) = floatArrayOf(x + px * r, y + py * r)
                val top = p(0f, -.62f)
                path.moveTo(top[0], top[1])
                fun curve(a: FloatArray, b: FloatArray, c: FloatArray) = path.cubicTo(a[0], a[1], b[0], b[1], c[0], c[1])
                curve(p(.3f, -1.08f), p(1f, -1f), p(1f, -.28f))
                curve(p(1f, .3f), p(.42f, .62f), p(0f, .98f))
                curve(p(-.42f, .62f), p(-1f, .3f), p(-1f, -.28f))
                curve(p(-1f, -1f), p(-.3f, -1.08f), p(0f, -.62f))
                path.close()
            }
            Shape.PIXELS -> {
                val steps = intArrayOf(5, 3, 2, 1, 1, 0, 0, 0)
                val one = rect.width() / 16
                path.moveTo(rect.left + steps[0] * one, rect.top)
                // one corner after another, each turned by a quarter
                for (quarter in 0 until 4) {
                    val (sinus, cosinus) = when (quarter) { 0 -> 0f to 1f; 1 -> 1f to 0f; 2 -> 0f to -1f; else -> -1f to 0f }
                    fun to(px: Float, py: Float) = path.lineTo(x + px * cosinus - py * sinus, y + px * sinus + py * cosinus)
                    for (row in steps.indices) {
                        val side = r - steps[row] * one
                        to(side, -r + row * one)
                        to(side, -r + (row + 1) * one)
                    }
                }
                path.close()
            }
        }
    }

    /** A regular shape with [n] soft corners, one of them on top. */
    private fun corner(a: Float, n: Int): Float {
        val part = 2 * PI.toFloat() / n
        val off = a.mod(part) - part / 2
        return min(cos(part / 2) / cos(off) * 1.09f, .985f - .03f * (1 - cos(n * a)))
    }

    /** [at] gives the distance from the middle for an angle that is counted from the top. */
    private inline fun round(path: Path, x: Float, y: Float, r: Float, at: (Float) -> Float) {
        val count = 96
        var beforeX = 0f
        var beforeY = 0f
        for (i in 0..count + 1) {
            val a = (i % count) * 2 * PI.toFloat() / count
            val far = at(a) * r
            val px = x + sin(a) * far
            val py = y - cos(a) * far
            when (i) {
                0 -> {}
                1 -> path.moveTo((beforeX + px) / 2, (beforeY + py) / 2)
                else -> path.quadTo(beforeX, beforeY, (beforeX + px) / 2, (beforeY + py) / 2)
            }
            beforeX = px
            beforeY = py
        }
        path.close()
    }
}
