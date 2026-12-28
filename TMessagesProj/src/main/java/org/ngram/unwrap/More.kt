/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.unwrap

import java.math.BigInteger
import java.security.MessageDigest
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

/** The rest of what a picture may show: a date, a mail address, a person, a parcel, a wallet, a promo code, a bill, a product or just words. */
internal object More {
    private val MAIL = Regex("""(?<![\w.+-])[A-Za-z0-9][\w.+-]{0,63}@[A-Za-z0-9-]{1,63}(?:\.[A-Za-z0-9-]{1,63})*\.[A-Za-z]{2,12}(?![\w-])""")
    private val PERSON = Regex("""(?:t|telegram)\.me/([A-Za-z]\w{3,31})/?(?![\w/])""", RegexOption.IGNORE_CASE)
    private val NICK = Regex("""^@([A-Za-z]\w{4,31})$""")
    private val PARCEL = Regex("""(?<![A-Z0-9])([A-Z]{2})\s?(\d{3})\s?(\d{3})\s?(\d{2})\s?(\d)\s?([A-Z]{2})(?![A-Z0-9])""")
    private val PROMO = Regex("""(?:promo\s*code|promocode|coupon(?:\s*code)?|discount\s*code|промокод|купон)\s*[:\-–—]?\s*([A-Z0-9][A-Z0-9_-]{3,23})(?![\w-])""", RegexOption.IGNORE_CASE)
    private val TOTAL = Regex("""^\s*(?:grand\s*total|total(?:\s*(?:due|amount|to pay))?|amount\s*due|итого|всего|к оплате|до сплати|разом|усього|сума)\b\s*[:=]?\s*(.*)$""", RegexOption.IGNORE_CASE)
    private val MONEY = Regex("""(?:[$€£₴₽₸₺]\s?)?\d{1,3}(?:[ ,]?\d{3}){0,3}[.,]\d{2}(?!\d)(?:\s?(?:[$€£₴₽₸₺]|[A-Z]{3}\b|грн|руб))?""")
    private val COIN = Regex("""(?<![A-Za-z0-9])(?:[13][1-9A-HJ-NP-Za-km-z]{25,34}|T[1-9A-HJ-NP-Za-km-z]{33}|0x[0-9a-fA-F]{40})(?![A-Za-z0-9])""")

    private const val MONTHS = "jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec"
    private val NUMBERS = Regex("""(?<![\d.])(\d{1,2})([./])(\d{1,2})\2(\d{4})(?!\d)""")
    private val STANDARD = Regex("""(?<!\d)(\d{4})-(\d{2})-(\d{2})(?!\d)""")
    private val DAY_MONTH = Regex("""(?<!\d)(\d{1,2})(?:st|nd|rd|th)?\s+($MONTHS)[a-z]*\.?,?(?:\s+(\d{4}))?(?![A-Za-z])""", RegexOption.IGNORE_CASE)
    private val MONTH_DAY = Regex("""(?<![A-Za-z])($MONTHS)[a-z]*\.?\s+(\d{1,2})(?:st|nd|rd|th)?(?!\d|:),?(?:\s+(\d{4}))?""", RegexOption.IGNORE_CASE)
    private val CLOCK = Regex("""(?<![\d:])(\d{1,2}):(\d{2})(?![\d:])\s*([ap]\.?m\b)?""", RegexOption.IGNORE_CASE)
    private val HOUR = Regex("""(?<![\d:])(\d{1,2})\s*([ap])\.?m\b""", RegexOption.IGNORE_CASE)

    fun all(lines: List<Line>, code: String?, whole: android.graphics.RectF, now: Long): List<Found> = listOfNotNull(
        event(lines, code, whole, now), person(lines, code, whole), mail(lines, code, whole), parcel(lines), coin(lines, code, whole), promo(lines), bill(lines)
    )

    // somebody

    /** A visiting card in a code: the name and the number. */
    fun contact(code: String?, whole: android.graphics.RectF): Found? {
        code ?: return null
        val name: String?
        val number: String?
        if (code.startsWith("BEGIN:VCARD", true)) {
            name = field(code, "FN") ?: field(code, "N")?.split(';')?.filter { it.isNotBlank() }?.take(2)?.reversed()?.joinToString(" ")
            number = field(code, "TEL")
        } else if (code.startsWith("MECARD:", true)) {
            fun part(key: String) = Regex("(?:^|;)$key:((?:\\\\.|[^;])*)", RegexOption.IGNORE_CASE).find(code.substring(7))?.groupValues?.get(1)
            name = part("N")?.split(',')?.map { it.trim() }?.reversed()?.joinToString(" ")
            number = part("TEL")
        } else return null
        val digits = number.orEmpty().filter(Char::isDigit).takeIf { it.length in 7..15 } ?: return null
        return Found(Found.Kind.PHONE, "+$digits", clean(name), place = whole)
    }

