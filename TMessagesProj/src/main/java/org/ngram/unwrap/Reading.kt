/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.unwrap

import android.graphics.RectF
import android.util.Base64

/** A line of text on a picture; the place is a share of the picture's sides. */
class Line(val text: String, val place: RectF)

/** Something useful on a picture. What the texts are depends on the kind. */
class Found(val kind: Kind, val first: String, val second: String = "", val third: String = "", val place: RectF = RectF()) {

    /** What is [shown] gets a badge on the photo by itself; the rest is found only when the person asks. */
    enum class Kind(val shown: Boolean = true) {
        /** The name of the channel, the number of the post; or the title of the channel, nothing, words from the post. */
        POST,

        /** The address, how much is asked for. */
        TON,

        /** The name, the password, how it is protected. */
        WIFI,

        /** The number with a plus, the name above it. */
        PHONE,

        /** The address or "latitude,longitude", the name. */
        PLACE,

        /** The address of a page. */
        LINK,

        /** The name of somebody or something in Telegram. */
        PROFILE,

        /** The address. */
        MAIL,

        /** When it begins in milliseconds, what it is, where. */
        EVENT,

        /** The number of a parcel. */
        PARCEL,

        /** The address of a wallet, the name of its money. */
        COIN,

        /** The promo code. */
        CODE,

        /** The sum. */
        BILL(false),

        /** The digits of the barcode. */
        PRODUCT(false),

        /** All that could be read. */
        TEXT(false)
    }
}

/** Finds what can be used in what has been read; the rarer kinds are in [More]. */
object Reading {

    private val POST = Regex("""(?:t|telegram)\.me/(?:s/)?([A-Za-z]\w{3,31})/(\d{1,9})""", RegexOption.IGNORE_CASE)
    private val READERS = Regex("""^[\d.,\s]+[KMКМ]?\s*(subscribers?|подписчик\w*|підписник\w*)\b.*""", RegexOption.IGNORE_CASE)
    private val TON = Regex("""(?<![\w-])[EUk0][Qf][\w+/-]{46}(?![\w-])""")
    private val NETWORK = Regex("""^\s*(?:wi-?fi(?:\s*(?:name|network|ssid))?|network(?:\s*name)?|ssid|login|сеть|имя сети|мережа)\s*[:=-]\s*(.*)$""", RegexOption.IGNORE_CASE)
    private val PASSWORD = Regex("""^\s*(?:(?:wi-?fi\s*)?pass(?:word|code)?|pw|пароль)\s*[:=-]\s*(.*)$""", RegexOption.IGNORE_CASE)
    private val WORD_WIFI = Regex("""wi-?fi|ssid|network|сеть|мереж""", RegexOption.IGNORE_CASE)
    private val PHONE = Regex("""(?<![\w+])\+\d[\d\s().\-]{7,18}\d(?!\w)""")
    private val LABEL_NETWORK = Regex("""^\s*(?:wi-?fi\s*(?:name|network)|network(?:\s*name)?|ssid|сеть|имя сети|мережа|назва мережі)\s*$""", RegexOption.IGNORE_CASE)
    private val LABEL_PASSWORD = Regex("""^\s*(?:(?:wi-?fi\s*)?pass(?:word|code)|пароль)\s*$""", RegexOption.IGNORE_CASE)
    private val LINK = Regex("""https?://[^\s/?#@]+\.[^\s@]{2,}""", RegexOption.IGNORE_CASE)
    private val WRITTEN = Regex("""(?<!\S)https?://[^\s@]{4,}""", RegexOption.IGNORE_CASE)
    private val AMOUNT = Regex("""(?<![\d.,])(\d{1,9}(?:[.,]\d{1,9})?)\s*TON(?![A-Za-z])""", RegexOption.IGNORE_CASE)
    private val POINT = Regex("""(?<![\d.])(-?\d{1,2}\.\d{4,8})\s*[,;]\s*(-?\d{1,3}\.\d{4,8})(?![\d.])""")
    private val STREET = Regex(
        """\b\d{1,5}[A-Za-z]?,?\s+(?:[\p{L}\d'.-]+\s+){0,4}(?:street|st|avenue|ave|road|rd|boulevard|blvd|lane|ln|drive|dr|square|sq|court|ct|highway|hwy|parkway|pkwy|terrace|way|quay)\b""" +
            """|\b(?:rue|avenue|boulevard|via|viale|piazza|corso|calle|avenida|plaza|paseo|rua|praça|ulica|ul\.)\s+(?:[\p{L}'.-]+\s*){1,5},?\s*\d{1,4}\b""" +
            """|\b[\p{L}-]*(?:stra(?:ß|ss)e|str\.|platz|allee|gasse|straat|weg)\s+\d{1,4}[a-z]?\b""", RegexOption.IGNORE_CASE
    )

    fun find(lines: List<Line>, code: String?, codePlace: RectF?): Found? = all(lines, code, codePlace).firstOrNull { it.kind.shown }

