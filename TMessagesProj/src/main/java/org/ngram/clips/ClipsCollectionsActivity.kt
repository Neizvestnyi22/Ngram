/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** Collections of channels from the open list and a feed for every topic. */
class ClipsCollectionsActivity : BasePreferencesActivity() {

    private var rows: List<ClipsFeed.Focus> = emptyList()

    override fun getTitle(): String = getString(R.string.NgramClipsCollections)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val rows = ArrayList<ClipsFeed.Focus>()
        fun add(icon: Int, focus: ClipsFeed.Focus, count: Int) {
            rows.add(focus)
            items.add(uButton(rows.size, focus.title, icon, if (count > 0) count.toString() else null, searchable = false))
        }
        val all = Catalogue.all()
        val day = (System.currentTimeMillis() / 86_400_000L).toInt()
        val new = all.filter { it.since in day - 14..day }.sortedWith(compareByDescending<Catalogue.Channel> { it.since }.thenByDescending { it.score }).take(30)
        // on the first day everything is new
        val fresh = if (new.size < all.size) new else emptyList()
        if (Catalogue.collections.isNotEmpty() || fresh.isNotEmpty()) {
            items.add(UItem.asHeader(getString(R.string.NgramClipsCollectionsChosen)))
            for (one in Catalogue.collections) add(R.drawable.msg_folders, ClipsFeed.Focus(one.title, names = one.channels), one.channels.size)
            if (fresh.isNotEmpty()) add(R.drawable.msg_recent, ClipsFeed.Focus(getString(R.string.NgramClipsNew), names = fresh.map { it.name }), fresh.size)
            items.add(UItem.asShadow(null))
        }
        items.add(uButton(SHARE, getString(R.string.NgramClipsRecommend), R.drawable.msg_channel, accent = true, searchable = false))
        items.add(UItem.asShadow(formatString(R.string.NgramClipsRecommendInfo, all.size)))
        items.add(UItem.asHeader(getString(R.string.NgramClipsTopics)))
        val counts = all.flatMap { it.topics }.groupingBy { it }.eachCount()
        val chosen = ClipsConfig.topics
        for (topic in ClipsTopic.entries.sortedByDescending { it in chosen }) add(R.drawable.msg_topics, ClipsFeed.Focus(getString(topic.title), topic = topic), counts[topic] ?: 0)
        items.add(UItem.asShadow(null))
        this.rows = rows
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id == SHARE) presentFragment(ClipsRecommendActivity()) else rows.getOrNull(item.id - 1)?.let { presentFragment(ClipsActivity(it)) }
    }

    private companion object {
        const val SHARE = 1000
    }
}
