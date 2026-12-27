/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.features

import android.view.View
import android.view.ViewGroup
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.chat.BlackHole
import org.ngram.core.RustNetwork
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** The control centre: one switch for all extras, one per group and one per feature. */
class FeaturesActivity : BasePreferencesActivity() {

    private companion object {
        const val PLAIN_MODE_ID = 1
        const val RUST_NETWORK_ID = 2
        const val LINK_ID = 900
        const val GROUP_ID = 10
        const val FEATURE_ID = 100
    }

    private var changed = false

    override fun getTitle(): String = getString(R.string.NgramFeatures)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val plain = Features.plainMode
        items.add(uCheck(PLAIN_MODE_ID, getString(R.string.NgramPlainMode), plain, searchable = false))
        items.add(UItem.asShadow(getString(R.string.NgramPlainModeInfo)))
        if (plain) {
            addNetwork(items)
            return
        }

        for (group in FeatureGroup.entries) {
            val features = Feature.entries.filter { it.group == group }
            if (features.isEmpty()) continue
            val groupOn = Features.groupOn(group)
            items.add(UItem.asHeader(getString(group.title)))
            items.add(
                uCheck(
                    GROUP_ID + group.ordinal, getString(R.string.NgramGroupAll), groupOn,
                    formatString(R.string.NgramFeatureCount, features.count { Features.on(it) }, features.size),
                    searchable = false,
                )
            )
            if (groupOn) {
                for (feature in features) {
                    items.add(
                        uCheck(
                            FEATURE_ID + feature.ordinal, getString(feature.title), Features.chosen(feature),
                            if (org.ngram.admin.Board.isOff(feature)) org.ngram.admin.Board.whyOff(feature) else getString(feature.info), searchable = false,
                        )
                    )
                }
            }
            items.add(UItem.asShadow(if (group == FeatureGroup.entries.last()) getString(R.string.NgramFeaturesInfo) else null))
        }
        addNetwork(items)
        val links = org.ngram.admin.Board.links
        if (links.isEmpty()) return
        items.add(UItem.asHeader(getString(R.string.NgramLinks)))
        links.forEachIndexed { i, link -> items.add(UItem.asButton(LINK_ID + i, R.drawable.msg_link2, link.title)) }
        items.add(UItem.asShadow(null))
    }

    private fun addNetwork(items: ArrayList<UItem>) {
        items.add(UItem.asHeader(getString(R.string.NgramExperiments)))
        items.add(uCheck(RUST_NETWORK_ID, getString(R.string.NgramRustNetwork), RustNetwork.chosen(), searchable = false))
        items.add(UItem.asShadow(getString(R.string.NgramRustNetworkInfo)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when {
            item.id in LINK_ID until LINK_ID + 10 -> org.ngram.admin.Board.links.getOrNull(item.id - LINK_ID)?.let { org.telegram.messenger.browser.Browser.openUrl(context, it.url) }
            item.id == PLAIN_MODE_ID -> toggleBooleanSettingAndRefresh(item) { Features.plainMode = it }
            item.id == RUST_NETWORK_ID -> {
                toggleBooleanSettingAndRefresh(item) { RustNetwork.choose(it) }
                showRestartBulletin()
                return
            }
            item.id >= FEATURE_ID -> {
                val feature = Feature.entries.getOrNull(item.id - FEATURE_ID) ?: return
                toggleBooleanSettingAndRefresh(item) { Features.setChosen(feature, it) }
                if (feature.needsRestart) showRestartBulletin()
                // it is rare to see: only when a history is cleared
                if (feature == Feature.BLACK_HOLE && Features.on(feature)) BlackHole.play(listView.parent as? ViewGroup, listView)
            }
            item.id >= GROUP_ID -> {
                val group = FeatureGroup.entries.getOrNull(item.id - GROUP_ID) ?: return
                toggleBooleanSettingAndRefresh(item) { Features.setGroupOn(group, it) }
            }
            else -> return
        }
        changed = true
    }

    override fun onFragmentDestroy() {
        super.onFragmentDestroy()
        if (!changed) return
        // screens below were laid out with the old set of features
        notificationCenter.postNotificationName(NotificationCenter.mainUserInfoChanged)
        parentLayout?.rebuildFragments(0)
    }
}
