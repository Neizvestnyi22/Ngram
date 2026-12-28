/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.features

import org.ngram.extra.Arrange
import org.ngram.extra.ExtraConfig
import org.ngram.features.Feature.*
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.Components.IconBackgroundColors

/** What a function is about, as the user looks for it; where it came from does not matter to them. */
enum class Topic(val title: Int, val icon: Int, val color: IconBackgroundColors, private val listed: List<Feature>) {
    CHATS(
        R.string.NgramTopicChats, R.drawable.settings_chat, IconBackgroundColors.BLUE, listOf(
            QUICK_TEXTS, UNDO_SEND, SWIPE_ACTIONS, HOLD_TO_REACT, REPLY_CHAIN, MULTI_REPLY, STAY_IN_PLACE, READING_PROGRESS, PINNED_COMMANDS, UNREAD_SWIPE, SUGGEST_REPLY, ALREADY_ANSWERED,
            OWED_RING, TYPING_PILL, TYPING_WORDS, FIND, NUMBERS, CHAT_CARD, CHAT_COPY, CHAT_COUNT, TEAMS, NOTES, RESHAPE, CONVERT, TEXT_STYLES, TEXT_PINCH, POST_FILE, MANY, FOLD_REPEATS, MESSAGE_FACTS,
            NOTICE_REACTION, REACTIONS_TOTAL, RECENT_EMOJI, STICKER_THUMBS, PACK_COPY, WORD_BAN, RAFFLE, SCRATCH, PHOTO_QUOTE, PIN_HERE, SECOND_WINDOW, PANEL_PINCH, INLINE_RESULTS, QUICK_MENUS, EXPORT,
        )
    ),
    MEDIA(
        R.string.NgramTopicMedia, R.drawable.msg_filled_data_photos, IconBackgroundColors.ORANGE, listOf(
            PHOTO_EFFECTS, MOSAIC, GALLERY_TRASH, PHOTO_QUALITY, SCREEN_QUALITY, ONE_PHOTO, COMPARE, FIND_PHOTOS, BLUR_VIEWER, PHOTO_BUBBLES, LONG_ROUND, FLASH_COLORS, FLOATING_ROUND, VIDEO_NOTES,
            PROMPTER, UNWRAP, AUTO_LOAD, LOAD_SPEED, DOCUMENTS, STORIES, STORY_AI,
        )
    ),
    SOUND(
        R.string.NgramTopicSound, R.drawable.settings_sounds, IconBackgroundColors.RED,
        listOf(TOGETHER, MUSIC, OPEN_MUSIC, READ_ALOUD, SPEAK, Feature.SOUND, EVEN_SOUND, VOICE_CHANGER, SKIP_SILENCE, INTERPRETER)
    ),
    NEWS(
        R.string.NgramTopicNews, R.drawable.settings_channel, IconBackgroundColors.PURPLE,
        listOf(CLIPS, NEWS_TAB, NEWS_PLUS, CHANNEL_FEED, POST_DRAFTS, ARTICLE_AI, SPONSORS, SIMILAR_CHANNELS, UNMUTE_SIMILAR)
    ),
    PEOPLE(
        R.string.NgramTopicPeople, R.drawable.settings_account, IconBackgroundColors.CYAN,
        listOf(COMMON_WALL, LISTENING, BIRTHDAYS, PROFILE_PHOTOS, PROFILE_TABS, MARKS, DUEL, DONORS, LIVING_STATUS, DISCORD_BIO, PHONE_COUNTRY, MENTION_AVATARS, BLOCKED_LIST, SEARCH_HISTORY, ACCOUNT_SWIPE)
    ),
    GIFTS(
        R.string.NgramTopicGifts, R.drawable.settings_gift, IconBackgroundColors.ORANGE_DEEP,
        listOf(GIFT_LATER, GIFT_WATCH, GIFT_NOTE, GIFT_STATS, GIFT_DATES, GIFT_ID, SIMILAR_GIFTS, STARS_BOOK, PRICES, GRAM_REQUEST, Feature.GIFTS, STARS, WALLET, PREMIUM_OFFERS)
    ),
    SAFETY(
        R.string.NgramTopicSafety, R.drawable.settings_privacy, IconBackgroundColors.GREEN,
        listOf(GUARD, SESSIONS, STRANGERS, BOT_LINKS, BROWSER_ADBLOCK, MINI_APP_FACTS, COOLDOWN, MY_TRACES)
    ),
    LOOK(
        R.string.NgramTopicLook, R.drawable.settings_features, IconBackgroundColors.BLUE_DEEP,
        listOf(LOOKS, FONTS, AVATAR_SHAPES, CARD_LOOK, BOTTOM_BAR, SMALL, SKY, LETTER_MOTION, WORD_EFFECTS, EFFECTS, PARTY, BLACK_HOLE, ANIMATION_SPEED, HOLD_TIME, PLAIN_BUTTONS)
    ),
    ORDER(
        R.string.NgramTopicOrder, R.drawable.settings_folders, IconBackgroundColors.GREEN_DEEP,
        listOf(QUIET_HOURS, AUTO_READ, LEAVE_LATER, DELETE_LATER, SEND_WHEN_READ, SCHEDULE_DIAL, TIDY)
    ),
    TOOLS(R.string.NgramTopicTools, R.drawable.settings_data, IconBackgroundColors.GRAY, listOf(NET, TRANSLATORS, EXTERA_AI, PLUGINS, MINI_APPS, NOTICES));

    /** Whatever has been left out above is still found, among the tools. */
    val features: List<Feature> by lazy { if (ordinal < entries.size - 1) listed else listed + Feature.entries.filter { one -> entries.none { one in it.listed } } }

