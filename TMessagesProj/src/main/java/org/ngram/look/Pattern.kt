package org.ngram.look

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Shader
import android.view.View
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.UserConfig
import org.telegram.ui.Components.AnimatedEmojiDrawable
import java.text.BreakIterator

/**
 * The emoji of a pattern, usual ones and those of packs. Up to 4.3 only twelve letters were read, so a pattern with pack emoji begins
 * with usual ones for the old versions, and the whole list follows behind a line.
 */
object Pattern {
    const val MOST = 8
    private const val OLD = 12

    class Sign(val text: String, val id: Long = 0)

    fun read(value: String?): List<Sign> = when {
        value.isNullOrBlank() -> emptyList()
        value.length > OLD && value[OLD] == '|' -> value.substring(OLD + 1).split(' ').filter { it.isNotEmpty() }.map(::sign)
        else -> split(value).map { Sign(it) }
    }.take(MOST)

    private fun sign(word: String): Sign {
        val digits = if (word[0] == '#') word.drop(1).takeWhile { it in '0'..'9' } else ""
        val id = digits.toLongOrNull() ?: 0
        return if (id > 0) Sign(word.drop(1 + digits.length).take(OLD), id) else Sign(word.take(OLD))
    }

    fun write(signs: List<Sign>): String? {
        val all = signs.take(MOST)
        if (all.isEmpty()) return null
        val plain = all.joinToString("") { it.text }
        if (all.none { it.id > 0 } && plain.length <= OLD) return plain
        val first = StringBuilder()
        for (one in all) if (first.length + one.text.length <= OLD) first.append(one.text)
        return first.ifEmpty { "\u2B50" }.toString().padEnd(OLD) + "|" + all.joinToString(" ") { if (it.id > 0) "#${it.id}${it.text}" else it.text }
    }

    fun words(value: String?) = read(value).joinToString("") { it.text.ifEmpty { "\u2B50" } }

    /** Joined emoji stay whole. */
    private fun split(text: String): List<String> {
        val iterator = BreakIterator.getCharacterInstance().apply { setText(text) }
        val all = ArrayList<String>()
        var from = iterator.first()
        while (true) {
            val to = iterator.next()
            if (to == BreakIterator.DONE) break
            all.add(text.substring(from, to))
            from = to
        }
        return all.filter(String::isNotBlank)
    }

    /** The emoji round the picture in rings that fade to the edges, the way Telegram lays them: it asks this drawable to be drawn again and again. */
    class Rings(value: String, private val view: View, private val size: Float, private val moves: Boolean) : android.graphics.drawable.Drawable() {
        private val signs = read(value).ifEmpty { listOf(Sign(value.take(OLD))) }
        private val packs = signs.filter { it.id > 0 }.map { it.id }.distinct()
            .associateWith { AnimatedEmojiDrawable.make(UserConfig.selectedAccount, AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW_STATIC, it) }
        private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        private var next = 0
        private var seen = 255
        private var live = false

        /** How strongly it is seen, from 0 to 1. */
        var strength = .6f

        fun start() {
            if (live) return
            live = true
            packs.values.forEach { it.addView(view) }
        }

        fun stop() {
            if (!live) return
            live = false
            packs.values.forEach { it.removeView(view) }
        }

        /** Before a round of drawing: the first emoji comes first again. */
        fun begin() {
            next = 0
            if (moves && Scene.moves) view.postInvalidateDelayed(40)
        }

        override fun draw(canvas: Canvas) {
            val at = next++
            val sign = signs[at % signs.size]
            val side = bounds.width() * size
            val x = bounds.exactCenterX()
            var y = bounds.exactCenterY()
            val alpha = (seen * strength).toInt().coerceIn(0, 255)
            if (side <= 0 || alpha == 0) return
            if (moves && Scene.moves) y += kotlin.math.sin(android.os.SystemClock.uptimeMillis() % 6_283_185L / 1000f + at * 1.7f) * dp(3f)
            val pack = packs[sign.id]?.takeIf { it.imageReceiver?.hasImageLoaded() == true }
            if (pack != null) {
                if (pack.canOverrideColor()) pack.colorFilter = PorterDuffColorFilter(0xFFFFFFFF.toInt(), PorterDuff.Mode.SRC_IN)
                pack.setBounds((x - side / 2).toInt(), (y - side / 2).toInt(), (x + side / 2).toInt(), (y + side / 2).toInt())
                pack.alpha = alpha
                pack.draw(canvas)
            } else {
                words.textSize = side * .86f
                words.color = 0xFFFFFFFF.toInt()
                words.alpha = alpha
                canvas.drawText(sign.text, x, y + side * .31f, words)
            }
        }

