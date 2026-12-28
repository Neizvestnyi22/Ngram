/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.graphics.PathParser
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LiteMode
import org.telegram.messenger.R
import org.telegram.ui.Components.LayoutHelper
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Things that fly over a screen for a few seconds when it is opened. */
enum class Effect(val title: Int, internal val falls: Boolean, private val shape: String?, internal vararg val colors: Long) {
    CONFETTI(R.string.NgramEffectConfetti, true, "M0 4h24v16H0z", 0xFFFF5F6D, 0xFFFFC23F, 0xFF4CD07D, 0xFF3FA9F5, 0xFFA56BFF),
    SNOW(R.string.NgramEffectSnow, true, null, 0xFFFFFFFF, 0xFFDDF1FF, 0xFFBFE2FF),
    HEARTS(R.string.NgramEffectHearts, false, "M12 21.500C4.500 16 1.500 12.300 1.500 8.200A5.500 5.500 0 0 1 11.300 4.800L12 5.600l.7-.8a5.500 5.500 0 0 1 9.800 3.400c0 4.100-3 7.800-10.500 13.300z", 0xFFFF3F5F, 0xFFFF7FA0, 0xFFFFA9C0),
    STARS(R.string.NgramEffectStars, false, "M12 1.500l3.200 6.700l7.300.9l-5.400 5l1.400 7.300L12 17.800l-6.500 3.600l1.400-7.300l-5.400-5l7.300-.9z", 0xFFFFC02E, 0xFFFFDF7A, 0xFFFFA51F),
    PETALS(R.string.NgramEffectPetals, true, "M12 1c7 5 9 11 6 17c-2 4-10 4-12 0C3 12 5 6 12 1z", 0xFFFFB7D0, 0xFFFF9CC0, 0xFFFFD3E2),
    LEAVES(R.string.NgramEffectLeaves, true, "M21.500 2.500C9 2.500 2.500 8 3 16.500c0 1.500.500 3 1 4L2.500 23l2 .500l1.700-2.700C15 22.500 21.500 16 21.500 2.500z", 0xFFE8A02E, 0xFFD96A2B, 0xFFB8432A, 0xFF8BAF3A),
    BUBBLES(R.string.NgramEffectBubbles, false, null, 0x8066C8FF, 0x806FE3E1, 0x80A9B8FF),
    SPARKS(R.string.NgramEffectSparks, false, "M12 0l2.500 9.500L24 12l-9.500 2.500L12 24l-2.500-9.500L0 12l9.500-2.500z", 0xFFFFE27A, 0xFFFFB03F, 0xFFFFFFFF),
    LETTERS(R.string.NgramEffectLetters, true, "M3 22V2h5.500l8 11V2H22v20h-5.500l-8-11v11z", 0xFF3D7BFF, 0xFF7A6BFF, 0xFF3FC1FF),
    RAIN(R.string.NgramEffectRain, true, "M11 0h2v24h-2z", 0xFF7FB8F0, 0xFFA5CFF7);

    /** Drawings that fly instead of plain shapes. */
    private val drawn: IntArray? = when (name) {
        "SNOW" -> intArrayOf(R.drawable.ngram_fly_flake)
        "HEARTS" -> intArrayOf(R.drawable.ngram_fly_heart)
        "STARS" -> intArrayOf(R.drawable.ngram_fly_star)
        "PETALS" -> intArrayOf(R.drawable.ngram_fly_petal, R.drawable.ngram_fly_petal, R.drawable.ngram_fly_blossom)
        "LEAVES" -> intArrayOf(R.drawable.ngram_fly_maple, R.drawable.ngram_fly_leaf, R.drawable.ngram_fly_maple2)
        "BUBBLES" -> intArrayOf(R.drawable.ngram_fly_bubble)
        else -> null
    }

    /** Drawings need room to be seen. */
    internal val large get() = drawn != null

    internal val path: Path? by lazy { shape?.let { PathParser.createPathFromPathData(it) } }

    fun sample() = Sample { size ->
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for ((i, spot) in listOf(.3f to .3f, .7f to .42f, .4f to .74f).withIndex()) {
            save()
            translate(size * spot.first, size * spot.second)
            rotate(i * 25f - 20)
            paint.color = colors[i % colors.size].toInt()
            one(this, paint, size * (if (large) .48f else .36f) * (1 - i * .11f), i)
            restore()
        }
    }

    internal fun one(canvas: Canvas, paint: Paint, size: Float, kind: Int) {
        if (drawn != null) {
            val what = drawn[kind % drawn.size]
            val picture = Drawn.get(what, dp(30f)) { on, side -> Drawn.vector(what, on, side) } ?: return
            field.set(-size / 2, -size / 2, size / 2, size / 2)
            return canvas.drawBitmap(picture, null, field, paint)
        }
        val path = path ?: return canvas.drawCircle(0f, 0f, size / 2, paint)
        canvas.scale(size / 24, size / 24)
        canvas.translate(-12f, -12f)
        canvas.drawPath(path, paint)
    }

    fun play(over: ViewGroup?) {
        if (over !is FrameLayout || !LiteMode.isEnabled(LiteMode.FLAG_PARTICLES)) return
        over.addView(EffectView(over.context, this), LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
    }

    companion object {
        private val field = RectF()

        fun of(name: String?) = entries.firstOrNull { it.name == name }
    }
}

private class EffectView(context: Context, private val effect: Effect) : View(context) {
    private class Bit(val x: Float, val delay: Float, val speed: Float, val size: Float, val sway: Float, val spin: Float, val color: Int, val kind: Int)

    private val bits = List(if (effect == Effect.RAIN) 70 else if (effect.large) 30 else 46) {
        Bit(
            Random.nextFloat(), Random.nextFloat() * .55f, .8f + Random.nextFloat() * .7f, if (effect.large) dp(13f) + Random.nextFloat() * dp(17f) else dp(7f) + Random.nextFloat() * dp(9f), Random.nextFloat() * 2 - 1,
            if (effect == Effect.RAIN) 0f else Random.nextFloat() * 400 - 200, effect.colors[Random.nextInt(effect.colors.size)].toInt(), Random.nextInt(6),
        )
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var start = 0L

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        if (start == 0L) start = now
        val time = (now - start) / LASTS
        if (time >= 1) {
            post { (parent as? ViewGroup)?.removeView(this) }
            return
        }
        for (bit in bits) {
            val way = (time - bit.delay) / (1 - .55f) * bit.speed
            if (way <= 0 || way >= 1) continue
            val swing = if (effect == Effect.RAIN) 0f else sin(way * 2 * PI + bit.sway * 3).toFloat() * dp(16f) * bit.sway
            val down = -dp(24f) + way * (height + dp(48f))
            paint.color = bit.color
            paint.alpha = (paint.alpha * minOf(1f, way * 6, (1 - way) * 3)).toInt()
            canvas.save()
            canvas.translate(bit.x * width + swing, if (effect.falls) down else height - down)
            canvas.rotate(way * bit.spin)
            // paper turns over while it falls
            if (effect == Effect.CONFETTI) canvas.scale(if (bit.kind % 3 == 0) .45f else 1f, cos(way * 14 + bit.sway * 6))
            effect.one(canvas, paint, bit.size, bit.kind)
            canvas.restore()
        }
        invalidate()
    }

    private companion object {
        const val LASTS = 6000f
    }
}
