/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.SystemClock
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * What goes round the picture of a person. Five kinds, told apart by how they are written:
 * `A.SAKURA` drawn ones, `OCEAN.RING` colours of a set, `#RRGGBB-RRGGBB.RING` colours of one's own, `E.` and emoji, `P.` and one's own picture.
 */
abstract class Frame protected constructor(val text: String) {
    abstract val words: String

    /** What is left of the picture's width, so that the frame stands round the face and not on it. */
    abstract val room: Float

    /** Where the small things run, as a part of the width. */
    abstract val rim: Float

    /** Made only for round pictures. */
    open val round get() = false

    /** Round a picture whose place is [size] wide with corners round by [radius]; [turn] in degrees. */
    abstract fun draw(canvas: Canvas, x: Float, y: Float, size: Float, radius: Float, alpha: Float = 1f, turn: Float = 0f)

    /** The colour of the small things that move along the frame. */
    open fun colour(at: Int): Int = -1

    enum class Style(val title: Int) {
        RING(R.string.NgramFrameRing), DOUBLE(R.string.NgramFrameDouble), DOTS(R.string.NgramFrameDots), DASHES(R.string.NgramFrameDashes), GLOW(R.string.NgramFrameGlow),
        THIN(R.string.NgramFrameThin), WIDE(R.string.NgramFrameWide), TRIPLE(R.string.NgramFrameTriple), ARCS(R.string.NgramFrameArcs), MORSE(R.string.NgramFrameMorse),
        FADE(R.string.NgramFrameFade), WAVE(R.string.NgramFrameWave), SCALLOP(R.string.NgramFrameScallop), BEADS(R.string.NgramFrameBeads),
    }

    companion object {
        private val made = HashMap<String, Frame?>()
        private const val MOST = 300

        fun of(text: String?): Frame? {
            if (text == null) return null
            // the texts come from other people: the table does not grow without an end
            if (made.size > MOST) made.clear()
            return made.getOrPut(text) { make(text) }
        }

        private fun make(text: String): Frame? = when {
            text.startsWith("A.") -> Art.of(text.drop(2))?.let { ArtFrame(text, it) }
            text.startsWith("E.") -> EmojiFrame(text)
            text.startsWith("P.") -> PictureFrame(text)
            else -> {
                val style = Style.entries.firstOrNull { it.name == text.substringAfter('.', "") } ?: Style.RING
                Palette.of(text.substringBefore('.'))?.let { Ring(text, it, style) }
            }
        }

        fun write(colors: List<Int>, style: Style) = Palette.write(colors) + "." + style.name

        /** One turn in twelve seconds. */
        fun turn() = if (Scene.moves) SystemClock.uptimeMillis() % 12_000 * .03f else 0f

        /** The edge of a picture whose corners are round by [radius], made narrower by [inset]. It begins at the top. */
        internal fun edge(path: Path, size: Float, radius: Float, inset: Float) {
            val half = size / 2 - inset
            val corner = (radius - inset).coerceIn(0f, half)
            path.rewind()
            path.moveTo(0f, -half)
            path.lineTo(half - corner, -half)
            path.arcTo(half - 2 * corner, -half, half, -half + 2 * corner, -90f, 90f, false)
            path.lineTo(half, half - corner)
            path.arcTo(half - 2 * corner, half - 2 * corner, half, half, 0f, 90f, false)
            path.lineTo(-half + corner, half)
            path.arcTo(-half, half - 2 * corner, -half + 2 * corner, half, 90f, 90f, false)
            path.lineTo(-half, -half + corner)
            path.arcTo(-half, -half, -half + 2 * corner, -half + 2 * corner, 180f, 90f, false)
            path.close()
        }
    }
}

/** Lines and small shapes in colours that go round. */
private class Ring(text: String, private val palette: Palette, private val style: Style) : Frame(text) {
    private val colors = palette.round
    override val words: String
        get() = getString(palette.title) + ", " + getString(style.title)

    override fun colour(at: Int) = colors[Math.floorMod(at, colors.size)]

