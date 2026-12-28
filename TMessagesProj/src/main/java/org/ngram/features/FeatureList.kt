/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.features

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.chat.BlackHole
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.ActionBarMenuItem
import org.telegram.ui.Components.UItem

/** A page with functions to switch, and the search over all of them. */
abstract class FeatureList : BasePreferencesActivity() {
    protected companion object {
        const val SEARCH_ID = 4
        const val FEATURE_ID = 100
        const val QUICK_ID = 1000
    }

    protected var changed = false
    protected var query = ""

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

    protected fun row(feature: Feature): UItem {
        val about = if (org.ngram.admin.Board.isOff(feature)) org.ngram.admin.Board.whyOff(feature) else getString(feature.info).trimEnd('.', '。')
        val item = UItem.asButtonCheck(FEATURE_ID + feature.ordinal, getString(feature.title), about).setChecked(Features.chosen(feature))
        // the line before the switch says that the words open something
        item.drawLine = opens(feature)
        return item
    }

    private fun opens(feature: Feature) = Features.on(feature) && (feature == Feature.UNDO_SEND || Pages.opens(feature))

    /** True when there was something to look for. */
    protected fun found(items: ArrayList<UItem>): Boolean {
        if (query.isEmpty()) return false
        val words = query.lowercase().split(' ')
        val found = Feature.entries.filter { one ->
            val text = (getString(one.title) + " " + getString(one.info)).lowercase()
            words.all { it in text }
        }.sortedByDescending { getString(it.title).contains(query, true) }
        found.forEach { items.add(row(it)) }
        items.add(UItem.asShadow(if (found.isEmpty()) getString(R.string.NoResult) else if (Features.plainMode) getString(R.string.NgramPlainModeInfo) else null))
        return true
    }

    private fun chooseUndoTime() {
        val seconds = org.ngram.chat.UndoSend.SECONDS
        val names = seconds.map { LocaleController.formatPluralString("Seconds", it) }
        org.ngram.ui.Pick.one(context, resourceProvider, getString(R.string.NgramUndoSendTitle), names, seconds.indexOf(org.ngram.chat.UndoSend.seconds)) { i ->
            org.ngram.chat.UndoSend.seconds = seconds[i]
        }?.show()
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        val feature = Feature.entries.getOrNull(item.id - FEATURE_ID) ?: return
        val onSwitch = if (LocaleController.isRTL) x < dp(76f) else x > view.measuredWidth - dp(76f)
        if (!onSwitch && opens(feature)) {
            if (feature == Feature.UNDO_SEND) chooseUndoTime() else Pages.of(feature)?.let { presentFragment(it) }
            return
        }
        toggleBooleanSettingAndRefresh(item) { Features.setChosen(feature, it) }
        changed = true
        if (feature.needsRestart) showRestartBulletin()
        if (feature == Feature.UNDO_SEND && Features.on(feature)) chooseUndoTime()
        if (feature == Feature.GIFT_WATCH) org.ngram.extra.Later.start()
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

    override fun onResume() {
        super.onResume()
        // something may have been switched on the next page
        listView?.adapter?.update(true)
    }

    override fun onFragmentDestroy() {
        super.onFragmentDestroy()
        if (!changed) return
        // screens below were laid out with the old set of features
        notificationCenter.postNotificationName(NotificationCenter.mainUserInfoChanged)
        parentLayout?.rebuildFragments(0)
    }
}
