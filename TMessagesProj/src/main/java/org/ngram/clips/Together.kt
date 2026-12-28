/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import org.ngram.core.Sealed
import org.ngram.guard.Reports
import org.ngram.look.Club
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * What all who have agreed to it like together. Once a day the phone sends a short sum, locked for the author of Ngram: which
 * public channels were watched and which were left, and the posts that were watched to the end. The phone of the author adds the
 * sums up and publishes only what [LEAST] people or more have in common; whose sum it was is kept nowhere.
 */
internal object Together {
    /** Fewer people than this would tell what one of them watches. */
    const val LEAST = 3
    private const val DAY = 86_400_000L
    private const val EVERY = DAY * 5 / 6
    private const val ENOUGH = 10
    private const val MOST_CHANNELS = 40
    private const val MOST_POSTS = 15
    private const val MOST_PEOPLE = 5000
    private const val MOST_BEST = 400
    private val LINE = Regex("[A-Za-z][A-Za-z0-9_]{3,31}( \\d{1,3} \\d{1,3}|/\\d{1,10})")
    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_together", Context.MODE_PRIVATE) }

    // on every phone, when the user has agreed

    /** [liking] is what watching has said about the post, see taste.rs. */
    fun note(name: String?, post: Int, liking: Float) {
        if (!ClipsConfig.together || ClipsConfig.incognito || name.isNullOrEmpty() || liking > -.3f && liking < .25f) return
        try {
            val all = JSONObject(store.getString("sum", null) ?: "{}")
            val channels = all.optJSONObject("c") ?: JSONObject().also { all.put("c", it) }
            val one = channels.optJSONArray(name) ?: JSONArray().put(0).put(0).also { channels.put(name, it) }
            val at = if (liking > 0) 0 else 1
            one.put(at, minOf(one.optInt(at) + 1, 999))
            if (liking >= .5f) (all.optJSONArray("p") ?: JSONArray().also { all.put("p", it) }).put("$name/$post")
            store.edit { putString("sum", all.toString()) }
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }

    /** What goes out now, or nothing when it is too early or too little. */
    private fun lines(): List<String> {
        val since = System.currentTimeMillis() - store.getLong("sent", 0)
        if (since in 0 until EVERY) return emptyList()
        val all = JSONObject(store.getString("sum", null) ?: return emptyList())
        val channels = all.optJSONObject("c")?.let { some -> some.keys().asSequence().map { it to some.getJSONArray(it) }.map { (name, one) -> Triple(name, one.optInt(0), one.optInt(1)) }.toList() }.orEmpty()
        if (channels.sumOf { it.second + it.third } < ENOUGH) return emptyList()
        val posts = all.optJSONArray("p").let { some -> if (some == null) emptyList() else (0 until some.length()).map { some.getString(it) } }
        return (channels.sortedByDescending { it.second + it.third }.take(MOST_CHANNELS).map { (name, good, bad) -> "$name $good $bad" } + posts.distinct().takeLast(MOST_POSTS)).filter(LINE::matches)
    }

    fun flush(account: Int) {
        if (!ClipsConfig.together || !Reports.there || !Club.joined(account)) return
        val out = try {
            lines()
        } catch (e: Exception) {
            FileLog.e(e)
            emptyList()
        }
        if (out.isEmpty()) return
        // a failure waits for the next day as well: a letter that has gone twice would count twice
        val sum = store.getString("sum", null)
        store.edit { putLong("sent", System.currentTimeMillis()); remove("sum") }
        Reports.letter(account, JSONObject().put("r", out.joinToString("\n")).toString()) { result ->
            if (result != Club.Result.DONE && store.getString("sum", null) == null) store.edit { putString("sum", sum) }
        }
    }

    /** The user does not take part any more: what has been counted for the next letter goes. */
    fun forget() = store.edit { remove("sum") }

    // on the phone of the author

    /** Of one person: how often each channel was liked and left, and the day on which each post was. */
    internal class Sum(val at: Int, val channels: Map<String, FloatArray>, val posts: Map<String, Int>)

    /** One and the same for the same person, and it does not tell who that is. */
    internal fun alias(user: Long): String {
        val salt = store.getString("salt", null) ?: java.util.UUID.randomUUID().toString().also { new -> store.edit(commit = true) { putString("salt", new) } }
        return java.security.MessageDigest.getInstance("SHA-256").digest("$salt/$user".toByteArray()).take(8).joinToString("") { "%02x".format(it) }
    }

    internal fun add(old: Sum?, text: String, date: Int): Sum {
        val day = date / 86_400
        // tastes change: after six weeks the old counts half
        val left = if (old == null) 0f else .5f.pow((day - old.at).coerceAtLeast(0) / 45f)
        val channels = HashMap<String, FloatArray>()
        old?.channels?.forEach { (name, one) -> if ((one[0] + one[1]) * left > .3f) channels[name] = floatArrayOf(one[0] * left, one[1] * left) }
        val posts = HashMap(old?.posts.orEmpty().filterValues { day - it < 30 })
        for (line in text.lines().filter(LINE::matches).distinct().take(Picks.MOST_ALL)) {
            if ('/' in line) posts[line.lowercase()] = day
            else line.split(' ').let { (name, good, bad) ->
                val one = channels.getOrPut(name.lowercase()) { FloatArray(2) }
                one[0] += good.toFloat()
                one[1] += bad.toFloat()
            }
        }
        return Sum(day, channels, posts)
    }

    /** What at least [LEAST] people have in common. Everybody weighs the same, however much they watch. */
    internal fun publish(people: Collection<Sum>, today: Int): JSONObject {
        class Total(var sum: Float = 0f, var weight: Float = 0f, var people: Int = 0)
        val totals = HashMap<String, Total>()
        val fans = HashMap<String, HashSet<Int>>()
        val posts = HashMap<String, Int>()
        people.forEachIndexed { i, one ->
            for ((name, counts) in one.channels) {
                val all = counts[0] + counts[1]
                val weight = minOf(1f, all / 4f)
                totals.getOrPut(name) { Total() }.run { sum += weight * counts[0] / all; this.weight += weight; this.people++ }
                if (counts[0] >= 2 && counts[0] > 1.5f * counts[1]) fans.getOrPut(name) { HashSet() }.add(i)
            }
            for ((post, day) in one.posts) if (today - day < 30) posts[post] = (posts[post] ?: 0) + 1
        }
        val known = fans.filterValues { it.size >= LEAST }
        val channels = JSONObject()
        for ((name, all) in totals.entries.filter { it.value.people >= LEAST }.sortedByDescending { it.value.people }.take(3000)) {
            val one = JSONObject().put("score", ((all.sum + 1) / (all.weight + 2)).round()).put("people", all.people)
            val mine = known[name]
            if (mine != null) {
                val near = known.filterKeys { it != name }.mapNotNull { (other, theirs) ->
                    val both = mine.count(theirs::contains)
                    if (both < LEAST) null else other to both / sqrt(mine.size.toFloat() * theirs.size) * both / (both + 1f)
                }.sortedByDescending { it.second }.take(12)
                if (near.isNotEmpty()) one.put("near", JSONObject().apply { for ((other, value) in near) put(other, value.round()) })
            }
            channels.put(name, one)
        }
        val best = posts.entries.filter { it.value >= LEAST }.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(MOST_BEST).map { it.key }
        return JSONObject().put("v", 1).put("people", people.size.let { if (it < LEAST) 0 else it }).put("channels", channels).put("posts", JSONArray(best))
    }

    private fun Float.round() = Math.round(this * 1000) / 1000.0

    private fun write(one: Sum) = JSONObject().put("a", one.at).put("c", JSONObject().apply { for ((name, counts) in one.channels) put(name, JSONArray().put(counts[0].round()).put(counts[1].round())) })
        .put("p", JSONObject().apply { for ((post, day) in one.posts) put(post, day) })

    private fun read(one: JSONObject): Sum {
        val channels = one.optJSONObject("c")?.let { all -> all.keys().asSequence().associateWith { name -> all.getJSONArray(name).let { floatArrayOf(it.getDouble(0).toFloat(), it.getDouble(1).toFloat()) } } }.orEmpty()
        val posts = one.optJSONObject("p")?.let { all -> all.keys().asSequence().associateWith(all::getInt) }.orEmpty()
        return Sum(one.optInt("a"), channels, posts)
    }

    private fun people(): JSONObject = JSONObject(store.getString("people", null)?.let(Sealed::open) ?: "{}")

    /** What somebody has said in the message [id]. */
    class Heard(val from: Long, val id: Int, val date: Int, val lines: String)

    /** To recommend a channel, or to advise against it, says as much as three clips. */
    internal fun lines(sum: String, offers: String): String =
        (sum.lines() + Picks.clean(offers).mapNotNull { line -> line.split(' ')[1].let { name -> if (line[0] == '+') "$name 3 0" else if (line[0] == '-') "$name 0 3" else null } }).filter { it.isNotEmpty() }.joinToString("\n")

    /** Takes the letters down, each once. Only then may they be deleted: true when they are kept safely. */
    fun keep(letters: List<Heard>): Boolean = try {
        val all = people()
        for (letter in letters.sortedBy { it.id }) {
            val key = alias(letter.from)
            val old = all.optJSONObject(key)
            if (letter.lines.isEmpty() || old != null && old.optInt("l") >= letter.id) continue
            // the newest at the end: the oldest go when there are too many
            all.remove(key)
            all.put(key, write(add(old?.let(::read), letter.lines, letter.date)).put("l", letter.id))
        }
        while (all.length() > MOST_PEOPLE) all.remove(all.keys().next())
        store.edit().putString("people", Sealed.seal(all.toString())).commit()
    } catch (e: Exception) {
        FileLog.e(e)
        false
    }

    fun publish(): JSONObject = people().let { all -> publish(all.keys().asSequence().map { read(all.getJSONObject(it)) }.toList(), (System.currentTimeMillis() / DAY).toInt()) }

    const val FILE = "ratings.json"
}

/** The same, as everybody reads it. */
internal class Ratings(val people: Int = 0, val channels: Map<String, One> = emptyMap(), val posts: List<Pair<String, Int>> = emptyList()) {
    class One(val score: Float, val people: Int, val near: Map<String, Float>) {
        /** The word of the list, corrected by what people really watch: the more of them, the more it counts. */
        fun over(before: Float): Float = (before * 4 + score * people) / (4 + people)
    }

    companion object {
        fun parse(text: String): Ratings {
            val all = JSONObject(text)
            fun number(value: Double) = value.toFloat().let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f }
            val channels = HashMap<String, One>()
            all.optJSONObject("channels")?.let { some ->
                for (name in some.keys()) {
                    val one = some.optJSONObject(name) ?: continue
                    if (Picks.NAME.matches(name)) channels[name.lowercase()] = One(number(one.optDouble("score", .5)), one.optInt("people").coerceIn(0, 1_000_000), one.optJSONObject("near")?.let { near -> near.keys().asSequence().take(20).associate { it.lowercase() to number(near.optDouble(it, 0.0)) } }.orEmpty())
                }
            }
            val posts = all.optJSONArray("posts").let { some -> if (some == null) emptyList() else (0 until minOf(some.length(), 1000)).mapNotNull { some.opt(it) as? String } }
                .mapNotNull { post -> post.substringAfter('/', "").toIntOrNull()?.takeIf { it > 0 && Picks.NAME.matches(post.substringBefore('/')) }?.let { post.substringBefore('/').lowercase() to it } }
            return Ratings(all.optInt("people"), channels, posts)
        }
    }
}
