/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.content.Context
import org.ngram.core.NgramCore
import org.json.JSONArray
import org.json.JSONObject
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.Utilities
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * What the user likes, learned from what they watch in the clips. All of it stays on this phone: nothing is sent to anyone.
 * Used on the main thread.
 */
class Taste private constructor(account: Int) {

    private class Word(val sample: String, var score: Float)

    private val preferences = ApplicationLoader.applicationContext.getSharedPreferences("ngram_taste$account", Context.MODE_PRIVATE)
    private val channels = HashMap<Long, Float>()
    private val words = HashMap<String, Word>()
    private val seen = LinkedHashSet<Long>()

    /** The sum of the verdicts and how many there were. */
    private val topics = HashMap<ClipsTopic, FloatArray>()

    /** How the clips about each topic were received in the last minutes: this fades with every next clip and is not kept. */
    private val moods = HashMap<ClipsTopic, Float>()

    /** When a clip of each channel was last on the screen, in milliseconds: every channel gets its turn. */
    private val turns = HashMap<Long, Long>()

    /** How many times in a row the clips of a channel were left at once. */
    private val skips = HashMap<Long, Int>()

    /** After three of them the channel does not come for three days, after five for two weeks: then it may have changed. */
    fun resting(channel: Long): Boolean {
        val times = skips[channel] ?: return false
        return times >= 3 && System.currentTimeMillis() - (turns[channel] ?: 0) < (if (times >= 5) 14 else 3) * 86_400_000L
    }

    /** From 0, just been, to 1: not seen for three days or never. */
    fun waited(channel: Long) = turns[channel]?.let { ((System.currentTimeMillis() - it) / 259_200_000f).coerceIn(0f, 1f) } ?: 1f

    /** How much the user likes short, middling and long clips, and the languages of the captions. */
    private val lengths = FloatArray(LENGTHS.size + 1)
    private val languages = HashMap<String, Float>()

    /** The part of a clip that this user watches as a rule. */
    private var usual = .5f

    /** Grows with everything learned. */
    var changes = 0
        private set
    private var saving = false

