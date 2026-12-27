/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.Utilities
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * The open list of tags and channels that is kept on GitHub (the folder `catalogue` of the project). People put it together
 * by hand: it holds no posts, no numbers from Telegram and nothing about the users. Next to it lies feed.json: which channels
 * people have recommended there themselves, counted every two hours. The app only downloads the files, the same ones for
 * everybody, and believes nothing in them before it has been checked: a wrong line is left out. What fits this very user is
 * worked out on the phone, see [Picks].
 */
object Catalogue {
    /**
     * [score] from 0 to 1 is how people have received it, [near] are the names in small letters of the channels that the same
     * people recommend, [since] is the day it came to the list, counted from 1970.
     */
    class Channel(val name: String, val topics: List<ClipsTopic>, val languages: Set<String>, val score: Float = LISTED, val near: Map<String, Float> = emptyMap(), val since: Int = 0) {
        val key = name.lowercase()
    }

    /** Channels under one [title], chosen by hand. */
    class Collection(val id: String, val title: String, val channels: List<String>)

    /** A ready filter: posts with any of the [words] are left out when the user turns it on. */
    class Pack(val id: String, val title: String, val words: List<String>)

    private class Content(
        val tags: Map<ClipsTopic, Map<String, List<String>>>, val channels: List<Channel>,
        val collections: List<Collection> = emptyList(), val packs: List<Pack> = emptyList(), val blocked: Set<String> = emptySet(), val recipe: FloatArray? = null,
    )

    private const val ADDRESS = "https://raw.githubusercontent.com/Neizvestnyi22/Ngram/catalogue/"

    /** What a channel begins with that has been put on the list by hand. */
    private const val LISTED = .75f
    private const val HOUR = 3_600_000L
    private const val MOST_BYTES = 2_000_000
    private val NAME = Regex("[A-Za-z][A-Za-z0-9_]{3,31}")
    private val TAG = Regex("[\\p{L}\\p{N}_]{2,40}")
    private val LANGUAGE = Regex("[a-z]{2,3}")

    private val preferences by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_catalogue", Context.MODE_PRIVATE) }
    private val file by lazy { File(ApplicationLoader.applicationContext.filesDir, "ngram_catalogue.json") }
    private val feedFile by lazy { File(ApplicationLoader.applicationContext.filesDir, "ngram_feed.json") }

    @Volatile private var content: Content? = null
    @Volatile private var voted: List<Channel>? = null
    private var asking = false

    /** The downloaded list, or the one that came with the app. */
    private fun content(): Content {
        content?.let { return it }
        val read = (if (ClipsConfig.catalogue && file.exists()) attempt { parse(file.readText()) } else null)
            ?: attempt { parse(ApplicationLoader.applicationContext.assets.open("ngram/catalogue.json").use { it.readBytes().decodeToString() }) }
            ?: Content(emptyMap(), emptyList())
        content = read
        return read
    }

    /** When the list was last asked for, in milliseconds; 0 is never. */
    val checked get() = preferences.getLong("checked", 0)

    /** The languages whose tags are looked for: the chosen ones, or that of the app. */
    fun languages(): Set<String> = ClipsConfig.languages.toSet().ifEmpty { setOf(own()) }

    private fun own() = LocaleController.getInstance().currentLocaleInfo?.langCode?.substringBefore('_')?.substringBefore('-')?.lowercase()?.let { ALIASES[it] ?: it } ?: "en"

    /** What Telegram is asked for about the [topic]; empty when the list knows nothing in these languages. */
    fun tags(topic: ClipsTopic): List<String> = content().tags[topic]?.let { all -> languages().flatMap { all[it].orEmpty() } }?.distinct().orEmpty()

    /** All the languages that the list has tags in. */
    fun known(): List<String> = content().tags.values.flatMap { it.keys }.distinct().sorted()

    /** The channels that people have recommended, and those of the list that nobody has said anything about. */
    fun all(): List<Channel> {
        val list = content()
        val people = if (!ClipsConfig.catalogue || !ClipsConfig.people) emptyList()
            else voted ?: (if (feedFile.exists()) attempt { parseFeed(feedFile.readText()) } else null).orEmpty().also { voted = it }
        val names = people.mapTo(HashSet()) { it.key }
        return (people + list.channels.filter { it.key !in names }).filter { it.key !in list.blocked }
    }

    /** What the user can open at once: the chosen ones, then the newest and the best of all the topics. */
    val collections get() = content().collections

    val packs get() = content().packs

    /** The words of the filters that are on. */
    fun filtered(): List<String> = ClipsConfig.packs.toSet().let { on -> if (on.isEmpty()) emptyList() else packs.filter { it.id in on }.flatMap { it.words } }

    /** A correction of the usual order that does not need a new version of the app; each number is from 0.5 to 1.5. */
    val recipe: FloatArray? get() = if (ClipsConfig.catalogue) content().recipe else null

    fun channels(topics: Set<ClipsTopic>): List<Channel> {
        val languages = languages()
        return all().filter { channel -> (topics.isEmpty() || channel.topics.any { it in topics }) && (channel.languages.isEmpty() || channel.languages.any { it in languages }) }
    }

    /** Asks for the new list at most once an hour. */
    fun update(force: Boolean = false, done: ((Boolean) -> Unit)? = null) {
        val now = System.currentTimeMillis()
        if (!ClipsConfig.catalogue || asking || !force && now - checked in 0 until HOUR) {
            done?.invoke(false)
            return
        }
        asking = true
        Utilities.globalQueue.postRunnable {
            val changed = attempt {
                download("catalogue.json", file, "mark") { text ->
                    // an empty list is a mistake on the other side: the old one is better
                    parse(text).takeIf { it.tags.isNotEmpty() }?.let { new -> { content = new } }
                }
            } ?: false
            attempt { download("feed.json", feedFile, "feedMark") { text -> parseFeed(text).takeIf { it.isNotEmpty() }?.let { new -> { voted = new } } } }
            org.telegram.messenger.AndroidUtilities.runOnUIThread {
                asking = false
                done?.invoke(changed)
            }
        }
    }

