/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.util.LruCache
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import com.exteragram.messenger.badges.BadgesController
import kotlin.math.roundToInt

/**
 * Drawn frames, made by Tools/ngram/art.py: a field of 240 by 240 with a round picture of 176 in its middle. What lies behind the
 * picture, like the ears of a cat, is a drawing of its own. The names are written in a look and never change.
 */
enum class Art(val title: Int, private val front: Int, private val back: Int = 0) {
    SAKURA(R.string.NgramArtSakura, R.drawable.ngram_art_sakura),
    LAUREL(R.string.NgramArtLaurel, R.drawable.ngram_art_laurel),
    ROYAL(R.string.NgramArtRoyal, R.drawable.ngram_art_royal),
    WINGS(R.string.NgramArtWings, R.drawable.ngram_art_wings),
    SPACE(R.string.NgramArtSpace, R.drawable.ngram_art_space, R.drawable.ngram_art_space_back),
    NIGHT(R.string.NgramArtNight, R.drawable.ngram_art_night),
    SEA(R.string.NgramArtSea, R.drawable.ngram_art_sea),
    FLAME(R.string.NgramArtFlame, R.drawable.ngram_art_flame),
    WINTER(R.string.NgramArtWinter, R.drawable.ngram_art_winter),
    AUTUMN(R.string.NgramArtAutumn, R.drawable.ngram_art_autumn),
    MEADOW(R.string.NgramArtMeadow, R.drawable.ngram_art_meadow),
    ROSES(R.string.NgramArtRoses, R.drawable.ngram_art_roses),
    TROPIC(R.string.NgramArtTropic, R.drawable.ngram_art_tropic),
    LAVENDER(R.string.NgramArtLavender, R.drawable.ngram_art_lavender),
    BUTTERFLIES(R.string.NgramArtButterflies, R.drawable.ngram_art_butterflies),
    HONEY(R.string.NgramArtHoney, R.drawable.ngram_art_honey),
    CRYSTALS(R.string.NgramArtCrystals, R.drawable.ngram_art_crystals),
    RAINBOW(R.string.NgramArtRainbow, R.drawable.ngram_art_rainbow),
    CAT(R.string.NgramArtCat, R.drawable.ngram_art_cat, R.drawable.ngram_art_cat_back),
    MUSIC(R.string.NgramArtMusic, R.drawable.ngram_art_music),
    TECH(R.string.NgramArtTech, R.drawable.ngram_art_tech),
    PIXEL(R.string.NgramArtPixel, R.drawable.ngram_art_pixel),
    GARLAND(R.string.NgramArtGarland, R.drawable.ngram_art_garland),
    CANDY(R.string.NgramArtCandy, R.drawable.ngram_art_candy);

    val written get() = "A.$name"

    /** The whole field in a square [side] wide, the place of the picture left free. Null until it has been drawn once. */
    fun picture(side: Int): Bitmap? = Drawn.get(ordinal, side) { canvas, field ->
        if (back != 0) {
            Drawn.vector(back, canvas, field)
            canvas.drawCircle(field / 2f, field / 2f, field * (PICTURE / 2 - .003f), hole)
        }
        Drawn.vector(front, canvas, field)
    }

    companion object {
        /** The picture's part of the field. */
        const val PICTURE = 176f / 240

        private val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }

        fun of(name: String) = entries.firstOrNull { it.name == name }
    }
}

/** Drawings of many parts are drawn once for a size, away from the screen's thread, and kept as pictures. */
internal object Drawn {
    private val ready = object : LruCache<Long, Bitmap>(7 shl 20) {
        override fun sizeOf(key: Long, value: Bitmap) = value.byteCount
    }

    /** The last size of each: it stands in until the new one is there. */
    private val last = HashMap<Int, Long>()
    private val asked = HashSet<Long>()

    /** What has been on the screen since the last picture was ready: it is drawn again with the next one. */
    private val watching = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Any, Boolean>())

    fun watch(one: Any) {
        watching.add(one)
    }

    /** With [blur] it is out of focus. */
    fun get(what: Int, side: Int, blur: Int = 0, paint: (Canvas, Int) -> Unit): Bitmap? {
        // neighbouring sizes share one picture
        val field = ((side + 7) / 8 * 8).coerceIn(16, 640)
        val key = what.toLong() shl 32 or field.toLong()
        ready[key]?.let { return it }
        if (asked.add(key)) Utilities.globalQueue.postRunnable {
            val made = try {
                Bitmap.createBitmap(field, field, Bitmap.Config.ARGB_8888).also {
                    paint(Canvas(it), field)
                    if (blur > 0) Utilities.stackBlurBitmap(it, blur)
                }
            } catch (e: Throwable) {
                FileLog.e(e)
                null
            }
            AndroidUtilities.runOnUIThread {
                if (made != null) {
                    // what could not be drawn is not tried again and again
                    asked.remove(key)
                    ready.put(key, made)
                    last[what] = key
                    val all = watching.toList()
                    watching.clear()
                    for (one in all) if (one is android.view.View) one.invalidate() else if (one is android.graphics.drawable.Drawable) one.invalidateSelf()
                    BadgesController.notifyBadgesChanged()
                }
            }
        }
        return last[what]?.let(ready::get)
    }

    fun vector(what: Int, canvas: Canvas, side: Int) {
        val picture = ApplicationLoader.applicationContext.getDrawable(what)?.mutate() ?: return
        picture.setBounds(0, 0, side, side)
        picture.draw(canvas)
    }
}

/** A drawn frame round a person's picture. */
internal class ArtFrame(text: String, val art: Art) : Frame(text) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val field = RectF()

    override val words: String get() = getString(art.title)
    override val room get() = .86f
    override val rim get() = .92f
    override val round get() = true

    override fun draw(canvas: Canvas, x: Float, y: Float, size: Float, radius: Float, alpha: Float, turn: Float) {
        val side = size * room / Art.PICTURE
        val picture = art.picture(side.roundToInt()) ?: return
        field.set(x + (size - side) / 2, y + (size - side) / 2, x + (size + side) / 2, y + (size + side) / 2)
        paint.alpha = (255 * alpha).toInt()
        canvas.drawBitmap(picture, null, field, paint)
    }
}