    private fun field(card: String, key: String) = Regex("(?m)^(?:item\\d+\\.)?$key(?:;[^:\\r\\n]*)?:(.+)$", RegexOption.IGNORE_CASE).find(card)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }

    private fun clean(text: String?) = text.orEmpty().replace("\\n", " ").replace(Regex("\\\\([,;:\\\\])"), "$1").trim().take(200)

    private fun person(lines: List<Line>, code: String?, whole: android.graphics.RectF): Found? {
        code?.let { PERSON.find(it) }?.let { return Found(Found.Kind.PROFILE, it.groupValues[1], place = whole) }
        for (line in lines) (PERSON.find(line.text.replace(" ", "")) ?: NICK.find(line.text.trim()))?.let { return Found(Found.Kind.PROFILE, it.groupValues[1], place = line.place) }
        return null
    }

    fun isName(name: String) = NICK.matches("@$name") || Regex("[A-Za-z]\\w{3,31}").matches(name)

    fun isMail(text: String) = MAIL.matches(text)

    private fun mail(lines: List<Line>, code: String?, whole: android.graphics.RectF): Found? {
        if (code != null && (code.startsWith("mailto:", true) || code.startsWith("MATMSG:", true))) MAIL.find(code)?.let { return Found(Found.Kind.MAIL, it.value, place = whole) }
        for (line in lines) MAIL.find(line.text)?.let { return Found(Found.Kind.MAIL, it.value, place = line.place) }
        return null
    }

    // a date

    private fun event(lines: List<Line>, code: String?, whole: android.graphics.RectF, now: Long): Found? {
        if (code != null && "BEGIN:VEVENT" in code.uppercase(Locale.ROOT)) {
            val at = Regex("(?m)^DTSTART[^:\\r\\n]*:(\\d{4})(\\d{2})(\\d{2})(?:T(\\d{2})(\\d{2})\\d{2}(Z)?)?", RegexOption.IGNORE_CASE).find(code)?.groupValues ?: return null
            val time = time(at[1].toInt(), at[2].toInt(), at[3].toInt(), at[4].toIntOrNull() ?: 9, at[5].toIntOrNull() ?: 0, if (at[6].isEmpty()) TimeZone.getDefault() else TimeZone.getTimeZone("UTC")) ?: return null
            return Found(Found.Kind.EVENT, time.toString(), clean(field(code, "SUMMARY")), clean(field(code, "LOCATION")), whole)
        }
        for (i in lines.indices) {
            val day = day(lines[i].text, now) ?: continue
            // the hour stands in the same line or right next to it
            for (near in intArrayOf(i, i + 1, i - 1, i + 2)) {
                val line = lines.getOrNull(near) ?: continue
                val (hour, minute) = clock(line.text) ?: continue
                val time = time(day[0], day[1], day[2], hour, minute, TimeZone.getDefault()) ?: continue
                // what is over is of no use in a calendar
                if (time < now) return null
                val title = lines.filter { it !== line && it !== lines[i] && it.text.count(Char::isLetter) > 2 }.maxByOrNull { it.place.height() }?.text?.trim().orEmpty()
                return Found(Found.Kind.EVENT, time.toString(), title.take(200), "", android.graphics.RectF(lines[i].place).apply { union(line.place) })
            }
        }
        return null
    }

    private fun day(text: String, now: Long): IntArray? {
        STANDARD.find(text)?.groupValues?.let { return intArrayOf(it[1].toInt(), it[2].toInt(), it[3].toInt()) }
        NUMBERS.find(text)?.groupValues?.let {
            val a = it[1].toInt()
            val b = it[3].toInt()
            // with slashes the month comes first only where people write so
            val american = b > 12 || it[2] == "/" && a <= 12 && Locale.getDefault().country == "US"
            return if (american) intArrayOf(it[4].toInt(), a, b) else intArrayOf(it[4].toInt(), b, a)
        }
        val at = DAY_MONTH.find(text)?.groupValues?.let { Triple(it[2], it[1], it[3]) } ?: MONTH_DAY.find(text)?.groupValues?.let { Triple(it[1], it[2], it[3]) } ?: return null
        val month = MONTHS.split('|').indexOf(at.first.lowercase(Locale.ROOT)) + 1
        val day = at.second.toInt()
        at.third.toIntOrNull()?.let { return intArrayOf(it, month, day) }
        // without a year it is the nearest one
        val today = Calendar.getInstance().apply { timeInMillis = now }
        val passed = month < today.get(Calendar.MONTH) + 1 || month == today.get(Calendar.MONTH) + 1 && day < today.get(Calendar.DAY_OF_MONTH)
        return intArrayOf(today.get(Calendar.YEAR) + if (passed) 1 else 0, month, day)
    }

    private fun clock(text: String): Pair<Int, Int>? {
        CLOCK.find(text)?.groupValues?.let { return half(it[1].toInt(), it[3])?.let { hour -> hour to it[2].toInt() } }
        HOUR.find(text)?.groupValues?.let { return half(it[1].toInt(), it[2])?.let { hour -> hour to 0 } }
        return null
    }

    private fun half(hour: Int, mark: String): Int? = when {
        mark.isEmpty() -> hour
        hour !in 1..12 -> null
        mark.startsWith("p", true) -> hour % 12 + 12
        else -> hour % 12
    }

    fun time(year: Int, month: Int, day: Int, hour: Int, minute: Int, zone: TimeZone): Long? = try {
        if (year !in 1970..2200) null else GregorianCalendar(zone).run {
            isLenient = false
            clear()
            set(year, month - 1, day, hour, minute)
            timeInMillis
        }
    } catch (_: IllegalArgumentException) {
        null
    }

    // numbers with a check in them

    private fun parcel(lines: List<Line>): Found? {
        for (line in lines) PARCEL.find(line.text)?.let { if (isParcel(it.value.replace(" ", ""))) return Found(Found.Kind.PARCEL, it.value.replace(" ", ""), place = line.place) }
        return null
    }

    /** The numbers of the world's post: the ninth digit is counted from the eight before it. */
    fun isParcel(number: String): Boolean {
        if (!Regex("[A-Z]{2}\\d{9}[A-Z]{2}").matches(number)) return false
        val sum = intArrayOf(8, 6, 4, 2, 3, 5, 9, 7).withIndex().sumOf { (i, by) -> (number[2 + i] - '0') * by }
        val check = 11 - sum % 11
        return number[10] - '0' == if (check == 10) 0 else if (check == 11) 5 else check
    }

    private fun coin(lines: List<Line>, code: String?, whole: android.graphics.RectF): Found? {
        code?.let { COIN.find(it) }?.let { at -> coinOf(at.value)?.let { return Found(Found.Kind.COIN, at.value, it, place = whole) } }
        for (line in lines) COIN.find(line.text.replace(" ", ""))?.let { at ->
            // letters read wrong in an Ethereum address cannot be noticed, so it is taken from codes only
            if (!at.value.startsWith("0x")) coinOf(at.value)?.let { return Found(Found.Kind.COIN, at.value, it, place = line.place) }
        }
        return null
    }

    /** The name of the money that the address is for, or null when it is not a right one. */
    fun coinOf(address: String): String? {
        if (Regex("0x[0-9a-fA-F]{40}").matches(address)) return "Ethereum"
        if (!COIN.matches(address)) return null
        var number = BigInteger.ZERO
        for (c in address) number = number * BigInteger.valueOf(58) + BigInteger.valueOf("123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz".indexOf(c).toLong())
        val bytes = number.toByteArray().dropWhile { it == 0.toByte() }.toByteArray()
        if (bytes.size > 25) return null
        val all = ByteArray(25 - bytes.size) + bytes
        val sha = MessageDigest.getInstance("SHA-256")
        val sum = sha.digest(sha.digest(all.copyOf(21)))
        if ((0..3).any { sum[it] != all[21 + it] }) return null
        return when (all[0].toInt()) {
            0, 5 -> "Bitcoin"
            0x41 -> "TRON"
            else -> null
        }
    }

    private fun promo(lines: List<Line>): Found? {
        for (i in lines.indices) {
            PROMO.find(lines[i].text)?.let { at -> if (at.groupValues[1].isCode()) return Found(Found.Kind.CODE, at.groupValues[1], place = lines[i].place) }
            val next = lines.getOrNull(i + 1) ?: continue
            if (Regex("(?:your\\s+)?(?:promo\\s*code|promocode|coupon(?:\\s*code)?|discount\\s*code|промокод)\\s*:?", RegexOption.IGNORE_CASE).matches(lines[i].text.trim()) && next.text.trim().isCode())
                return Found(Found.Kind.CODE, next.text.trim(), place = android.graphics.RectF(lines[i].place).apply { union(next.place) })
        }
        return null
    }

    private fun String.isCode() = length in 4..24 && all { it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_' }

    private fun bill(lines: List<Line>): Found? {
        for (line in lines.asReversed()) {
            val after = TOTAL.find(line.text)?.groupValues?.get(1) ?: continue
            // the sum may stand at the other side of the same row
            val sum = MONEY.find(after) ?: lines.firstOrNull { it !== line && kotlin.math.abs(it.place.centerY() - line.place.centerY()) < line.place.height() * .6f && MONEY.containsMatchIn(it.text) }?.let { MONEY.find(it.text) } ?: continue
            return Found(Found.Kind.BILL, sum.value.trim(), place = line.place)
        }
        return null
    }

    fun product(code: String?): Found? = code?.takeIf { it.length in 8..13 && it.all(Char::isDigit) }?.let { Found(Found.Kind.PRODUCT, it, place = android.graphics.RectF(0f, 0f, 1f, 1f)) }

    /** Everything that could be read, when there is enough of it. */
    fun words(lines: List<Line>): Found? {
        val text = lines.joinToString("\n") { it.text.trim() }.trim()
        if (text.count(Char::isLetterOrDigit) < 6) return null
        return Found(Found.Kind.TEXT, text.take(4000), place = android.graphics.RectF(lines[0].place).apply { lines.forEach { union(it.place) } })
    }
}
