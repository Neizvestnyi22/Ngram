/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.os.SystemClock
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.R
import kotlin.math.ceil

/** How fast a file goes and how long it still takes, for the line under its name. Used from the main thread. */
object LoadSpeed {
    private const val FORGET_MS = 15_000L
    private const val STEP_MS = 400L

    private class Way(var bytes: Long, var at: Long) {
        var speed = 0.0
    }

    private val ways = object : LinkedHashMap<String, Way>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Way>?) = size > 64
    }

    @JvmStatic
    fun on() = Features.on(Feature.LOAD_SPEED)

    /** Longest first; the cell takes the first that fits. Empty while the speed is not known yet. */
    @JvmStatic
    fun lines(key: String, loaded: Long, total: Long): Array<String> {
        if (!on() || total <= 0 || loaded >= total) return emptyArray()
        val speed = speed(key, loaded, SystemClock.elapsedRealtime())
        if (speed < 1) return emptyArray()
        val percent = (loaded * 100 / total).toString() + "%"
        val fast = formatString(R.string.NgramPerSecond, AndroidUtilities.formatFileSize(speed.toLong()))
        val left = left(ceil((total - loaded) / speed).toLong())
        return arrayOf("$percent · $fast · $left", "$fast · $left", "$percent · $left", left)
    }

    internal fun speed(key: String, loaded: Long, now: Long): Double {
        val way = ways[key]
        if (way == null || loaded < way.bytes || now - way.at > FORGET_MS) {
            ways[key] = Way(loaded, now)
            return 0.0
        }
        val passed = now - way.at
        if (passed >= STEP_MS) {
            val fresh = (loaded - way.bytes) * 1000.0 / passed
            // a load goes in jumps: the old speed counts for more, but a stop is seen soon
            way.speed = if (way.speed == 0.0) fresh else way.speed * .7 + fresh * .3
            way.bytes = loaded
            way.at = now
        }
        return way.speed
    }

    internal fun left(seconds: Long): String = when {
        seconds < 60 -> formatString(R.string.NgramLeftSeconds, seconds.toInt())
        seconds < 3600 -> formatString(R.string.NgramLeftMinutes, (seconds / 60).toInt(), (seconds % 60).toInt())
        else -> formatString(R.string.NgramLeftHours, (seconds / 3600).toInt(), (seconds % 3600 / 60).toInt())
    }
}