    /** How far the lines reach inwards, in widths of one line. */
    private val deep = when (style) {
        Style.THIN -> .5f
        Style.RING, Style.DOTS, Style.DASHES, Style.MORSE -> 1f
        Style.GLOW, Style.FADE -> 1.2f
        Style.BEADS, Style.WIDE -> 1.8f
        else -> 2.1f
    }
    override val room = (FIELD * (1 - 2 * LINE * deep) - .045f).coerceIn(.8f, .93f)
    override val rim get() = FIELD

    private val shader: Shader = SweepGradient(0f, 0f, colors, null)
    private val matrix = Matrix()
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    /** The lines of one size: a list and a profile ask for two or three of them. */
    private class Lines(val path: Path, val width: Float, val filled: Boolean, val dash: DashPathEffect? = null, val light: Float = 1f)
    private val ready = HashMap<Long, List<Lines>>()

    override fun draw(canvas: Canvas, x: Float, y: Float, size: Float, radius: Float, alpha: Float, turn: Float) {
        if (size <= 0) return
        val key = (size * 4).toLong() shl 32 or (radius * 4).toLong()
        if (ready.size > 12 && key !in ready) ready.clear()
        val lines = ready.getOrPut(key) { lines(size * FIELD, radius * FIELD) }
        val round = radius >= size / 2 - 1
        canvas.save()
        canvas.translate(x + size / 2, y + size / 2)
        // round pictures turn with all that is on the ring, on square ones only the colours go round
        matrix.reset()
        if (round) canvas.rotate(turn) else matrix.setRotate(turn)
        shader.setLocalMatrix(matrix)
        for (one in lines) {
            val paint = if (one.filled) fill else stroke
            paint.shader = shader
            paint.alpha = (255 * alpha * one.light).toInt()
            if (!one.filled) {
                paint.strokeWidth = one.width
                paint.pathEffect = one.dash
            }
            canvas.drawPath(one.path, paint)
        }
        canvas.restore()
    }

    private fun lines(size: Float, radius: Float): List<Lines> {
        val line = size * LINE
        fun ring(inset: Float) = Path().also { edge(it, size, radius, inset) }
        val around = PathMeasure(ring(line / 2), true).length
        fun one(inset: Float, width: Float, dash: DashPathEffect? = null, light: Float = 1f) = Lines(ring(inset), width, false, dash, light)
        // so many parts that the last one meets the first
        fun dash(parts: Int, vararg share: Float) = DashPathEffect(FloatArray(share.size) { share[it] * around / parts }, 0f)
        return when (style) {
            Style.RING -> listOf(one(line / 2, line))
            Style.DOUBLE -> listOf(one(line / 2, line), one(line * 1.9f, line * .45f))
            Style.DOTS -> listOf(one(line / 2, line, dash(28, .004f, .996f)))
            Style.DASHES -> listOf(one(line / 2, line, dash(12, .5f, .5f)))
            Style.GLOW -> listOf(one(line * .37f, line * .74f)) + (1..4).map { one(line * .74f * (.5f + it * .9f), line * .74f, light = .43f / it) }
            Style.THIN -> listOf(one(line * .25f, line * .5f))
            Style.WIDE -> listOf(one(line * .9f, line * 1.8f))
            Style.TRIPLE -> listOf(one(line * .25f, line * .4f), one(line * 1.05f, line * .55f), one(line * 1.9f, line * .4f))
            Style.ARCS -> listOf(one(line * .6f, line * 1.2f, dash(3, .8f, .2f)), one(line * 1.9f, line * .35f, light = .6f))
            Style.MORSE -> listOf(one(line / 2, line, dash(9, .42f, .2f, .004f, .376f)))
            Style.FADE -> (0..5).map { one(line * (.25f + it * .5f), line * .52f, light = 1f - it * .165f) }
            Style.WAVE -> listOf(Lines(along(size, radius, line * 1.1f, 14) { sin(it * 2 * PI.toFloat()) * line * .75f }, line * .62f, false))
            Style.SCALLOP -> listOf(Lines(along(size, radius, line * 1.5f, 18) { abs(sin(it * PI.toFloat())) * line * 1.1f }, line * .7f, false))
            Style.BEADS -> listOf(Lines(shapes(size, radius, line * .9f, 18) { addCircle(0f, 0f, line * .8f, Path.Direction.CW) }, 0f, true))
        }
    }

