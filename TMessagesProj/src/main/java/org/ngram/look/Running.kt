/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Shader
import android.os.SystemClock
import android.text.Spanned
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.UpdateAppearance
import android.view.View
import androidx.core.graphics.ColorUtils
import org.telegram.messenger.AndroidUtilities.dp
import kotlin.math.PI
import kotlin.math.sin

/** A part of a name that moves. The view with the name draws itself again as long as there is one in it. */
sealed class Lively : CharacterStyle(), UpdateAppearance {
    companion object {
        /** Called by the view with the name after it was drawn. */
        @JvmStatic
        fun next(view: View, text: CharSequence?) {
            if (text is Spanned && Scene.moves && view.isShown && text.getSpans(0, text.length, Lively::class.java).isNotEmpty()) view.postInvalidateDelayed(Scene.step)
        }
    }
}

/** The colours of a name that run along it. */
class Running private constructor(private val palette: Palette?) : Lively() {
    private val long = dp(150f).toFloat()
    private val matrix = Matrix()
    private val shaders = HashMap<Int, Shader>()

    /** Without colours of its own a lighter or a darker band runs over the usual one. */
    private fun shader(base: Int, top: Boolean) = shaders.getOrPut(if (palette == null) base else if (top) 2 else if (Palette.isLight(base)) 1 else 0) {
        val band = if (ColorUtils.calculateLuminance(base) > .5) 0xFF7F93B8.toInt() else 0xFF9DB4DC.toInt()
        LinearGradient(0f, 0f, long, 0f, palette?.let { if (top) it.pale else it.readable(base) }?.let { it + it.reversedArray().drop(1) } ?: intArrayOf(base, base, base, band, base, base, base), null, Shader.TileMode.REPEAT)
    }

    override fun updateDrawState(paint: TextPaint) {
        val shader = shader(paint.color or (0xFF shl 24), Palette.isTop(paint))
        matrix.setTranslate(if (Scene.moves) SystemClock.uptimeMillis() % LAP / LAP.toFloat() * long else 0f, 0f)
        shader.setLocalMatrix(matrix)
        paint.shader = shader
    }

    companion object {
        private const val LAP = 5_000L
        private val PLAIN by lazy { Running(null) }
        private val made = HashMap<Palette, Running>()

        /** One object for the same colours, so that equal names stay equal. */
        fun of(palette: Palette?): Running = if (palette == null) PLAIN else made.getOrPut(palette) { Running(palette) }
    }
}

/** One letter that goes up and down after the one before it. */
class Hopping private constructor(private val at: Int) : Lively() {
    override fun updateDrawState(paint: TextPaint) {
        if (!Scene.moves) return
        val part = sin(SystemClock.uptimeMillis() % LAP / LAP.toFloat() * 2 * PI.toFloat() - at * .55f)
        paint.baselineShift -= (part.coerceAtLeast(0f) * paint.textSize * .16f).toInt()
    }

    companion object {
        private const val LAP = 1_900L
        private val made = Array(24) { Hopping(it) }

        fun of(at: Int) = made[at % made.size]

        /** Letters of Arabic and Hindi are joined, apart they would be wrong. */
        fun fits(text: CharSequence) = text.all { it.code < 0x590 || it.code in 0x1E00..0x2FFF || it.code in 0x3000..0xD7A3 }
    }
}
