/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LiteMode
import org.telegram.messenger.R
import org.telegram.messenger.SharedConfig
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What moves behind a name. Every picture follows from the time alone: nothing is kept between two of them, so it costs
 * little and never jumps when a profile is opened again.
 */
enum class Scene(val title: Int, private val many: Int, private val paint: Canvas.(One) -> Unit) {
    WAVES(R.string.NgramSceneWaves, 3, { o ->
        path.rewind()
        val high = o.h * (.62f + o.i * .12f)
        path.moveTo(0f, o.h)
        var x = 0f
        while (x <= o.w + o.unit * 8) {
            path.lineTo(x, high + sin(x / o.w * TURN * (1.1f + o.i * .35f) + o.t * (.55f + o.i * .22f) + o.i * 2f) * o.unit * (9f - o.i * 1.5f))
            x += o.unit * 8
        }
        path.lineTo(o.w, o.h)
        path.close()
        drawPath(path, fill(26 + o.i * 8))
    }),
    AURORA(R.string.NgramSceneAurora, 7, { o ->
        // wide soft lights that lean and breathe
        val x = o.w * (.06f + o.i * .148f) + sin(o.t * .17f + o.i * 1.7f) * o.w * .09f
        val high = o.h * (.62f + o.chance(1) * .3f)
        save()
        rotate(-16f + sin(o.t * .13f + o.i) * 7f, x, o.h * .3f)
        light(x, o.h * (.2f + o.chance(2) * .22f), o.w * (.15f + o.chance(3) * .09f), high, (92 + 48 * sin(o.t * .45f + o.i * 2.3f)).toInt(), NORTH[o.i % NORTH.size])
        restore()
    }),
    STARS(R.string.NgramSceneStars, 46, { o ->
        val light = abs(sin(o.t * (.35f + o.chance(3) * .7f) + o.i))
        val x = o.chance(1) * o.w
        val y = o.chance(2) * o.h
        val calm = o.calm(x, y)
        if (o.i % 9 == 0) sprite(R.drawable.ngram_fly_star, x, y, o.unit * (9f + o.chance(4) * 7f) * (.6f + .4f * light), 0f, light * calm)
        else drawCircle(x, y, o.unit * (.45f + o.chance(4) * o.chance(4) * 1.1f), fill(((50 + 170 * light) * calm).toInt()))
    }),
    SHOOTING(R.string.NgramSceneShooting, 24, { o ->
        if (o.i > 2) drawCircle(o.chance(1) * o.w, o.chance(2) * o.h, o.unit * (.5f + o.chance(4) * .6f), fill(90))
        else {
            // each falls for a second out of several
            val round = 5f + o.i * 2.3f
            val turn = (o.t + o.i * 3.1f) / round
            val part = (turn - turn.toInt()) * round
            if (part < 1f) {
                val seed = turn.toInt() * 7 + o.i
                val x = o.w * (.25f + chance(seed, 5) * .8f) - part * o.w * .55f
                val y = o.h * chance(seed, 6) * .4f + part * o.h * .5f
                val tail = o.unit * 26
                drawLine(x, y, x + tail, y - tail * (o.h * .5f) / (o.w * .55f), fill((210 * sin(part * PI.toFloat())).toInt()).also { it.strokeWidth = o.unit * 1.3f })
            }
        }
    }),
    SNOW(R.string.NgramSceneSnow, 34, { o ->
        flies(o, if (o.i % 4 == 0) R.drawable.ngram_fly_flake else 0, 15f, .05f, 9f, 22f)
    }),
    RAIN(R.string.NgramSceneRain, 32, { o ->
        val y = o.fall(.75f, o.unit * 14)
        val x = o.chance(1) * o.w * 1.15f - y * .12f
        drawLine(x, y, x + o.unit * 1.6f, y - o.unit * 13, fill(75).also { it.strokeWidth = o.unit * .9f })
    }),
    FIREFLIES(R.string.NgramSceneFireflies, 18, { o ->
        val x = o.chance(1) * o.w + sin(o.t * (.23f + o.chance(5) * .2f) + o.i) * o.unit * 26
        val y = o.chance(2) * o.h + sin(o.t * (.31f + o.chance(6) * .2f) + o.i * 2) * o.unit * 18
        val shine = (sin(o.t * (.9f + o.chance(7)) + o.i * 3) + 1) / 2 * o.calm(x, y)
        val wide = o.unit * (9f + o.chance(8) * 12f)
        light(x, y, wide, wide, (190 * shine).toInt(), 0xFFD45E)
        drawCircle(x, y, o.unit * 1.2f, fill((240 * shine).toInt(), 0xFFF6CF))
    }),
    BUBBLES(R.string.NgramSceneBubbles, 18, { o -> flies(o, R.drawable.ngram_fly_bubble, 27f, .045f, 7f, 0f, up = true) }),
    RINGS(R.string.NgramSceneRings, 4, { o ->
        val part = (o.t * .11f + o.i / 4f) % 1f
        drawCircle(o.w / 2, o.h * .42f, o.unit * 34 + part * o.w * .55f, line((105 * (1 - part)).toInt(), o.unit * 1.4f))
    }),
    STRIPES(R.string.NgramSceneStripes, 10, { o ->
        val step = (o.w + o.h) / 8
        val x = (o.i - 1) * step + (o.t * .05f % 1f) * step
        path.rewind()
        path.moveTo(x, 0f)
        path.lineTo(x + step * .45f, 0f)
        path.lineTo(x + step * .45f - o.h, o.h)
        path.lineTo(x - o.h, o.h)
        path.close()
        drawPath(path, fill(20))
    }),
    CLOUDS(R.string.NgramSceneClouds, 7, { o ->
        val far = o.i < 3
        val size = o.unit * (if (far) 46f + o.chance(5) * 22f else 78f + o.chance(5) * 46f)
        val way = o.w + size * 2
        val x = (o.chance(1) * way + o.t * o.unit * (if (far) 2.4f else 4.6f + o.chance(3) * 3f)) % way - size
        val y = o.h * (if (far) .12f + o.i * .2f else .1f + (o.i - 3) * .27f)
        sprite(R.drawable.ngram_fly_cloud, x, y, size, 0f, (if (far) .3f else .5f) * o.calm(x, y), soft = far)
    }),
    PETALS(R.string.NgramScenePetals, 24, { o -> flies(o, R.drawable.ngram_fly_petal, 14f, .045f, 20f, 360f) }),
    LEAVES(R.string.NgramSceneLeaves, 20, { o -> flies(o, FALL[o.i % FALL.size], 19f, .05f, 28f, 120f) }),
    NET(R.string.NgramSceneNet, 18, { o ->
        val x = o.drift(o.i, true)
        val y = o.drift(o.i, false)
        for (other in 0 until o.i) {
            val x2 = o.drift(other, true)
            val y2 = o.drift(other, false)
            val near = 1 - hypot(x - x2, y - y2) / (o.unit * 72)
            if (near > 0) drawLine(x, y, x2, y2, line((90 * near).toInt(), o.unit * .9f))
        }
        drawCircle(x, y, o.unit * 1.6f, fill(150))
    }),
    RAYS(R.string.NgramSceneRays, 10, { o ->
        val y = o.h * .42f
        val long = hypot(o.w, o.h) * .62f
        save()
        rotate(o.t * 2.4f % 360f + o.i * 36f, o.w / 2, y)
        path.rewind()
        path.moveTo(o.w / 2, y)
        path.lineTo(o.w / 2 - long * .13f, y - long)
        path.lineTo(o.w / 2 + long * .13f, y - long)
        path.close()
        // bright near the picture, nothing at the edges
        drawPath(path, fading(o.w / 2, y, long, 74))
        restore()
    }),
    PIXELS(R.string.NgramScenePixels, 46, { o ->
        val cell = o.unit * 14
        val across = (o.w / cell).toInt().coerceAtLeast(1)
        val down = (o.h / cell).toInt().coerceAtLeast(1)
        // a square lights up, goes out and appears in another place
        val turn = o.t * (.18f + o.chance(3) * .16f) + o.chance(4)
        val seed = turn.toInt() * 53 + o.i
        val light = sin((turn - turn.toInt()) * PI.toFloat())
        val x = (chance(seed, 1) * across).toInt() * cell
        val y = (chance(seed, 2) * down).toInt() * cell
        drawRect(x + o.unit, y + o.unit, x + cell - o.unit, y + cell - o.unit, fill((58 * light).toInt()))
    }),
    HORIZON(R.string.NgramSceneHorizon, 22, { o ->
        val sky = o.h * .5f
        if (o.i < 12) {
            // the lines that come nearer
            val part = (o.i + o.t * .35f % 1f) / 12f
            val y = sky + (o.h - sky) * part * part
            drawLine(0f, y, o.w, y, line((95 * part).toInt() + 10, o.unit))
        } else {
            val side = (o.i - 12 - 4.5f) / 4.5f
            drawLine(o.w / 2 + side * o.w * .18f, sky, o.w / 2 + side * o.w * 1.3f, o.h, line(48, o.unit))
        }
    }),
    HEARTS(R.string.NgramSceneHearts, 18, { o -> flies(o, R.drawable.ngram_fly_heart, 16f, .045f, 12f, 26f, up = true) }),
    CONFETTI(R.string.NgramSceneConfetti, 34, { o ->
        val size = o.unit * (2.4f + o.chance(5) * 1.8f)
        save()
        translate(o.chance(1) * o.w + sin(o.t * .9f + o.i) * o.unit * 14, o.fall(.085f, size * 3))
        rotate(o.t * (30f + o.chance(6) * 60f) % 360f + o.i * 40)
        // it turns over as it falls
        scale(1f, .25f + .75f * abs(sin(o.t * (1.2f + o.chance(7) * 1.6f) + o.i)))
        drawRoundRect(-size, -size * 1.6f, size, size * 1.6f, o.unit * .8f, o.unit * .8f, fill(200, PAPER[o.i % PAPER.size]))
        restore()
    }),
    LANTERNS(R.string.NgramSceneLanterns, 13, { o ->
        flies(o, R.drawable.ngram_fly_lantern, 23f, .024f, 14f, 10f, up = true, halo = 0xFFA63D)
    }),
    WARP(R.string.NgramSceneWarp, 44, { o ->
        val turn = o.chance(1) * TURN
        val part = (o.chance(2) + o.t * .13f * (.6f + o.chance(3) * .8f)) % 1f
        val far = part * part * hypot(o.w, o.h) * .62f
        val long = far * .1f + o.unit
        val x = o.w / 2 + cos(turn) * far
        val y = o.h * .42f + sin(turn) * far
        drawLine(x, y, x + cos(turn) * long, y + sin(turn) * long, fill((30 + 170 * part).toInt()).also { it.strokeWidth = o.unit * (.5f + part * 1.2f) })
    }),
    GALAXY(R.string.NgramSceneGalaxy, 90, { o ->
        val far = sqrt(o.chance(1))
        val turn = o.i % 3 * TURN / 3 + far * 3.6f + o.t * .1f * (1.35f - far) + (o.chance(2) - .5f) * (.35f + far * .5f)
        drawCircle(o.w / 2 + cos(turn) * far * o.w * .52f, o.h * .42f + sin(turn) * far * o.h * .4f, o.unit * (.6f + o.chance(4) * .9f), fill((70 + 130 * (1 - far)).toInt()))
    }),
    CODE(R.string.NgramSceneCode, 14, { o ->
        val step = o.w / 14
        val high = step * .62f
        val head = o.fall(.09f, high * 7)
        letters.textSize = high
        for (back in 0 until 6) {
            // a sign stands still, the light runs over it
            val row = (head / high).toInt() - back
            letters.color = fill(if (back == 0) 190 else 100 - back * 17).color
            drawText(SIGNS, (chance(row * 31 + o.i, 9) * SIGNS.length).toInt(), 1, (o.i + .5f) * step, row * high, letters)
        }
    }),
    NOTES(R.string.NgramSceneNotes, 15, { o -> flies(o, R.drawable.ngram_fly_note, 20f, .045f, 12f, 30f, up = true) }),
    LIGHTS(R.string.NgramSceneLights, 12, { o ->
        val x = o.chance(1) * o.w + sin(o.t * (.11f + o.chance(5) * .1f) + o.i) * o.unit * 34
        val y = o.chance(2) * o.h + sin(o.t * (.13f + o.chance(6) * .1f) + o.i * 2) * o.unit * 22
        val wide = o.unit * (34f + o.chance(7) * 60f)
        light(x, y, wide, wide, (70 + 40 * sin(o.t * .4f + o.i * 1.7f)).toInt())
    }),
    BLOSSOMS(R.string.NgramSceneBlossoms, 20, { o ->
        flies(o, if (o.i % 3 == 0) R.drawable.ngram_fly_blossom else R.drawable.ngram_fly_petal, if (o.i % 3 == 0) 21f else 13f, .04f, 18f, 300f)
    }),
    FEATHERS(R.string.NgramSceneFeathers, 15, { o -> flies(o, R.drawable.ngram_fly_feather, 24f, .035f, 30f, 70f) }),
    BUTTERFLIES(R.string.NgramSceneButterflies, 9, { o ->
        val x = (o.chance(1) + sin(o.t * (.1f + o.chance(5) * .08f) + o.i * 2.1f) * .24f) * o.w
        val y = (o.chance(2) + sin(o.t * (.16f + o.chance(6) * .1f) + o.i) * .2f) * o.h
        val near = o.i % 3 == 0
        val size = o.unit * (if (near) 30f else 17f + o.chance(4) * 7f)
        save()
        translate(x, y)
        rotate(sin(o.t * .5f + o.i * 1.3f) * 32f)
        // the wings close and open, with a rest now and then
        val beat = sin(o.t * .7f + o.i * 2) > -.35f
        scale(if (beat) .3f + .7f * abs(cos(o.t * (5f + o.chance(7) * 2f) + o.i)) else .92f, 1f)
        sprite(if (o.i % 2 == 0) R.drawable.ngram_fly_fly else R.drawable.ngram_fly_fly2, 0f, 0f, size, 0f, .95f * o.calm(x, y))
        restore()
    });

