/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.unwrap

import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.telegram.messenger.MessageObject
import org.telegram.tgnet.TLRPC

/**
 * What a card shows travels inside the message itself, in the link of an invisible first letter: only the people of that chat get it,
 * and nothing is kept anywhere else. Whatever comes is checked again before it is shown.
 */
internal class Carried(val kind: Found.Kind, val first: String, val second: String, val third: String, /** The words of the message were made from the card. */ val own: Boolean) {

    fun link(): String {
        var text = first
        while (true) {
            val data = JSONArray().put(kind.name).put(text).put(second).put(third).put(if (own) 1 else 0).toString().toByteArray()
            val link = PREFIX + Base64.encodeToString(data, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            if (link.length <= LONGEST || text.length < 40) return link
            text = text.dropLast(text.length / 8 + 1).trimEnd() + "…"
        }
    }

    companion object {
        const val MARK = "\u200B"
        private const val PREFIX = "https://github.com/Neizvestnyi22/Ngram#card="
        private const val LONGEST = 1800

        /** Asked for every message that is shown, so the first look has to be quick. */
        fun mark(message: MessageObject?): String? {
            val entity = message?.messageOwner?.entities?.firstOrNull() as? TLRPC.TL_messageEntityTextUrl ?: return null
            return entity.url?.takeIf { entity.offset == 0 && entity.length == 1 && it.length < 4096 && it.startsWith(PREFIX) }
        }

        fun of(link: String): Carried? = try {
            val all = JSONArray(String(Base64.decode(Uri.parse(link).encodedFragment!!.removePrefix("card="), Base64.URL_SAFE)))
            val kind = Found.Kind.valueOf(all.getString(0))
            fun part(i: Int) = all.getString(i).filter { it == '\n' || !it.isISOControl() && it !in '\u202A'..'\u202E' && it !in '\u2066'..'\u2069' }.take(if (i == 1) 4000 else 400)
            Carried(kind, part(1), part(2), part(3), all.optInt(4) == 1).takeIf { right(kind, it.first, it.second, it.third) }
        } catch (_: Exception) {
            null
        }

        /** Whether the texts are what the kind says: they may have come from anybody. */
        fun right(kind: Found.Kind, first: String, second: String, third: String): Boolean = first.isNotBlank() && when (kind) {
            Found.Kind.POST -> More.isName(first) && second.toIntOrNull()?.let { it > 0 } == true
            Found.Kind.PROFILE -> More.isName(first)
            Found.Kind.TON -> Regex("[\\w-]{48}").matches(first.replace('+', '-').replace('/', '_')) && Reading.isTon(first) && (second.isEmpty() || second.toBigDecimalOrNull()?.let { it.signum() > 0 } == true)
            Found.Kind.COIN -> More.coinOf(first) == second
            Found.Kind.WIFI -> first.length <= 32 && second.length <= 63 && third.length < 12
            Found.Kind.PHONE -> Regex("\\+\\d{7,15}").matches(first)
            Found.Kind.PLACE -> first.toDoubleOrNull()?.let { it in -90.0..90.0 } == true && second.toDoubleOrNull()?.let { it in -180.0..180.0 } == true
            Found.Kind.LINK -> Reading.isLink(first)
            Found.Kind.MAIL -> More.isMail(first)
            Found.Kind.EVENT -> first.toLongOrNull()?.let { it in 0..7_258_118_400_000L } == true
            Found.Kind.PARCEL -> More.isParcel(first)
            Found.Kind.PRODUCT -> first.length in 8..13 && first.all(Char::isDigit)
            Found.Kind.CODE, Found.Kind.BILL -> first.length <= 40
            Found.Kind.TEXT -> true
        }
    }
}
