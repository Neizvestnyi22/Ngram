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
import org.ngram.features.Features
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
import org.telegram.ui.Cells.SlideIntChooseView
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.Dictation.DictationAsr

/** What the clips show, how they play and how the "For you" order is made. */
class ClipsSettingsActivity(private val feed: ClipsFeed? = null) : BasePreferencesActivity() {

    private enum class Row {
        PHOTOS, HIDE_SEEN, AUTO_NEXT, MUTED, BACKDROP, PRELOAD, DOUBLE_TAP, HOLD_SPEED, CAPTIONS, COUNTERS,
        SMART, SMART_ADDED, EYES, EARS, TUNES, AI, WISH, AI_TASTE, AI_SETUP, RESET_ORDER, TOPICS, MODE, LOVED, BLOCKED, HIDDEN, LEARNED, FORGET,
    }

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

        items.add(UItem.asHeader(getString(R.string.NgramClipsFrom)))
        items.add(uButton(Row.TOPICS, getString(R.string.NgramClipsTopics), R.drawable.msg_topics, ClipsConfig.topics.size.let { if (it > 0) it.toString() else getString(R.string.NgramClipsTopicsAll) }, searchable = false))
        share(items, R.string.NgramClipsOwn, ClipsConfig.own) { ClipsConfig.own = it }
        if (ClipsConfig.topics.isNotEmpty()) share(items, R.string.NgramClipsOthers, ClipsConfig.others) { ClipsConfig.others = it }
        check(Row.EYES, R.string.NgramClipsEyes, ClipsConfig.eyes, R.string.NgramClipsEyesInfo)
        if (DictationAsr.isSupported()) check(Row.EARS, R.string.NgramClipsEars, ClipsConfig.ears, R.string.NgramClipsEarsInfo)
        check(Row.TUNES, R.string.NgramClipsTunes, ClipsConfig.tunes, R.string.NgramClipsTunesInfo)
        items.add(UItem.asShadow(getString(R.string.NgramClipsFromInfo)))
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
        check(Row.SMART, R.string.NgramClipsSmart, ClipsConfig.smart, R.string.NgramClipsSmartInfo)
        if (ClipsConfig.smart) {
            items.add(uButton(Row.MODE, getString(R.string.NgramClipsMode), R.drawable.msg_customize, getString(ClipsMode.current?.title ?: R.string.NgramClipsModeCustom), searchable = false))
            if (feed != null) {
                showPreview()
                items.add(UItem.asCustom(PREVIEW, preview))
            }
            slider(items, R.string.NgramClipsTaste, ClipsConfig.taste) { ClipsConfig.taste = it }
            slider(items, R.string.NgramClipsFresh, ClipsConfig.fresh) { ClipsConfig.fresh = it }
            slider(items, R.string.NgramClipsPopular, ClipsConfig.popular) { ClipsConfig.popular = it }
            slider(items, R.string.NgramClipsVariety, ClipsConfig.variety) { ClipsConfig.variety = it }
            slider(items, R.string.NgramClipsExplore, ClipsConfig.explore) { ClipsConfig.explore = it }
        }
        if (ClipsConfig.smart) check(Row.SMART_ADDED, R.string.NgramClipsSmartAdded, ClipsConfig.smartAdded, R.string.NgramClipsSmartAddedInfo)
        items.add(uButton(Row.RESET_ORDER, getString(R.string.NgramClipsResetOrder), R.drawable.msg_reset, searchable = false))
        items.add(UItem.asShadow(getString(R.string.NgramClipsAlgorithmInfo)))

        items.add(UItem.asHeader(getString(R.string.NgramClipsFilters)))
        items.add(uButton(Row.LOVED, getString(R.string.NgramClipsLoved), R.drawable.msg_fave, count(ClipsConfig.loved.size), searchable = false))
        items.add(uButton(Row.BLOCKED, getString(R.string.NgramClipsBlocked), R.drawable.msg_block2, count(ClipsConfig.blocked.size), searchable = false))
        items.add(uButton(Row.HIDDEN, getString(R.string.NgramClipsHiddenChannels), R.drawable.msg_channel, count(ClipsConfig.hidden.size), searchable = false))
        items.add(UItem.asShadow(getString(R.string.NgramClipsFiltersInfo)))

