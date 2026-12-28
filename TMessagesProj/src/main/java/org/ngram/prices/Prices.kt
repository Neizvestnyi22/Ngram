/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.prices

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.text.Layout
import android.text.Spannable
import android.text.Spanned
import android.text.TextPaint
import android.text.style.ClickableSpan
import android.view.View
import com.exteragram.messenger.inline.InlineRates
import com.exteragram.messenger.inline.rates.Currencies
import org.ngram.core.NgramCore
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.utils.code.highlight.CodeHighlighting
import org.telegram.messenger.LocaleController
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.LinkPath
import org.telegram.ui.Components.TextStyleSpan
import org.telegram.ui.Components.URLSpanMono
import java.text.NumberFormat
import java.util.Currency
import kotlin.math.abs

/** Prices written in messages, in the currency of the user, and other measures and times. The words are found by ngram-core, on the device. */
object Prices {

    private const val REVEAL = 420f

    /** A price in the text of a message. */
    class Span(@JvmField val amount: Double, @JvmField val code: String, @JvmField val written: String) : ClickableSpan() {
        private var layout: Layout? = null
        private val path = LinkPath(true)
        private val bounds = RectF()
        private var shownAt = 0L

        /** Where the price was last drawn, in the coordinates of its cell. */
        @JvmField var x = 0f
        @JvmField var y = 0f

        override fun onClick(widget: View) {}

        override fun updateDrawState(p: TextPaint) {
            p.color = p.linkColor
        }

        internal fun draw(canvas: Canvas, text: Spanned, on: Layout, paint: Paint, view: View, left: Float, top: Float) {
            if (layout !== on) {
                layout = on
                val start = text.getSpanStart(this)
                path.reset()
                path.setCurrentLayout(on, start, 0f)
                on.getSelectionPath(start, text.getSpanEnd(this), path)
                path.closeRects()
                path.computeBounds(bounds, true)
            }
            x = left + bounds.centerX()
            y = top + bounds.top
            if (shownAt == 0L) shownAt = SystemClock.elapsedRealtime()
            val shown = (SystemClock.elapsedRealtime() - shownAt) / REVEAL
            if (shown >= 1f) {
                canvas.drawPath(path, paint)
                return
            }
            canvas.save()
            canvas.clipRect(bounds.left, bounds.top, bounds.left + bounds.width() * shown, bounds.bottom)
            canvas.drawPath(path, paint)
            canvas.restore()
            view.invalidate()
        }
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var waiting: Runnable? = null
    private val rates = InlineRates {
        val run = waiting
        waiting = null
        run?.run()
    }

    @Volatile private var used = false

    /** Marks the prices of a text that are not in the user's currency yet. */
    @JvmStatic
    fun mark(text: CharSequence?) {
        if (text !is Spannable) return
        if (used) for (old in text.getSpans(0, text.length, Span::class.java)) text.removeSpan(old)
        val own = rates.localCurrency()
        if (own != null && Features.on(Feature.PRICES)) for (price in NgramCore.prices(text.toString())) {
            val code = InlineRates.normalize(price.code)
            if (code != own && rates.supports(code)) mark(text, price, code)
        }
        if (Features.on(Feature.CONVERT)) for (measure in Measures.find(text.toString())) mark(text, measure, measure.code)
    }

    private fun mark(text: Spannable, found: NgramCore.Price, code: String) {
        if (found.end > text.length || taken(text, found.start, found.end)) return
        text.setSpan(Span(found.amount, code, text.substring(found.start, found.end)), found.start, found.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        used = true
    }

    /** Links keep opening, code stays code, and what is under a spoiler stays hidden. */
    private fun taken(text: Spanned, start: Int, end: Int): Boolean =
        text.getSpans(start, end, ClickableSpan::class.java).isNotEmpty() ||
            text.getSpans(start, end, URLSpanMono::class.java).isNotEmpty() ||
            text.getSpans(start, end, CodeHighlighting.Span::class.java).isNotEmpty() ||
            text.getSpans(start, end, TextStyleSpan::class.java).any { it.isSpoiler }

    @JvmStatic
    fun draw(canvas: Canvas, layout: Layout?, linkColor: Int, alpha: Float, view: View, left: Float, top: Float) {
        if (!used) return
        val text = layout?.text as? Spanned ?: return
        val spans = text.getSpans(0, text.length, Span::class.java)
        if (spans.isEmpty()) return
        paint.color = Theme.multAlpha(linkColor, .12f * alpha)
        for (span in spans) span.draw(canvas, text, layout, paint, view, left, top)
    }

    @JvmStatic
    fun of(text: CharSequence?): Array<Span> =
        if (!used || text !is Spanned) emptyArray() else text.getSpans(0, text.length, Span::class.java)

    /** "≈ $265", or null while the rates are on their way: [loaded] is called once when they come. */
    @JvmStatic
    fun convert(span: Span, loaded: Runnable?): String? {
        if (Measures.knows(span.code)) return Measures.convert(span.amount, span.code)
        val own = rates.localCurrency() ?: return null
        val rate = rates.rate(span.code, own)
        if (rate == null) {
            waiting = loaded
            return null
        }
        waiting = null
        return "≈ " + format(span.amount * rate, own)
    }

    private fun format(amount: Double, code: String): String {
        val locale = LocaleController.getInstance().currentLocale
        val own = Currencies.fractionDigits(code)
        val digits = when {
            abs(amount) >= 1000 -> 0
            own < 0 || abs(amount) < .1 -> 4
            else -> own
        }
        return try {
            val format = NumberFormat.getCurrencyInstance(locale)
            format.currency = Currency.getInstance(code)
            format.minimumFractionDigits = 0
            format.maximumFractionDigits = digits
            if (digits == 2 && amount % 1.0 >= .005) format.minimumFractionDigits = 2
            format.format(amount)
        } catch (e: IllegalArgumentException) {
            val format = NumberFormat.getNumberInstance(locale)
            format.maximumFractionDigits = digits
            format.format(amount) + " " + (if (code == Currencies.STARS) "⭐" else code)
        }
    }
}