    /** One of the things in the picture: its number, the size of the picture, the time in seconds and the size of a dp. */
    internal class One {
        var i = 0
        var w = 0f
        var h = 0f
        var t = 0f
        var unit = 1f

        /** In a small sample there are no words to be kept free. */
        var open = false

        fun chance(of: Int) = Scene.chance(i, of)

        /** Weaker behind the picture and the name, whole at the sides. */
        fun calm(x: Float, y: Float): Float {
            if (open) return 1f
            val far = hypot((x - w / 2) / (w * .4f), (y - h * .52f) / (h * .5f))
            val part = ((far - .5f) / .5f).coerceIn(0f, 1f)
            return .2f + .8f * part * part * (3 - 2 * part)
        }

        /** Down from above the edge to below it and from the beginning; [speed] is in heights a second. */
        fun fall(speed: Float, over: Float) = ((chance(2) + t * speed * (.7f + chance(3) * .6f)) % 1f) * (h + over * 2) - over

        fun drift(one: Int, across: Boolean): Float {
            val part = if (across) 1 else 2
            return (Scene.chance(one, part) + sin(t * (.1f + Scene.chance(one, part + 4) * .12f) + one * part) * .09f) * if (across) w else h
        }
    }

    /** [unit] is one dp in a header and less in a small picture of it; the colours of [tint] take turns. */
    fun draw(canvas: Canvas, width: Float, height: Float, alpha: Float, unit: Float, tint: Palette? = null, pace: Float = 1f, open: Boolean = false) {
        seen = alpha
        one.open = open
        tints = tint?.colors
        // counted from the beginning of a round, or the number grows too large to move smoothly
        one.t = if (moves) SystemClock.uptimeMillis() % 7_200_000L / 1000f * pace else 40f
        one.w = width
        one.h = height
        one.unit = unit
        for (i in 0 until many) {
            one.i = i
            tone = tints?.let { it[i % it.size] and 0xFFFFFF } ?: 0xFFFFFF
            canvas.paint(one)
        }
    }

