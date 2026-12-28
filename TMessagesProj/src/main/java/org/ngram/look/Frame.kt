/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import androidx.core.graphics.PathParser
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.R

/** A ring round the picture of a person: a set of colours and a way to draw it. */
class Frame private constructor(val palette: Palette, val style: Style) {
    enum class Style(val title: Int) {
        RING(R.string.NgramFrameRing), DOUBLE(R.string.NgramFrameDouble), DOTS(R.string.NgramFrameDots), DASHES(R.string.NgramFrameDashes), GLOW(R.string.NgramFrameGlow),
    }

    private val shader: Shader = palette.sweep()
    private val matrix = Matrix()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private var dashesFor = 0f

    val text get() = palette.name + "." + style.name

    /** Inside the edge of a field [size] wide whose corners are round by [radius]; [turn] in degrees. */
    fun draw(canvas: Canvas, x: Float, y: Float, size: Float, radius: Float, alpha: Float = 1f, turn: Float = 0f) {
        val line = size * if (style == Style.GLOW) .034f else .046f
        matrix.setRotate(turn)
        shader.setLocalMatrix(matrix)
        paint.shader = shader
        paint.strokeWidth = line
        paint.alpha = (255 * alpha).toInt()
        val around = size * 3.1f
        if (dashesFor != around) {
            dashesFor = around
            paint.pathEffect = when (style) {
                Style.DOTS -> DashPathEffect(floatArrayOf(.1f, around / 28), 0f)
                Style.DASHES -> DashPathEffect(floatArrayOf(around / 22, around / 22), 0f)
                else -> null
            }
        }
        canvas.save()
        canvas.translate(x + size / 2, y + size / 2)
        ring(canvas, size, radius, line / 2)
        when (style) {
            Style.DOUBLE -> {
                paint.strokeWidth = line * .45f
                ring(canvas, size, radius, line * 1.9f)
            }
            Style.GLOW -> for (i in 1..4) {
                paint.alpha = (110 * alpha / i).toInt()
                ring(canvas, size, radius, line * (.5f + i * .9f))
            }
            else -> {}
        }
        canvas.restore()
    }

    private fun ring(canvas: Canvas, size: Float, radius: Float, inset: Float) {
        val half = size / 2 - inset
        val corner = (radius - inset).coerceIn(0f, half)
        canvas.drawRoundRect(-half, -half, half, half, corner, corner, paint)
    }

    companion object {
        private val made = HashMap<String, Frame?>()

        fun of(text: String?): Frame? = if (text == null) null else made.getOrPut(text) {
            Palette.of(text.substringBefore('.'))?.let { palette -> Frame(palette, Style.entries.firstOrNull { it.name == text.substringAfter('.', "") } ?: Style.RING) }
        }

        /** One turn in twelve seconds. */
        fun turn() = SystemClock.uptimeMillis() % 12_000 * .03f
    }
}

