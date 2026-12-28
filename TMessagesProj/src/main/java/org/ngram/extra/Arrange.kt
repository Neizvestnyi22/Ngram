/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.content.Context
import android.view.View
import androidx.core.content.ContextCompat
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.SharedMediaLayout
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** The order of a row of tabs and which of them are not shown. What is not known here yet keeps its usual place at the end. */
enum class Arrange(val feature: Feature, private val key: String, val title: Int, val info: Int, val tabs: List<Tab>) {
    PROFILE(
        Feature.PROFILE_TABS, "tabs_profile", R.string.FtProfileTabs, R.string.NgramTabsProfileInfo, listOf(
            Tab(SharedMediaLayout.TAB_STORIES, R.string.ProfileStories, R.drawable.msg_menu_stories), Tab(SharedMediaLayout.TAB_GIFTS, R.string.ProfileGifts, R.drawable.msg_gift_premium),
            Tab(SharedMediaLayout.TAB_GROUPUSERS, R.string.GroupMembers, R.drawable.msg_groups), Tab(SharedMediaLayout.TAB_PHOTOVIDEO, R.string.SharedMediaTab2, R.drawable.msg_media),
            Tab(SharedMediaLayout.TAB_FILES, R.string.SharedFilesTab2, R.drawable.msg_sendfile), Tab(SharedMediaLayout.TAB_LINKS, R.string.SharedLinksTab2, R.drawable.msg_link),
            Tab(SharedMediaLayout.TAB_AUDIO, R.string.SharedMusicTab2, R.drawable.msg_filled_data_music), Tab(SharedMediaLayout.TAB_POLL, R.string.SharedPollTab, R.drawable.msg_customize),
            Tab(SharedMediaLayout.TAB_VOICE, R.string.SharedVoiceTab2, R.drawable.msg_voice_unmuted), Tab(SharedMediaLayout.TAB_GIF, R.string.SharedGIFsTab2, R.drawable.msg_gif),
            Tab(SharedMediaLayout.TAB_COMMON_GROUPS, R.string.SharedGroupsTab2, R.drawable.msg_groups), Tab(SharedMediaLayout.TAB_RECOMMENDED_CHANNELS, R.string.SimilarChannelsTab, R.drawable.msg_channel),
        ),
    ),

    /** The numbers are those of MainTabsActivity. The chats are always there. */
    BOTTOM(
        Feature.BOTTOM_BAR, "tabs_bottom", R.string.FtBottomBar, R.string.NgramTabsBottomInfo, listOf(
            Tab(1, R.string.NewsTitle, R.drawable.tabs_news_24), Tab(0, R.string.MainTabsChats, R.drawable.msg_discussion, true), Tab(6, R.string.Feed, R.drawable.msg_media), Tab(2, R.string.MainTabsContacts, R.drawable.msg_contacts),
            Tab(3, R.string.Settings, R.drawable.msg_settings, true), Tab(4, R.string.MainTabsCalls, R.drawable.msg_calls), Tab(5, R.string.MainTabsProfile, R.drawable.msg_openprofile),
        ),
    );

    class Tab(val id: Int, val title: Int, val icon: Int, val always: Boolean = false)

    private fun list(part: String) = ExtraConfig.text(key + part).split(',').mapNotNull { it.toIntOrNull() }

    var order: List<Int>
        get() = list("").filter { id -> tabs.any { it.id == id } }.let { own -> own + tabs.map { it.id }.filterNot { it in own } }
        set(value) = ExtraConfig.put(key, value.joinToString(","))

    var hidden: Set<Int>
        get() = list("_off").toSet()
        set(value) = ExtraConfig.put(key + "_off", value.joinToString(","))

    fun on() = Features.on(feature)

    /** The same tabs, only in the chosen order and without the hidden ones; at least one is left. */
    fun <T> sort(all: List<T>, id: (T) -> Int): List<T> {
        if (!on() || all.size < 2) return all
        val order = order
        val hidden = hidden
        val shown = all.filterNot { id(it) in hidden }.ifEmpty { listOf(all.first()) }
        return shown.withIndex().sortedBy { (i, tab) -> order.indexOf(id(tab)).let { if (it < 0) 1000 + i else it } }.map { it.value }
    }

    companion object {
        @JvmStatic
        fun bottom(all: IntArray): IntArray = BOTTOM.sort(all.toList()) { it }.toIntArray()

        /** How many of the tabs were taken out goes to the caller, which counts what has changed. */
        @JvmStatic
        fun profile(all: ArrayList<android.util.Pair<Int, CharSequence>>): Int {
            val was = all.size
            val now = PROFILE.sort(all) { it.first }
            all.clear()
            all.addAll(now)
            return was - now.size
        }
    }
}

class ArrangeActivity(private val what: Arrange) : BasePreferencesActivity() {
    private val order = ArrayList(what.order)
    private val hidden = HashSet(what.hidden)
    private val handle by lazy { ContextCompat.getDrawable(context, R.drawable.list_reorder) }

    override fun getTitle(): String = getString(what.title)

    override fun createView(context: Context): View = super.createView(context).also {
        listView.allowReorder(true)
        listView.listenReorder { _, items ->
            order.clear()
            order.addAll(items.map { it.id - TAB })
            save()
        }
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        adapter.whiteSectionStart()
        items.add(UItem.asHeader(getString(R.string.NgramTabsOrder)))
        adapter.reorderSectionStart()
        for (id in order) {
            val tab = what.tabs.first { it.id == id }
            items.add(UItem.asButton(TAB + id, if (id in hidden) R.drawable.msg_archive_hide else tab.icon, getString(tab.title), if (id in hidden) getString(R.string.NgramTabsHidden) else "").apply { object2 = handle })
        }
        adapter.reorderSectionEnd()
        adapter.whiteSectionEnd()
        items.add(UItem.asShadow(getString(what.info)))
        items.add(UItem.asButton(RESET, R.drawable.msg_reset, getString(R.string.Reset)))
        items.add(UItem.asShadow(null))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id == RESET) {
            order.clear()
            order.addAll(what.tabs.map { it.id })
            hidden.clear()
        } else {
            val tab = what.tabs.firstOrNull { it.id == item.id - TAB } ?: return
            if (tab.always) {
                BulletinFactory.of(this).createSimpleBulletin(R.raw.info, getString(R.string.NgramTabsAlways)).show()
                return
            }
            if (!hidden.remove(tab.id)) hidden.add(tab.id)
        }
        save()
        listView.adapter.update(true)
    }

    private fun save() {
        what.order = order
        what.hidden = hidden
        NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.feedTabVisibleToggled)
    }

    private companion object {
        const val RESET = 1
        const val TAB = 100
    }
}