    /** For choosing: it moves there too. */
    fun sample(): Drawable = object : Drawable() {
        private val ground = Paint(Paint.ANTI_ALIAS_FLAG)
        private val clip = Path()

        override fun draw(canvas: Canvas) {
            val size = bounds.width().toFloat()
            canvas.save()
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            clip.rewind()
            clip.addRoundRect(0f, 0f, size, size, size * .22f, size * .22f, Path.Direction.CW)
            canvas.clipPath(clip)
            if (ground.shader == null) ground.shader = LinearGradient(0f, 0f, 0f, size, Palette.OCEAN.deep, null, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, size, size, ground)
            draw(canvas, size, size, 1f, size / 110f, open = true)
            canvas.restore()
            if (moves) scheduleSelf({ invalidateSelf() }, SystemClock.uptimeMillis() + 33)
        }

        override fun getIntrinsicWidth() = dp(44f)
        override fun getIntrinsicHeight() = dp(44f)
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(filter: ColorFilter?) {}

        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    companion object {
        /** Nothing moves while the phone saves power or animations are off. */
        val moves get() = SharedConfig.animationsEnabled() && !LiteMode.isPowerSaverApplied()

        /** The time to the next picture: a slow phone draws half as many. */
        val step: Long by lazy { if (SharedConfig.getDevicePerformanceClass() == SharedConfig.PERFORMANCE_CLASS_LOW) 33L else 16L }

        fun of(name: String?) = entries.firstOrNull { it.name == name }

        /** Always the same number between 0 and 1 for the same pair. */
        internal fun chance(i: Int, of: Int): Float {
            var x = i * 374761393 + of * 668265263
            x = (x xor (x ushr 13)) * 1274126177
            return ((x xor (x ushr 16)) and 0xFFFF) / 65536f
        }

        private val one = One()
    }
}

// drawn only from the main thread
private const val TURN = 2 * PI.toFloat()
private const val SIGNS = "01N<>/{}+=*"
private val PAPER = intArrayOf(0xFFD166, 0xEF6F6C, 0x6CC5F0, 0x8BD48B, 0xC79BF2, 0xFFFFFF)
private val NORTH = intArrayOf(0x5CF2B8, 0x3FD6E8, 0x8E7BFF, 0x4CE6A0, 0x5FA8FF, 0xD07BFF)
private val FALL = intArrayOf(R.drawable.ngram_fly_maple, R.drawable.ngram_fly_leaf, R.drawable.ngram_fly_maple2)
private val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
private val path = Path()
private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    typeface = android.graphics.Typeface.MONOSPACE
    textAlign = Paint.Align.CENTER
}
private var seen = 1f
private var tints: IntArray? = null
private var tone = 0xFFFFFF