    init {
        try {
            val saved = JSONObject(preferences.getString("taste", null) ?: "{}")
            val days = (System.currentTimeMillis() - saved.optLong("time")).coerceAtLeast(0) / 86_400_000f
            // what was watched long ago means less and less: half in two months
            val left = .5f.pow(days / 60f)
            saved.optJSONObject("channels")?.let { all -> all.keys().forEach { channels[it.toLong()] = all.getDouble(it).toFloat() * left } }
            saved.optJSONObject("words")?.let { all ->
                all.keys().forEach { key ->
                    val word = all.getJSONArray(key)
                    words[key] = Word(word.getString(0), word.getDouble(1).toFloat() * left)
                }
            }
            usual = saved.optDouble("usual", .5).toFloat()
            saved.optJSONObject("topics")?.let { all ->
                for (topic in ClipsTopic.entries) all.optJSONArray(topic.name)?.let { topics[topic] = floatArrayOf(it.getDouble(0).toFloat() * left, it.getDouble(1).toFloat() * left) }
            }
            saved.optJSONArray("lengths")?.let { all -> for (i in lengths.indices) lengths[i] = all.optDouble(i, 0.0).toFloat() }
            saved.optJSONObject("languages")?.let { all -> all.keys().forEach { languages[it] = all.getDouble(it).toFloat() } }
            saved.optJSONObject("skips")?.let { all -> all.keys().forEach { skips[it.toLong()] = all.getInt(it) } }
            saved.optJSONObject("turns")?.let { all -> all.keys().forEach { turns[it.toLong()] = all.getLong(it) } }
            saved.optJSONArray("seen")?.let { all -> for (i in 0 until all.length()) seen.add(all.getLong(i)) }
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }

    fun channel(id: Long) = channels[id] ?: 0f

    /** Everything that has been learned, for the screen where it can be corrected. */
    val allChannels: Map<Long, Float> get() = channels
    val allTopics: Map<ClipsTopic, Float> get() = topics.keys.associateWith(::topic)

    /** The user says themselves whether they want more or less about this. */
    fun prefer(topic: ClipsTopic, more: Boolean) {
        val all = topics.getOrPut(topic) { FloatArray(2) }
        all[0] += (if (more) .5f else -.6f) * (all[1] + 3)
        moods[topic] = if (more) .5f else -.7f
        changes++
        save()
    }

    fun preferChannel(id: Long, more: Boolean) {
        channels[id] = liking(channels[id] ?: 0f, if (more) 1.5f else -1.5f)
        if (more) skips.remove(id)
        changes++
        save()
    }

    fun preferWord(sample: String, more: Boolean) {
        words.values.firstOrNull { it.sample == sample }?.let { it.score = liking(it.score, if (more) 1f else -1f) }
        changes++
        save()
    }

    fun forgetTopic(topic: ClipsTopic) {
        topics.remove(topic)
        moods.remove(topic)
        changes++
        save()
    }

    fun forgetWord(sample: String) {
        words.entries.removeAll { it.value.sample == sample }
        changes++
        save()
    }

    /** What was liked a minute ago does not matter any more; the rest stays. */
    fun forgetMood() {
        moods.clear()
        changes++
    }

    /** From -1 to 1, like the two below. */
    fun mood(topic: ClipsTopic?) = moods[topic] ?: 0f

    fun length(clip: Clip) = lengths[lengthOf(clip)]

    fun language(clip: Clip) = clip.language?.let { languages[it] } ?: 0f

    private fun lengthOf(clip: Clip) = clip.seconds.let { long -> LENGTHS.indexOfFirst { long <= it }.let { if (it < 0) LENGTHS.size else it } }

    /** How many posts have come since the start, and in how many of them each word was. */
    private val counts = HashMap<String, Int>()
    private var posts = 0

    fun met(clips: List<Clip>) {
        for (clip in clips) {
            posts++
            for (stem in clip.stems) counts[stem] = (counts[stem] ?: 0) + 1
        }
        // a long session: the old posts count half
        if (counts.size > 20_000) {
            posts /= 2
            counts.entries.removeAll { it.value < 2 }
            counts.entries.forEach { it.setValue(it.value / 2) }
        }
    }

    /** A word that is in every eighth post says nothing about any of them. A tag does. */
    private fun common(stem: String) = posts >= 60 && stem[0] != '#' && (counts[stem] ?: 0) * 8 > posts

    /** Of everything the [clip] is about: the main topic counts twice as much as the others. */
    fun topics(clip: Clip): Float {
        val all = clip.topics
        if (all.isEmpty()) return 0f
        return (2 * topic(all[0]) + all.drop(1).sumOf { topic(it).toDouble() }.toFloat()) / (all.size + 1)
    }

    fun mood(clip: Clip) = clip.topics.map(::mood).maxByOrNull { kotlin.math.abs(it) } ?: 0f

    fun topic(topic: ClipsTopic?) = topics[topic]?.let { (score, tries) -> 4 * score / (tries + 3) } ?: 0f

    /** What to look for next: what the user likes, and from time to time what is not known yet. */
    fun order(all: List<ClipsTopic>, explore: Float): List<ClipsTopic> =
        NgramCore.pickTopics(FloatArray(all.size) { topics[all[it]]?.get(0) ?: 0f }, FloatArray(all.size) { topics[all[it]]?.get(1) ?: 0f }, explore, System.nanoTime()).map { all[it] }

    fun bestTopics() = topics.filter { (topic, value) -> value[0] > .5f && topic(topic) > .5f }.keys.sortedByDescending(::topic)

    /** How much the user likes what the text of the [clip] is about. */
    fun text(clip: Clip): Float {
        if (words.isEmpty()) return 0f
        val found = clip.stems.mapNotNull { stem -> words[stem]?.takeIf { !common(stem) }?.score }
        return if (found.isEmpty()) 0f else found.sum() / sqrt(found.size.toFloat())
    }

    fun wasSeen(clip: Clip) = key(clip) in seen || clip.file.let { it != 0L && it in seen }

    fun markSeen(clip: Clip) {
        if (ClipsConfig.incognito) return
        turns[clip.channel] = System.currentTimeMillis()
        val new = seen.add(key(clip))
        if (!(clip.file.let { it != 0L && seen.add(it) } || new)) return
        while (seen.size > MAX_SEEN) seen.iterator().let { it.next(); it.remove() }
        save()
    }

    /** [amount] above zero is liking, below zero is dislike. [asked]: the user has said so in the menu. */
    fun learn(clip: Clip, amount: Float, asked: Boolean = false) {
        if (amount == 0f || ClipsConfig.incognito && !asked) return
        changes++
        if (amount > 0) skips.remove(clip.channel)
        // what is only thought about the channel says half as much as what the clip itself has told
        val sure = if (clip.guessed) amount / 2 else amount
        clip.topics.forEachIndexed { i, topic -> topics.getOrPut(topic) { FloatArray(2) }[0] += if (i == 0) sure else sure / 2 }
        channels[clip.channel] = liking(channels[clip.channel] ?: 0f, amount)
        val stems = stems(clip.text ?: clip.speech)
        // a long text says less with each of its words
        val each = amount / sqrt(stems.size.coerceAtLeast(1).toFloat())
        for ((stem, sample) in stems) words.getOrPut(stem) { Word(sample, 0f) }.let { it.score = liking(it.score, each) }
        trim()
        save()
    }

    /** The user has left the clip after [watched] milliseconds; [length] is zero for a photo. */
    fun watched(clip: Clip, watched: Long, length: Long): Float {
        if (ClipsConfig.incognito) return 0f
        val amount = NgramCore.verdict(watched.toFloat(), length.toFloat(), usual)
        if (amount <= -.4f) {
            skips[clip.channel] = (skips[clip.channel] ?: 0) + 1
            turns[clip.channel] = System.currentTimeMillis()
        } else if (amount > 0) skips.remove(clip.channel)
        moods.entries.forEach { it.setValue(it.value * FADE) }
        clip.topics.forEachIndexed { i, topic -> moods[topic] = ((moods[topic] ?: 0f) + (if (i == 0) .7f else .35f) * amount).coerceIn(-1f, 1f) }
        lengthOf(clip).let { lengths[it] = fit(lengths[it], amount) }
        clip.language?.let { languages[it] = fit(languages[it] ?: 0f, amount) }
        usual = NgramCore.usual(usual, watched.toFloat(), length.toFloat())
        // about the last twenty clips of a topic count
        clip.topics.forEachIndexed { i, topic ->
            val all = topics.getOrPut(topic) { FloatArray(2) }
            all[0] *= KEPT
            all[1] = all[1] * KEPT + if (i == 0) 1f else .5f
        }
        learn(clip, amount)
        return amount
    }

    /** What goes against the old liking weighs more than what confirms it: tastes change. See taste.rs. */
    private fun liking(before: Float, amount: Float) = (before + if (amount * before < 0) 2 * amount else amount).coerceIn(-LIMIT, LIMIT)

    /** The average of the verdicts, where the last ones count more; the same as in taste.rs. */
    private fun fit(before: Float, verdict: Float) = (before + .05f * (2 * verdict.coerceIn(-.5f, .5f) - before)).coerceIn(-1f, 1f)

    fun forgetChannel(id: Long) {
        channels.remove(id)
        changes++
        save()
    }

    fun bestChannels(count: Int) = channels.entries.filter { it.value > .5f }.sortedByDescending { it.value }.take(count).map { it.key }

    /** Words with a score of the wanted sign, the strongest first. */
    fun topWords(liked: Boolean, count: Int) = words.filterKeys { !common(it) && it !in COMMON }.values.filter { if (liked) it.score > .3f else it.score < -.3f }
        .sortedByDescending { if (liked) it.score else -it.score }.take(count).map { it.sample }

    fun reset() {
        channels.clear()
        words.clear()
        topics.clear()
        moods.clear()
        turns.clear()
        skips.clear()
        lengths.fill(0f)
        languages.clear()
        usual = .5f
        changes++
        seen.clear()
        preferences.edit().clear().apply()
    }

    private fun trim() {
        fun <K, V> cut(map: HashMap<K, V>, most: Int, weight: (V) -> Float) {
            if (map.size <= most + 100) return
            map.entries.sortedBy { weight(it.value) }.take(map.size - most).map { it.key }.forEach(map::remove)
        }
        cut(channels, 400) { kotlin.math.abs(it) }
        cut(words, 500) { kotlin.math.abs(it.score) }
        cut(turns, 500) { it.toFloat() }
        skips.keys.retainAll(turns.keys)
    }

    private fun save() {
        if (saving) return
        saving = true
        // one write for a series of changes
        org.telegram.messenger.AndroidUtilities.runOnUIThread({
            saving = false
            val channels = HashMap(channels)
            val words = words.mapValues { it.value.sample to it.value.score }
            val seen = seen.toLongArray()
            val topics = topics.mapValues { it.value.clone() }
            val turns = HashMap(turns)
            val skips = HashMap(skips)
            val usual = usual
            val lengths = lengths.clone()
            val languages = HashMap(languages)
            Utilities.globalQueue.postRunnable {
                try {
                    val all = JSONObject()
                    all.put("time", System.currentTimeMillis())
                    all.put("channels", JSONObject().apply { channels.forEach { (id, score) -> put(id.toString(), score.toDouble()) } })
                    all.put("words", JSONObject().apply { words.forEach { (stem, word) -> put(stem, JSONArray().put(word.first).put(word.second.toDouble())) } })
                    all.put("usual", usual.toDouble())
                    all.put("lengths", JSONArray().apply { lengths.forEach { put(it.toDouble()) } })
                    all.put("languages", JSONObject().apply { languages.forEach { (name, value) -> put(name, value.toDouble()) } })
                    all.put("topics", JSONObject().apply { topics.forEach { (topic, value) -> put(topic.name, JSONArray().put(value[0].toDouble()).put(value[1].toDouble())) } })
                    all.put("skips", JSONObject().apply { skips.forEach { (id, times) -> put(id.toString(), times) } })
                    all.put("turns", JSONObject().apply { turns.forEach { (id, time) -> put(id.toString(), time) } })
                    all.put("seen", JSONArray().apply { seen.forEach { put(it) } })
                    preferences.edit().putString("taste", all.toString()).apply()
                } catch (e: Exception) {
                    FileLog.e(e)
                }
            }
        }, 1500)
    }

    companion object {
        private const val LIMIT = 6f

        /** What is left of a mood after every next clip. */
        private const val FADE = .9f
        private const val KEPT = .95f

        /** Seconds at which the kinds of length end. */
        private val LENGTHS = floatArrayOf(20f, 60f, 180f)
        private const val MAX_SEEN = 6000
        private val NOT_LETTERS = Regex("[^\\p{L}\\p{N}_#]+")
        private val LINKS = Regex("(https?://|t\\.me/|@)\\S+")
        private val COMMON = setOf(
            "котор", "сегодн", "просто", "очень", "может", "только", "после", "тепер", "чтобы", "этого", "когда", "будет", "канал", "подпис", "также", "более", "потом", "минут", "минуты", "минута", "снова", "всегда", "самое", "самый", "самые", "самая", "такой", "такие", "такое", "такая", "которы", "поэтом", "почему", "вообще", "больше", "меньше", "сейчас", "можно", "нужно", "стоит", "вчера", "завтра", "первый", "первая", "первые", "никто", "ничего", "видео", "канале", "ссылка", "ссылке", "подроб", "новый", "новые", "новая", "новое",
            "about", "after", "every", "where", "these", "those", "other", "really", "should", "could", "because", "people", "first", "never", "always", "still", "while", "being", "потім", "завжди", "знову", "більше", "зараз", "можна", "треба", "також", "через", "перший", "новий", "нові", "there", "their", "which", "would", "today", "channe", "subscr", "video", "видео", "сьогод", "тільки", "відео",
        ).map { it.take(6) }.toSet()

        private val instances = HashMap<Int, Taste>()

        fun of(account: Int) = instances.getOrPut(account) { Taste(account) }

        /** The values on the phone have been replaced: they are read again. */
        fun reload(account: Int) {
            instances.remove(account)
        }

        private fun key(clip: Clip) = clip.channel * 4_294_967_311L + if (clip.group != 0L) clip.group else clip.id.toLong()

        /** The beginnings of the words, so that "машина" and "машины" are one; each with the word it was cut from. */
        fun stems(text: String?): Map<String, String> {
            if (text.isNullOrEmpty()) return emptyMap()
            val out = LinkedHashMap<String, String>()
            for (word in LINKS.replace(text.take(1500).lowercase(), " ").split(NOT_LETTERS)) {
                if (word.length < 5 || word[0].isDigit()) continue
                val stem = word.take(6)
                if (stem !in COMMON) out.putIfAbsent(stem, word)
                if (out.size >= 40) break
            }
            return out
        }
    }
}
