/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import org.json.JSONArray
import org.json.JSONObject
import org.ngram.admin.ReadyBadge
import org.telegram.tgnet.TLRPC

/** How one person, channel or group looks: from the board of the author, or from what the person has chosen. */
class Look(val values: Map<Perk, Value>, val medals: List<Medal> = emptyList(), val photo: TLRPC.Message? = null) {
    class Value(val text: String, val until: Long = 0) {
        override fun equals(other: Any?) = other is Value && other.text == text && other.until == until
        override fun hashCode() = text.hashCode()
    }

    class Medal(val id: String, val sign: Long, val metal: Palette, val text: String?, val about: String?, val at: Long, val until: Long) {
        val name: String get() = text ?: ReadyBadge.of(sign)?.words.orEmpty()

        fun drawable() = ReadyBadge.of(sign)?.drawable(metal)
    }

    operator fun get(perk: Perk): String? = values[perk]?.text

    val empty get() = values.isEmpty() && medals.isEmpty() && photo == null

    /** Who has written it, when it is about a channel, a group or a bot. */
    var by = 0L
        private set

    internal fun with(photo: TLRPC.Message?, by: Long) = Look(values, medals, photo).also { it.by = by }

    fun alive(now: Long) = Look(values.filterValues { it.until == 0L || it.until > now }, medals.filter { it.until == 0L || it.until > now }, photo)

    /** The moments when something ends. */
    val ends: List<Long> get() = values.values.map { it.until } + medals.map { it.until }

    fun write() = JSONObject().also { all ->
        for ((perk, value) in values) all.put(perk.key, if (value.until == 0L) value.text else JSONObject().put("v", value.text).put("until", value.until))
        if (medals.isNotEmpty()) all.put("medals", JSONArray(medals.map(::write)))
    }

    companion object {
        const val MOST_MEDALS = 60

        fun write(medal: Medal) = JSONObject().put("id", medal.id).put("sign", medal.sign.toString()).put("metal", medal.metal.name).put("at", medal.at).apply {
            if (!medal.text.isNullOrBlank()) put("text", medal.text)
            if (!medal.about.isNullOrBlank()) put("about", medal.about)
            if (medal.until > 0) put("until", medal.until)
        }

        /** Comes from the network, so everything is cut to a length and what is not known is left out. */
        fun parse(all: JSONObject, photo: TLRPC.Message? = null): Look {
            val values = HashMap<Perk, Value>()
            for (key in all.keys()) {
                val perk = Perk.of(key) ?: continue
                val one = all.opt(key)
                val text = (if (one is JSONObject) one.optString("v") else one?.toString()).orEmpty().trim()
                if (text.isEmpty()) continue
                values[perk] = Value(if (perk.longest > 0) text.take(perk.longest) else text.take(80), (one as? JSONObject)?.optLong("until") ?: 0)
            }
            val list = all.optJSONArray("medals")
            val medals = if (list == null) emptyList() else (0 until minOf(list.length(), MOST_MEDALS)).mapNotNull { list.optJSONObject(it) }.mapNotNull { one ->
                val sign = one.optString("sign").toLongOrNull()?.takeIf { ReadyBadge.of(it) != null } ?: return@mapNotNull null
                Medal(
                    one.optString("id").ifEmpty { return@mapNotNull null }, sign, Palette.of(one.optString("metal")) ?: Palette.GOLD, one.optString("text").trim().take(80).ifEmpty { null },
                    one.optString("about").trim().take(300).ifEmpty { null }, one.optLong("at"), one.optLong("until"),
                )
            }
            return Look(values, medals, photo)
        }

        fun parse(text: String): Look = try {
            parse(JSONObject(text))
        } catch (_: org.json.JSONException) {
            Look(emptyMap())
        }
    }
}