    /** [read] gives what puts the new content into use, or null when it is good for nothing. */
    private fun download(name: String, file: File, mark: String, read: (String) -> (() -> Unit)?): Boolean {
        val connection = URL(ADDRESS + name).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = false
            if (file.exists()) preferences.getString(mark, null)?.let { connection.setRequestProperty("If-None-Match", it) }
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_OK || code == HttpURLConnection.HTTP_NOT_MODIFIED) preferences.edit().putLong("checked", System.currentTimeMillis()).apply()
            if (code != HttpURLConnection.HTTP_OK) return false
            val out = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(16_384)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (out.size() + count > MOST_BYTES) return false
                    out.write(buffer, 0, count)
                }
            }
            val text = out.toByteArray().decodeToString()
            val use = read(text) ?: return false
            val part = File(file.path + ".part")
            part.writeText(text)
            if (!part.renameTo(file)) return false
            preferences.edit().putString(mark, connection.getHeaderField("ETag")).apply()
            use()
            return true
        } finally {
            connection.disconnect()
        }
    }

    private fun parse(text: String): Content {
        val all = JSONObject(text)
        val names = ClipsTopic.entries.associateBy { it.name }
        val tags = HashMap<ClipsTopic, Map<String, List<String>>>()
        all.optJSONObject("tags")?.let { topics ->
            for (name in topics.keys()) {
                val topic = names[name] ?: continue
                val languages = topics.optJSONObject(name) ?: continue
                tags[topic] = languages.keys().asSequence().filter(LANGUAGE::matches).associateWith { language ->
                    languages.optJSONArray(language).strings().map { it.lowercase() }.filter(TAG::matches).distinct().take(40)
                }.filterValues { it.isNotEmpty() }
            }
        }
        val collections = all.optJSONArray("collections").objects().mapNotNull { one ->
            val channels = one.optJSONArray("channels").strings().filter(NAME::matches).distinct().take(60)
            val until = one.optString("until")
            if (channels.isEmpty() || until.isNotEmpty() && until < today()) null else title(one)?.let { Collection(one.optString("id"), it, channels) }
        }
        val packs = all.optJSONArray("packs").objects().mapNotNull { one ->
            val words = one.optJSONArray("words").strings().map { it.trim().lowercase() }.filter { it.length in 3..40 }.distinct().take(200)
            if (words.isEmpty() || one.optString("id").isEmpty()) null else title(one)?.let { Pack(one.optString("id"), it, words) }
        }
        val recipe = all.optJSONObject("recipe")?.let { one -> FloatArray(RECIPE.size) { one.optDouble(RECIPE[it], 1.0).toFloat().let { x -> if (x.isFinite()) x.coerceIn(.5f, 1.5f) else 1f } } }
        return Content(tags, readChannels(all), collections, packs, all.optJSONArray("blocked").strings().mapTo(HashSet()) { it.lowercase() }, recipe)
    }

    internal fun parseFeed(text: String) = readChannels(JSONObject(text))

    private fun readChannels(all: JSONObject): List<Channel> {
        val names = ClipsTopic.entries.associateBy { it.name }
        val channels = ArrayList<Channel>()
        val met = HashSet<String>()
        for (one in all.optJSONArray("channels").objects().take(20_000)) {
            val name = one.optString("name")
            val about = one.optJSONArray("topics").strings().mapNotNull { names[it] }
            if (!NAME.matches(name) || about.isEmpty() || !met.add(name.lowercase())) continue
            val near = one.optJSONObject("near")?.let { list -> list.keys().asSequence().take(20).associate { it.lowercase() to number(list, it, 0f) }.filterValues { it > 0 } }.orEmpty()
            channels.add(Channel(name, about, one.optJSONArray("languages").strings().filter(LANGUAGE::matches).toSet(), number(one, "score", LISTED), near, one.optInt("since")))
        }
        return channels
    }

    private fun number(from: JSONObject, name: String, usual: Float) = from.optDouble(name, usual.toDouble()).toFloat().let { if (it.isFinite()) it.coerceIn(0f, 1f) else usual }

    /** In the language of the app, or in English. */
    private fun title(one: JSONObject): String? = one.optJSONObject("title")?.let { all -> all.optString(own()).ifEmpty { all.optString("en") } }?.trim()?.take(60)?.ifEmpty { null }

    private fun today() = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).mapNotNull { opt(it) as? String }

    private inline fun <T> attempt(action: () -> T): T? = try {
        action()
    } catch (e: Exception) {
        FileLog.e(e)
        null
    }

    /** After the switch has been moved: the other list. */
    fun forget() {
        content = null
        voted = null
    }

    /** Every name costs a question that Telegram allows only so many of, so there is a limit for a day. */
    fun mayAsk(): Boolean {
        val day = System.currentTimeMillis() / 86_400_000L
        val count = if (preferences.getLong("day", 0) == day) preferences.getInt("names", 0) else 0
        if (count >= 40) return false
        preferences.edit().putLong("day", day).putInt("names", count + 1).apply()
        return true
    }

    /** In the order of [ClipsConfig.weights]. */
    private val RECIPE = arrayOf("taste", "fresh", "popular", "variety", "explore")

    private val ALIASES = mapOf("in" to "id", "iw" to "he", "nb" to "no", "nn" to "no")
}
