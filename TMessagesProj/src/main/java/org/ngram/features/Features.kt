/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.features

import android.content.Context
import android.content.SharedPreferences
import com.exteragram.messenger.DividerStyle
import com.exteragram.messenger.StickerTimeMode
import com.exteragram.messenger.TabCounterMode
import com.exteragram.messenger.TabIconsMode
import com.exteragram.messenger.config.allDelegates
import com.exteragram.messenger.utils.chats.DoubleTapUtils
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.R

enum class FeatureGroup(val title: Int) {
    NGRAM(R.string.NgramGroupNgram),
    TELEGRAM(R.string.NgramGroupTelegram),
    EXTERA(R.string.NgramGroupExtera),
}

/**
 * Everything in the app that is not plain messaging. [plain] lists exteraGram settings and the values
 * they are pinned to while the feature is off, so the user's own values stay stored untouched.
 */
enum class Feature(
    val group: FeatureGroup,
    val title: Int,
    val info: Int,
    val defaultOn: Boolean = true,
    val needsRestart: Boolean = false,
    internal val plain: Map<String, Any?> = emptyMap(),
) {
    VOICE_CHANGER(FeatureGroup.NGRAM, R.string.FtVoice, R.string.FtVoiceInfo),
    SWIPE_ACTIONS(FeatureGroup.NGRAM, R.string.FtSwipe, R.string.FtSwipeInfo),
    HOLD_TO_REACT(FeatureGroup.NGRAM, R.string.FtHoldReact, R.string.FtHoldReactInfo),
    SCHEDULE_DIAL(FeatureGroup.NGRAM, R.string.FtDial, R.string.FtDialInfo),
    UNREAD_SWIPE(FeatureGroup.NGRAM, R.string.FtUnreadSwipe, R.string.FtUnreadSwipeInfo),
    PRICES(FeatureGroup.NGRAM, R.string.FtPrices, R.string.FtPricesInfo),
    WORD_BAN(FeatureGroup.NGRAM, R.string.FtWordBan, R.string.FtWordBanInfo),
    ALREADY_ANSWERED(FeatureGroup.NGRAM, R.string.FtAnswered, R.string.FtAnsweredInfo),
    STAY_IN_PLACE(FeatureGroup.NGRAM, R.string.FtStay, R.string.FtStayInfo),
    BLACK_HOLE(FeatureGroup.NGRAM, R.string.FtBlackHole, R.string.FtBlackHoleInfo),
    COOLDOWN(FeatureGroup.NGRAM, R.string.FtCooldown, R.string.FtCooldownInfo),
    PANEL_PINCH(FeatureGroup.NGRAM, R.string.FtPinch, R.string.FtPinchInfo),
    NOTES(FeatureGroup.NGRAM, R.string.FtNotes, R.string.FtNotesInfo),
    MULTI_REPLY(FeatureGroup.NGRAM, R.string.FtMultiReply, R.string.FtMultiReplyInfo),
    POST_DRAFTS(FeatureGroup.NGRAM, R.string.FtPostDrafts, R.string.FtPostDraftsInfo),
    UNMUTE_SIMILAR(FeatureGroup.NGRAM, R.string.FtSimilarPosts, R.string.FtSimilarPostsInfo),
    COMPARE(FeatureGroup.NGRAM, R.string.FtCompare, R.string.FtCompareInfo),
    SUGGEST_REPLY(FeatureGroup.NGRAM, R.string.FtSuggestReply, R.string.FtSuggestReplyInfo),
    FIND_PHOTOS(FeatureGroup.NGRAM, R.string.FtFindPhotos, R.string.FtFindPhotosInfo),
    SCRATCH(FeatureGroup.NGRAM, R.string.FtScratch, R.string.FtScratchInfo),
    PHOTO_QUOTE(FeatureGroup.NGRAM, R.string.FtPhotoQuote, R.string.FtPhotoQuoteInfo),
    CLIPS(FeatureGroup.NGRAM, R.string.FtClips, R.string.FtClipsInfo),
    ONE_PHOTO(FeatureGroup.NGRAM, R.string.FtOnePhoto, R.string.FtOnePhotoInfo),
    SCREEN_QUALITY(FeatureGroup.NGRAM, R.string.FtScreenQuality, R.string.FtScreenQualityInfo),
    INTERPRETER(FeatureGroup.NGRAM, R.string.NgramInterpreter, R.string.FtInterpreterInfo),
    UNWRAP(FeatureGroup.NGRAM, R.string.FtUnwrap, R.string.FtUnwrapInfo),
    PROMPTER(FeatureGroup.NGRAM, R.string.FtPrompter, R.string.FtPrompterInfo),
    NOTICES(FeatureGroup.NGRAM, R.string.NgramServiceNotices, R.string.FtNoticesInfo),
    VIDEO_NOTES(FeatureGroup.NGRAM, R.string.FtVideoNotes, R.string.FtVideoNotesInfo),
    GRAM_REQUEST(FeatureGroup.NGRAM, R.string.FtGramRequest, R.string.FtGramRequestInfo),
    PARTY(FeatureGroup.NGRAM, R.string.FtParty, R.string.FtPartyInfo),
    GIFT_STATS(FeatureGroup.NGRAM, R.string.FtGiftStats, R.string.FtGiftStatsInfo),
    STORY_AI(FeatureGroup.NGRAM, R.string.FtStoryAi, R.string.FtStoryAiInfo),

    STORIES(FeatureGroup.TELEGRAM, R.string.FtStories, R.string.FtStoriesInfo, plain = mapOf("hideStories" to true)),
    PREMIUM_OFFERS(FeatureGroup.TELEGRAM, R.string.FtPremium, R.string.FtPremiumInfo),
    STARS(FeatureGroup.TELEGRAM, R.string.FtStars, R.string.FtStarsInfo),
    WALLET(FeatureGroup.TELEGRAM, R.string.FtWallet, R.string.FtWalletInfo),
    GIFTS(FeatureGroup.TELEGRAM, R.string.FtGifts, R.string.FtGiftsInfo),
    TELEGRAM_AI(
        FeatureGroup.TELEGRAM, R.string.FtTgAi, R.string.FtTgAiInfo,
        plain = mapOf("telegramAiEditor" to false, "telegramAiSummaries" to false, "telegramAiInstantViewSummaries" to false),
    ),
    NEWS_TAB(FeatureGroup.TELEGRAM, R.string.FtNews, R.string.FtNewsInfo),
    MINI_APPS(FeatureGroup.TELEGRAM, R.string.FtMiniApps, R.string.FtMiniAppsInfo),
    SIMILAR_CHANNELS(FeatureGroup.TELEGRAM, R.string.FtSimilar, R.string.FtSimilarInfo),
    EFFECTS(FeatureGroup.TELEGRAM, R.string.FtEffects, R.string.FtEffectsInfo),

    PLUGINS(FeatureGroup.EXTERA, R.string.FtExPlugins, R.string.FtExPluginsInfo, needsRestart = true),
    EXTERA_AI(FeatureGroup.EXTERA, R.string.FtExAi, R.string.FtExAiInfo),
    PLAYER(
        FeatureGroup.EXTERA, R.string.FtExPlayer, R.string.FtExPlayerInfo,
        plain = mapOf(
            "lyricsOnline" to false, "playerMotionCovers" to false, "playerSpotifyCanvas" to false,
            "playerYandexCanvas" to false, "playerParticles" to false, "playerSpeedPitch" to false,
            "playerRhythmBackground" to false, "playerCoverColors" to false, "playerMiniCoverColors" to false,
            "newPlayerStyle" to false,
        ),
    ),
    INLINE_RESULTS(FeatureGroup.EXTERA, R.string.FtExInline, R.string.FtExInlineInfo, plain = mapOf("inlineResults" to false)),
    CHANNEL_FEED(FeatureGroup.EXTERA, R.string.FtExFeed, R.string.FtExFeedInfo, plain = mapOf("showFeedTab" to false)),
    MESSAGE_MENU(
        FeatureGroup.EXTERA, R.string.FtExMenu, R.string.FtExMenuInfo,
        plain = mapOf(
            "showCopyPhotoButton" to false, "showSaveMessageButton" to false, "showRepeatMessageButton" to false,
            "showClearButton" to false, "showHistoryButton" to false, "showDetailsButton" to false,
            "showGenerateButton" to false, "groupMessageMenu" to false,
        ),
    ),
    SIDE_MENU(
        FeatureGroup.EXTERA, R.string.FtExDrawer, R.string.FtExDrawerInfo,
        plain = mapOf("navigationDrawer" to false, "immersiveDrawerAnimation" to false),
    ),
    LOOK(
        FeatureGroup.EXTERA, R.string.FtExLook, R.string.FtExLookInfo,
        plain = mapOf(
            "avatarCorners" to 28f, "singleCornerRadius" to false, "dividerStyle" to DividerStyle.LINE,
            "forceSnow" to false, "hideActionBarStatus" to false, "centerTitle" to false, "titleText" to 0,
            "tabIcons" to TabIconsMode.TITLES_ONLY, "tabCounterMode" to TabCounterMode.ALL, "eventType" to 0,
            "newChatHeaderStyle" to false, "newNavigationBarStyle" to false, "newFabStyle" to false,
            "newProfileActionsStyle" to false, "stickerTimeMode" to StickerTimeMode.DEFAULT,
            "removeMessageTail" to false, "replaceEditedWithIcon" to false, "widePostsInChannels" to false,
        ),
    ),
    GESTURES(
        FeatureGroup.EXTERA, R.string.FtExGestures, R.string.FtExGesturesInfo,
        plain = mapOf(
            "doubleTapAction" to 1, "doubleTapActionOutOwner" to 1,
            "swipeActions" to DoubleTapUtils.ACTION_REPLY.toString(),
        ),
    ),
    QUICK_MENUS(FeatureGroup.EXTERA, R.string.FtExQuick, R.string.FtExQuickInfo),
    EXPORT(FeatureGroup.EXTERA, R.string.FtExExport, R.string.FtExExportInfo),
    BROWSER_ADBLOCK(FeatureGroup.EXTERA, R.string.FtExAdblock, R.string.FtExAdblockInfo, plain = mapOf("enableAdBlock" to false)),
    TRANSLATORS(FeatureGroup.EXTERA, R.string.FtExTranslator, R.string.FtExTranslatorInfo, plain = mapOf("translationProvider" to 0)),
    ;

    val key = "ft_" + name.lowercase(java.util.Locale.ROOT)
}