/** A small thing on the corner of the picture. */
enum class Decor(val title: Int, private vararg val parts: Pair<Long, String>) {
    CROWN(R.string.NgramDecorCrown, 0xFFFFB81F to "M3 18L1.500 6.500L7.500 10.500L12 3l4.500 7.500l6-4L21 18z", 0xFFE0861A to "M3 18h18v2.800H3z", 0xFFFF5A6E to "M12 12.200a1.700 1.700 0 1 1 0 3.400a1.700 1.700 0 1 1 0-3.400z"),
    SANTA(R.string.NgramDecorSanta, 0xFFE53945 to "M3 17C4 8 10 3 19 5.500c-2 1-3 3.500-2 11.500z", 0xFFFFFFFF to "M2.500 16h16a2.300 2.300 0 0 1 0 4.600h-16a2.300 2.300 0 0 1 0-4.600z M20 3.500a2.700 2.700 0 1 1 0 5.400a2.700 2.700 0 1 1 0-5.400z"),
    HORNS(R.string.NgramDecorHorns, 0xFFE8274B to "M2 4c1 6 4 9 8 10l-2 5C3 17 0 11 2 4z M22 4c-1 6-4 9-8 10l2 5c5-2 8-8 6-15z"),
    EARS(R.string.NgramDecorEars, 0xFF4A4458 to "M2 20L3 3l9 8.500L21 3l1 17z", 0xFFFF9DB5 to "M4.500 15L5 7.500l5 4.700z M19.500 15L19 7.500l-5 4.700z"),
    HALO(R.string.NgramDecorHalo, 0xFFFFD75A to "M12 6c5.800 0 10.500 2.300 10.500 5.200S17.800 16.400 12 16.400S1.500 14.100 1.500 11.200S6.200 6 12 6z M12 8.600c-4.300 0-7.600 1.300-7.600 2.600s3.300 2.600 7.600 2.600s7.600-1.300 7.600-2.600S16.300 8.600 12 8.600z"),
    FLOWER(R.string.NgramDecorFlower, 0xFFFF7FB4 to "M12 2a4 4 0 0 1 3.900 5a4 4 0 0 1 4.700 6a4 4 0 0 1-4.500 5.500A4 4 0 0 1 12 21.500a4 4 0 0 1-4.100-3A4 4 0 0 1 3.400 13a4 4 0 0 1 4.700-6A4 4 0 0 1 12 2z", 0xFFFFD84D to "M12 8.700a3.300 3.300 0 1 1 0 6.600a3.300 3.300 0 1 1 0-6.600z"),
    STAR(R.string.NgramDecorStar, 0xFFFFC02E to "M12 1.500l3.200 6.700l7.300.9l-5.400 5l1.400 7.300L12 17.800l-6.500 3.600l1.400-7.300l-5.400-5l7.300-.9z"),
    BOW(R.string.NgramDecorBow, 0xFFFF5C8A to "M12 10.500C8 4 3 3.500 2 5.500v12c1 2 6 1.500 10-5c4 6.500 9 7 10 5v-12c-1-2-6-1.500-10 5z", 0xFFD42E62 to "M12 8.400a3.100 3.100 0 1 1 0 6.200a3.100 3.100 0 1 1 0-6.200z"),
    HEART(R.string.NgramDecorHeart, 0xFFFF3F5F to "M12 21.500C4.500 16 1.500 12.300 1.500 8.200A5.500 5.500 0 0 1 11.300 4.800L12 5.600l.7-.8a5.500 5.500 0 0 1 9.800 3.400c0 4.100-3 7.800-10.500 13.300z"),
    BOLT(R.string.NgramDecorBolt, 0xFFFFD21F to "M14 1L3.500 14h7L9 23L20.500 9.500h-7z"),
    LEAF(R.string.NgramDecorLeaf, 0xFF4CB84F to "M21.500 2.500C9 2.500 2.500 8 3 16.500c0 1.500.500 3 1 4L2.500 23l2 .500l1.700-2.700C15 22.500 21.500 16 21.500 2.500z", 0xFF2E8534 to "M5 19.500C8 13.500 12 10 17 7.500l.4.800C12.500 11 9 14.500 6 20z"),
    LETTER(R.string.NgramDecorLetter, 0xFF3D7BFF to "M12 1.500a10.500 10.500 0 1 1 0 21a10.500 10.500 0 1 1 0-21z", 0xFFFFFFFF to "M6.500 17.500v-11h3.200l4.600 6.300V6.500h3.200v11h-3.200l-4.600-6.300v6.300z");

    private val shapes by lazy { parts.map { (color, path) -> color.toInt() to PathParser.createPathFromPathData(path)!! } }

    /** In the upper right corner of the picture. */
    fun draw(canvas: Canvas, x: Float, y: Float, size: Float, alpha: Float = 1f) {
        val own = size * .4f
        canvas.save()
        canvas.translate(x + size - own * .98f, y + own * .02f)
        canvas.rotate(18f, own / 2, own / 2)
        canvas.scale(own / 24, own / 24)
        for ((color, path) in shapes) {
            paint.color = color
            paint.alpha = (255 * alpha).toInt()
            canvas.drawPath(path, paint)
        }
        canvas.restore()
    }

    companion object {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        fun of(name: String?) = entries.firstOrNull { it.name == name }
    }
}

/** What is chosen from, as a picture for a list. */
class Sample(private val size: Int = dp(44f), private val show: Canvas.(Float) -> Unit) : Drawable() {
    override fun draw(canvas: Canvas) {
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.show(bounds.width().toFloat())
        canvas.restore()
    }

    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(filter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        private val face = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40808A96 }
        private val body = Path()

        private fun Canvas.person(size: Float) {
            drawCircle(size / 2, size / 2, size / 2, face)
            body.rewind()
            body.addCircle(size / 2, size * .4f, size * .15f, Path.Direction.CW)
            body.addRoundRect(size * .25f, size * .6f, size * .75f, size * 1.1f, size * .25f, size * .25f, Path.Direction.CW)
            save()
            clipRect(0f, 0f, size, size * .86f)
            drawPath(body, face)
            restore()
        }

        fun frame(frame: Frame) = Sample {
            person(it)
            frame.draw(this, 0f, 0f, it, it / 2)
        }

        fun decor(decor: Decor) = Sample {
            person(it)
            decor.draw(this, 0f, 0f, it)
        }

        fun tone(palette: Palette): Sample {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            return Sample {
                if (paint.shader == null) paint.shader = palette.line(it, it)
                drawCircle(it / 2, it / 2, it / 2, paint)
            }
        }
    }
}
