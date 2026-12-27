/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.content.Context
import org.json.JSONArray
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessagesController

/** Clips that the user has put aside: to watch later, and the ones they liked. Kept on this phone. Used on the main thread. */
class Shelf private constructor(private val account: Int, private val name: String) {

    private val preferences = ApplicationLoader.applicationContext.getSharedPreferences("ngram_shelf_$account", Context.MODE_PRIVATE)
    private val entries = ArrayList<Watched.Entry>()

    init {
        try {
            val saved = JSONArray(preferences.getString(name, null) ?: "[]")
            for (i in 0 until saved.length()) saved.getJSONArray(i).let { entries.add(Watched.Entry(it.getLong(0), it.getLong(1), it.getInt(2), 0)) }
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }

    /** The newest first. */
    val all get() = entries.asReversed().toList()

    operator fun contains(clip: Clip) = entries.any { it.channel == clip.channel && it.id == clip.id }

    fun put(clip: Clip, on: Boolean) {
        val gone = entries.removeAll { it.channel == clip.channel && it.id == clip.id }
        if (on) entries.add(Watched.Entry(clip.channel, MessagesController.getInstance(account).getChat(clip.channel)?.access_hash ?: 0, clip.id, 0)) else if (!gone) return
        while (entries.size > MOST) entries.removeAt(0)
        val saved = JSONArray()
        entries.forEach { saved.put(JSONArray().put(it.channel).put(it.hash).put(it.id)) }
        preferences.edit().putString(name, saved.toString()).apply()
    }

    companion object {
        private const val MOST = 300
        private val instances = HashMap<Pair<Int, String>, Shelf>()

        fun later(account: Int) = of(account, "later")
        fun liked(account: Int) = of(account, "liked")

        private fun of(account: Int, name: String) = instances.getOrPut(account to name) { Shelf(account, name) }

        /** The values on the phone have been replaced: they are read again. */
        fun reload(account: Int) {
            instances.keys.removeAll { it.first == account }
        }
    }
}