/** Single source of truth for "is this extra on right now". Reading a flag is one array access. */
object Features {

    private const val PLAIN_MODE = "plain_mode"
    private const val GROUP_PREFIX = "group_"

    private val prefs: SharedPreferences by lazy {
        ApplicationLoader.applicationContext.getSharedPreferences("ngram_features", Context.MODE_PRIVATE)
    }

    @Volatile
    private var state: BooleanArray? = null

    /** Effective state: the feature, its group and the plain mode taken together. */
    @JvmStatic
    fun on(feature: Feature): Boolean = (state ?: rebuild())[feature.ordinal]

    /** What the user picked for this feature, whatever the master switches say. */
    fun chosen(feature: Feature): Boolean = prefs.getBoolean(feature.key, feature.defaultOn)

    fun setChosen(feature: Feature, on: Boolean) = write { putBoolean(feature.key, on) }

    fun groupOn(group: FeatureGroup): Boolean = prefs.getBoolean(GROUP_PREFIX + group.name, true)

    fun setGroupOn(group: FeatureGroup, on: Boolean) = write { putBoolean(GROUP_PREFIX + group.name, on) }

    var plainMode: Boolean
        @JvmStatic get() = prefs.getBoolean(PLAIN_MODE, false)
        @JvmStatic set(value) = write { putBoolean(PLAIN_MODE, value) }

    /** Pins or releases exteraGram settings. Called after its config is loaded and on every change. */
    @JvmStatic
    fun applyToExtera() {
        val pinned = HashMap<String, Any?>()
        for (feature in Feature.entries) {
            if (feature.plain.isNotEmpty() && !on(feature)) pinned.putAll(feature.plain)
        }
        for (pref in allDelegates) {
            if (pinned.containsKey(pref.key)) pref.pin(pinned[pref.key]) else pref.unpin()
        }
    }

    private inline fun write(block: SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).apply()
        rebuild()
        applyToExtera()
    }

    /** After the list of functions that are broken for now has changed. */
    fun refresh() {
        rebuild()
        applyToExtera()
    }

    private fun rebuild(): BooleanArray {
        val plain = plainMode
        val fresh = BooleanArray(Feature.entries.size) {
            val feature = Feature.entries[it]
            !plain && groupOn(feature.group) && chosen(feature) && !org.ngram.admin.Board.isOff(feature)
        }
        state = fresh
        return fresh
    }
}
