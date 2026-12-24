/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.cooldown

import android.content.Context
import android.os.SystemClock
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MessagesController
import org.telegram.messenger.UserObject
import org.telegram.ui.LaunchActivity
import java.util.Calendar
import java.util.Date

/** Locks a private chat for one night. The lock lives on the device, the other person does not know about it. */
object Cooldown {

    /** Times are in milliseconds. */
    class Lock(@JvmField val from: Long, @JvmField val until: Long, @JvmField val made: Long) {
        val canBeRemoved get() = System.currentTimeMillis() - made >= HOLD
        val removableAt get() = made + HOLD
    }

    private const val HOLD = 12 * 3_600_000L
    private const val PAUSE = 30 * 60_000L

    private val preferences by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_cooldown", Context.MODE_PRIVATE) }
    private var passed = ""
    private var passedAt = 0L

    private fun key(account: Int, dialog: Long) = "${account}_$dialog"

    @JvmStatic
    fun isOffered(account: Int, dialog: Long): Boolean {
        if (!Features.on(Feature.COOLDOWN) || !DialogObject.isUserDialog(dialog)) return false
        val user = MessagesController.getInstance(account).getUser(dialog) ?: return false
        return !user.self && !user.bot && !UserObject.isService(user.id) && !UserObject.isReplyUser(user)
    }

    @JvmStatic
    fun of(account: Int, dialog: Long): Lock? {
        val saved = preferences.getString(key(account, dialog), null)?.split(' ')?.mapNotNull { it.toLongOrNull() } ?: return null
        if (saved.size != 3 || saved[1] < System.currentTimeMillis()) return null
        return Lock(saved[0], saved[1], saved[2])
    }

    @JvmStatic
    fun isActive(account: Int, dialog: Long): Boolean {
        if (!Features.on(Feature.COOLDOWN)) return false
        val lock = of(account, dialog) ?: return false
        return System.currentTimeMillis() in lock.from..lock.until
    }

    /** [from] and [until] are minutes of a day; the nearest such night is locked. */
    fun set(account: Int, dialog: Long, from: Int, until: Int): Lock {
        val now = System.currentTimeMillis()
        var end = at(until, 0)
        var start = at(from, 0)
        if (end <= start) end = at(until, 1)
        if (end <= now) {
            start = at(from, 1)
            end = at(until, if (until <= from) 2 else 1)
        } else if (until <= from && at(until, 0) > now) {
            // it is already past midnight of this very night
            start = at(from, -1)
            end = at(until, 0)
        }
        val lock = Lock(start, end, now)
        preferences.edit().putString(key(account, dialog), "$start $end $now").remove("pause_" + key(account, dialog)).apply()
        return lock
    }

    fun remove(account: Int, dialog: Long) = preferences.edit().remove(key(account, dialog)).remove("pause_" + key(account, dialog)).apply()

    private fun at(minutes: Int, day: Int): Long = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, day)
        set(Calendar.HOUR_OF_DAY, minutes / 60)
        set(Calendar.MINUTE, minutes % 60)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** When the game can be played again after a lost round, or 0. */
    fun pausedUntil(account: Int, dialog: Long) = preferences.getLong("pause_" + key(account, dialog), 0).takeIf { it > System.currentTimeMillis() } ?: 0

    fun lost(account: Int, dialog: Long) = preferences.edit().putLong("pause_" + key(account, dialog), System.currentTimeMillis() + PAUSE).apply()

    @JvmStatic
    fun time(at: Long): String = LocaleController.getInstance().formatterDay.format(Date(at))

    /**
     * Stops a message to a locked chat and offers the game. [send] runs once the game is won.
     * Returns false when nothing has to be stopped.
     */
    @JvmStatic
    fun stops(account: Int, dialog: Long, send: Runnable): Boolean {
        if (!isActive(account, dialog)) return false
        if (passed == key(account, dialog) && SystemClock.elapsedRealtime() - passedAt < 3000) return false
        val fragment = LaunchActivity.getSafeLastFragment() ?: return false
        if (fragment.context == null) return false
        CooldownGate(fragment.context, fragment.resourceProvider, account, dialog) {
            passed = key(account, dialog)
            passedAt = SystemClock.elapsedRealtime()
            send.run()
        }.show()
        return true
    }
}
