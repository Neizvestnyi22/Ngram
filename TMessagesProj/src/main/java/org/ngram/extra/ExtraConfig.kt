/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.content.Context
import android.content.SharedPreferences
import org.telegram.messenger.ApplicationLoader

/** What the user has set for the functions of this package. Read often, so each value is kept in memory by the storage. */
object ExtraConfig {
    val preferences: SharedPreferences by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_extra", Context.MODE_PRIVATE) }

    fun int(key: String, usual: Int) = preferences.getInt(key, usual)
    fun long(key: String, usual: Long) = preferences.getLong(key, usual)
    fun flag(key: String, usual: Boolean) = preferences.getBoolean(key, usual)
    fun text(key: String, usual: String = "") = preferences.getString(key, usual) ?: usual

    /** Waits until it is written; false when it could not be. */
    fun putNow(key: String, value: String): Boolean = preferences.edit().putString(key, value).commit()

    fun put(key: String, value: Any?) {
        val editor = preferences.edit()
        when (value) {
            null -> editor.remove(key)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            is Boolean -> editor.putBoolean(key, value)
            else -> editor.putString(key, value.toString())
        }
        editor.apply()
    }
}
