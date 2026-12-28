/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.PhoneFormat.PhoneFormat
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import java.util.Locale

/** The country of a phone number, by the list of codes that comes with the app: no request is made. */
object PhoneCountry {
    /** Code to country; of several countries with one code the first in the list that is the main one wins. */
    private val codes: Map<String, String> by lazy {
        val all = HashMap<String, String>()
        try {
            ApplicationLoader.applicationContext.assets.open("countries.txt").bufferedReader().useLines { lines ->
                for (line in lines) {
                    val part = line.split(';')
                    if (part.size < 3) continue
                    val main = MAIN[part[0]]
                    if (main != null) all[part[0]] = main else all.putIfAbsent(part[0], part[1])
                }
            }
        } catch (e: Exception) {
            FileLog.e(e)
        }
        all
    }
    private val MAIN = mapOf("1" to "US", "7" to "RU", "44" to "GB", "61" to "AU", "39" to "IT", "47" to "NO", "358" to "FI", "212" to "MA", "262" to "RE", "590" to "GP", "599" to "CW")

    /** Two letters of the country, or null. */
    fun code(number: String?): String? {
        val digits = PhoneFormat.stripExceptNumbers(number ?: return null) ?: return null
        if (digits.length < 7 || digits.startsWith("888")) return null
        // Kazakhstan shares its code with Russia: its numbers go on with 6 or 7
        if (digits.startsWith("76") || digits.startsWith("77")) return "KZ"
        for (length in 4 downTo 1) codes[digits.take(length)]?.let { return it }
        return null
    }

    fun flag(country: String) = LocaleController.getLanguageFlag(country).orEmpty()

    fun name(country: String): String = Locale("", country).getDisplayCountry(LocaleController.getInstance().currentLocale ?: Locale.getDefault())

    /** [usual] followed by the flag and the country. */
    @JvmStatic
    fun describe(usual: String, number: String?): String {
        if (!Features.on(Feature.PHONE_COUNTRY)) return usual
        val country = code(number) ?: return usual
        return usual + " · " + flag(country) + " " + name(country)
    }
}
