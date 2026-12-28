/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import kotlin.reflect.KMutableProperty0

/** One value out of a few. */
internal class ClipsChoice(val title: Int, val icon: Int, val option: KMutableProperty0<Int>, val values: List<Int>, val name: (Int) -> String) {
    val now get() = name(option.get())

    fun ask(screen: BasePreferencesActivity, done: () -> Unit) {
        screen.showDialog(
            org.ngram.ui.Pick.one(screen.context, screen.resourceProvider, getString(title), values.map { name(it) }, values.indexOf(option.get())) { which ->
                option.set(values[which])
                done()
            } ?: return,
        )
    }
}

/** Which posts come into the clips at all, and in what order. */
class ClipsFiltersActivity : BasePreferencesActivity() {

    private val any = getString(R.string.NgramClipsAnyLength)

    private fun atLeast(value: Int) = if (value == 0) any else formatString(R.string.NgramClipsAtLeast, LocaleController.formatShortNumber(value, null))

    private fun seconds(count: Int) = LocaleController.formatPluralString("Seconds", count)

    private val posts = listOf(
        ClipsChoice(R.string.NgramClipsAge, R.drawable.msg_calendar2, ClipsConfig::age, ClipsConfig.AGES.indices.toList()) { if (it == 0) any else LocaleController.formatPluralString("Days", ClipsConfig.AGES[it]) },
        ClipsChoice(R.string.NgramFiltersTags, R.drawable.menu_hashtag, ClipsConfig::tagged, listOf(ClipsConfig.TAGS_SHOW, ClipsConfig.TAGS_FEW, ClipsConfig.TAGS_LAST, ClipsConfig.TAGS_HIDE)) {
            getString(when (it) { ClipsConfig.TAGS_SHOW -> R.string.NgramFiltersTagsShow; ClipsConfig.TAGS_FEW -> R.string.NgramFiltersTagsFew; ClipsConfig.TAGS_LAST -> R.string.NgramFiltersTagsLast; else -> R.string.NgramFiltersTagsHide })
        },
        ClipsChoice(R.string.NgramClipsViews, R.drawable.msg_stats, ClipsConfig::leastViews, listOf(0, 100, 1000, 10_000, 100_000), ::atLeast),
    )
    private val channels = listOf(
        ClipsChoice(R.string.NgramClipsFollowers, R.drawable.msg_groups, ClipsConfig::leastFollowers, listOf(0, 100, 1000, 10_000, 100_000), ::atLeast),
        ClipsChoice(R.string.NgramFiltersMost, R.drawable.msg_groups, ClipsConfig::mostFollowers, listOf(0, 1000, 5000, 20_000, 100_000, 500_000)) { if (it == 0) any else formatString(R.string.NgramFiltersAtMost, LocaleController.formatShortNumber(it, null)) },
    )
    private val videos = listOf(
        ClipsChoice(R.string.NgramClipsShape, R.drawable.msg_photo_rotate, ClipsConfig::shape, listOf(0, 1, 2)) { arrayOf(any, getString(R.string.NgramClipsUpright), getString(R.string.NgramClipsLying))[it] },
        ClipsChoice(R.string.NgramClipsShortest, R.drawable.msg_autodelete, ClipsConfig::shortest, ClipsConfig.SHORTEST.indices.toList()) { if (it == 0) any else seconds(ClipsConfig.SHORTEST[it]) },
    )
    private val all = ORDERS + posts + channels + videos

    override fun getTitle(): String = getString(R.string.NgramFilters)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        fun add(some: List<ClipsChoice>) = some.forEach { items.add(uButton(CHOICE + all.indexOf(it), getString(it.title), it.icon, it.now, searchable = false)) }
        fun check(id: Int, title: Int, on: Boolean, info: Int) = items.add(uCheck(id, getString(title), on, getString(info), searchable = false))
        items.add(UItem.asHeader(getString(R.string.NgramFiltersOrder)))
        add(ORDERS)
        items.add(UItem.asShadow(getString(R.string.NgramFiltersOrderInfo)))
        items.add(UItem.asHeader(getString(R.string.NgramFiltersPosts)))
        add(posts)
        check(REPOSTS, R.string.NgramFiltersReposts, ClipsConfig.noReposts, R.string.NgramFiltersRepostsInfo)
        check(CALLS, R.string.NgramFiltersCalls, ClipsConfig.noCalls, R.string.NgramFiltersCallsInfo)
        check(SEEN, R.string.NgramClipsHideSeen, ClipsConfig.hideSeen, R.string.NgramClipsHideSeenInfo)
        check(PHOTOS, R.string.NgramClipsPhotos, ClipsConfig.photos, R.string.NgramClipsPhotosInfo)
        items.add(UItem.asShadow(getString(R.string.NgramFiltersTagsInfo)))
        items.add(UItem.asHeader(getString(R.string.NgramFiltersChannels)))
        add(channels)
        items.add(UItem.asShadow(null))
        items.add(UItem.asHeader(getString(R.string.NgramClipsLength)))
        items.add(UItem.asSlideView(LENGTH, arrayOf(formatString(R.string.NgramClipsMinutes, 1), formatString(R.string.NgramClipsMinutes, 3), formatString(R.string.NgramClipsMinutes, 10), any), ClipsConfig.length) { ClipsConfig.length = it })
        add(videos)
        items.add(UItem.asShadow(null))
        if (ClipsConfig.filters > 0) {
            items.add(uButton(RESET, getString(R.string.NgramFiltersReset), R.drawable.msg_reset, red = true, searchable = false))
            items.add(UItem.asShadow(null))
        }
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            REPOSTS -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.noReposts = it }
            CALLS -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.noCalls = it }
            SEEN -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.hideSeen = it }
            PHOTOS -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.photos = it }
            RESET -> {
                ClipsConfig.resetFilters()
                listView.adapter.update(true)
            }
            else -> all.getOrNull(item.id - CHOICE)?.ask(this) { listView.adapter.update(true) }
        }
    }

    internal companion object {
        private const val REPOSTS = 1
        private const val CALLS = 2
        private const val SEEN = 3
        private const val PHOTOS = 4
        private const val RESET = 5
        private const val LENGTH = 6
        private const val CHOICE = 100

        fun name(order: Int) = getString(when (order) {
            ClipsConfig.BY_INTEREST -> R.string.NgramFiltersByInterest
            ClipsConfig.BY_VIEWS -> R.string.NgramFiltersByViews
            ClipsConfig.IN_TURN -> R.string.NgramFiltersInTurn
            else -> R.string.NgramFiltersByTime
        })

        val ORDERS = listOf(
            ClipsChoice(R.string.NgramFiltersOrderPublic, R.drawable.msg_customize, ClipsConfig::order, listOf(ClipsConfig.BY_INTEREST, ClipsConfig.BY_TIME, ClipsConfig.BY_VIEWS), ::name),
            ClipsChoice(R.string.NgramFiltersOrderOwn, R.drawable.msg_channel, ClipsConfig::addedOrder, listOf(ClipsConfig.BY_TIME, ClipsConfig.IN_TURN, ClipsConfig.BY_INTEREST), ::name),
        )
    }
}
