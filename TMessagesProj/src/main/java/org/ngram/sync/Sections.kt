/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.sync

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import org.ngram.clips.Taste
import org.ngram.clips.Shelf
import org.ngram.clips.Watched
import org.ngram.features.Features
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.UserConfig
import java.io.File
import java.security.MessageDigest

/** What is carried from phone to phone. Keys of services, drafts and anything of Telegram itself are not in here. */
internal object Sections {

    /** @param store the name of the preferences on this phone. */
    class Section(val id: String, val store: String, val account: Int = -1)

    private val COMMON = listOf("clips" to "ngram_clips", "features" to "ngram_features", "look" to "ngram_ios", "words" to "ngram_word_bans", "speech" to "ngram_speech")

    /** Belong to this phone only. */
    private val SKIP = setOf("ngram_clips:lastSync")

    fun here(): List<Section> {
        val all = COMMON.mapTo(ArrayList()) { Section(it.first, it.second) }
        for (account in 0 until UserConfig.MAX_ACCOUNT_COUNT) {
            val config = UserConfig.getInstance(account)
            if (!config.isClientActivated) continue
            all.add(Section("taste:${config.clientUserId}", "ngram_taste$account", account))
            all.add(Section("watched:${config.clientUserId}", "ngram_watched_$account", account))
            all.add(Section("shelf:${config.clientUserId}", "ngram_shelf_$account", account))
        }
        return all
    }

    private fun open(section: Section): SharedPreferences = ApplicationLoader.applicationContext.getSharedPreferences(section.store, Context.MODE_PRIVATE)

    /** The values with their types, always in the same order, so that equal settings give an equal text. */
    fun read(section: Section): JSONObject {
        val json = JSONObject()
        for ((name, value) in open(section).all.toSortedMap()) {
            if ("${section.store}:$name" in SKIP) continue
            val typed = when (value) {
                is Boolean -> JSONArray().put("b").put(value)
                is Int -> JSONArray().put("i").put(value)
                is Long -> JSONArray().put("l").put(value)
                is Float -> JSONArray().put("f").put(value.toDouble())
                is String -> JSONArray().put("s").put(value)
                is Set<*> -> JSONArray().put("a").put(JSONArray(value.map { it.toString() }.sorted()))
                else -> continue
            }
            json.put(name, typed)
        }
        return json
    }

    fun write(section: Section, values: JSONObject) {
        open(section).edit(commit = true) {
            clear()
            for (name in values.keys()) {
                val typed = values.optJSONArray(name) ?: continue
                when (typed.optString(0)) {
                    "b" -> putBoolean(name, typed.getBoolean(1))
                    "i" -> putInt(name, typed.getInt(1))
                    "l" -> putLong(name, typed.getLong(1))
                    "f" -> putFloat(name, typed.getDouble(1).toFloat())
                    "s" -> putString(name, typed.getString(1))
                    "a" -> putStringSet(name, typed.getJSONArray(1).let { list -> (0 until list.length()).mapTo(HashSet()) { list.getString(it) } })
                }
            }
        }
        // it is kept in memory after the first look
        if (section.store == "ngram_features") Features.refresh()
        if (section.account >= 0) {
            Taste.reload(section.account)
            Watched.reload(section.account)
            Shelf.reload(section.account)
        }
    }

    /** When the values were changed for the last time on this phone. */
    fun changed(section: Section) = File(ApplicationLoader.applicationContext.applicationInfo.dataDir, "shared_prefs/${section.store}.xml").lastModified()

    fun print(values: JSONObject): String =
        Envelope.encode(MessageDigest.getInstance("SHA-256").digest(values.toString().toByteArray()))
}

/** Decides whose values win. Kept apart from the phone and the network, so that it can be tested. */
internal object Merge {

    enum class Side { SAME, HERE, THERE }

    /**
     * @param here the print of the values on this phone, [before] of the ones after the last sync, [there] of the ones on GitHub
     */
    fun choose(here: String, before: String?, there: String?, hereAt: Long, thereAt: Long, empty: Boolean): Side = when {
        there == null -> Side.HERE
        here == there -> Side.SAME
        empty -> Side.THERE              // a new phone never wipes what has been collected
        before == null -> if (hereAt > thereAt) Side.HERE else Side.THERE
        here == before -> Side.THERE     // changed only on the other phone
        there == before -> Side.HERE     // changed only here
        else -> if (hereAt > thereAt) Side.HERE else Side.THERE
    }
}
