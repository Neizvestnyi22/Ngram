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
    EXTRA(R.string.NgramExtras),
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
    NEWS_PLUS(FeatureGroup.NGRAM, R.string.FtNewsPlus, R.string.FtNewsPlusInfo),
    VOICE_CHANGER(FeatureGroup.NGRAM, R.string.FtVoice, R.string.FtVoiceInfo),
    SWIPE_ACTIONS(FeatureGroup.NGRAM, R.string.FtSwipe, R.string.FtSwipeInfo),
    HOLD_TO_REACT(FeatureGroup.NGRAM, R.string.FtHoldReact, R.string.FtHoldReactInfo),
    SCHEDULE_DIAL(FeatureGroup.NGRAM, R.string.FtDial, R.string.FtDialInfo),
    UNREAD_SWIPE(FeatureGroup.NGRAM, R.string.FtUnreadSwipe, R.string.FtUnreadSwipeInfo),
    PRICES(FeatureGroup.NGRAM, R.string.FtPrices, R.string.FtPricesInfo),
    CONVERT(FeatureGroup.NGRAM, R.string.FtConvert, R.string.FtConvertInfo),
    SKIP_SILENCE(FeatureGroup.NGRAM, R.string.FtSkipSilence, R.string.FtSkipSilenceInfo),
    UNDO_SEND(FeatureGroup.NGRAM, R.string.FtUndoSend, R.string.FtUndoSendInfo, defaultOn = false),
    REPLY_CHAIN(FeatureGroup.NGRAM, R.string.FtReplyChain, R.string.FtReplyChainInfo),
    TEXT_PINCH(FeatureGroup.NGRAM, R.string.FtTextPinch, R.string.FtTextPinchInfo),
    PINNED_COMMANDS(FeatureGroup.NGRAM, R.string.FtPinnedCommands, R.string.FtPinnedCommandsInfo),
    READING_PROGRESS(FeatureGroup.NGRAM, R.string.FtReading, R.string.FtReadingInfo),
    FONTS(FeatureGroup.NGRAM, R.string.FtFonts, R.string.FtFontsInfo),
    GUARD(FeatureGroup.NGRAM, R.string.FtGuard, R.string.FtGuardInfo),
    LOOKS(FeatureGroup.NGRAM, R.string.FtLooks, R.string.FtLooksInfo),
    COMMON_WALL(FeatureGroup.NGRAM, R.string.FtCommonWall, R.string.FtCommonWallInfo),
    WORD_EFFECTS(FeatureGroup.NGRAM, R.string.FtWordEffects, R.string.FtWordEffectsInfo),
    TEXT_STYLES(FeatureGroup.NGRAM, R.string.FtTextStyles, R.string.FtTextStylesInfo),
    RAFFLE(FeatureGroup.NGRAM, R.string.FtRaffle, R.string.FtRaffleInfo),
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
    ACCOUNT_SWIPE(FeatureGroup.NGRAM, R.string.FtAccountSwipe, R.string.FtAccountSwipeInfo),
    STORY_AI(FeatureGroup.NGRAM, R.string.FtStoryAi, R.string.FtStoryAiInfo),

    RECENT_EMOJI(FeatureGroup.EXTRA, R.string.FtRecentEmoji, R.string.FtRecentEmojiInfo),
    STICKER_THUMBS(FeatureGroup.EXTRA, R.string.FtStickerThumbs, R.string.FtStickerThumbsInfo),
    GIFT_DATES(FeatureGroup.EXTRA, R.string.FtGiftDates, R.string.FtGiftDatesInfo),
    BOT_LINKS(FeatureGroup.EXTRA, R.string.FtBotLinks, R.string.FtBotLinksInfo),
    LOAD_SPEED(FeatureGroup.EXTRA, R.string.FtLoadSpeed, R.string.FtLoadSpeedInfo),
    ANIMATION_SPEED(FeatureGroup.EXTRA, R.string.FtAnimationSpeed, R.string.FtAnimationSpeedInfo),
    PHONE_COUNTRY(FeatureGroup.EXTRA, R.string.FtPhoneCountry, R.string.FtPhoneCountryInfo),
    NOTICE_REACTION(FeatureGroup.EXTRA, R.string.FtNoticeReaction, R.string.FtNoticeReactionInfo),
    FLASH_COLORS(FeatureGroup.EXTRA, R.string.FtFlashColors, R.string.FtFlashColorsInfo),
    LONG_ROUND(FeatureGroup.EXTRA, R.string.FtLongRound, R.string.FtLongRoundInfo, defaultOn = false),
    MY_TRACES(FeatureGroup.EXTRA, R.string.FtTraces, R.string.FtTracesInfo),
    STARS_BOOK(FeatureGroup.EXTRA, R.string.FtStarsBook, R.string.FtStarsBookInfo),
    BLOCKED_LIST(FeatureGroup.EXTRA, R.string.FtBlocked, R.string.FtBlockedInfo),
    SEARCH_HISTORY(FeatureGroup.EXTRA, R.string.FtSearchHistory, R.string.FtSearchHistoryInfo),
    AVATAR_SHAPES(FeatureGroup.EXTRA, R.string.FtAvatarShapes, R.string.FtAvatarShapesInfo),
    PHOTO_QUALITY(FeatureGroup.EXTRA, R.string.FtPhotoQuality, R.string.FtPhotoQualityInfo),
    PROFILE_PHOTOS(FeatureGroup.EXTRA, R.string.FtProfilePhotos, R.string.FtProfilePhotosInfo),
    MESSAGE_FACTS(FeatureGroup.EXTRA, R.string.FtMessageFacts, R.string.FtMessageFactsInfo),
    CHAT_CARD(FeatureGroup.EXTRA, R.string.FtChatCard, R.string.FtChatCardInfo),
    FLOATING_ROUND(FeatureGroup.EXTRA, R.string.FtFloatingRound, R.string.FtFloatingRoundInfo, defaultOn = false),
    PROFILE_TABS(FeatureGroup.EXTRA, R.string.FtProfileTabs, R.string.FtProfileTabsInfo),
    BOTTOM_BAR(FeatureGroup.EXTRA, R.string.FtBottomBar, R.string.FtBottomBarInfo),
    AUTO_LOAD(FeatureGroup.EXTRA, R.string.FtAutoLoad, R.string.FtAutoLoadInfo),
    FIND(FeatureGroup.EXTRA, R.string.FtFind, R.string.FtFindInfo),
    TEAMS(FeatureGroup.EXTRA, R.string.FtTeams, R.string.FtTeamsInfo),
    SPONSORS(FeatureGroup.EXTRA, R.string.FtSponsors, R.string.FtSponsorsInfo),
    PHOTO_EFFECTS(FeatureGroup.EXTRA, R.string.FtPhotoFx, R.string.FtPhotoFxInfo),
    GALLERY_TRASH(FeatureGroup.EXTRA, R.string.FtTrash, R.string.FtTrashInfo),
    TYPING_PILL(FeatureGroup.EXTRA, R.string.FtTypingPill, R.string.FtTypingPillInfo),
    TYPING_WORDS(FeatureGroup.EXTRA, R.string.FtTypingWords, R.string.FtTypingWordsInfo),
    LETTER_MOTION(FeatureGroup.EXTRA, R.string.FtLetters, R.string.FtLettersInfo),
    OWED_RING(FeatureGroup.EXTRA, R.string.FtOwed, R.string.FtOwedInfo, defaultOn = false),
    FOLD_REPEATS(FeatureGroup.EXTRA, R.string.FtRepeats, R.string.FtRepeatsInfo, defaultOn = false),
    DOCUMENTS(FeatureGroup.EXTRA, R.string.FtDocuments, R.string.FtDocumentsInfo),
    MOSAIC(FeatureGroup.EXTRA, R.string.FtMosaic, R.string.FtMosaicInfo),
    MINI_APP_FACTS(FeatureGroup.EXTRA, R.string.FtMiniAppFacts, R.string.FtMiniAppFactsInfo),
    SIMILAR_GIFTS(FeatureGroup.EXTRA, R.string.FtSimilarGifts, R.string.FtSimilarGiftsInfo),
    GIFT_LATER(FeatureGroup.EXTRA, R.string.FtGiftLater, R.string.FtGiftLaterInfo),
    GIFT_WATCH(FeatureGroup.EXTRA, R.string.FtGiftWatch, R.string.FtGiftWatchInfo, defaultOn = false),
    LISTENING(FeatureGroup.EXTRA, R.string.FtListening, R.string.FtListeningInfo, defaultOn = false),
    BIRTHDAYS(FeatureGroup.EXTRA, R.string.FtBirthdays, R.string.FtBirthdaysInfo),
    QUICK_TEXTS(FeatureGroup.EXTRA, R.string.FtQuickTexts, R.string.FtQuickTextsInfo),
    QUIET_HOURS(FeatureGroup.EXTRA, R.string.FtQuietHours, R.string.FtQuietHoursInfo),
    TOGETHER(FeatureGroup.EXTRA, R.string.FtTogether, R.string.FtTogetherInfo),
    GIFT_NOTE(FeatureGroup.EXTRA, R.string.FtGiftNote, R.string.FtGiftNoteInfo),
    SKY(FeatureGroup.EXTRA, R.string.FtSky, R.string.FtSkyInfo, defaultOn = false),
    SMALL(FeatureGroup.EXTRA, R.string.FtSmall, R.string.FtSmallInfo),
    MUSIC(FeatureGroup.EXTRA, R.string.FtMusic, R.string.FtMusicInfo),
    OPEN_MUSIC(FeatureGroup.EXTRA, R.string.FtOpenMusic, R.string.FtOpenMusicInfo),
    READ_ALOUD(FeatureGroup.EXTRA, R.string.FtReadAloud, R.string.FtReadAloudInfo),
    SPEAK(FeatureGroup.EXTRA, R.string.FtSpeak, R.string.FtSpeakInfo),
    DONORS(FeatureGroup.EXTRA, R.string.FtDonors, R.string.FtDonorsInfo),
    DUEL(FeatureGroup.EXTRA, R.string.FtDuel, R.string.FtDuelInfo),
    PACK_COPY(FeatureGroup.EXTRA, R.string.FtPackCopy, R.string.FtPackCopyInfo),
    PIN_HERE(FeatureGroup.EXTRA, R.string.FtPinHere, R.string.FtPinHereInfo),
    SECOND_WINDOW(FeatureGroup.EXTRA, R.string.FtSecondWindow, R.string.FtSecondWindowInfo),
    STRANGERS(FeatureGroup.EXTRA, R.string.FtStrangers, R.string.FtStrangersInfo, defaultOn = false),
    DISCORD_BIO(FeatureGroup.EXTRA, R.string.FtDiscord, R.string.FtDiscordInfo, defaultOn = false),
    MARKS(FeatureGroup.EXTRA, R.string.FtMarks, R.string.FtMarksInfo),
    POST_FILE(FeatureGroup.EXTRA, R.string.FtPostFile, R.string.FtPostFileInfo),
    CARD_LOOK(FeatureGroup.EXTRA, R.string.FtCardLook, R.string.FtCardLookInfo),
    HOLD_TIME(FeatureGroup.EXTRA, R.string.FtHold, R.string.FtHoldInfo),
    RESHAPE(FeatureGroup.EXTRA, R.string.FtReshape, R.string.FtReshapeInfo),
    SOUND(FeatureGroup.EXTRA, R.string.FtSound, R.string.FtSoundInfo),
    EVEN_SOUND(FeatureGroup.EXTRA, R.string.FtEvenSound, R.string.FtEvenSoundInfo, defaultOn = false),
    NUMBERS(FeatureGroup.EXTRA, R.string.FtNumbers, R.string.FtNumbersInfo),
    CHAT_COPY(FeatureGroup.EXTRA, R.string.FtChatCopy, R.string.FtChatCopyInfo),
    NET(FeatureGroup.EXTRA, R.string.FtNet, R.string.FtNetInfo),
    SESSIONS(FeatureGroup.EXTRA, R.string.FtSessions, R.string.FtSessionsInfo),
    CHAT_COUNT(FeatureGroup.EXTRA, R.string.FtChatCount, R.string.FtChatCountInfo),
    GIFT_ID(FeatureGroup.EXTRA, R.string.FtGiftId, R.string.FtGiftIdInfo),
    ARTICLE_AI(FeatureGroup.EXTRA, R.string.FtArticleAi, R.string.FtArticleAiInfo),
    MANY(FeatureGroup.EXTRA, R.string.FtMany, R.string.FtManyInfo),
    AUTO_READ(FeatureGroup.EXTRA, R.string.FtAutoRead, R.string.FtAutoReadInfo),
    LEAVE_LATER(FeatureGroup.EXTRA, R.string.FtLeaveLater, R.string.FtLeaveLaterInfo),
    DELETE_LATER(FeatureGroup.EXTRA, R.string.FtDeleteLater, R.string.FtDeleteLaterInfo),
    SEND_WHEN_READ(FeatureGroup.EXTRA, R.string.FtSendWhenRead, R.string.FtSendWhenReadInfo),
    TIDY(FeatureGroup.EXTRA, R.string.FtTidy, R.string.FtTidyInfo),
    MENTION_AVATARS(FeatureGroup.EXTRA, R.string.FtMentionAvatars, R.string.FtMentionAvatarsInfo),
    PHOTO_BUBBLES(FeatureGroup.EXTRA, R.string.FtPhotoBubbles, R.string.FtPhotoBubblesInfo),
    BLUR_VIEWER(FeatureGroup.EXTRA, R.string.FtBlurViewer, R.string.FtBlurViewerInfo),
    REACTIONS_TOTAL(FeatureGroup.EXTRA, R.string.FtReactionsTotal, R.string.FtReactionsTotalInfo),
    PLAIN_BUTTONS(FeatureGroup.EXTRA, R.string.FtPlainButtons, R.string.FtPlainButtonsInfo, defaultOn = false),
    LIVING_STATUS(FeatureGroup.EXTRA, R.string.FtLivingStatus, R.string.FtLivingStatusInfo),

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
