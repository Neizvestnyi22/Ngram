/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.util.TypedValue
import android.view.View
import android.widget.TextView
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.ui.WordsDialog
import com.exteragram.messenger.ai.AiController
import com.exteragram.messenger.ai.ui.activities.AiPreferencesActivity
import org.ngram.features.Feature
import org.ngram.guard.Reports
import org.ngram.features.Features
import org.ngram.ui.named
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.Dictation.DictationAsr
import kotlin.reflect.KMutableProperty0

/** What the clips show, how they play and how the "For you" order is made. */
class ClipsSettingsActivity(private val feed: ClipsFeed? = null) : BasePreferencesActivity() {

    private enum class Row {
        FILTERS, ORDER, ORDER_OWN, MUTED, BACKDROP, PRELOAD, DOUBLE_TAP, HOLD_SPEED, CAPTIONS, COUNTERS,
        AI, WISH, AI_TASTE, AI_SETUP, TOPICS, MODE, LOVED, BLOCKED, HIDDEN, LEARNED, FORGET,
        BY_TAGS, CATALOGUE, LANGUAGES, INCOGNITO, STATS,
        AT_END, KEEP_SPEED, HOLD_RATE, EDGE_SEEK, ZOOM, RESUME, WIFI_PRELOAD, SAVER, BREAK, NIGHT, START_ADDED,
        CAPTION_SIZE, CAPTION_LINES, LEFT_HANDED, SAVE_BUTTON, SHARE_BUTTON, PROGRESS, THREADS, WIDE, QUICK_EMOJI, COMMENT_ORDER,
        COLLECTIONS, QUALITY, AHEAD, KEEP_FEED, SWIPE, VOLUME, HAPTICS, DAY_LIMIT, SHOW_TOPIC, SHOW_WHY, CLEAR_HISTORY, DEPTH, TOGETHER, KEEP_FILES, FREE_FILES,
    }

    /** The switches that do nothing but change an option. */
    private val switches: Map<Row, KMutableProperty0<Boolean>> = mapOf(
        Row.BY_TAGS to ClipsConfig::byTags, Row.INCOGNITO to ClipsConfig::incognito, Row.KEEP_SPEED to ClipsConfig::keepSpeed,
        Row.ZOOM to ClipsConfig::zoom, Row.RESUME to ClipsConfig::resume, Row.WIFI_PRELOAD to ClipsConfig::wifiPreload, Row.SAVER to ClipsConfig::saver,
        Row.NIGHT to ClipsConfig::nightDim, Row.START_ADDED to ClipsConfig::startAdded, Row.LEFT_HANDED to ClipsConfig::leftHanded, Row.SAVE_BUTTON to ClipsConfig::saveButton,
        Row.SHARE_BUTTON to ClipsConfig::shareButton, Row.PROGRESS to ClipsConfig::progress, Row.THREADS to ClipsConfig::threads, Row.WIDE to ClipsConfig::commentsWide,
        Row.QUICK_EMOJI to ClipsConfig::quickEmoji, Row.KEEP_FEED to ClipsConfig::keepFeed, Row.SWIPE to ClipsConfig::swipeChannel,
        Row.VOLUME to ClipsConfig::volumeSound, Row.HAPTICS to ClipsConfig::haptics, Row.SHOW_TOPIC to ClipsConfig::showTopic, Row.SHOW_WHY to ClipsConfig::showWhy,
    )

    /** One value out of a few. */
    private class Choice(val title: Int, val option: KMutableProperty0<Int>, val values: List<Int>, val name: (Int) -> String)