        items.add(UItem.asHeader(getString(R.string.NgramClipsData)))
        items.add(uButton(Row.LEARNED, getString(R.string.NgramClipsLearned), R.drawable.msg_info, searchable = false))
        items.add(uButton(Row.FORGET, getString(R.string.NgramClipsForget), R.drawable.msg_delete, red = true, searchable = false))
        items.add(UItem.asShadow(getString(R.string.NgramClipsDataInfo)))

        items.add(UItem.asHeader(getString(R.string.NgramClipsWhat)))
        check(Row.PHOTOS, R.string.NgramClipsPhotos, ClipsConfig.photos, R.string.NgramClipsPhotosInfo)
        check(Row.HIDE_SEEN, R.string.NgramClipsHideSeen, ClipsConfig.hideSeen, R.string.NgramClipsHideSeenInfo)
        items.add(UItem.asShadow(null))
        items.add(UItem.asHeader(getString(R.string.NgramClipsLength)))
        items.add(UItem.asSlideView(LENGTH, arrayOf(minutes(1), minutes(3), minutes(10), getString(R.string.NgramClipsAnyLength)), ClipsConfig.length) { ClipsConfig.length = it })
        items.add(UItem.asShadow(null))

        items.add(UItem.asHeader(getString(R.string.NgramClipsPlayback)))
        check(Row.AUTO_NEXT, R.string.NgramClipsAutoNext, ClipsConfig.autoNext)
        check(Row.MUTED, R.string.NgramClipsStartMuted, ClipsConfig.muted)
        check(Row.PRELOAD, R.string.NgramClipsPreload, ClipsConfig.preload, R.string.NgramClipsPreloadInfo)
        check(Row.DOUBLE_TAP, R.string.NgramClipsDoubleTap, ClipsConfig.doubleTap)
        check(Row.HOLD_SPEED, R.string.NgramClipsHoldSpeed, ClipsConfig.holdSpeed)
        items.add(UItem.asShadow(null))