    companion object {
        /** Functions named in two topics; there should be none. */
        fun twice() = entries.flatMap { it.listed }.groupBy { it }.filter { it.value.size > 1 }.keys
        fun missing() = Feature.entries.filter { one -> entries.none { one in it.listed } }
    }
}

/** The pages of functions: opened from the list of functions and from the quick access. */
object Pages {
    /** Functions that are pages of their own, so that they can stand in the quick access. */
    val ALL = listOf(
        FIND, OPEN_MUSIC, MUSIC, BIRTHDAYS, GIFT_LATER, QUICK_TEXTS, QUIET_HOURS, STARS_BOOK, CLIPS, NEWS_PLUS, TIDY, CHAT_COPY, CHAT_COUNT, SESSIONS, NET, BLOCKED_LIST, SPONSORS,
        PROFILE_PHOTOS, PROFILE_TABS, BOTTOM_BAR, SMALL, FONTS, LOOKS, COMMON_WALL,
    )

    fun icon(one: Feature): Int = when (one) {
        FIND -> R.drawable.msg_search
        OPEN_MUSIC, MUSIC -> R.drawable.msg_filled_data_music
        BIRTHDAYS -> R.drawable.msg_calendar2
        LISTENING -> R.drawable.files_music
        GIFT_LATER -> R.drawable.msg_recent
        QUICK_TEXTS -> R.drawable.msg_text_outlined
        QUIET_HOURS -> R.drawable.msg_mute
        STARS_BOOK -> R.drawable.msg_stats
        CLIPS -> R.drawable.msg_videocall
        NEWS_PLUS, SPONSORS -> R.drawable.msg_channel
        TIDY -> R.drawable.msg_archive
        CHAT_COPY -> R.drawable.msg_download
        CHAT_COUNT -> R.drawable.msg_groups
        SESSIONS -> R.drawable.msg_permissions
        NET -> R.drawable.msg_speed
        BLOCKED_LIST -> R.drawable.msg_block
        PROFILE_PHOTOS -> R.drawable.msg_photos
        PROFILE_TABS -> R.drawable.msg_openprofile
        FONTS -> R.drawable.msg_photo_text_framed
        LOOKS -> R.drawable.menu_premium_effects
        COMMON_WALL -> R.drawable.msg_message
        else -> R.drawable.msg_customize
    }

    fun title(one: Feature): Int = if (one == GIFT_LATER) R.string.NgramLater else one.title

    private val PUT_OFF = setOf(GIFT_LATER, LEAVE_LATER, DELETE_LATER, SEND_WHEN_READ)

    fun opens(one: Feature) = when (one) {
        FLOATING_ROUND -> !org.telegram.utils.pip.PipEnvironment.canDrawOverlays(org.telegram.messenger.ApplicationLoader.applicationContext)
        else -> one in ALL || one in PUT_OFF || one in org.ngram.extra.ExtrasActivity.WITH_CHOICES
    }

    /** What a function has to set up or to show; null when it is only switched. */
    fun of(one: Feature): BaseFragment? = when (one) {
        FIND -> org.ngram.extra.FindActivity(0)
        OPEN_MUSIC -> org.ngram.extra.OpenMusicActivity()
        MUSIC -> org.ngram.extra.MusicActivity()
        BIRTHDAYS -> org.ngram.extra.BirthdaysActivity()
        GIFT_LATER, LEAVE_LATER, DELETE_LATER, SEND_WHEN_READ -> org.ngram.extra.LaterActivity()
        QUICK_TEXTS -> org.ngram.extra.QuickTextsActivity()
        TYPING_WORDS -> org.ngram.extra.TypingWordsActivity()
        QUIET_HOURS -> org.ngram.extra.QuietHoursActivity()
        STARS_BOOK -> org.ngram.extra.StarsActivity()
        CLIPS -> org.ngram.clips.ClipsSettingsActivity()
        NEWS_PLUS -> org.ngram.feed.NewsTuneActivity()
        TIDY -> org.ngram.extra.TidyActivity()
        CHAT_COPY -> org.ngram.extra.ChatCopyActivity()
        CHAT_COUNT -> org.ngram.extra.ChatCountActivity()
        SESSIONS -> org.ngram.guard.SessionWatchActivity()
        NET -> org.ngram.extra.NetActivity()
        BLOCKED_LIST -> org.ngram.extra.BlockedActivity()
        SPONSORS -> org.ngram.extra.SponsorsActivity(null)
        PROFILE_PHOTOS -> org.ngram.extra.ProfilePhotosActivity()
        PROFILE_TABS -> org.ngram.extra.ArrangeActivity(Arrange.PROFILE)
        BOTTOM_BAR -> org.ngram.extra.ArrangeActivity(Arrange.BOTTOM)
        SMALL -> org.ngram.extra.SmallActivity()
        FONTS -> org.ngram.fonts.FontsActivity()
        LOOKS -> org.ngram.look.LookActivity()
        COMMON_WALL -> org.ngram.look.WallActivity(org.ngram.look.Wall.COMMON)
        in org.ngram.extra.ExtrasActivity.WITH_CHOICES -> org.ngram.extra.ExtrasActivity(one)
        else -> null
    }

    private val USUAL = listOf(FIND, OPEN_MUSIC, BIRTHDAYS, GIFT_LATER)

    /** What the user has put at the top, in their order. */
    var quick: List<Feature>
        get() = ExtraConfig.text("quick", USUAL.joinToString(",") { it.name }).split(',').mapNotNull { name -> ALL.firstOrNull { it.name == name } }
        set(value) = ExtraConfig.put("quick", value.joinToString(",") { it.name })
}