    private val choices: Map<Row, Choice> by lazy {
        val off = getString(R.string.NgramClipsOff)
        mapOf(
            Row.AT_END to Choice(R.string.NgramClipsAtEnd, ClipsConfig::atEnd, listOf(0, 1, 3, 2)) { getString(intArrayOf(R.string.NgramClipsAtEndRepeat, R.string.NgramClipsAtEndNext, R.string.NgramClipsAtEndStop, R.string.NgramClipsAtEndTwice)[it]) },
            Row.DEPTH to Choice(R.string.NgramClipsDepth, ClipsConfig::depth, if (DictationAsr.isSupported()) listOf(0, 1, 2) else listOf(0, 1)) { getString(intArrayOf(R.string.NgramClipsDepthWords, R.string.NgramClipsDepthPictures, R.string.NgramClipsDepthSound)[it]) },
            Row.QUALITY to Choice(R.string.Quality, ClipsConfig::quality, listOf(0, 1, 2)) { getString(intArrayOf(R.string.QualityAuto, R.string.NgramClipsQualityBest, R.string.NgramClipsQualityLight)[it]) },
            Row.KEEP_FILES to Choice(R.string.NgramClipsKeepFiles, ClipsConfig::keepMinutes, listOf(1, 5, 10, 30, 60, 0)) { if (it == 0) off else minutes(it) },
            Row.AHEAD to Choice(R.string.NgramClipsAhead, ClipsConfig::ahead, listOf(1, 2, 3)) { it.toString() },
            Row.DAY_LIMIT to Choice(R.string.NgramClipsDayLimit, ClipsConfig::dayLimit, listOf(0, 15, 30, 60, 90, 120)) { if (it == 0) off else minutes(it) },
            Row.HOLD_RATE to Choice(R.string.NgramClipsHoldRate, ClipsConfig::holdRate, listOf(15, 20, 25, 30)) { "${(it / 10f).toString().removeSuffix(".0")}×" },
            Row.EDGE_SEEK to Choice(R.string.NgramClipsEdgeSeek, ClipsConfig::edgeSeek, listOf(0, 5, 10, 15)) { if (it == 0) off else seconds(it) },
            Row.BREAK to Choice(R.string.NgramClipsBreakAfter, ClipsConfig::breakAfter, listOf(0, 15, 30, 60, 120)) { if (it == 0) off else minutes(it) },
            Row.CAPTION_SIZE to Choice(R.string.NgramClipsCaptionSize, ClipsConfig::captionSize, (13..20).toList()) { it.toString() },
            Row.CAPTION_LINES to Choice(R.string.NgramClipsCaptionLines, ClipsConfig::captionLines, (1..6).toList()) { it.toString() },
            Row.COMMENT_ORDER to Choice(R.string.NgramClipsCommentOrder, ClipsConfig::commentOrder, listOf(ClipComments.POPULAR, ClipComments.NEWEST, ClipComments.OLDEST)) {
                getString(when (it) { ClipComments.NEWEST -> R.string.NgramClipsNewest; ClipComments.OLDEST -> R.string.NgramClipsOldest; else -> R.string.NgramClipsBest })
            },
        )
    }

    private fun seconds(count: Int) = LocaleController.formatPluralString("Seconds", count)

    private fun choose(choice: Choice) = showDialog(
        org.ngram.ui.Pick.one(context, resourceProvider, getString(choice.title), choice.values.map { choice.name(it) }, choice.values.indexOf(choice.option.get())) { which ->
            choice.option.set(choice.values[which])
            // the user has just agreed to the download, whatever the network is
            if (choice.title == R.string.NgramClipsDepth && ClipsConfig.ears) ClipEars.route()?.let { DictationAsr.whenReady(it.model, true) {} }
            listView.adapter.update(true)
        },
    )

    /** Whether speech can be recognised is known a moment later, when the server has told which models it has. */
    private val speech = Runnable { if (listView != null) listView.adapter.update(true) }

    override fun getTitle(): String = getString(R.string.NgramClipsSettings)

    override fun onFragmentCreate(): Boolean {
        DictationAsr.addListener(speech)
        return super.onFragmentCreate()
    }