    /** All that is there, the most useful first. */
    fun all(lines: List<Line>, code: String?, codePlace: RectF?, product: String? = null, now: Long = System.currentTimeMillis()): List<Found> {
        val whole = codePlace ?: RectF(0f, 0f, 1f, 1f)
        val found = listOfNotNull(post(lines, code, whole), ton(lines, code, whole), wifi(lines, code, whole), More.contact(code, whole) ?: phone(lines, code, whole)) +
            More.all(lines, code, whole, now) + listOfNotNull(place(lines, code, whole), link(lines, code, whole), More.product(product), More.words(lines))
        // the link of what has been understood is not worth a second line
        return found.filter { one -> one.kind != Found.Kind.LINK || found.none { it.kind == Found.Kind.POST || it.kind == Found.Kind.PROFILE || it.kind == Found.Kind.PLACE && it.place == one.place } }
    }

    private fun link(lines: List<Line>, code: String?, whole: RectF): Found? {
        code?.trim()?.let { if (isLink(it)) return Found(Found.Kind.LINK, it, place = whole) }
        for (line in lines) WRITTEN.find(line.text)?.let { at -> at.value.trimEnd('.', ',', ')', ';').let { if (isLink(it)) return Found(Found.Kind.LINK, it, place = line.place) } }
        return null
    }

    fun isLink(text: String) = text.length in 10..2000 && LINK.matches(text)

    /** "send 3 TON": how much is asked for in the words under the picture. */
    fun amount(text: CharSequence?): String = text?.let(AMOUNT::find)?.groupValues?.get(1)?.replace(',', '.').orEmpty()

    /** A wallet writes the amount into its code in billionths. */
    private fun billionths(code: String): String {
        val all = Regex("[?&]amount=(\\d{1,18})(?!\\d)").find(code)?.groupValues?.get(1)?.toLongOrNull() ?: return ""
        return if (all <= 0) "" else java.math.BigDecimal.valueOf(all, 9).stripTrailingZeros().toPlainString()
    }

    private fun post(lines: List<Line>, code: String?, whole: RectF): Found? {
        code?.let { POST.find(it) }?.let { return Found(Found.Kind.POST, it.groupValues[1], it.groupValues[2], place = whole) }
        for (line in lines) POST.find(line.text.replace(" ", ""))?.let { if (it.groupValues[1] != "c") return Found(Found.Kind.POST, it.groupValues[1], it.groupValues[2], place = line.place) }
        // the top of a channel: the title with the number of the readers under it
        val under = lines.firstOrNull { it.place.top < .3f && READERS.matches(it.text.trim()) } ?: return null
        val title = lines.filter { it.place.bottom <= under.place.top + .01f && it.place.top > under.place.top - .08f }.maxByOrNull { it.place.top } ?: return null
        val words = lines.filter { it.place.top > under.place.bottom + .02f && it.text.count(Char::isLetter) > 12 }.maxByOrNull { it.text.length } ?: return null
        return Found(Found.Kind.POST, title.text.trim(), "", words.text.trim(), words.place)
    }

    private fun ton(lines: List<Line>, code: String?, whole: RectF): Found? {
        code?.let { TON.find(it) }?.let { if (isTon(it.value)) return Found(Found.Kind.TON, it.value, billionths(code), place = whole) }
        // a long address is often shown in two or three lines
        for (i in lines.indices) {
            var text = ""
            val place = RectF(lines[i].place)
            for (next in i until minOf(lines.size, i + 4)) {
                text += lines[next].text.replace(" ", "")
                place.union(lines[next].place)
                TON.find(text)?.let { if (isTon(it.value)) return Found(Found.Kind.TON, it.value, place = place) }
                if (text.length > 120) break
            }
        }
        return null
    }

    /** The last two bytes are a checksum: an address that was read wrong is never shown. */
    fun isTon(address: String): Boolean {
        val bytes = try {
            Base64.decode(address.replace('+', '-').replace('/', '_'), Base64.URL_SAFE)
        } catch (e: IllegalArgumentException) {
            return false
        }
        if (bytes.size != 36 || (bytes[0].toInt() and 0x3f) != 0x11 || bytes[1].toInt() != 0 && bytes[1].toInt() != -1) return false
        var sum = 0
        for (i in 0 until 34) {
            sum = sum xor ((bytes[i].toInt() and 0xff) shl 8)
            repeat(8) { sum = if (sum and 0x8000 != 0) (sum shl 1 xor 0x1021) and 0xffff else sum shl 1 and 0xffff }
        }
        return sum == ((bytes[34].toInt() and 0xff) shl 8 or (bytes[35].toInt() and 0xff))
    }

