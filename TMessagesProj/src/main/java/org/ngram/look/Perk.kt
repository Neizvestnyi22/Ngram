/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import org.telegram.messenger.R

/** What a person can change in the way that all who use Ngram see them. The [key] is what is written and never changes. */
enum class Perk(val key: String, val title: Int, val icon: Int, val kind: Kind, val longest: Int = 0, val given: Boolean = false,
    val who: Who = Who.ALL, val options: List<Option> = emptyList()) {
    PHOTO("photo", R.string.NgramLookPhoto, R.drawable.msg_photos, Kind.PHOTO),
    BACKDROP("backdrop", R.string.NgramLookBackdrop, R.drawable.msg_palette, Kind.TONE),
    PATTERN("pattern", R.string.NgramLookPattern, R.drawable.msg_emoji_smiles, Kind.EMOJI, 300),
    FRAME("frame", R.string.NgramLookFrame, R.drawable.msg_openprofile, Kind.FRAME, 260),
    DECOR("decor", R.string.NgramLookDecor, R.drawable.menu_premium_effects, Kind.DECOR),
    NAME("name", R.string.NgramLookName, R.drawable.msg_text_outlined, Kind.TONE),
    SIGN("sign", R.string.NgramLookSign, R.drawable.msg_smile_status, Kind.TEXT, 8),
    TITLE("title", R.string.NgramLookTitle, R.drawable.msg_photo_text_framed3, Kind.TEXT, 40),
    STATUS("status", R.string.NgramLookStatus, R.drawable.msg_message, Kind.TEXT, 70),
    QUOTE("quote", R.string.NgramLookQuote, R.drawable.msg_discuss, Kind.TEXT, 200),
    LINKS("links", R.string.NgramLookLinks, R.drawable.msg_link2, Kind.LINKS, 400),
    TAGS("tags", R.string.NgramLookTags, R.drawable.menu_hashtag, Kind.TEXT, 120),
    ASK("ask", R.string.NgramLookAsk, R.drawable.msg_help, Kind.LINES, 400),
    DAY("day", R.string.NgramLookDay, R.drawable.msg_calendar, Kind.DAY, 60),
    ZONE("zone", R.string.NgramLookZone, R.drawable.msg_recent, Kind.ZONE),
    GREETING("greeting", R.string.NgramLookGreeting, R.drawable.menu_feature_status, Kind.TEXT, 200),
    EFFECT("effect", R.string.NgramLookEffect, R.drawable.menu_feature_premium, Kind.EFFECT),
    CHAT("chat", R.string.NgramLookChat, R.drawable.menu_feature_reactions, Kind.EFFECT),
    ROW("row", R.string.NgramLookRow, R.drawable.msg_list, Kind.TONE),
    CARD("card", R.string.NgramLookCard, R.drawable.msg_photo_text_framed, Kind.TONE),
    TURNING("turning", R.string.NgramLookTurning, R.drawable.msg_photo_rotate, Kind.FLAG),

    // what moves in a profile
    SCENE("scene", R.string.NgramLookScene, R.drawable.msg2_animations, Kind.SCENE),
    TINT("tint", R.string.NgramLookTint, R.drawable.msg_palette, Kind.TONE),
    PACE("pace", R.string.NgramLookPace, R.drawable.msg_speed, Kind.PICK, options = listOf(Option.SLOW, Option.FAST)),
    FLOW("flow", R.string.NgramLookFlow, R.drawable.msg_palette, Kind.FLAG),
    SHINE("shine", R.string.NgramLookShine, R.drawable.msg_text_outlined, Kind.FLAG),
    JUMP("jump", R.string.NgramLookJump, R.drawable.msg_text_outlined, Kind.FLAG),
    BREATH("breath", R.string.NgramLookBreath, R.drawable.msg_openprofile, Kind.FLAG),
    ORBIT("orbit", R.string.NgramLookOrbit, R.drawable.msg_openprofile, Kind.FLAG),
    SPARK("spark", R.string.NgramLookSpark, R.drawable.menu_feature_premium, Kind.FLAG),
    SWAY("sway", R.string.NgramLookSway, R.drawable.menu_premium_effects, Kind.FLAG),

    // how the background lies
    SECOND("second", R.string.NgramLookSecond, R.drawable.msg_palette, Kind.TONE),
    POUR("pour", R.string.NgramLookPour, R.drawable.msg_palette, Kind.PICK, options = listOf(Option.SIDE, Option.SLANT, Option.MIDDLE)),
    SIZE("size", R.string.NgramLookSize, R.drawable.msg_emoji_smiles, Kind.PICK, options = listOf(Option.SMALL, Option.LARGE)),
    LAY("lay", R.string.NgramLookLay, R.drawable.msg_emoji_smiles, Kind.PICK, options = listOf(Option.ROWS, Option.GRID, Option.SLANT, Option.LOOSE)),
    SHOW("show", R.string.NgramLookShows, R.drawable.msg_emoji_smiles, Kind.PICK, options = listOf(Option.FAINT, Option.STRONG)),
    MOVE("move", R.string.NgramLookMove, R.drawable.msg_emoji_smiles, Kind.FLAG),
    DIM("dim", R.string.NgramLookDim, R.drawable.msg_photos, Kind.PICK, options = listOf(Option.FAINT, Option.STRONG)),
    BLUR("blur", R.string.NgramLookBlur, R.drawable.msg_photos, Kind.FLAG),
    FONT("font", R.string.NgramLookFont, R.drawable.msg_text_outlined, Kind.PICK, options = listOf(Option.SERIF, Option.MONO, Option.ITALIC, Option.NARROW, Option.HAND, Option.LIGHT,
        Option.BOOK, Option.LEAN_BOOK, Option.ROUND, Option.POSTER, Option.BLACK, Option.THIN, Option.TYPED, Option.WIDE, Option.SPACED, Option.OUTLINE, Option.BACK)),

    // a few words about a person
    CALLED("called", R.string.NgramLookCalled, R.drawable.msg_contacts, Kind.TEXT, 30, who = Who.PEOPLE),
    WORK("work", R.string.NgramLookWork, R.drawable.msg_customize, Kind.TEXT, 80, who = Who.PEOPLE),
    CITY("city", R.string.NgramLookCity, R.drawable.msg_location, Kind.TEXT, 40, who = Who.PEOPLE),
    DOING("doing", R.string.NgramLookDoing, R.drawable.msg_recent, Kind.TEXT, 80, who = Who.PEOPLE),
    TYPES("types", R.string.NgramLookTypes, R.drawable.msg_edit, Kind.TEXT, 40, who = Who.PEOPLE),
    SPEAKS("speaks", R.string.NgramLookSpeaks, R.drawable.msg_language, Kind.TEXT, 60),
    HOURS("hours", R.string.NgramLookHours, R.drawable.msg_recent, Kind.TEXT, 60),

    // about a channel, a group or a bot
    RULES("rules", R.string.NgramLookRule, R.drawable.msg_info, Kind.LINES, 400, who = Who.PLACES),
    FAQ("faq", R.string.NgramLookFaq, R.drawable.msg_help, Kind.LINES, 500, who = Who.PLACES),
    START("start", R.string.NgramLookStart, R.drawable.msg_link2, Kind.LINKS, 100, who = Who.PLACES),
    TEAM("team", R.string.NgramLookTeam, R.drawable.msg_groups, Kind.LINKS, 200, who = Who.PLACES),
    ADS("ads", R.string.NgramLookAds, R.drawable.msg_link2, Kind.LINKS, 100, who = Who.PLACES),
    SPARE("spare", R.string.NgramLookSpare, R.drawable.msg_channel, Kind.LINKS, 100, who = Who.PLACES),
    POSTS("posts", R.string.NgramLookPosts, R.drawable.msg_calendar, Kind.TEXT, 80, who = Who.PLACES),
    AGE("age", R.string.NgramLookAge, R.drawable.msg_info, Kind.TEXT, 10, who = Who.PLACES),
    SINCE("since", R.string.NgramLookSince, R.drawable.msg_calendar, Kind.TEXT, 20, who = Who.PLACES),

    GUESTS("guests", R.string.NgramWallOpen, R.drawable.msg_edit, Kind.FLAG),
    HIDDEN("hidden", R.string.NgramWallHide, R.drawable.msg_edit, Kind.TEXT, 900),

    SHUT("shut", R.string.NgramWallShut, R.drawable.msg_block, Kind.TEXT, 1000),
    PIN("pin", R.string.NgramWallPin, R.drawable.msg_pin, Kind.TEXT, 12),

    // only the author of Ngram gives these
    MAKER("maker", R.string.NgramLookMaker, R.drawable.menu_unlock, Kind.FLAG, given = true),
    LEVEL("level", R.string.NgramLookLevel, R.drawable.msg_stats, Kind.NUMBER, given = true),
    POINTS("points", R.string.NgramLookPoints, R.drawable.menu_feature_paid, Kind.NUMBER, given = true),
    THANKS("thanks", R.string.NgramLookThanks, R.drawable.msg_reactions, Kind.NUMBER, given = true),
    NUMBER("number", R.string.NgramLookNumber, R.drawable.msg_groups, Kind.NUMBER, given = true),
    CHECKED("checked", R.string.NgramLookChecked, R.drawable.menu_factcheck, Kind.FLAG, given = true),
    LETTER("letter", R.string.NgramLookLetter, R.drawable.msg2_email, Kind.TEXT, 500, given = true),
    EARLY("early", R.string.NgramLookEarly, R.drawable.menu_unlock, Kind.FLAG, given = true);

    enum class Kind { PHOTO, TONE, FRAME, DECOR, EFFECT, TEXT, LINES, LINKS, FLAG, NUMBER, ZONE, DAY, EMOJI, PICK, SCENE }

    /** Whom it is made for: a channel, a group and a bot have no city, a person has no rules. */
    enum class Who { ALL, PEOPLE, PLACES }

    /** The name is written and never changes. */
    enum class Option(val title: Int) {
        SIDE(R.string.NgramOptSide), SLANT(R.string.NgramOptSlant), MIDDLE(R.string.NgramOptMiddle),
        SMALL(R.string.NgramOptSmall), LARGE(R.string.NgramOptLarge), GRID(R.string.NgramOptGrid), LOOSE(R.string.NgramOptLoose), ROWS(R.string.NgramOptRows),
        FAINT(R.string.NgramOptFaint), STRONG(R.string.NgramOptStrong),
        SERIF(R.string.NgramOptSerif), MONO(R.string.NgramOptMono), ITALIC(R.string.NgramOptItalic), NARROW(R.string.NgramOptNarrow),
        HAND(R.string.NgramOptHand), LIGHT(R.string.NgramOptLight),
        BOOK(R.string.NgramOptBook), LEAN_BOOK(R.string.NgramOptLeanBook), ROUND(R.string.NgramOptRound), POSTER(R.string.NgramOptPoster),
        BLACK(R.string.NgramOptBlack), THIN(R.string.NgramOptThin), TYPED(R.string.NgramOptTyped), WIDE(R.string.NgramOptWide),
        SPACED(R.string.NgramOptSpaced), OUTLINE(R.string.NgramOptOutline), BACK(R.string.NgramOptBack),
        SLOW(R.string.NgramOptSlow), FAST(R.string.NgramOptFast);

        companion object {
            fun of(name: String?) = entries.firstOrNull { it.name == name }
        }
    }

    /** What the owner of a wall decides while looking at it; it has no line of its own anywhere. */
    val inner get() = this == HIDDEN || this == SHUT || this == PIN

    fun fits(place: Boolean) = who == Who.ALL || (who == Who.PLACES) == place

    companion object {
        private val byKey = entries.associateBy { it.key }

        fun of(key: String) = byKey[key]
    }
}