    override fun onFragmentDestroy() {
        DictationAsr.removeListener(speech)
        super.onFragmentDestroy()
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        fun check(row: Row, title: Int, on: Boolean, info: Int = 0) =
            items.add(uCheck(row, getString(title), on, if (info != 0) getString(info) else null, searchable = false))
        fun switch(row: Row, title: Int, info: Int = 0) = check(row, title, switches.getValue(row).get(), info)
        fun choice(row: Row, icon: Int) = choices.getValue(row).let { items.add(uButton(row, getString(it.title), icon, it.name(it.option.get()), searchable = false)) }

        items.add(UItem.asHeader(getString(R.string.NgramClipsFrom)))
        items.add(uButton(Row.TOPICS, getString(R.string.NgramClipsTopics), R.drawable.msg_topics, ClipsConfig.topics.size.let { if (it > 0) it.toString() else getString(R.string.NgramClipsTopicsAll) }, searchable = false))
        share(items, R.string.NgramClipsOwn, ClipsConfig.own) { ClipsConfig.own = it }
        if (ClipsConfig.topics.isNotEmpty()) share(items, R.string.NgramClipsOthers, ClipsConfig.others) { ClipsConfig.others = it }
        choice(Row.DEPTH, R.drawable.msg_search)
        switch(Row.BY_TAGS, R.string.NgramClipsByTags, R.string.NgramClipsByTagsInfo)
        switch(Row.START_ADDED, R.string.NgramClipsStartAdded)
        items.add(UItem.asShadow(getString(R.string.NgramClipsFromInfo)))
        items.add(UItem.asHeader(getString(R.string.NgramClipsCatalogue)))
        check(Row.CATALOGUE, R.string.NgramClipsCatalogueOn, ClipsConfig.catalogue)
        if (Reports.there || Offers.direct(currentAccount)) check(Row.TOGETHER, R.string.NgramClipsTogether, ClipsConfig.together, R.string.NgramClipsTogetherInfo)
        items.add(uButton(Row.COLLECTIONS, getString(R.string.NgramClipsCollections), R.drawable.msg_folders, searchable = false))
        items.add(UItem.asShadow(getString(R.string.NgramClipsCatalogueInfo)))
        if (Features.on(Feature.EXTERA_AI)) {
            items.add(UItem.asHeader(getString(R.string.NgramClipsAi)))
            if (AiController.canUseAI()) {
                check(Row.AI, R.string.NgramClipsAiOn, ClipsAi.allowed(), R.string.NgramClipsAiOnInfo)
                items.add(uButton(Row.WISH, getString(R.string.NgramClipsWish), R.drawable.msg_edit, getString(if (ClipsConfig.wish.isEmpty()) R.string.NgramClipsNone else R.string.NgramClipsWishSet), searchable = false))
                items.add(uButton(Row.AI_TASTE, getString(R.string.NgramClipsAiTaste), R.drawable.msg_fave, searchable = false))
                val host = ClipsAi.host()
                items.add(UItem.asShadow(if (host.isEmpty()) getString(R.string.NgramClipsAiInfoPhone) else formatString(R.string.NgramClipsAiInfo, host, ClipsConfig.aiLeft.coerceAtLeast(0), ClipsAi.LIMIT)))
            } else {
                items.add(uButton(Row.AI_SETUP, getString(R.string.NgramClipsAiSetup), R.drawable.msg_settings, searchable = false))
                items.add(UItem.asShadow(getString(R.string.NgramClipsAiSetupInfo)))
            }
        }
        items.add(UItem.asHeader(getString(R.string.NgramClipsAlgorithm)))
        val orders = ClipsFiltersActivity.ORDERS
        items.add(uButton(Row.ORDER, getString(orders[0].title), orders[0].icon, orders[0].now, searchable = false))
        items.add(uButton(Row.ORDER_OWN, getString(orders[1].title), orders[1].icon, orders[1].now, searchable = false))
        if (ClipsConfig.smart) {
            items.add(uButton(Row.MODE, getString(R.string.NgramClipsMode), R.drawable.msg_customize, getString(ClipsMode.current.title), searchable = false))
            if (feed != null) {
                showPreview()
                items.add(UItem.asCustom(PREVIEW, preview))
            }
        }
        items.add(UItem.asShadow(getString(R.string.NgramClipsAlgorithmInfo)))

        items.add(UItem.asHeader(getString(R.string.NgramClipsFilters)))
        items.add(uButton(Row.FILTERS, getString(R.string.NgramFilters), R.drawable.msg_customize, count(ClipsConfig.filters), searchable = false))
        items.add(uButton(Row.LOVED, getString(R.string.NgramClipsLoved), R.drawable.msg_fave, count(ClipsConfig.loved.size), searchable = false))
        items.add(uButton(Row.BLOCKED, getString(R.string.NgramClipsBlocked), R.drawable.msg_block2, count(ClipsConfig.blocked.size), searchable = false))
        items.add(uButton(Row.HIDDEN, getString(R.string.NgramClipsHiddenChannels), R.drawable.msg_channel, count(ClipsConfig.hidden.size), searchable = false))
        items.add(uButton(Row.LANGUAGES, getString(R.string.NgramClipsLanguages), R.drawable.msg_language, ClipsConfig.languages.joinToString(", ") { ClipsLanguagesActivity.name(it) }.ifEmpty { getString(R.string.NgramClipsAnyLength) }, searchable = false))
        val packs = ClipsConfig.packs
        Catalogue.packs.forEachIndexed { i, pack -> items.add(uCheck(PACKS + i, formatString(R.string.NgramClipsPack, pack.title), pack.id in packs, searchable = false)) }
        items.add(UItem.asShadow(getString(R.string.NgramClipsFiltersInfo)))

        items.add(UItem.asHeader(getString(R.string.NgramClipsData)))
        switch(Row.INCOGNITO, R.string.NgramClipsIncognito, R.string.NgramClipsIncognitoInfo)
        items.add(uButton(Row.STATS, getString(R.string.NgramClipsStats), R.drawable.msg_stats, searchable = false))
        items.add(uButton(Row.LEARNED, getString(R.string.NgramClipsLearned), R.drawable.msg_info, searchable = false))
        items.add(uButton(Row.CLEAR_HISTORY, getString(R.string.NgramClipsClearHistory), R.drawable.msg_clear_recent, searchable = false))
        items.add(uButton(Row.FORGET, getString(R.string.NgramClipsForget), R.drawable.msg_delete, red = true, searchable = false))
        items.add(UItem.asShadow(getString(R.string.NgramClipsDataInfo)))

        items.add(UItem.asHeader(getString(R.string.NgramClipsPlayback)))
        choice(Row.AT_END, R.drawable.menu_video_loop)
        switch(Row.KEEP_FEED, R.string.NgramClipsKeepFeed, R.string.NgramClipsKeepFeedInfo)
        switch(Row.RESUME, R.string.NgramClipsResume, R.string.NgramClipsResumeInfo)
        switch(Row.KEEP_SPEED, R.string.NgramClipsKeepSpeed)
        check(Row.MUTED, R.string.NgramClipsStartMuted, ClipsConfig.muted)
        check(Row.PRELOAD, R.string.NgramClipsPreload, ClipsConfig.preload, R.string.NgramClipsPreloadInfo)
        if (ClipsConfig.preload) {
            choice(Row.AHEAD, R.drawable.msg_download)
            switch(Row.WIFI_PRELOAD, R.string.NgramClipsWifiPreload)
        }
        choice(Row.QUALITY, R.drawable.menu_quality_hd)
        switch(Row.SAVER, R.string.NgramClipsSaver, R.string.NgramClipsSaverInfo)
        choice(Row.KEEP_FILES, R.drawable.msg_autodelete)
        items.add(uButton(Row.FREE_FILES, getString(R.string.NgramClipsFreeNow), R.drawable.msg_clearcache, searchable = false))
        items.add(UItem.asShadow(getString(R.string.NgramClipsKeepFilesInfo)))
        items.add(UItem.asHeader(getString(R.string.NgramClipsGestures)))
        check(Row.DOUBLE_TAP, R.string.NgramClipsDoubleTap, ClipsConfig.doubleTap)
        choice(Row.EDGE_SEEK, R.drawable.msg_speed)
        check(Row.HOLD_SPEED, R.string.NgramClipsHoldSpeed, ClipsConfig.holdSpeed)
        if (ClipsConfig.holdSpeed) choice(Row.HOLD_RATE, R.drawable.msg_speed)
        switch(Row.ZOOM, R.string.NgramClipsZoom)
        switch(Row.SWIPE, R.string.NgramClipsSwipe)
        switch(Row.VOLUME, R.string.NgramClipsVolume)
        switch(Row.HAPTICS, R.string.NgramClipsHaptics)
        items.add(UItem.asShadow(getString(R.string.NgramClipsGesturesInfo)))
        items.add(UItem.asHeader(getString(R.string.NgramClipsCare)))
        choice(Row.BREAK, R.drawable.msg_autodelete)
        choice(Row.DAY_LIMIT, R.drawable.msg_autodelete)
        switch(Row.NIGHT, R.string.NgramClipsNight, R.string.NgramClipsNightInfo)
        items.add(UItem.asShadow(null))

        items.add(UItem.asHeader(getString(R.string.NgramClipsLook)))
        items.add(UItem.asSlideView(FILL, arrayOf(getString(R.string.NgramClipsFillAuto), getString(R.string.NgramClipsFillFit), getString(R.string.NgramClipsFillFull)), ClipsConfig.fill) { ClipsConfig.fill = it })
        check(Row.BACKDROP, R.string.NgramClipsBackdrop, ClipsConfig.backdrop)
        check(Row.CAPTIONS, R.string.NgramClipsCaptions, ClipsConfig.captions)
        if (ClipsConfig.captions) {
            choice(Row.CAPTION_SIZE, R.drawable.msg_edit)
            choice(Row.CAPTION_LINES, R.drawable.msg_edit)
        }
        check(Row.COUNTERS, R.string.NgramClipsCounters, ClipsConfig.counters)
        switch(Row.SHOW_TOPIC, R.string.NgramClipsShowTopic, R.string.NgramClipsShowTopicInfo)
        switch(Row.SHOW_WHY, R.string.NgramClipsShowWhy)
        switch(Row.LEFT_HANDED, R.string.NgramClipsLeftHanded)
        switch(Row.SAVE_BUTTON, R.string.NgramClipsSaveButton)
        switch(Row.SHARE_BUTTON, R.string.NgramClipsShareButton)
        switch(Row.PROGRESS, R.string.NgramClipsProgress)
        items.add(UItem.asShadow(null))
        items.add(UItem.asHeader(getString(R.string.CommentsTitle)))
        choice(Row.COMMENT_ORDER, R.drawable.msg_msgbubble3)
        switch(Row.THREADS, R.string.NgramClipsThreads)
        switch(Row.WIDE, R.string.NgramClipsCommentsWide)
        switch(Row.QUICK_EMOJI, R.string.NgramClipsQuickEmoji)
        items.add(UItem.asShadow(null))
    }