/** Things that have a colour of their own lose it when the user has chosen another. */
private fun tinted(alpha: Int, color: Int) = ((alpha * seen).toInt().coerceIn(0, 255) shl 24) or if (tints == null) color else tone
private fun fill(alpha: Int, color: Int = 0xFFFFFF) = brush.apply { this.color = tinted(alpha, color) }
private fun line(alpha: Int, width: Float) = outline.apply {
    color = tinted(alpha, 0xFFFFFF)
    strokeWidth = width
}

/** One soft light, white in the middle and nothing at the edge. */
private val glow by lazy {
    android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888).also {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        paint.shader = android.graphics.RadialGradient(48f, 48f, 48f, intArrayOf(-1, 0x9CFFFFFF.toInt(), 0x33FFFFFF, 0x00FFFFFF), floatArrayOf(0f, .32f, .68f, 1f), Shader.TileMode.CLAMP)
        Canvas(it).drawRect(0f, 0f, 96f, 96f, paint)
    }
}
private val picture = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
private val field = android.graphics.RectF()
private val filters = HashMap<Int, ColorFilter>()

private fun filter(color: Int): ColorFilter {
    if (filters.size > 60) filters.clear()
    return filters.getOrPut(color) { android.graphics.PorterDuffColorFilter(color or (0xFF shl 24), android.graphics.PorterDuff.Mode.SRC_IN) }
}

