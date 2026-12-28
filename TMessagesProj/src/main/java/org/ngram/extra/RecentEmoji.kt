/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.ngram.features.Feature
import org.ngram.features.Features

/** The emoji panel shows what was used last, not what was used most. */
object RecentEmoji {
    private const val MOST = 160
    private const val KEY = "recent_emoji"
    private var order: ArrayList<String>? = null

    @JvmStatic
    fun on() = Features.on(Feature.RECENT_EMOJI)

    /** How many are kept; [usual] is Telegram's own number. */
    @JvmStatic
    fun most(usual: Int) = if (on()) MOST else usual

    private fun order() = order ?: ArrayList(ExtraConfig.text(KEY).split('\n').filter { it.isNotEmpty() }).also { order = it }

    @JvmStatic
    fun used(code: String) {
        if (!on()) return
        val order = order()
        if (order.firstOrNull() == code) return
        order.remove(code)
        order.add(0, code)
        while (order.size > MOST) order.removeAt(order.size - 1)
        ExtraConfig.put(KEY, order.joinToString("\n"))
    }

    @JvmStatic
    fun forget(code: String?) {
        val order = order()
        if (code == null) order.clear() else if (!order.remove(code)) return
        ExtraConfig.put(KEY, order.joinToString("\n"))
    }

    /** [list] comes sorted by how often each is used; those never seen here keep that order at the end. */
    @JvmStatic
    fun sort(list: ArrayList<String>) {
        if (!on()) return
        val place = HashMap<String, Int>()
        order().forEachIndexed { i, code -> place[code] = i }
        list.sortBy { place[it] ?: Int.MAX_VALUE }
    }
}
