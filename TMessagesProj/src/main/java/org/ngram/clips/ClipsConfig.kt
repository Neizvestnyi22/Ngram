/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.content.Context
import android.content.SharedPreferences
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import org.telegram.messenger.ApplicationLoader

/** What the user has set for the clips. Kept on the phone only. */
object ClipsConfig {

    private val preferences: SharedPreferences by lazy {
        ApplicationLoader.applicationContext.getSharedPreferences("ngram_clips", Context.MODE_PRIVATE)
    }

    /** Grows with each change that asks for another feed. */
    var version = 0
        private set

    /** Which seconds [length] stands for. */
    val LENGTHS = intArrayOf(60, 180, 600, Int.MAX_VALUE)

    // what is shown
    var photos by flag("photos", false, true)
    var length by number("length", 1, true)
    var hideSeen by flag("hideSeen", true, true)

    /** The number of a value in [SHORTEST], [AGES]; [shape] is 0 any, 1 upright, 2 lying. */
    var shortest by number("shortest", 0, true)
    var age: Int
        // the first versions kept the place in a shorter list
        get() = if (preferences.contains("ageDays")) AGES.indexOf(preferences.getInt("ageDays", 0)).coerceAtLeast(0) else AGES.indexOf(intArrayOf(0, 1, 7, 30, 365).getOrElse(preferences.getInt("age", 0)) { 0 })
        set(value) {
            preferences.edit().putInt("ageDays", AGES[value.coerceIn(AGES.indices)]).apply()
            version++
        }
    var shape by number("shape", 0, true)
    val SHORTEST = intArrayOf(0, 5, 15, 30)
    val AGES = intArrayOf(0, 1, 3, 7, 30, 90, 365)

    /** Posts with hashtags among the public ones: [TAGS_SHOW], [TAGS_FEW], [TAGS_HIDE]. Until the user decides, it goes by [byTags]. */
    var tagged: Int
        get() = preferences.getInt("tagged", if (byTags) TAGS_SHOW else TAGS_LAST)
        set(value) {
            preferences.edit().putInt("tagged", value).apply()
            version++
        }

    const val TAGS_SHOW = 0

    /** One of ten posts at most. */
    const val TAGS_FEW = 1
    const val TAGS_HIDE = 2

    /** Only when there is nothing else left. */
    const val TAGS_LAST = 3

    /** Without posts brought from other channels, and without those that call somewhere by a button or an invitation. */
    var noReposts by flag("noReposts", false, true)
    var noCalls by flag("noCalls", false, true)

    /** Not more followers than this: for somebody who looks for small channels; 0 is any number. */
    var mostFollowers by number("mostFollowers", 0, true)

    /** How many of the filters of the screen with filters are on. */
    val filters get() = listOf(age > 0, tagged != (if (byTags) TAGS_SHOW else TAGS_LAST), noReposts, noCalls, mostFollowers > 0, leastFollowers > 0, leastViews > 0, shape > 0, shortest > 0, length != 1, order != BY_INTEREST, addedOrder != BY_TIME).count { it }

    fun resetFilters() {
        preferences.edit().apply { listOf("age", "ageDays", "tagged", "noReposts", "noCalls", "mostFollowers", "leastFollowers", "leastViews", "shape", "shortest", "length", "order", "addedOrder", "smart", "smartAdded").forEach(::remove) }.apply()
        version++
    }

    // how it plays
    var muted by flag("muted", false)
    var autoNext by flag("autoNext", false)
    var fill by number("fill", 0)
    var backdrop by flag("backdrop", true)
    var preload by flag("preload", true)

    /** For how long what the clips have loaded stays on the phone; 0 keeps it. */
    var keepMinutes by number("keepMinutes", 10)
    var doubleTap by flag("doubleTap", true)
    var holdSpeed by flag("holdSpeed", true)

    /** What happens at the end of a video: 0 it is repeated, 1 the next one comes, 2 it stops, 3 the next one comes after two times. */
    var atEnd: Int
        get() = preferences.getInt("atEnd", if (autoNext) 1 else 0)
        set(value) = preferences.edit().putInt("atEnd", value).apply()

    /** Hundredths; kept for the next time only if the user wants it. */
    var speed by number("speed", 100)
    var keepSpeed by flag("keepSpeed", false)

    /** Tenths: how fast it goes while a finger is held on it. */
    var holdRate by number("holdRate", 20)

    /** Seconds to go back or forward by two taps at the edge; 0 is off. */
    var edgeSeek by number("edgeSeek", 0)
    var zoom by flag("zoom", true)
    var resume by flag("resume", true)
    var wifiPreload by flag("wifiPreload", false)
    var saver by flag("saver", false)

    /** 0 is up to the network, 1 the best, 2 the lightest. */
    var quality by number("quality", 0)

    /** How many of the next videos are loaded in advance. */
    var ahead by number("ahead", 1)