private fun Canvas.light(x: Float, y: Float, wide: Float, high: Float, alpha: Int, color: Int = 0xFFFFFF) {
    picture.colorFilter = filter(if (tints == null) color else tone)
    picture.alpha = (alpha * seen).toInt().coerceIn(0, 255)
    field.set(x - wide, y - high, x + wide, y + high)
    drawBitmap(glow, null, field, picture)
}

/** One of the small drawings of Tools/ngram/art.py; [soft] is out of focus. */
private fun Canvas.sprite(what: Int, x: Float, y: Float, size: Float, turn: Float, alpha: Float, soft: Boolean = false) {
    val part = (255 * alpha * seen).toInt().coerceIn(0, 255)
    if (part < 3) return
    val bitmap = Drawn.get(what + if (soft) 1 shl 20 else 0, if (soft) 64 else dp(30f), if (soft) 5 else 0) { canvas, side ->
        if (soft) canvas.scale(.72f, .72f, side / 2f, side / 2f)
        Drawn.vector(what, canvas, side)
    } ?: return
    // the drawings keep their light and shade when they are in another colour
    picture.colorFilter = if (tints == null) null else shades(tone)
    picture.alpha = part
    val half = size / 2 * if (soft) 1 / .72f else 1f
    if (turn != 0f) {
        save()
        rotate(turn, x, y)
    }
    field.set(x - half, y - half, x + half, y + half)
    drawBitmap(bitmap, null, field, picture)
    if (turn != 0f) restore()
}

