/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.content.Context
import androidx.core.content.edit
import org.telegram.messenger.ApplicationLoader

/**
 * Numbers that are open anyway: what GitHub counts, and what people do in the open group. The app itself does not report
 * on anybody. The numbers of each day are kept on this phone, so that it can be seen how they grow.
 */
internal object Stats {
    enum class What(val key: String) { DOWNLOADS("downloads"), STARS("stars"), MEMBERS("members") }

    private const val KEPT = 400
    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_stats", Context.MODE_PRIVATE) }

    private fun today() = System.currentTimeMillis() / 86_400_000L

    /** The last number of a day stays. */
    fun put(what: What, value: Int, day: Long = today()) {
        if (value < 0) return
        val all = days(what) + (day to value)
        store.edit { putString(what.key, all.entries.sortedBy { it.key }.takeLast(KEPT).joinToString(" ") { "${it.key}:${it.value}" }) }
    }

    fun days(what: What): Map<Long, Int> = parse(store.getString(what.key, null).orEmpty())

    internal fun parse(text: String): Map<Long, Int> = text.split(' ').mapNotNull { one ->
        val (day, value) = one.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
        (day.toLongOrNull() ?: return@mapNotNull null) to (value.toIntOrNull() ?: return@mapNotNull null)
    }.toMap()

    /** How much it has grown in [days]; null while there is nothing old enough to compare with. */
    fun growth(all: Map<Long, Int>, days: Int, today: Long = today()): Int? {
        val now = all.maxByOrNull { it.key }?.value ?: return null
        val then = all.filterKeys { it <= today - days }.maxByOrNull { it.key }?.value ?: return null
        return now - then
    }

    /** How much came on each of the last days; a day without a number shares with the next one that has it. */
    fun daily(all: Map<Long, Int>, count: Int, today: Long = today()): List<Int> {
        val known = all.entries.sortedBy { it.key }
        return ((today - count + 1)..today).map { day ->
            val after = known.firstOrNull { it.key >= day } ?: return@map 0
            val before = known.lastOrNull { it.key < day } ?: return@map 0
            ((after.value - before.value) / (after.key - before.key).toFloat()).let { Math.round(it) }.coerceAtLeast(0)
        }
    }
}
