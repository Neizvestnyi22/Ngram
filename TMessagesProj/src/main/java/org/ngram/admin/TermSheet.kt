/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.content.Context
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.NumberPicker
import org.telegram.ui.Stories.recorder.ButtonWithCounterView
import java.text.SimpleDateFormat
import java.util.Date

/** How long something lasts: days, hours, minutes and seconds. [nothing] is what no time at all means, for example "for good". */
class TermSheet(
    context: Context,
    provider: Theme.ResourcesProvider?,
    title: String,
    private val nothing: String,
    seconds: Long,
    /** The moment it is counted from. */
    private val from: () -> Long,
    done: (Long) -> Unit,
) : BottomSheet(context, false, provider) {

    private val wheels = listOf(
        wheel(maxOf(365, (seconds / DAY).toInt()), MeasureUnit.DAY), wheel(23, MeasureUnit.HOUR), wheel(59, MeasureUnit.MINUTE), wheel(59, MeasureUnit.SECOND),
    )
    private val ends = text(14f, Theme.key_dialogTextGray3)
    private val tick = Runnable { tell() }

    init {
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(18f), 0, dp(12f))
        }
        column.addView(text(20f, Theme.key_dialogTextBlack).apply {
            text = title
            typeface = AndroidUtilities.bold()
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 0f, 22f, 12f))

        val ready = LinearLayout(context).apply { setPadding(dp(18f), 0, dp(18f), 0) }
        for (term in READY) ready.addView(text(14f, Theme.key_dialogTextBlue2).apply {
            text = if (term == 0L) nothing else span(term)
            gravity = Gravity.CENTER
            setPadding(dp(14f), 0, dp(14f), 0)
            val color = getThemedColor(Theme.key_dialogTextBlue2)
            background = Theme.createSimpleSelectorRoundRectDrawable(dp(16f), Theme.multAlpha(color, .1f), Theme.multAlpha(color, .2f))
            setOnClickListener { set(term) }
        }, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 32, 4f, 0f, 4f, 0f))
        column.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(ready)
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 32))

        val row = LinearLayout(context).apply { setPadding(dp(14f), 0, dp(14f), 0) }
        for (wheel in wheels) {
            row.addView(wheel, LayoutHelper.createLinear(0, 54 * 3, 1f))
            wheel.setOnValueChangedListener { _, _, _ -> tell() }
        }
        column.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 8f, 0f, 8f))
        ends.gravity = Gravity.CENTER
        column.addView(ends, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 0f, 22f, 6f))
        column.addView(text(13f, Theme.key_dialogTextGray3).apply {
            text = getString(R.string.NgramAdminTermInfo)
            gravity = Gravity.CENTER
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 0f, 22f, 12f))
        column.addView(ButtonWithCounterView(context, true, resourcesProvider).apply {
            setText(getString(R.string.Done), false)
            setOnClickListener {
                // a finger may have left the wheel turning
                val chosen = chosen()
                dismiss()
                done(chosen)
            }
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16f, 0f, 16f, 0f))
        setCustomView(column)
        set(seconds)
    }

    private fun wheel(most: Int, unit: MeasureUnit) = NumberPicker(context, 17, resourcesProvider).apply {
        val format = MeasureFormat.getInstance(LocaleController.getInstance().currentLocale, MeasureFormat.FormatWidth.SHORT)
        minValue = 0
        maxValue = most
        setTextColor(getThemedColor(Theme.key_dialogTextBlack))
        setFormatter { format.formatMeasures(Measure(it, unit)) }
    }

    private fun text(size: Float, color: Int) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
        setTextColor(getThemedColor(color))
    }

    private fun chosen() = wheels[0].value * DAY + wheels[1].value * 3600L + wheels[2].value * 60L + wheels[3].value

    private fun set(seconds: Long) {
        wheels[0].value = (seconds / DAY).toInt().coerceAtMost(wheels[0].maxValue)
        wheels[1].value = (seconds % DAY / 3600).toInt()
        wheels[2].value = (seconds % 3600 / 60).toInt()
        wheels[3].value = (seconds % 60).toInt()
        tell()
    }

    private fun tell() {
        AndroidUtilities.cancelRunOnUIThread(tick)
        val chosen = chosen()
        ends.text = if (chosen == 0L) nothing else moment(from() + chosen)
        if (chosen > 0 && isShowing) AndroidUtilities.runOnUIThread(tick, 1000)
    }

    override fun show() {
        super.show()
        tell()
    }

    override fun dismiss() {
        AndroidUtilities.cancelRunOnUIThread(tick)
        super.dismiss()
    }

    companion object {
        private const val DAY = 86_400L
        private val READY = longArrayOf(0, 600, 3600, DAY, 7 * DAY, 30 * DAY, 365 * DAY)

        /** "2 days, 3 hr, 10 sec" in the language of the app. */
        fun span(seconds: Long): String {
            val parts = listOf(
                Measure(seconds / DAY, MeasureUnit.DAY), Measure(seconds % DAY / 3600, MeasureUnit.HOUR),
                Measure(seconds % 3600 / 60, MeasureUnit.MINUTE), Measure(seconds % 60, MeasureUnit.SECOND),
            ).filter { it.number.toLong() > 0 }
            return MeasureFormat.getInstance(LocaleController.getInstance().currentLocale, MeasureFormat.FormatWidth.SHORT).formatMeasures(*parts.toTypedArray())
        }

        /** The day and the time to the second. */
        fun moment(at: Long): String {
            val locale = LocaleController.getInstance().currentLocale
            val pattern = DateFormat.getBestDateTimePattern(locale, if (LocaleController.is24HourFormat) "dMMMyyyyHmmss" else "dMMMyyyyhmmssa")
            return SimpleDateFormat(pattern, locale).format(Date(at * 1000))
        }

        fun after(seconds: Long): String = formatString(R.string.NgramAdminAfter, span(seconds))
    }
}
