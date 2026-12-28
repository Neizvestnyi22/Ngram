/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.features

import android.view.View
import org.telegram.ui.ActionBar.ActionBarMenuItem
import android.widget.EditText
import android.content.Context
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
        const val EXTRAS_ID = 3
        const val SEARCH_ID = 4
        const val GROUP_ID = 10
        const val FEATURE_ID = 100
    }

    private var changed = false
    private var query = ""

    override fun createView(context: Context): View = super.createView(context).also {
        actionBar.createMenu().addItem(SEARCH_ID, R.drawable.outline_header_search).setIsSearchField(true)
            .setActionBarMenuItemSearchListener(object : ActionBarMenuItem.ActionBarMenuItemSearchListener() {
                override fun onSearchCollapse() = look("")
                override fun onTextChanged(editText: EditText) = look(editText.text.toString().trim())
            }).setSearchFieldHint(getString(R.string.Search))
    }

    private fun look(words: String) {
        if (query == words) return
        query = words
        listView.adapter.update(true)
        listView.scrollToPosition(0)
    }

    private fun row(feature: Feature) = uCheck(
        FEATURE_ID + feature.ordinal, getString(feature.title), Features.chosen(feature),
        if (org.ngram.admin.Board.isOff(feature)) org.ngram.admin.Board.whyOff(feature) else getString(feature.info).trimEnd('.', '。'), searchable = false,
    )

    override fun getTitle(): String = getString(R.string.NgramFeatures)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val plain = Features.plainMode
        if (query.isNotEmpty()) {
            val words = query.lowercase().split(' ')
            val found = Feature.entries.filter { one ->
                val text = (getString(one.title) + " " + getString(one.info)).lowercase()
                words.all { it in text }
            }.sortedByDescending { getString(it.title).contains(query, true) }
            found.forEach { items.add(row(it)) }
            items.add(UItem.asShadow(if (found.isEmpty()) getString(R.string.NoResult) else if (plain) getString(R.string.NgramPlainModeInfo) else null))
            return
        }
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
                if (group == FeatureGroup.EXTRA) items.add(UItem.asButton(EXTRAS_ID, R.drawable.msg_customize, getString(R.string.NgramExtrasOpen)).accent())
                for (feature in features) items.add(row(feature))
            }
            items.add(UItem.asShadow(if (group == FeatureGroup.entries.last()) getString(R.string.NgramFeaturesInfo) else null))
        }
        addNetwork(items)
    }

    private fun chooseUndoTime() {
        val seconds = org.ngram.chat.UndoSend.SECONDS
        val names = seconds.map { org.telegram.messenger.LocaleController.formatPluralString("Seconds", it) }
        org.ngram.ui.Pick.one(context, resourceProvider, getString(R.string.NgramUndoSendTitle), names, seconds.indexOf(org.ngram.chat.UndoSend.seconds)) { i ->
            org.ngram.chat.UndoSend.seconds = seconds[i]
        }?.show()
    }

    private fun addNetwork(items: ArrayList<UItem>) {
        items.add(UItem.asHeader(getString(R.string.NgramExperiments)))
        items.add(uCheck(RUST_NETWORK_ID, getString(R.string.NgramRustNetwork), RustNetwork.chosen(), searchable = false))
        items.add(UItem.asShadow(getString(R.string.NgramRustNetworkInfo)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when {
            item.id == PLAIN_MODE_ID -> toggleBooleanSettingAndRefresh(item) { Features.plainMode = it }
            item.id == EXTRAS_ID -> return run { presentFragment(org.ngram.extra.ExtrasActivity()) }
            item.id == RUST_NETWORK_ID -> {
                toggleBooleanSettingAndRefresh(item) { RustNetwork.choose(it) }
                showRestartBulletin()
                return
            }
            item.id >= FEATURE_ID -> {
                val feature = Feature.entries.getOrNull(item.id - FEATURE_ID) ?: return
                toggleBooleanSettingAndRefresh(item) { Features.setChosen(feature, it) }
                if (feature.needsRestart) showRestartBulletin()
                if (feature == Feature.UNDO_SEND && Features.on(feature)) chooseUndoTime()
                if (feature == Feature.ANIMATION_SPEED) org.ngram.extra.AnimationSpeed.apply()
                if (feature == Feature.LIVING_STATUS && org.ngram.extra.LivingStatus.mode != org.ngram.extra.LivingStatus.OFF) {
                    if (Features.on(feature)) org.ngram.extra.LivingStatus.start() else org.ngram.extra.LivingStatus.restore()
                }
                if (feature == Feature.FONTS) {
                    org.ngram.fonts.Fonts.refresh()
                    parentLayout?.rebuildFragments(org.telegram.ui.ActionBar.INavigationLayout.REBUILD_FLAG_REBUILD_LAST)
                }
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
