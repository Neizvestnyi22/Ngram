/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** What "For you" looks for in the public channels. */
class ClipsTopicsActivity : BasePreferencesActivity() {

    override fun getTitle(): String = getString(R.string.NgramClipsTopics)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val chosen = ClipsConfig.topics
        fun add(topics: List<ClipsTopic>) {
            for (topic in topics) items.add(uCheck(topic, getString(topic.title), topic in chosen, topic.tags.joinToString(" ") { "#$it" }, searchable = false))
        }
        items.add(UItem.asHeader(getString(R.string.NgramClipsTopicsNews)))
        add(ClipsTopic.NEWS_TAB)
        items.add(UItem.asShadow(getString(R.string.NgramClipsTopicsNewsInfo)))
        items.add(UItem.asHeader(getString(R.string.NgramClipsTopicsMore)))
        add(ClipsTopic.entries - ClipsTopic.NEWS_TAB.toSet())
        items.add(UItem.asShadow(getString(R.string.NgramClipsTopicsInfo)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        val topic = ClipsTopic.entries.getOrNull(item.id - 1) ?: return
        toggleBooleanSettingAndRefresh(item) { on -> ClipsConfig.topics = if (on) ClipsConfig.topics + topic else ClipsConfig.topics - topic }
    }
}
