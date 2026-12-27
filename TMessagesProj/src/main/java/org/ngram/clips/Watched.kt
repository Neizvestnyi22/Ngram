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
import org.telegram.messenger.Utilities

/** What has been watched on this phone: for the history, for going on from the same place and for the weekly numbers. */
class Watched private constructor(account: Int) {

    /** [hash] is what Telegram asks for to open a channel that the app has not kept. */
    class Entry(val channel: Long, val hash: Long, val id: Int, val position: Long)

    private val preferences = ApplicationLoader.applicationContext.getSharedPreferences("ngram_watched_$account", Context.MODE_PRIVATE)
    private val entries = ArrayList<Entry>()

    /** By the number of the day: seconds and clips. */
    private val days = HashMap<Long, LongArray>()
    private var saving = false

    init {
        try {
            val saved = JSONObject(preferences.getString("all", null) ?: "{}")
            saved.optJSONArray("entries")?.let { all ->
                for (i in 0 until all.length()) all.getJSONArray(i).let { entries.add(Entry(it.getLong(0), it.getLong(1), it.getInt(2), it.getLong(3))) }
            }
            saved.optJSONObject("days")?.let { all -> all.keys().forEach { day -> all.getJSONArray(day).let { days[day.toLong()] = longArrayOf(it.getLong(0), it.getLong(1)) } } }
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }

    /** The newest first. */
    val all get() = entries.asReversed().toList()

    fun position(clip: Clip) = entries.lastOrNull { it.channel == clip.channel && it.id == clip.id }?.position ?: 0L

    fun add(clip: Clip, hash: Long, watched: Long, position: Long, length: Long) {
        if (ClipsConfig.incognito) return
        entries.removeAll { it.channel == clip.channel && it.id == clip.id }
        // only a long video that was left in the middle is worth going on with
        val place = if (length >= LONG && position > 5_000 && position < length - 10_000) position else 0
        entries.add(Entry(clip.channel, hash, clip.id, place))
        while (entries.size > MOST) entries.removeAt(0)
        val day = days.getOrPut(today()) { LongArray(2) }
        day[0] += watched / 1000
        day[1] += 1L
        days.keys.removeAll { it < today() - 30 }
        save()
    }

    /** Seconds and clips of the last [count] days. */
    fun total(count: Int): LongArray {
        val from = today() - count + 1
        return LongArray(2) { i -> days.entries.sumOf { if (it.key >= from) it.value[i] else 0L } }
    }

    /** The numbers by days stay. */
    fun clearList() {
        entries.clear()
        save()
    }

    fun clear() {
        entries.clear()
        days.clear()
        preferences.edit().clear().apply()
    }

    private fun save() {
        if (saving) return
        saving = true
        org.telegram.messenger.AndroidUtilities.runOnUIThread({
            saving = false
            val entries = entries.toList()
            val days = days.mapValues { it.value.clone() }
            Utilities.globalQueue.postRunnable {
                val all = JSONObject()
                all.put("entries", JSONArray().apply { entries.forEach { put(JSONArray().put(it.channel).put(it.hash).put(it.id).put(it.position)) } })
                all.put("days", JSONObject().apply { days.forEach { (day, value) -> put(day.toString(), JSONArray().put(value[0]).put(value[1])) } })
                preferences.edit().putString("all", all.toString()).apply()
            }
        }, 1500)
    }

    companion object {
        private const val MOST = 400
        private const val LONG = 40_000L
        private val instances = HashMap<Int, Watched>()

        fun of(account: Int) = instances.getOrPut(account) { Watched(account) }

        /** The values on the phone have been replaced: they are read again. */
        fun reload(account: Int) {
            instances.remove(account)
        }

        /** By the clock of the user, not by Greenwich. */
        private fun today() = System.currentTimeMillis().let { (it + java.util.TimeZone.getDefault().getOffset(it)) / 86_400_000L }
    }
}
