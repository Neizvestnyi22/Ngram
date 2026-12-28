/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.text.Editable
import android.text.Spanned
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.UpdateAppearance
import android.widget.EditText
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.R
import org.telegram.messenger.SharedConfig
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.CubicBezierInterpolator
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Letters come into the field with a movement, and those that are taken away fall apart into sparks. One object for one field. */
class LetterMotion(private val field: EditText) {
    enum class Way(val title: Int) { FADE(R.string.NgramLettersFade), RISE(R.string.NgramLettersRise), FALL(R.string.NgramLettersFall), WAVE(R.string.NgramLettersWave) }

    private class Letter(val born: Long, val way: Way, val index: Int) : CharacterStyle(), UpdateAppearance {
        fun part(now: Long) = ((now - born).toFloat() / LENGTH).coerceIn(0f, 1f)

        override fun updateDrawState(paint: TextPaint) {
            val part = CubicBezierInterpolator.EASE_OUT_QUINT.getInterpolation(part(SystemClock.uptimeMillis()))
            paint.alpha = (paint.alpha * part).toInt()
            val away = paint.textSize * (1f - part)
            when (way) {
                Way.FADE -> {}
                Way.RISE -> paint.baselineShift += (away * .6f).toInt()
                Way.FALL -> paint.baselineShift -= (away * .6f).toInt()
                Way.WAVE -> paint.baselineShift += (sin(part * 6.28f + index) * away * .5f).toInt()
            }
        }
    }

    private class Spark(val x: Float, val y: Float, val dx: Float, val dy: Float, val size: Float, val born: Long)

    private val letters = ArrayList<Letter>()
    private val sparks = ArrayList<Spark>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var running = false
    private val step = object : Runnable {
        override fun run() = tick()
    }

    /** Called when the text has changed; [before] letters gave their place to [after] new ones. */
    fun changed(start: Int, before: Int, after: Int) {
        val text = field.text ?: return
        if (!on() || SharedConfig.getDevicePerformanceClass() == SharedConfig.PERFORMANCE_CLASS_LOW && !everywhere || !field.isShown) return
        val now = SystemClock.uptimeMillis()
        val came = after - before
        if (came in 1..24 && after <= 48) {
            // a swipe or a hint of the keyboard replaces the whole word: only its new end moves
            for (i in start + before until start + after) {
                if (i >= text.length || Character.isLowSurrogate(text[i])) continue
                val end = if (Character.isHighSurrogate(text[i]) && i + 1 < text.length) i + 2 else i + 1
                val letter = Letter(now + (i - start - before) * 12L, way, i)
                text.setSpan(letter, i, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                letters.add(letter)
            }
        } else if (came in -3..-1 && sparkling) {
            val layout = field.layout ?: return
            val at = start.coerceIn(0, minOf(text.length, layout.text.length))
            val line = layout.getLineForOffset(at)
            val x = layout.getPrimaryHorizontal(at) + field.paddingLeft
            val y = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f + field.extendedPaddingTop
            repeat(7) {
                val a = Random.nextFloat() * 6.28f
                val far = dp(6f) + Random.nextFloat() * dp(12f)
                sparks.add(Spark(x + Random.nextFloat() * dp(7f), y, cos(a) * far, sin(a) * far, dp(1f) + Random.nextFloat() * dp(1.2f), now))
            }
            while (sparks.size > 60) sparks.removeAt(0)
        } else return
        if (!running) {
            running = true
            field.postOnAnimation(step)
        }
    }

    private fun tick() {
        val now = SystemClock.uptimeMillis()
        val text: Editable? = field.text
        val all = letters.iterator()
        while (all.hasNext()) {
            val one = all.next()
            val from = text?.getSpanStart(one) ?: -1
            val to = text?.getSpanEnd(one) ?: -1
            if (from < 0 || to <= from || one.part(now) >= 1f) {
                text?.removeSpan(one)
                all.remove()
            } else {
                // the field keeps ready pictures of its lines; setting the span again throws the old one away
                text?.setSpan(one, from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        sparks.removeAll { now - it.born > LENGTH * 2 }
        field.invalidate()
        running = letters.isNotEmpty() || sparks.isNotEmpty()
        if (running) field.postOnAnimation(step)
    }

    fun draw(canvas: Canvas) {
        if (sparks.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        paint.color = Theme.getColor(Theme.key_featuredStickers_addButton)
        for (one in sparks) {
            val part = ((now - one.born).toFloat() / (LENGTH * 2)).coerceIn(0f, 1f)
            val far = CubicBezierInterpolator.EASE_OUT.getInterpolation(part)
            paint.alpha = ((1f - part) * 255).toInt()
            canvas.drawCircle(one.x + one.dx * far, one.y + one.dy * far + part * part * dp(8f), one.size * (1f - part * .6f), paint)
        }
    }

    companion object {
        private const val LENGTH = 220L

        @JvmStatic
        fun on() = Features.on(Feature.LETTER_MOTION)

        var way: Way
            get() = Way.entries.getOrElse(ExtraConfig.int("letters", Way.RISE.ordinal)) { Way.RISE }
            set(value) = ExtraConfig.put("letters", value.ordinal)
        var sparkling: Boolean
            get() = ExtraConfig.flag("letters_sparks", true)
            set(value) = ExtraConfig.put("letters_sparks", value)

        /** Weak phones leave it out unless the user wants it. */
        var everywhere: Boolean
            get() = ExtraConfig.flag("letters_weak", false)
            set(value) = ExtraConfig.put("letters_weak", value)
    }
}
