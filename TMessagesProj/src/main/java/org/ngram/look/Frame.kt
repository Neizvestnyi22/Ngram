/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.R
import kotlin.math.roundToInt

/** A small thing on the picture, drawn by Tools/ngram/art.py in a field of 100 by 100. The names are written in a look and never change. */
enum class Decor(val title: Int, private val art: Int, private val place: Place) {
    CROWN(R.string.NgramDecorCrown, R.drawable.ngram_decor_crown, Place.HEAD),
    SANTA(R.string.NgramDecorSanta, R.drawable.ngram_decor_santa, Place.HEAD),
    HORNS(R.string.NgramDecorHorns, R.drawable.ngram_decor_horns, Place.PAIR),
    EARS(R.string.NgramDecorEars, R.drawable.ngram_decor_ears, Place.PAIR),
    HALO(R.string.NgramDecorHalo, R.drawable.ngram_decor_halo, Place.ABOVE),
    FLOWER(R.string.NgramDecorFlower, R.drawable.ngram_decor_flower, Place.CORNER),
    STAR(R.string.NgramDecorStar, R.drawable.ngram_decor_star, Place.CORNER),
    BOW(R.string.NgramDecorBow, R.drawable.ngram_decor_bow, Place.CORNER),
    HEART(R.string.NgramDecorHeart, R.drawable.ngram_decor_heart, Place.CORNER),
    BOLT(R.string.NgramDecorBolt, R.drawable.ngram_decor_bolt, Place.CORNER),
    LEAF(R.string.NgramDecorLeaf, R.drawable.ngram_decor_leaf, Place.CORNER),
    LETTER(R.string.NgramDecorLetter, R.drawable.ngram_decor_letter, Place.CORNER);

    /** Where it sits: [turn] degrees from the top, [size] a part of the picture's width, [foot] the height in its field that touches the edge. */
    private enum class Place(val turn: Float, val size: Float, val foot: Float) {
        HEAD(27f, .5f, .74f), PAIR(37f, .5f, .78f), ABOVE(0f, .62f, .62f), CORNER(43f, .36f, .5f)
    }

    /** On a round picture [size] wide. */
    fun draw(canvas: Canvas, x: Float, y: Float, size: Float, alpha: Float = 1f, lean: Float = 0f) {
        val own = size * place.size
        val picture = Drawn.get(FIRST + ordinal, own.roundToInt()) { over, side -> Drawn.vector(art, over, side) } ?: return
        paint.alpha = (255 * alpha).toInt()
        for (side in if (place == Place.PAIR) PAIR else ONE) {
            canvas.save()
            canvas.translate(x + size / 2, y + size / 2)
            canvas.rotate(place.turn * side)
            canvas.translate(0f, -size / 2)
            if (place == Place.CORNER) canvas.rotate(14f - place.turn)
            canvas.rotate(lean * side)
            // of a pair every half stands on its own foot
            val foot = if (place == Place.PAIR) own * .27f * side else 0f
            if (place == Place.PAIR) canvas.clipRect(if (side > 0) -foot else -own * 1.5f, -own, if (side > 0) own * 1.5f else -foot, own)
            field.set(-own / 2 - foot, -own * place.foot, own / 2 - foot, own * (1 - place.foot))
            canvas.drawBitmap(picture, null, field, paint)
            canvas.restore()
        }
    }

    companion object {
        /** Behind the frames in the common store of pictures. */
        private const val FIRST = 1000
        private val ONE = floatArrayOf(1f)
        private val PAIR = floatArrayOf(-1f, 1f)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val field = RectF()

        fun of(name: String?) = entries.firstOrNull { it.name == name }
    }
}

/** What is chosen from, as a picture for a list. */
class Sample(private val size: Int = dp(44f), private val show: Canvas.(Float) -> Unit) : Drawable() {
    override fun draw(canvas: Canvas) {
        Drawn.watch(this)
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

        internal fun Canvas.person(size: Float) {
            drawCircle(size / 2, size / 2, size / 2, face)
            body.rewind()
            body.addCircle(size / 2, size * .4f, size * .15f, Path.Direction.CW)
            body.addRoundRect(size * .25f, size * .6f, size * .75f, size * 1.1f, size * .25f, size * .25f, Path.Direction.CW)
            save()
            clipRect(0f, 0f, size, size * .86f)
            drawPath(body, face)
            restore()
        }

        private val colors = Palette.OCEAN.deep
        private val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }

