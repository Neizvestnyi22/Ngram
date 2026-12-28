/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.prices

import android.icu.text.MeasureFormat
import android.icu.text.NumberFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import org.ngram.core.NgramCore
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

/** Measures of the other system and times of another zone, written in messages. They are marked and opened like prices. */
internal object Measures {

    private val metric = setOf("km", "cm", "kg", "l", "kmh", "C")

    /** Codes of currencies are three capital letters. */
    fun knows(code: String) = code.length < 3 || !code[0].isUpperCase()

    fun find(text: String): List<NgramCore.Price> {
        val found = NgramCore.measures(text)
        if (found.isEmpty()) return found
        val imperial = LocaleController.getUseImperialSystemType()
        return found.filter { if (it.code[0] == '@') shift(it.code) != 0 else (it.code in metric) == imperial }
    }

    fun convert(amount: Double, code: String): String = if (code[0] == '@') time(amount.toInt(), code) else "≈ " + when (code) {
        "mi" -> one(amount * 1.609344, MeasureUnit.KILOMETER)
        "ft" -> one(amount * .3048, MeasureUnit.METER)
        "yd" -> one(amount * .9144, MeasureUnit.METER)
        "in" -> if (amount * 2.54 >= 300) one(amount * .0254, MeasureUnit.METER) else one(amount * 2.54, MeasureUnit.CENTIMETER)
        "lb" -> one(amount * .45359237, MeasureUnit.KILOGRAM)
        "oz" -> if (amount * 28.349523 >= 1000) one(amount * .028349523, MeasureUnit.KILOGRAM) else one(amount * 28.349523, MeasureUnit.GRAM)
        "gal" -> one(amount * 3.785411784, MeasureUnit.LITER)
        "mph" -> one(amount * 1.609344, MeasureUnit.KILOMETER_PER_HOUR)
        "F" -> one((amount - 32) / 1.8, MeasureUnit.CELSIUS, 0)
        "km" -> one(amount / 1.609344, MeasureUnit.MILE)
        "cm" -> {
            val inches = (amount / 2.54).roundToInt()
            if (inches < 36) one(amount / 2.54, MeasureUnit.INCH) else format(0).formatMeasures(Measure(inches / 12, MeasureUnit.FOOT), Measure(inches % 12, MeasureUnit.INCH))
        }
        "kg" -> one(amount / .45359237, MeasureUnit.POUND)
        "l" -> one(amount / 3.785411784, MeasureUnit.GALLON)
        "kmh" -> one(amount / 1.609344, MeasureUnit.MILE_PER_HOUR)
        else -> one(amount * 1.8 + 32, MeasureUnit.FAHRENHEIT, 0)
    }

    private fun one(amount: Double, unit: MeasureUnit, digits: Int = if (abs(amount) < 100) 1 else 0): String =
        format(digits).formatMeasures(Measure(amount, unit))

    private fun format(digits: Int): MeasureFormat {
        val locale = LocaleController.getInstance().currentLocale
        val number = NumberFormat.getInstance(locale)
        number.maximumFractionDigits = digits
        return MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.SHORT, number)
    }

    private fun zone(code: String): TimeZone = TimeZone.getTimeZone(code.substring(1))

    private fun shift(code: String): Int {
        val now = System.currentTimeMillis()
        return TimeZone.getDefault().getOffset(now) - zone(code).getOffset(now)
    }

    /** "21:00 your time, next day": the day is today in the zone of the message. */
    private fun time(minutes: Int, code: String): String {
        val there = Calendar.getInstance(zone(code))
        there.set(Calendar.HOUR_OF_DAY, minutes / 60)
        there.set(Calendar.MINUTE, minutes % 60)
        val here = Calendar.getInstance()
        here.timeInMillis = there.timeInMillis
        val text = formatString(R.string.NgramYourTime, LocaleController.getInstance().formatterDay.format(there.timeInMillis))
        // across the new year the days are far apart
        val days = here.get(Calendar.DAY_OF_YEAR) - there.get(Calendar.DAY_OF_YEAR)
        return when {
            days == 0 -> text
            days == 1 || days < -1 -> text + ", " + getString(R.string.NgramNextDay)
            else -> text + ", " + getString(R.string.NgramDayBefore)
        }
    }
}