    private fun wifi(lines: List<Line>, code: String?, whole: RectF): Found? {
        if (code != null && code.startsWith("WIFI:", true)) {
            val parts = parts(code.substring(5))
            val name = parts["S"].orEmpty()
            if (name.isNotEmpty()) return Found(Found.Kind.WIFI, name, parts["P"].orEmpty(), parts["T"].orEmpty().uppercase(), whole)
        }
        if (lines.none { WORD_WIFI.containsMatchIn(it.text) }) return null
        fun value(rule: Regex, label: Regex): Pair<String, RectF>? {
            // on a card the word often stands alone, with what it names below it and a dash between them
            for (i in lines.indices) if (label.matches(lines[i].text)) {
                val next = lines.drop(i + 1).firstOrNull { it.text.count(Char::isLetterOrDigit) > 1 && it.place.top > lines[i].place.top + .004f } ?: continue
                if (LABEL_NETWORK.matches(next.text) || LABEL_PASSWORD.matches(next.text) || next.place.top - lines[i].place.bottom > .12f) continue
                return next.text.trim() to RectF(lines[i].place).apply { union(next.place) }
            }
            for (i in lines.indices) {
                val at = rule.find(lines[i].text) ?: continue
                val here = at.groupValues[1].trim()
                if (here.isNotEmpty()) return here to lines[i].place
                val next = lines.getOrNull(i + 1) ?: continue
                if (!NETWORK.containsMatchIn(next.text) && !PASSWORD.containsMatchIn(next.text)) return next.text.trim() to RectF(lines[i].place).apply { union(next.place) }
            }
            return null
        }
        val name = value(NETWORK, LABEL_NETWORK) ?: return null
        val password = value(PASSWORD, LABEL_PASSWORD) ?: return null
        // a network's name has at most 32 characters, a password from 8 to 63
        if (name.first.length > 32 || password.first.length !in 8..63 || ' ' in password.first) return null
        return Found(Found.Kind.WIFI, name.first, password.first, "WPA", RectF(name.second).apply { union(password.second) })
    }

    /** T:WPA;S:name;P:password;; where a special character has a backslash before it. */
    private fun parts(text: String): Map<String, String> {
        val all = HashMap<String, String>()
        val now = StringBuilder()
        var key: String? = null
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '\\' && i + 1 < text.length -> now.append(text[++i])
                c == ':' && key == null -> {
                    key = now.toString().uppercase()
                    now.clear()
                }
                c == ';' -> {
                    key?.let { all[it] = now.toString() }
                    key = null
                    now.clear()
                }
                else -> now.append(c)
            }
            i++
        }
        key?.let { all[it] = now.toString() }
        return all
    }

    private fun phone(lines: List<Line>, code: String?, whole: RectF): Found? {
        if (code != null && code.startsWith("tel:", true)) digits(code)?.let { return Found(Found.Kind.PHONE, it, place = whole) }
        for (line in lines) PHONE.find(line.text)?.let { at -> digits(at.value)?.let { return Found(Found.Kind.PHONE, it, owner(lines, line), place = RectF(line.place)) } }
        return null
    }

    /** Whose number it is: the words right above it, in bigger letters. */
    private fun owner(lines: List<Line>, number: Line) = lines.filter {
        it !== number && it.place.bottom <= number.place.top + .01f && it.place.top > number.place.top - .12f && it.place.height() > number.place.height() * 1.1f &&
            it.text.length in 2..40 && it.text.count(Char::isLetter) > it.text.length / 2
    }.maxByOrNull { it.place.top }?.text?.trim().orEmpty()

    private fun digits(text: String) = text.filter(Char::isDigit).takeIf { it.length in 10..15 }?.let { "+$it" }

    private fun place(lines: List<Line>, code: String?, whole: RectF): Found? {
        val inCode = if (code != null && (code.startsWith("geo:", true) || "maps" in code)) POINT.find(code) else null
        inCode?.let { point(it) }?.let { return Found(Found.Kind.PLACE, it, place = whole) }
        for (line in lines) POINT.find(line.text)?.let { at -> point(at)?.let { return Found(Found.Kind.PLACE, it, place = line.place) } }
        for (i in lines.indices) {
            val line = lines[i]
            if (line.text.length > 90 || !STREET.containsMatchIn(line.text)) continue
            // the name is what stands above in bigger letters
            val height = line.place.height()
            val name = lines.filter { it !== line && it.place.bottom <= line.place.top + .01f && it.place.top > line.place.top - .22f && it.place.height() > height * 1.15f && it.text.count(Char::isLetter) > 2 }.maxByOrNull { it.place.height() }
            // the address may go on in the next line
            val more = lines.getOrNull(i + 1)?.takeIf { line.text.trimEnd().endsWith(",") && it.text.length < 60 }
            val place = RectF(line.place)
            name?.let { place.union(it.place) }
            more?.let { place.union(it.place) }
            return Found(Found.Kind.PLACE, line.text.trim() + (more?.let { " " + it.text.trim() } ?: ""), name?.text?.trim().orEmpty(), place = place)
        }
        return null
    }

    private fun point(at: MatchResult): String? {
        val a = at.groupValues[1].toDouble()
        val b = at.groupValues[2].toDouble()
        return if (a in -90.0..90.0 && b in -180.0..180.0) "$a,$b" else null
    }
}