    private fun minutes(count: Int) = formatString(R.string.NgramClipsMinutes, count)

    private fun count(value: Int) = if (value > 0) value.toString() else getString(R.string.NgramClipsNone)

    /** A part of the feed, up to a half. */
    private fun share(items: ArrayList<UItem>, title: Int, value: Int, change: (Int) -> Unit) = slider(items, title, value.coerceIn(0, 5), 5, "0%", change)

    private fun slider(items: ArrayList<UItem>, title: Int, value: Int, most: Int = 10, unit: String = "", change: (Int) -> Unit) {
        val show = { number: Int -> if (number == 0) getString(R.string.NgramClipsOff) else "$number$unit" }
        val item = UItem.asIntSlideView(1, 0, value, most, { show(it) }) {
            change(it)
            showPreview()
        }
        // the name goes with the chosen number only, there is no room for it at the ends
        items.add(item.named { "${getString(title)}: $it" })
    }

    private val preview by lazy {
        TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText))
            setLineSpacing(dp(3f).toFloat(), 1f)
            setPadding(dp(21f), dp(10f), dp(21f), dp(12f))
        }
    }

    /** What the feed would begin with now: changes together with its character. */
    private fun showPreview() {
        if (feed == null) return
        val first = feed.preview(4)
        preview.text = if (first.isEmpty()) getString(R.string.NgramClipsPreviewEmpty) else AndroidUtilities.replaceTags(
            getString(R.string.NgramClipsPreviewTitle) + first.withIndex().joinToString("") { (i, clip) ->
                val about = listOf(LocaleController.formatDateAudio(clip.date.toLong(), false), LocaleController.formatShortNumber(clip.views, null) + " 👁")
                "\n${i + 1}. **${messagesController.getChat(-clip.dialog)?.title ?: ""}** · ${about.joinToString(" · ")}\n    ${ClipsActivity.reason(clip)}"
            },
        )
    }

    private fun chooseMode() {
        val modes = ClipsMode.entries
        showDialog(
            org.ngram.ui.Pick.one(context, resourceProvider, getString(R.string.NgramClipsMode), modes.map { getString(it.title) }, modes.indexOf(ClipsConfig.mode), modes.map { getString(it.info).replaceFirstChar(Char::uppercase) }) { which ->
                ClipsConfig.mode = modes[which]
                listView.adapter.update(true)
            },
        )
    }

    override fun onResume() {
        super.onResume()
        listView?.adapter?.update(false)
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        Catalogue.packs.getOrNull(item.id - PACKS)?.let { pack ->
            toggleBooleanSettingAndRefresh(item) { ClipsConfig.packs = if (it) ClipsConfig.packs + pack.id else ClipsConfig.packs - pack.id }
            return
        }
        val row = Row.entries.getOrNull(item.id - 1)
        switches[row]?.let { option ->
            toggleBooleanSettingAndRefresh(item) { option.set(it) }
            return
        }
        choices[row]?.let {
            choose(it)
            return
        }
        when (row) {
            Row.FILTERS -> presentFragment(ClipsFiltersActivity())
            Row.ORDER -> ClipsFiltersActivity.ORDERS[0].ask(this) { listView.adapter.update(true) }
            Row.ORDER_OWN -> ClipsFiltersActivity.ORDERS[1].ask(this) { listView.adapter.update(true) }
            Row.CATALOGUE -> toggleBooleanSettingAndRefresh(item) {
                ClipsConfig.catalogue = it
                Catalogue.forget()
            }
            Row.LANGUAGES -> presentFragment(ClipsLanguagesActivity())
            Row.STATS -> showStats()
            Row.MUTED -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.muted = it }
            Row.BACKDROP -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.backdrop = it }
            Row.FREE_FILES -> ClipFiles.clear { freed ->
                if (parentActivity != null) BulletinFactory.of(this).createSimpleBulletin(R.raw.ic_delete, formatString(R.string.NgramClipsFreed, AndroidUtilities.formatFileSize(freed))).show()
            }
            Row.PRELOAD -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.preload = it }
            Row.DOUBLE_TAP -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.doubleTap = it }
            Row.HOLD_SPEED -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.holdSpeed = it }
            Row.CAPTIONS -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.captions = it }
            Row.COUNTERS -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.counters = it }
            Row.TOGETHER -> if (ClipsConfig.together) toggleBooleanSettingAndRefresh(item) { ClipsConfig.together = false; Together.forget() } else joinTogether { listView.adapter.update(true) }
            Row.AI -> if (ClipsAi.allowed()) toggleBooleanSettingAndRefresh(item) { ClipsConfig.ai = false } else agree { turnOn() }
            Row.WISH -> WordsDialog.show(this, getString(R.string.NgramClipsWish), ClipsConfig.wish, getString(R.string.NgramClipsWishHint)) { text ->
                if (text.isBlank()) {
                    ClipsConfig.wish = ""
                    listView.adapter.update(true)
                } else agree {
                    ClipsConfig.wish = text
                    turnOn()
                    propose(ClipsConfig.wish)
                }
            }
            Row.AI_TASTE -> proposeByTaste()
            Row.AI_SETUP -> presentFragment(AiPreferencesActivity())
            Row.TOPICS -> presentFragment(ClipsTopicsActivity())
            Row.MODE -> chooseMode()
            Row.LOVED -> editWords(R.string.NgramClipsLoved, ClipsConfig.loved) { ClipsConfig.loved = it }
            Row.BLOCKED -> editWords(R.string.NgramClipsBlocked, ClipsConfig.blocked) { ClipsConfig.blocked = it }
            Row.HIDDEN -> showHidden()
            Row.LEARNED -> presentFragment(ClipsTasteActivity())
            Row.COLLECTIONS -> presentFragment(ClipsCollectionsActivity())
            Row.CLEAR_HISTORY -> clearHistory()
            Row.FORGET -> forget()
            else -> return
        }
    }

    private fun editWords(title: Int, words: List<String>, save: (List<String>) -> Unit) =
        WordsDialog.show(this, getString(title), words.joinToString(", ")) {
            save(ClipsConfig.split(it))
            listView.adapter.update(true)
        }

    private fun turnOn() {
        ClipsConfig.ai = true
        listView.adapter.update(true)
    }

    /** Before the first text goes to a service, and again when the user has chosen another one. */
    private fun agree(then: () -> Unit) {
        val host = ClipsAi.host()
        if (ClipsAi.agreed) {
            then()
            return
        }
        showDialog(
            AlertDialog.Builder(context, resourceProvider)
                .setTitle(getString(R.string.NgramClipsAiOn))
                .setMessage(AndroidUtilities.replaceTags(formatString(R.string.NgramClipsAiConsent, host)))
                .setPositiveButton(getString(R.string.Continue)) { _, _ ->
                    ClipsConfig.aiHost = host
                    then()
                }
                .setNegativeButton(getString(R.string.Cancel), null)
                .create(),
        )
    }

    /** The words come from everything the user has watched, their own channels too: they see exactly what goes out. */
    private fun proposeByTaste() {
        val taste = Taste.of(currentAccount)
        val topics = taste.bestTopics().joinToString(", ") { getString(it.title) }
        val words = taste.topWords(true, 15).joinToString(", ")
        if (topics.isEmpty() && words.isEmpty()) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.info, getString(R.string.NgramClipsLearnedNothing)).show()
            return
        }
        val host = ClipsAi.host()
        val what = listOf(topics, words).filter { it.isNotEmpty() }.joinToString("\n\n")
        showDialog(
            AlertDialog.Builder(context, resourceProvider)
                .setTitle(getString(R.string.NgramClipsAiTaste))
                .setMessage(formatString(R.string.NgramClipsAiTasteAsk, host.ifEmpty { "Ngram" }) + "\n\n" + what)
                .setPositiveButton(getString(R.string.Continue)) { _, _ -> propose("Topics they like: $topics. Words of the posts they liked: $words") }
                .setNegativeButton(getString(R.string.Cancel), null)
                .create(),
        )
    }

    /** The AI proposes, the user decides. */
    private fun propose(wish: String) {
        if (ClipsConfig.aiLeft <= 0) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.info, getString(R.string.NgramClipsAiEnough)).show()
            return
        }
        val progress = AlertDialog(context, AlertDialog.ALERT_TYPE_SPINNER, resourceProvider)
        val stop = ClipsAi.propose(wish, { plan ->
            progress.dismiss()
            if (!isFinishing && fragmentView != null) {
                listView.adapter.update(true)
                if (plan == null) BulletinFactory.of(this).createSimpleBulletin(R.raw.info, getString(R.string.NgramClipsAiNoPlan)).show() else show(plan)
            }
        }, { code, message ->
            progress.dismiss()
            if (!isFinishing && fragmentView != null) AiController.showErrorBulletin(this, code, message)
        })
        progress.setOnCancelListener { stop() }
        progress.showDelayed(200)
    }

    private fun show(plan: ClipsAi.Plan) {
        val parts = listOf(R.string.NgramClipsTopics to plan.topics.map { getString(it.title) }, R.string.NgramClipsLoved to plan.tags, R.string.NgramClipsBlocked to plan.blocked)
            .filter { it.second.isNotEmpty() }.joinToString("\n\n") { "**${getString(it.first)}**\n${it.second.joinToString(", ")}" }
        showDialog(
            AlertDialog.Builder(context, resourceProvider)
                .setTitle(getString(R.string.NgramClipsAiPlan))
                .setMessage(AndroidUtilities.replaceTags(parts + "\n\n" + getString(R.string.NgramClipsAiPlanInfo)))
                .setPositiveButton(getString(R.string.NgramClipsAiApply)) { _, _ ->
                    if (plan.topics.isNotEmpty()) ClipsConfig.topics = plan.topics
                    ClipsConfig.loved = (ClipsConfig.loved + plan.tags - plan.blocked.toSet()).distinct()
                    ClipsConfig.blocked = (ClipsConfig.blocked + plan.blocked).distinct()
                    listView.adapter.update(true)
                }
                .setNegativeButton(getString(R.string.Cancel), null)
                .create(),
        )
    }

    /** A tap brings the channel back. */
    private fun showHidden() {
        val hidden = ClipsConfig.hidden.entries.toList()
        if (hidden.isEmpty()) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.info, getString(R.string.NgramClipsNoHidden)).show()
            return
        }
        showDialog(
            AlertDialog.Builder(context, resourceProvider)
                .setTitle(getString(R.string.NgramClipsReturnChannel))
                .setItems(hidden.map { it.value as CharSequence }.toTypedArray()) { _, which ->
                    ClipsConfig.hidden = ClipsConfig.hidden - hidden[which].key
                    listView.adapter.update(true)
                }
                .setNegativeButton(getString(R.string.Close), null)
                .create(),
        )
    }

    private fun showStats() {
        val watched = Watched.of(currentAccount)
        val average = watched.total(7)[0] / 7 / 60
        val lines = listOf(R.string.NgramClipsStatsToday to 1, R.string.NgramClipsStatsWeek to 7, R.string.NgramClipsStatsMonth to 30).joinToString("\n\n") { (title, days) ->
            val (seconds, clips) = watched.total(days)
            "**${getString(title)}**\n" + formatString(R.string.NgramClipsStatsLine, minutes((seconds / 60).toInt()), clips.toInt())
        }
        showDialog(
            AlertDialog.Builder(context, resourceProvider)
                .setTitle(getString(R.string.NgramClipsStats))
                .setMessage(AndroidUtilities.replaceTags(lines + "\n\n**${getString(R.string.NgramClipsStatsAverage)}**\n" + minutes(average.toInt())))
                .setPositiveButton(getString(R.string.OK), null)
                .create(),
        )
    }

    /** The tastes stay: this is only about the list and the places where the videos were left. */
    private fun clearHistory() = showDialog(
        AlertDialog.Builder(context, resourceProvider)
            .setTitle(getString(R.string.NgramClipsClearHistory))
            .setMessage(getString(R.string.NgramClipsClearHistorySure))
            .setPositiveButton(getString(R.string.Delete)) { _, _ ->
                Watched.of(currentAccount).clearList()
                ClipsConfig.searches = emptyList()
                BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(R.string.NgramClipsClearHistoryDone)).show()
            }
            .setNegativeButton(getString(R.string.Cancel), null)
            .create(),
    )

    private fun forget() {
        val dialog = AlertDialog.Builder(context, resourceProvider)
            .setTitle(getString(R.string.NgramClipsForget))
            .setMessage(getString(R.string.NgramClipsForgetSure))
            .setPositiveButton(getString(R.string.Delete)) { _, _ ->
                Taste.of(currentAccount).reset()
                Watched.of(currentAccount).clear()
                BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(R.string.NgramClipsForgotten)).show()
            }
            .setNegativeButton(getString(R.string.Cancel), null)
            .create()
        showDialog(dialog)
        dialog.redPositive()
    }

    private companion object {
        const val FILL = 101
        const val PREVIEW = 102
        const val PACKS = 2000
    }
}
