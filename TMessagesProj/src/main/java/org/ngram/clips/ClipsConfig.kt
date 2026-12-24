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

    // how it plays
    var muted by flag("muted", false)
    var autoNext by flag("autoNext", false)
    var fill by number("fill", 0)
    var backdrop by flag("backdrop", true)
    var preload by flag("preload", true)
    var doubleTap by flag("doubleTap", true)
    var holdSpeed by flag("holdSpeed", true)

    // what is written over it
    var captions by flag("captions", true)
    var counters by flag("counters", true)
    var clean by flag("clean", false)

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

    fun weights() = floatArrayOf(taste / 10f, fresh / 10f, popular / 10f, variety / 10f, explore / 10f)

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