        items.add(UItem.asHeader(getString(R.string.NgramClipsLook)))
        items.add(UItem.asSlideView(FILL, arrayOf(getString(R.string.NgramClipsFillAuto), getString(R.string.NgramClipsFillFit), getString(R.string.NgramClipsFillFull)), ClipsConfig.fill) { ClipsConfig.fill = it })
        check(Row.BACKDROP, R.string.NgramClipsBackdrop, ClipsConfig.backdrop)
        check(Row.CAPTIONS, R.string.NgramClipsCaptions, ClipsConfig.captions)
        check(Row.COUNTERS, R.string.NgramClipsCounters, ClipsConfig.counters)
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
            // the name of the mode, when the finger has stopped
            AndroidUtilities.cancelRunOnUIThread(renameMode)
            AndroidUtilities.runOnUIThread(renameMode, 700)
        }
        // the name goes with the chosen number only, there is no room for it at the ends
        (item.`object` as SlideIntChooseView.Options).toString = Utilities.Callback2Return { place, number -> if (place == 0) "${getString(title)}: ${show(number)}" else show(number) }
        items.add(item)
    }

    private val renameMode = Runnable { if (!isFinishing && fragmentView != null) listView?.adapter?.update(true) }

    private val preview by lazy {
        TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText))
            setLineSpacing(dp(3f).toFloat(), 1f)
            setPadding(dp(21f), dp(10f), dp(21f), dp(12f))
        }
    }

    /** What the feed would begin with now: moves together with the sliders. */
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
            AlertDialog.Builder(context, resourceProvider)
                .setTitle(getString(R.string.NgramClipsMode))
                .setItems(modes.map { AndroidUtilities.replaceTags("**${getString(it.title)}** — ${getString(it.info)}") }.toTypedArray()) { _, which ->
                    ClipsConfig.use(modes[which])
                    listView.adapter.update(true)
                }
                .setNegativeButton(getString(R.string.Cancel), null)
                .create(),
        )
    }

    override fun onResume() {
        super.onResume()
        listView?.adapter?.update(false)
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (Row.entries.getOrNull(item.id - 1)) {
            Row.PHOTOS -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.photos = it }
            Row.HIDE_SEEN -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.hideSeen = it }
            Row.AUTO_NEXT -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.autoNext = it }
            Row.MUTED -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.muted = it }
            Row.BACKDROP -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.backdrop = it }
            Row.PRELOAD -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.preload = it }
            Row.DOUBLE_TAP -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.doubleTap = it }
            Row.HOLD_SPEED -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.holdSpeed = it }
            Row.CAPTIONS -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.captions = it }
            Row.COUNTERS -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.counters = it }
            Row.SMART -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.smart = it }
            Row.EYES -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.eyes = it }
            Row.TUNES -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.tunes = it }
            Row.EARS -> {
                toggleBooleanSettingAndRefresh(item) { ClipsConfig.ears = it }
                // the user has just agreed to the download, whatever the network is
                if (ClipsConfig.ears) ClipEars.route()?.let { DictationAsr.whenReady(it.model, true) {} }
            }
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
            Row.SMART_ADDED -> toggleBooleanSettingAndRefresh(item) { ClipsConfig.smartAdded = it }
            Row.RESET_ORDER -> {
                ClipsConfig.resetOrder()
                listView.adapter.update(true)
            }
            Row.LOVED -> editWords(R.string.NgramClipsLoved, ClipsConfig.loved) { ClipsConfig.loved = it }
            Row.BLOCKED -> editWords(R.string.NgramClipsBlocked, ClipsConfig.blocked) { ClipsConfig.blocked = it }
            Row.HIDDEN -> showHidden()
            Row.LEARNED -> showLearned()
            Row.FORGET -> forget()
            null -> return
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

    private fun showLearned() {
        val taste = Taste.of(currentAccount)
        val channels = taste.bestChannels(8).mapNotNull { messagesController.getChat(it)?.title }
        val liked = taste.topWords(true, 15)
        val disliked = taste.topWords(false, 10)
        val parts = listOf(R.string.NgramClipsLearnedChannels to channels, R.string.NgramClipsTopics to taste.bestTopics().map { getString(it.title) }, R.string.NgramClipsLearnedWords to liked, R.string.NgramClipsLearnedNot to disliked)
            .filter { it.second.isNotEmpty() }.joinToString("\n\n") { "**${getString(it.first)}**\n${it.second.joinToString(", ")}" }
        showDialog(
            AlertDialog.Builder(context, resourceProvider)
                .setTitle(getString(R.string.NgramClipsLearned))
                .setMessage(if (parts.isEmpty()) getString(R.string.NgramClipsLearnedNothing) else AndroidUtilities.replaceTags(parts))
                .setPositiveButton(getString(R.string.OK), null)
                .create(),
        )
    }

    private fun forget() {
        val dialog = AlertDialog.Builder(context, resourceProvider)
            .setTitle(getString(R.string.NgramClipsForget))
            .setMessage(getString(R.string.NgramClipsForgetSure))
            .setPositiveButton(getString(R.string.Delete)) { _, _ ->
                Taste.of(currentAccount).reset()
                BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(R.string.NgramClipsForgotten)).show()
            }
            .setNegativeButton(getString(R.string.Cancel), null)
            .create()
        showDialog(dialog)
        dialog.redPositive()
    }

    private companion object {
        const val LENGTH = 100
        const val FILL = 101
        const val PREVIEW = 102
    }
}
