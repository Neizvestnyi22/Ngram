/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import org.telegram.messenger.ApplicationLoader

/** The letters of a name. Only what every phone has or what comes with the app, so that all see the same and nothing is loaded. */
object NameFont {
    class Ink(private val put: TextPaint.() -> Unit) : MetricAffectingSpan() {
        override fun updateMeasureState(paint: TextPaint) = paint.put()
        override fun updateDrawState(paint: TextPaint) = paint.put()
    }

    private val all = HashMap<Perk.Option, Ink>()

    private fun system(family: String, style: Int = Typeface.NORMAL) = Typeface.create(family, style).let { face -> Ink { typeface = face } }
    private fun own(file: String) = Typeface.createFromAsset(ApplicationLoader.applicationContext.assets, "fonts/$file").let { face -> Ink { typeface = face } }

    private fun make(option: Perk.Option): Ink? = when (option) {
        Perk.Option.SERIF -> system("serif", Typeface.BOLD)
        Perk.Option.MONO -> system("monospace", Typeface.BOLD)
        Perk.Option.ITALIC -> system("sans-serif-medium", Typeface.ITALIC)
        Perk.Option.NARROW -> system("sans-serif-condensed", Typeface.BOLD)
        Perk.Option.HAND -> system("cursive", Typeface.BOLD)
        Perk.Option.LIGHT -> system("sans-serif-light")
        Perk.Option.THIN -> system("sans-serif-thin")
        Perk.Option.TYPED -> system("serif-monospace", Typeface.BOLD)
        Perk.Option.BOOK -> own("mw_bold.ttf")
        Perk.Option.LEAN_BOOK -> own("mw_bolditalic.ttf")
        Perk.Option.ROUND -> own("nunito_extrabold.ttf")
        Perk.Option.POSTER -> own("impact.ttf")
        Perk.Option.BLACK -> own("rextrabold.ttf")
        Perk.Option.WIDE -> Ink { textScaleX = 1.22f }
        Perk.Option.SPACED -> Ink { letterSpacing = .16f }
        Perk.Option.BACK -> Ink { textSkewX = .22f }
        Perk.Option.OUTLINE -> Ink {
            style = Paint.Style.STROKE
            strokeWidth = textSize * .052f
            strokeJoin = Paint.Join.ROUND
        }
        else -> null
    }

    /** One object for a font, so that equal texts stay equal. */
    fun of(name: String?): Ink? {
        val option = Perk.Option.of(name) ?: return null
        return synchronized(all) { all[option] ?: make(option)?.also { all[option] = it } }
    }
}
