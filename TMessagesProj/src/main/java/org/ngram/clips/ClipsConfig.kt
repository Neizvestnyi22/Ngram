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
    var age by number("age", 0, true)
    var shape by number("shape", 0, true)
    val SHORTEST = intArrayOf(0, 5, 15, 30)
    val AGES = intArrayOf(0, 1, 7, 30, 365)

    // how it plays
    var muted by flag("muted", false)
    var autoNext by flag("autoNext", false)
    var fill by number("fill", 0)
    var backdrop by flag("backdrop", true)
    var preload by flag("preload", true)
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

    /** The feed follows what is liked at the moment, not only what is liked in general. */
    var mood by flag("mood", true)

    /** The open list of tags and channels from GitHub, see [Catalogue]. */
    var catalogue by flag("catalogue", true, true)

    /** The order of that list follows what people have recommended, see [Picks]. */
    var people by flag("people", true, true)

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

    // the order; the sliders go from 0 to 10
    var smart by flag("smart", true, true)
    var smartAdded by flag("smartAdded", false, true)
    var taste by number("taste", 7, true)
    var fresh by number("fresh", 5, true)
    var popular by number("popular", 6, true)
    var variety by number("variety", 7, true)
    var explore by number("explore", 3, true)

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
        get() = (preferences.getStringSet("topics", null) ?: emptySet()).mapNotNull { name -> ClipsTopic.entries.firstOrNull { it.name == name } }.toSet()
        set(value) {
            preferences.edit().putStringSet("topics", value.map { it.name }.toSet()).apply()
            version++
        }

    fun use(mode: ClipsMode) {
        taste = mode.taste
        fresh = mode.fresh
        popular = mode.popular
        variety = mode.variety
        explore = mode.explore
    }

    var loved by words("loved")
    var blocked by words("blocked")

    /** The recommended channels the user has turned down, with the names to show. */
    var hidden: Map<Long, String>
        get() = (preferences.getStringSet("hidden", null) ?: emptySet()).mapNotNull { line ->
            line.substringBefore('|').toLongOrNull()?.let { it to line.substringAfter('|') }
        }.toMap()
        set(value) {
            preferences.edit().putStringSet("hidden", value.map { "${it.key}|${it.value}" }.toSet()).apply()
            version++
        }

    /** Channels that the user has sent away for some days: until when in milliseconds. */
    private val snoozed: Map<Long, Long>
        get() = (preferences.getStringSet("snoozed", null) ?: emptySet()).mapNotNull { line -> line.substringBefore('|').toLongOrNull()?.let { it to (line.substringAfter('|').toLongOrNull() ?: 0) } }
            .filter { it.second > System.currentTimeMillis() }.toMap()

    /** [days] 0 brings it back. */
    fun snooze(channel: Long, days: Int) {
        val all = if (days > 0) snoozed + (channel to System.currentTimeMillis() + days * 86_400_000L) else snoozed - channel
        preferences.edit().putStringSet("snoozed", all.map { "${it.key}|${it.value}" }.toSet()).apply()
        version++
    }

    /** All the channels that are not shown now. */
    val away: Set<Long> get() = hidden.keys + snoozed.keys

    /** What the user has looked for, the last first. */
    var searches: List<String>
        get() = preferences.getString("searches", null)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()
        set(value) = preferences.edit().putString("searches", value.distinct().take(8).joinToString("\n") { it.replace('\n', ' ') }).apply()

    /** The usual position may be corrected by the open list; what the user has set themselves is not touched. */
    fun weights(): FloatArray {
        val own = floatArrayOf(taste / 10f, fresh / 10f, popular / 10f, variety / 10f, explore / 10f)
        val recipe = (if (ClipsMode.current == ClipsMode.BALANCED) Catalogue.recipe else null) ?: return own
        return FloatArray(own.size) { (own[it] * recipe[it]).coerceIn(0f, 1f) }
    }

    fun resetOrder() {
        preferences.edit().apply { listOf("smart", "smartAdded", "taste", "fresh", "popular", "variety", "explore").forEach(::remove) }.apply()
        version++
    }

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
