/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.features

import android.view.View
import org.ngram.core.RustNetwork
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.SettingsActivity.SettingCell

/** The control centre: what is used often, the functions by topic, and the switches for many of them at once. */
class FeaturesActivity : FeatureList() {
    private companion object {
        const val PLAIN_MODE_ID = 1
        const val RUST_NETWORK_ID = 2
        const val EDIT_ID = 3
        const val GROUP_ID = 10
        const val TOPIC_ID = 30
    }

    override fun getTitle(): String = getString(R.string.NgramFeatures)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        if (found(items)) return
        val plain = Features.plainMode
        if (!plain) {
            items.add(UItem.asHeader(getString(R.string.NgramQuick)))
            for (one in Pages.quick) if (Features.on(one)) items.add(UItem.asButton(QUICK_ID + one.ordinal, Pages.icon(one), getString(Pages.title(one))))
            items.add(UItem.asButton(EDIT_ID, R.drawable.msg_edit, getString(R.string.NgramQuickChange)).accent())
            items.add(UItem.asShadow(null))
            for (topic in Topic.entries) {
                val all = topic.features
                items.add(SettingCell.Factory.of(TOPIC_ID + topic.ordinal, topic.color.top, topic.color.bottom, topic.icon, getString(topic.title), null, formatString(R.string.NgramOf, all.count { Features.on(it) }, all.size)))
            }
            items.add(UItem.asShadow(getString(R.string.NgramFeaturesInfo)))
        }
        items.add(uCheck(PLAIN_MODE_ID, getString(R.string.NgramPlainMode), plain, searchable = false))
        items.add(UItem.asShadow(getString(R.string.NgramPlainModeInfo)))
        if (!plain) {
            items.add(UItem.asHeader(getString(R.string.NgramAtOnce)))
            for (group in FeatureGroup.entries) {
                val all = Feature.entries.filter { it.group == group }
                items.add(uCheck(GROUP_ID + group.ordinal, getString(group.title), Features.groupOn(group), formatString(R.string.NgramFeatureCount, all.count { Features.on(it) }, all.size), searchable = false))
            }
            items.add(UItem.asShadow(getString(R.string.NgramAtOnceInfo)))
        }
        items.add(UItem.asHeader(getString(R.string.NgramExperiments)))
        items.add(uCheck(RUST_NETWORK_ID, getString(R.string.NgramRustNetwork), RustNetwork.chosen(), searchable = false))
        items.add(UItem.asShadow(getString(R.string.NgramRustNetworkInfo)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            PLAIN_MODE_ID -> toggleBooleanSettingAndRefresh(item) { Features.plainMode = it }
            RUST_NETWORK_ID -> {
                toggleBooleanSettingAndRefresh(item) { RustNetwork.choose(it) }
                showRestartBulletin()
                return
            }
            EDIT_ID -> return run { presentFragment(QuickActivity()) }
            in GROUP_ID until TOPIC_ID -> toggleBooleanSettingAndRefresh(item) { Features.setGroupOn(FeatureGroup.entries[item.id - GROUP_ID], it) }
            in TOPIC_ID until FEATURE_ID -> return run { presentFragment(TopicActivity(Topic.entries[item.id - TOPIC_ID])) }
            in FEATURE_ID until QUICK_ID -> return super.onClick(item, view, position, x, y)
            else -> return run { Feature.entries.getOrNull(item.id - QUICK_ID)?.let(Pages::of)?.let { presentFragment(it) } }
        }
        changed = true
    }
}

/** The functions of one topic. */
class TopicActivity(private val topic: Topic) : FeatureList() {
    override fun getTitle(): String = getString(topic.title)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        if (found(items)) return
        for (one in topic.features) items.add(row(one))
        items.add(UItem.asShadow(getString(R.string.NgramTopicInfo)))
    }
}

/** What stands at the top of the functions: pressed first, stands first. */
class QuickActivity : com.exteragram.messenger.preferences.BasePreferencesActivity() {
    override fun getTitle(): String = getString(R.string.NgramQuick)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val chosen = Pages.quick
        for (one in chosen + Pages.ALL.filter { it !in chosen }) if (Features.on(one)) items.add(uCheck(1 + one.ordinal, getString(Pages.title(one)), one in chosen, searchable = false))
        items.add(UItem.asShadow(getString(R.string.NgramQuickOrder)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        val one = Feature.entries.getOrNull(item.id - 1) ?: return
        toggleBooleanSettingAndRefresh(item) { Pages.quick = if (it) Pages.quick + one else Pages.quick - one }
    }
}