        override fun setAlpha(alpha: Int) {
            seen = alpha
        }

        override fun setColorFilter(filter: android.graphics.ColorFilter?) {}

        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    /** The emoji again and again, every second row moved by a half. The picture is drawn once; those of packs join when they are loaded. */
    class Tile(value: String, private val view: View, private val size: Float = 1f, private val lay: Perk.Option? = null, private val moves: Boolean = false) {
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val signs = read(value).ifEmpty { listOf(Sign(value.take(OLD))) }
        private val packs = signs.filter { it.id > 0 }.map { it.id }.distinct()
            .associateWith { AnimatedEmojiDrawable.make(UserConfig.selectedAccount, AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW_STATIC, it) }
        private var loaded = -1
        private var live = false

        fun start() {
            if (live || loaded == packs.size) return
            live = true
            packs.values.forEach { it.addView(view) }
        }

        fun stop() {
            if (!live) return
            live = false
            packs.values.forEach { it.removeView(view) }
        }

        fun ready(): Paint {
            val now = packs.values.count { it.imageReceiver?.hasImageLoaded() == true }
            if (now != loaded) {
                loaded = now
                paint.shader = shader()
                if (now == packs.size) view.post(::stop)
            }
            if (moves || lay == Perk.Option.SLANT) {
                matrix.reset()
                if (lay == Perk.Option.SLANT) matrix.setRotate(-30f)
                if (moves) {
                    // one tile in a while, and it goes on where it began
                    val way = step * 2f
                    val gone = (android.os.SystemClock.uptimeMillis() % 24_000L) / 24_000f * way
                    matrix.preTranslate(0f, -gone)
                    view.postInvalidateDelayed(40)
                }
                paint.shader?.setLocalMatrix(matrix)
            }
            return paint
        }

        private val matrix = android.graphics.Matrix()
        private val step = dp(52f * size)

        private fun shader(): Shader {
            val half = dp(12f * size)
            val columns = maxOf(2, signs.size)
            val bitmap = Bitmap.createBitmap(step * columns, step * 2, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val words = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = dp(20f * size).toFloat()
                color = 0xFFFFFFFF.toInt()
                textAlign = Paint.Align.CENTER
            }
            for (row in 0..1) for (column in 0..columns) {
                val one = signs[(column + row) % signs.size]
                val x = step * (column + if (row == 0 || lay == Perk.Option.GRID) .5f else 0f)
                val pack = packs[one.id]?.takeIf { it.imageReceiver?.hasImageLoaded() == true }
                canvas.save()
                if (lay == Perk.Option.LOOSE) {
                    // the first and the last of a row are halves of one, so they stand alike
                    val turn = (column % columns) * 5 + row * 3
                    canvas.rotate(TURNS[turn % TURNS.size], x, step * (row + .5f))
                    val scale = SCALES[turn % SCALES.size]
                    canvas.scale(scale, scale, x, step * (row + .5f))
                }
                if (pack == null) {
                    canvas.drawText(one.text, x, step * (row + .6f), words)
                } else {
                    val y = (step * (row + .5f)).toInt()
                    if (pack.canOverrideColor()) pack.colorFilter = PorterDuffColorFilter(0xFFFFFFFF.toInt(), PorterDuff.Mode.SRC_IN)
                    pack.setBounds(x.toInt() - half, y - half, x.toInt() + half, y + half)
                    pack.alpha = 255
                    pack.draw(canvas)
                }
                canvas.restore()
            }
            return BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }

        private companion object {
            val TURNS = floatArrayOf(-24f, 14f, 32f, -8f, 20f, -34f, 6f)
            val SCALES = floatArrayOf(.8f, 1.15f, .95f, 1.25f, .85f)
        }
    }
}