    /** The feed is found where it was left when the clips are opened again soon. */
    var keepFeed by flag("keepFeed", true)
    var swipeChannel by flag("swipeChannel", true)
    var volumeSound by flag("volumeSound", true)
    var haptics by flag("haptics", true)

    /** Minutes of a day after which the app asks whether it is enough; 0 is never. */
    var dayLimit by number("dayLimit", 0)

    /** The minutes that the user has added today. */
    var dayMore: Int
        get() = if (preferences.getLong("moreDay", 0) == today) preferences.getInt("dayMore", 0) else 0
        set(value) = preferences.edit().putLong("moreDay", today).putInt("dayMore", value).apply()

    /** Minutes in a row after which the app offers a break; 0 is never. */
    var breakAfter by number("breakAfter", 0)
    var nightDim by flag("nightDim", false)
    var startAdded by flag("startAdded", false)

    /** Nothing of what is watched is remembered or learned from. */
    var incognito by flag("incognito", false)

    // what is written over it
    var captionSize by number("captionSize", 15)
    var captionLines by number("captionLines", 2)
    var leftHanded by flag("leftHanded", false)
    var saveButton by flag("saveButton", true)
    var shareButton by flag("shareButton", true)
    var progress by flag("progress", true)
    var captions by flag("captions", true)
    var counters by flag("counters", true)
    var clean by flag("clean", false)
    var showTopic by flag("showTopic", true)
    var showWhy by flag("showWhy", false)

    /** Channels with fewer followers and posts with fewer views than this are left out of the public ones; nothing is at first. */
    var leastFollowers by number("leastFollowers", 0, true)
    var leastViews by number("leastViews", 0, true)

    /** The open list of tags and channels from GitHub, see [Catalogue]. */
    var catalogue by flag("catalogue", true, true)

    /** The ready filters from the list that are on, by their names there. */
    var packs by words("packs")

    /** Looks for posts by hashtags too. Without it the channels are found by each other, by reposts and by their names. */
    var byTags by flag("byTags", false, true)

    /** The languages of the feed as codes; none: the language of the app. */
    var languages by words("languages")

    // the comments
    var commentOrder by number("commentOrder", ClipComments.POPULAR)
    var threads by flag("threads", true)
    var commentsWide by flag("commentsWide", false)
    var quickEmoji by flag("quickEmoji", true)

    // the order

    /** What the public posts go by: one of [BY_INTEREST], [BY_TIME], [BY_VIEWS]. */
    var order: Int
        get() = preferences.getInt("order", BY_INTEREST).let { if (it == BY_TIME || it == BY_VIEWS) it else BY_INTEREST }
        set(value) {
            preferences.edit().putInt("order", value).apply()
            version++
        }

    /** The same for the user's own channels: [BY_TIME], [BY_INTEREST] or [IN_TURN]. */
    var addedOrder: Int
        get() = preferences.getInt("addedOrder", if (preferences.getBoolean("smartAdded", false)) BY_INTEREST else BY_TIME)
        set(value) {
            preferences.edit().putInt("addedOrder", value).apply()
            version++
        }

    const val BY_INTEREST = 0
    const val BY_TIME = 1
    const val BY_VIEWS = 2

    /** One post of every channel, then the next one of each. */
    const val IN_TURN = 4

    val smart get() = order == BY_INTEREST

    /** The character of the feed, see [ClipsMode]. Whoever has moved the sliders of the earlier versions gets the one closest to them. */
    var mode: ClipsMode
        get() = ClipsMode.entries.getOrNull(preferences.getInt("mode", -1)) ?: ClipsMode.closest { name, usual -> preferences.getInt(name, usual) }
        set(value) {
            preferences.edit().putInt("mode", value.ordinal).apply()
            version++
        }

    /** The user takes part in what is counted together, see [Together]. Only with their consent. */
    var together by flag("together", false)
    var togetherAsked by flag("togetherAsked", false)

    /** How much is done to find out the topic: the words only, the pictures too, or the sound as well. */
    var depth: Int
        get() = if (ears || tunes) 2 else if (eyes) 1 else 0
        set(value) {
            eyes = value >= 1
            ears = value == 2
            tunes = value == 2
        }

    /** Looks at the covers when there are no words to tell the topic by. */
    var eyes by flag("eyes", true, true)

    /** Listens to the videos when the cover does not tell either. Off: the model of the language has to be downloaded. */
    var ears by flag("ears", false, true)

    /** Videos with nothing but music are about music; they are loaded for this over Wi-Fi. */
    var tunes by flag("tunes", false, true)

    /** The model of the user looks at the public posts, see [ClipsAi]. */
    var ai by flag("ai", false, true)

    /** What the user wants to see, in their own words. */
    var wish: String
        get() = preferences.getString("wish", null).orEmpty()
        set(value) {
            preferences.edit().putString("wish", value.trim().take(300)).apply()
            version++
        }

    /** The service that the user has allowed to read the posts. */
    var aiHost: String
        get() = preferences.getString("aiHost", null).orEmpty()
        set(value) = preferences.edit().putString("aiHost", value).apply()