        /** A small header with what the choice changes in it, or letters for a font. */
        fun option(perk: Perk, option: Perk.Option): Sample {
            val font = if (perk == Perk.FONT) android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                NameFont.of(option.name)?.updateDrawState(this)
                color = org.telegram.ui.ActionBar.Theme.getColor(org.telegram.ui.ActionBar.Theme.key_dialogTextBlack)
                textAlign = Paint.Align.CENTER
            } else null
            val look = Look(buildMap {
                put(Perk.BACKDROP, Look.Value(Palette.OCEAN.name))
                if (perk == Perk.POUR) put(Perk.SECOND, Look.Value(Palette.SUNSET.name))
                put(perk, Look.Value(option.name))
            })
            val ground = Paint(Paint.ANTI_ALIAS_FLAG)
            val clip = Path()
            return Sample { size ->
                if (font != null) {
                    font.textSize = size * .56f
                    drawText("Aa", size / 2, size * .7f, font)
                    return@Sample
                }
                clip.rewind()
                clip.addRoundRect(0f, 0f, size, size, size * .22f, size * .22f, Path.Direction.CW)
                save()
                clipPath(clip)
                val colors = if (perk == Perk.POUR) Palette.OCEAN.deep + Palette.SUNSET.deep else colors
                ground.shader = if (option == Perk.Option.MIDDLE) android.graphics.RadialGradient(size / 2, size / 2, size * .7f, colors, null, android.graphics.Shader.TileMode.CLAMP)
                else android.graphics.LinearGradient(0f, 0f, if (option == Perk.Option.SIDE || perk == Perk.POUR) size else 0f, if (option == Perk.Option.SIDE) 0f else size, colors, null, android.graphics.Shader.TileMode.CLAMP)
                drawRect(0f, 0f, size, size, ground)
                if (perk != Perk.POUR) dots(size, look)
                if (perk == Perk.DIM) drawColor(if (option == Perk.Option.FAINT) 0x26000000 else 0x99000000.toInt())
                restore()
            }
        }

        private fun Canvas.dots(size: Float, look: Look) {
            val lay = Perk.Option.of(look[Perk.LAY])
            val dot = size * when (Perk.Option.of(look[Perk.SIZE])) { Perk.Option.SMALL -> .05f; Perk.Option.LARGE -> .12f; else -> .08f }
            white.alpha = when (Perk.Option.of(look[Perk.SHOW])) { Perk.Option.FAINT -> 70; Perk.Option.STRONG -> 235; else -> 150 }
            save()
            if (lay == Perk.Option.SLANT) rotate(-30f, size / 2, size / 2)
            val step = dot * 4
            var row = -2
            while (row * step < size * 1.4f) {
                var column = -2
                while (column * step < size * 1.4f) {
                    val shift = if (lay == Perk.Option.GRID || row % 2 == 0) 0f else step / 2
                    val loose = if (lay == Perk.Option.LOOSE) ((row * 7 + column * 5) % 5 - 2) * dot * .35f else 0f
                    drawCircle(column * step + shift + loose, row * step - loose, dot * if (lay == Perk.Option.LOOSE && (row + column) % 3 == 0) 1.35f else 1f, white)
                    column++
                }
                row++
            }
            restore()
        }

        fun frame(frame: Frame) = Sample { size ->
            val room = size * .88f
            val edge = (size - room) / 2
            save()
            translate(size / 2, size / 2)
            scale(frame.room * .88f, frame.room * .88f)
            translate(-size / 2, -size / 2)
            person(size)
            restore()
            frame.draw(this, edge, edge, room, room / 2)
        }

        fun decor(decor: Decor) = Sample { size ->
            val room = size * .76f
            save()
            translate(size * .1f, size * .22f)
            save()
            scale(.76f, .76f)
            person(size)
            restore()
            decor.draw(this, 0f, 0f, room)
            restore()
        }

        /** All colours in a circle: a way to one's own. */
        fun wheel(): Sample {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            return Sample {
                if (paint.shader == null) paint.shader = android.graphics.SweepGradient(it / 2, it / 2, IntArray(7) { i -> android.graphics.Color.HSVToColor(floatArrayOf(i * 60f % 360, .62f, .95f)) }, null)
                drawCircle(it / 2, it / 2, it / 2, paint)
            }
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
