/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.content.Context
import android.os.Process
import android.os.SystemClock
import org.telegram.messenger.ApplicationLoader

/** Counts for the reports in the service channel. They never leave the phone in any other way. */
object Usage {
    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_usage", Context.MODE_PRIVATE) }
    private var since = 0L
    private var left = 0L
    private var first = true

    val opens get() = store.getInt("opens", 0)
    val seconds get() = store.getLong("seconds", 0) + if (since > 0) (SystemClock.elapsedRealtime() - since) / 1000 else 0
    val starts get() = store.getInt("starts", 0)
    val startMillis get() = store.getLong("startMillis", 0)

    var faults: Int
        get() = store.getInt("faults", 0)
        set(value) = store.edit().putInt("faults", value).apply()

    fun opened() {
        if (since > 0) return
        val now = SystemClock.elapsedRealtime()
        since = now
        val edit = store.edit()
        // a look at the gallery and back is not a new visit
        if (left == 0L || now - left > 30_000) edit.putInt("opens", opens + 1)
        if (first) {
            first = false
            val took = now - Process.getStartElapsedRealtime()
            // after a notification the app has been in memory for long already
            if (took in 1..20_000) edit.putInt("starts", starts + 1).putLong("startMillis", startMillis + took)
        }
        edit.apply()
    }

    @JvmStatic
    fun closed() {
        if (since == 0L) return
        val now = SystemClock.elapsedRealtime()
        val spent = (now - since) / 1000
        since = 0
        left = now
        store.edit().putLong("seconds", store.getLong("seconds", 0) + spent).apply()
    }
}