    private val today get() = System.currentTimeMillis() / 86_400_000L

    /** How many requests are left for today. */
    val aiLeft get() = ClipsAi.LIMIT - if (preferences.getLong("aiDay", 0) == today) preferences.getInt("aiCount", 0) else 0

    fun countAi() {
        val count = ClipsAi.LIMIT - aiLeft + 1
        preferences.edit().putLong("aiDay", today).putInt("aiCount", count).apply()
    }

    /** Tenths of the feed for the channels the user follows: only when asked for, and never more than a half. */
    var own by number("ownShare", 0, true)

    /** The same for posts about something else than the chosen topics. */
    var others by number("otherShare", 0, true)

    /** Empty: all of them in turn. */
    var topics: Set<ClipsTopic>
        get() = chosen.get()
        set(value) {
            preferences.edit().putStringSet("topics", value.map { it.name }.toSet()).apply()
            version++
        }

    var loved by words("loved")
    var blocked by words("blocked")

    /** The recommended channels the user has turned down, with the names to show. */
    var hidden: Map<Long, String>
        get() = sentAway.get()
        set(value) {
            preferences.edit().putStringSet("hidden", value.map { "${it.key}|${it.value}" }.toSet()).apply()
            version++
        }

    /** Channels that the user has sent away for some days: until when in milliseconds. */
    private val snoozed: Map<Long, Long> get() = asleep.get().filterValues { it > System.currentTimeMillis() }

    /** [days] 0 brings it back. */
    fun snooze(channel: Long, days: Int) {
        val all = if (days > 0) snoozed + (channel to System.currentTimeMillis() + days * 86_400_000L) else snoozed - channel
        preferences.edit().putStringSet("snoozed", all.map { "${it.key}|${it.value}" }.toSet()).apply()
        version++
    }

    /** What is written in the settings, taken apart once for each change: the feed asks for it about every post. */
    private class Parsed<T>(private val key: String, private val parse: (Set<String>) -> T) {
        @Volatile private var last: Pair<Set<String>, T>? = null

        fun get(): T {
            // the settings give the same set until another one is written
            val raw = preferences.getStringSet(key, null) ?: emptySet()
            last?.let { if (it.first === raw) return it.second }
            return parse(raw).also { last = raw to it }
        }
    }

    private val chosen = Parsed("topics") { it.mapNotNull { name -> ClipsTopic.entries.firstOrNull { it.name == name } }.toSet() }
    private val sentAway = Parsed("hidden") { it.mapNotNull { line -> line.substringBefore('|').toLongOrNull()?.let { it to line.substringAfter('|') } }.toMap() }
    private val asleep = Parsed("snoozed") { it.mapNotNull { line -> line.substringBefore('|').toLongOrNull()?.let { it to (line.substringAfter('|').toLongOrNull() ?: 0) } }.toMap() }

    private class Away(val hidden: Map<Long, String>, val asleep: Map<Long, Long>, val warned: Set<Long>, val until: Long, val all: Set<Long>)

    @Volatile private var gone: Away? = null

    /** All the channels that are not shown now. */
    val away: Set<Long>
        get() {
            val hidden = hidden
            val asleep = asleep.get()
            val warned = org.ngram.guard.Guard.hiddenChannels()
            val now = System.currentTimeMillis()
            gone?.let { if (it.hidden === hidden && it.asleep === asleep && it.warned === warned && now < it.until) return it.all }
            val sleeping = asleep.filterValues { it > now }
            return (hidden.keys + sleeping.keys + warned).also { gone = Away(hidden, asleep, warned, sleeping.values.minOrNull() ?: Long.MAX_VALUE, it) }
        }

    /** What the user has looked for, the last first. */
    var searches: List<String>
        get() = preferences.getString("searches", null)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()
        set(value) = preferences.edit().putString("searches", value.distinct().take(8).joinToString("\n") { it.replace('\n', ' ') }).apply()

    fun weights(): FloatArray = mode.run { floatArrayOf(taste / 10f, fresh / 10f, popular / 10f, variety / 10f, explore / 10f) }

    fun split(text: String) = text.lowercase().split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    private fun flag(key: String, default: Boolean, refresh: Boolean = false) =
        setting(refresh, { getBoolean(key, default) }, { putBoolean(key, it) })

    private fun number(key: String, default: Int, refresh: Boolean = false) =
        setting(refresh, { getInt(key, default) }, { putInt(key, it) })

    private fun words(key: String) =
        setting(true, { split(getString(key, "") ?: "") }, { putString(key, it.joinToString(", ")) })

    private fun <T> setting(refresh: Boolean, read: SharedPreferences.() -> T, write: SharedPreferences.Editor.(T) -> Unit) =
        object : ReadWriteProperty<Any?, T> {
            override fun getValue(thisRef: Any?, property: KProperty<*>) = preferences.read()
            override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
                if (preferences.read() == value) return
                preferences.edit().apply { write(value) }.apply()
                if (refresh) version++
            }
        }
}