private val toned = HashMap<Int, ColorFilter>()

private fun shades(color: Int): ColorFilter {
    if (toned.size > 60) toned.clear()
    return toned.getOrPut(color) {
        val r = (color shr 16 and 255) / 255f * 1.25f
        val g = (color shr 8 and 255) / 255f * 1.25f
        val b = (color and 255) / 255f * 1.25f
        android.graphics.ColorMatrixColorFilter(floatArrayOf(.3f * r, .59f * r, .11f * r, 0f, 0f, .3f * g, .59f * g, .11f * g, 0f, 0f, .3f * b, .59f * b, .11f * b, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
    }
}

/** Something that falls or rises in three depths: small and dim far away, clear in the middle, a few large and out of focus near by. */
private fun Canvas.flies(o: Scene.One, what: Int, size: Float, speed: Float, sway: Float, turn: Float, up: Boolean = false, halo: Int = 0) {
    val deep = o.i % 9
    val far = deep < 4
    val near = deep == 8
    val side = o.unit * size * (if (far) .5f + o.chance(5) * .15f else if (near) 1.75f + o.chance(5) * .5f else .85f + o.chance(5) * .4f)
    val down = o.fall(speed * (if (far) .65f else if (near) 1.5f else 1f), side)
    val y = if (up) o.h - down else down
    val x = o.chance(1) * o.w + sin(o.t * (.45f + o.chance(8) * .4f) + o.i) * o.unit * sway * (if (far) .6f else 1f)
    // it comes and goes softly at the edges
    val edge = (minOf(y, o.h - y) / (o.h * .16f) + .35f).coerceIn(0f, 1f)
    val alpha = (if (far) .5f else if (near) .42f else .95f) * edge * o.calm(x, y)
    if (halo != 0) light(x, y, side * 1.5f, side * 1.5f, (90 * alpha).toInt(), halo)
    if (what == 0) {
        light(x, y, side * .32f, side * .32f, (255 * alpha).toInt())
        return
    }
    val lean = if (turn >= 180f) o.t * (12f + o.chance(6) * 26f) * (if (o.i % 2 == 0) 1 else -1) % 360f + o.i * 40 else sin(o.t * (.5f + o.chance(6) * .4f) + o.i * 1.7f) * turn
    if (turn < 180f) return sprite(what, x, y, side, lean, alpha, near)
    // petals show now their face and now their edge
    save()
    translate(x, y)
    rotate(lean)
    scale(.45f + .55f * abs(sin(o.t * (.6f + o.chance(7) * .7f) + o.i)), 1f)
    sprite(what, 0f, 0f, side, 0f, alpha, near)
    restore()
}

private val fades = HashMap<Long, Shader>()

private fun fading(x: Float, y: Float, far: Float, alpha: Int): Paint {
    val key = (x.toInt().toLong() shl 40) or (y.toInt().toLong() shl 20) or far.toLong()
    if (fades.size > 8) fades.clear()
    spread.shader = fades.getOrPut(key) { android.graphics.RadialGradient(x, y, far, intArrayOf(-1, 0x66FFFFFF, 0x00FFFFFF), floatArrayOf(.12f, .5f, 1f), Shader.TileMode.CLAMP) }
    spread.colorFilter = if (tints == null) null else filter(tone)
    spread.alpha = (alpha * seen).toInt().coerceIn(0, 255)
    return spread
}

private val spread = Paint(Paint.ANTI_ALIAS_FLAG)
