/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import org.json.JSONArray
import org.json.JSONObject

/**
 * What the author of Ngram has decided about the offers of people: which channels are recommended to everybody and what
 * channels and videos are about. It is an open file next to the list, and nobody who has offered something is named in it.
 *
 * [settled] tells when an offer was last decided about, in seconds: what has been sent before that needs no answer any more.
 */
internal class Decisions(
    val auto: Boolean = false, val channels: Map<String, One> = emptyMap(), val videos: Map<String, List<ClipsTopic>> = emptyMap(), val blocked: Set<String> = emptySet(), val settled: Map<String, Int> = emptyMap(),
) {
    /** [listed]: it goes into the feed of everybody. Otherwise only its topics have been put right. */
    class One(val name: String, val topics: List<ClipsTopic>, val languages: Set<String>, val listed: Boolean)

    /** The list as it is with the decisions: what has been accepted a minute ago does not wait until all is counted again. */
    fun over(all: List<Catalogue.Channel>): List<Catalogue.Channel> {
        if (channels.isEmpty() && blocked.isEmpty()) return all
        val met = all.mapTo(HashSet()) { it.key }
        return all.filter { it.key !in blocked }.map { old ->
            val one = channels[old.key]?.takeIf { it.topics != old.topics } ?: return@map old
            Catalogue.Channel(old.name, one.topics, one.languages.ifEmpty { old.languages }, old.score, old.near, old.since, emptyList(), old.hot)
        } + channels.filter { (key, one) -> one.listed && key !in met && key !in blocked }.map { (_, one) -> Catalogue.Channel(one.name, one.topics, one.languages) }
    }

    /** One answer to an offer. With [topics] it is accepted. */
    class Answer(val kind: Offer.Kind, val name: String, val post: Int, val topics: List<ClipsTopic>?, val languages: List<String> = emptyList())

    companion object {
        const val FILE = "decisions.json"
        private const val MOST = 4000
        private const val DAY = 86_400
        private val LANGUAGE = Regex("[a-z]{2,3}")

        private fun words(topics: List<ClipsTopic>) = topics.joinToString(" ") { it.name }

        private fun topics(text: String): List<ClipsTopic> = text.split(' ').mapNotNull(ClipsTopic::named).distinct().take(Picks.MOST_TOPICS)

        fun parse(text: String): Decisions {
            val all = JSONObject(text)
            val channels = HashMap<String, One>()
            all.optJSONObject("channels")?.let { some ->
                for (key in some.keys()) {
                    val one = some.optJSONObject(key) ?: continue
                    val name = one.optString("name")
                    val about = topics(one.optString("topics"))
                    if (about.isNotEmpty() && Picks.NAME.matches(name) && name.equals(key, true)) channels[key.lowercase()] = One(name, about, one.optString("languages").split(' ').filter(LANGUAGE::matches).toSet(), one.optBoolean("listed", true))
                }
            }
            val videos = HashMap<String, List<ClipsTopic>>()
            all.optJSONObject("videos")?.let { some -> for (key in some.keys()) topics(some.optString(key)).takeIf { it.isNotEmpty() }?.let { videos[key.lowercase()] = it } }
            val settled = HashMap<String, Int>()
            all.optJSONObject("settled")?.let { some -> for (key in some.keys()) settled[key] = some.optInt(key) }
            val blocked = all.optJSONArray("blocked").let { some -> if (some == null) emptySet() else (0 until some.length()).mapNotNull { some.opt(it) as? String }.mapTo(HashSet()) { it.lowercase() } }
            return Decisions(all.optBoolean("auto", false), channels, videos, blocked, settled)
        }

        private fun JSONObject.child(name: String) = optJSONObject(name) ?: JSONObject().also { put(name, it) }

        private fun JSONObject.trim(most: Int) {
            while (length() > most) remove(keys().next())
        }

        /** Writes the [answers] into the file. */
        fun write(file: JSONObject, answers: List<Answer>, now: Int) {
            file.put("v", 1)
            if (!file.has("auto")) file.put("auto", false)
            val channels = file.child("channels")
            val videos = file.child("videos")
            val settled = file.child("settled")
            val blocked = file.optJSONArray("blocked").let { some -> if (some == null) LinkedHashSet() else (0 until some.length()).mapTo(LinkedHashSet()) { some.optString(it) } }
            for (one in answers) {
                val key = one.name.lowercase()
                settled.put(Offer.key(one.kind, one.name, one.post), now)
                when (one.kind) {
                    Offer.Kind.BAD -> if (one.topics != null) {
                        blocked.add(key)
                        channels.remove(key)
                    }
                    Offer.Kind.VIDEO -> if (!one.topics.isNullOrEmpty()) videos.put("$key/${one.post}", words(one.topics))
                    else -> if (!one.topics.isNullOrEmpty()) {
                        val old = channels.optJSONObject(key)
                        val new = JSONObject().put("name", one.name).put("topics", words(one.topics))
                        val languages = one.languages.ifEmpty { old?.optString("languages").orEmpty().split(' ').filter { it.isNotEmpty() } }
                        if (languages.isNotEmpty()) new.put("languages", languages.joinToString(" "))
                        if (one.kind == Offer.Kind.TOPICS && old?.optBoolean("listed", true) != true) new.put("listed", false)
                        if (one.kind == Offer.Kind.CHANNEL) blocked.remove(key)
                        // the newest at the end: the oldest go when there are too many
                        channels.remove(key)
                        channels.put(key, new)
                    }
                }
            }
            file.put("blocked", JSONArray(blocked.toList().takeLast(MOST)))
            // the letters themselves have gone long ago
            settled.keys().asSequence().toList().filter { now - settled.optInt(it) > 90 * DAY }.forEach(settled::remove)
            channels.trim(MOST)
            videos.trim(MOST)
            settled.trim(MOST)
        }

        /** Takes back what was decided about a channel, or about a video when there is its number behind the name. */
        fun drop(file: JSONObject, name: String) {
            val key = name.lowercase()
            if ('/' in key) return file.child("videos").remove(key).let { }
            file.child("channels").remove(key)
            file.optJSONArray("blocked")?.let { some -> file.put("blocked", JSONArray((0 until some.length()).map { some.optString(it) }.filter { !it.equals(key, true) })) }
        }
    }
}