    /** [many] shapes at equal distances on the edge; up is away from the middle. */
    private fun shapes(size: Float, radius: Float, inset: Float, many: Int, shape: Path.(Int) -> Unit): Path {
        val edge = Path().also { edge(it, size, radius, inset) }
        val measure = PathMeasure(edge, true)
        val at = FloatArray(2)
        val way = FloatArray(2)
        val all = Path()
        val turn = Matrix()
        for (i in 0 until many) {
            measure.getPosTan(measure.length * i / many, at, way)
            turn.setRotate(Math.toDegrees(atan2(way[1], way[0]).toDouble()).toFloat())
            turn.postTranslate(at[0], at[1])
            all.addPath(Path().also { it.shape(i) }, turn)
        }
        return all
    }

    /** A line that goes [many] times from and to the edge. */
    private fun along(size: Float, radius: Float, inset: Float, many: Int, high: (Float) -> Float): Path {
        val edge = Path().also { edge(it, size, radius, inset) }
        val measure = PathMeasure(edge, true)
        val at = FloatArray(2)
        val way = FloatArray(2)
        val line = Path()
        val steps = many * 12
        for (i in 0 until steps) {
            measure.getPosTan(measure.length * i / steps, at, way)
            val out = high(i % 12 / 12f)
            val x = at[0] + way[1] * out
            val y = at[1] - way[0] * out
            if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
        }
        line.close()
        return line
    }

    private companion object {
        /** The width of a line and of the whole ring, as parts of the picture's place. */
        const val LINE = .046f
        const val FIELD = 1.06f
    }
}

/** What runs along the edge of a picture besides the frame. */
internal object Runner {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val spark = Path()
    private val at = FloatArray(2)
    private val measure = PathMeasure()

    private fun ready(size: Float, radius: Float) {
        Frame.edge(path, size, radius, size * .035f)
        measure.setPath(path, true)
    }

    /** A dot that goes round and leaves a tail. */
    fun orbit(canvas: Canvas, x: Float, y: Float, size: Float, radius: Float, alpha: Float, color: Int) {
        ready(size, radius)
        val part = SystemClock.uptimeMillis() % 4_200L / 4_200f
        canvas.save()
        canvas.translate(x + size / 2, y + size / 2)
        for (i in 12 downTo 0) {
            measure.getPosTan(((part - i * .009f + 1) % 1f) * measure.length, at, null)
            paint.color = color
            paint.alpha = (255 * alpha * (1 - i / 13f)).roundToInt()
            canvas.drawCircle(at[0], at[1], size * .036f * (1 - i * .055f), paint)
        }
        canvas.restore()
    }

    /** Small stars that light up on the edge, now here and now there. */
    fun sparks(canvas: Canvas, x: Float, y: Float, size: Float, radius: Float, alpha: Float, frame: Frame?) {
        ready(size, radius)
        val time = SystemClock.uptimeMillis() % 7_200_000L / 1000f
        canvas.save()
        canvas.translate(x + size / 2, y + size / 2)
        for (i in 0 until 7) {
            val turn = time * .55f + i / 7f * 3.3f
            val seed = turn.toInt() * 31 + i
            val light = sin((turn - turn.toInt()) * PI.toFloat())
            measure.getPosTan(Scene.chance(seed, 1) * measure.length, at, null)
            val far = size * (.045f + Scene.chance(seed, 2) * .035f) * light
            spark.rewind()
            spark.moveTo(at[0], at[1] - far)
            spark.quadTo(at[0], at[1], at[0] + far, at[1])
            spark.quadTo(at[0], at[1], at[0], at[1] + far)
            spark.quadTo(at[0], at[1], at[0] - far, at[1])
            spark.quadTo(at[0], at[1], at[0], at[1] - far)
            paint.color = if (i % 2 == 0) -1 else frame?.colour(seed) ?: -1
            paint.alpha = (255 * alpha * light).roundToInt()
            canvas.drawPath(spark, paint)
        }
        canvas.restore()
    }
}
