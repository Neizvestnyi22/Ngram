/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import org.telegram.messenger.R

/** What a person can change in the way that all who use Ngram see them. The [key] is what is written and never changes. */
enum class Perk(val key: String, val title: Int, val icon: Int, val kind: Kind, val longest: Int = 0, val given: Boolean = false, val free: Boolean = false) {
    PHOTO("photo", R.string.NgramLookPhoto, R.drawable.msg_photos, Kind.PHOTO, free = true),
    BACKDROP("backdrop", R.string.NgramLookBackdrop, R.drawable.msg_palette, Kind.TONE, free = true),
    PATTERN("pattern", R.string.NgramLookPattern, R.drawable.msg_emoji_smiles, Kind.TEXT, 12, free = true),
    FRAME("frame", R.string.NgramLookFrame, R.drawable.msg_openprofile, Kind.FRAME),
    DECOR("decor", R.string.NgramLookDecor, R.drawable.menu_premium_effects, Kind.DECOR),
    NAME("name", R.string.NgramLookName, R.drawable.msg_text_outlined, Kind.TONE),
    SIGN("sign", R.string.NgramLookSign, R.drawable.msg_smile_status, Kind.TEXT, 8),
    TITLE("title", R.string.NgramLookTitle, R.drawable.msg_photo_text_framed3, Kind.TEXT, 40),
    STATUS("status", R.string.NgramLookStatus, R.drawable.msg_message, Kind.TEXT, 70, free = true),
    QUOTE("quote", R.string.NgramLookQuote, R.drawable.msg_discuss, Kind.TEXT, 200, free = true),
    LINKS("links", R.string.NgramLookLinks, R.drawable.msg_link2, Kind.LINKS, 400, free = true),
    TAGS("tags", R.string.NgramLookTags, R.drawable.menu_hashtag, Kind.TEXT, 120, free = true),
    ASK("ask", R.string.NgramLookAsk, R.drawable.msg_help, Kind.LINES, 160),
    DAY("day", R.string.NgramLookDay, R.drawable.msg_calendar, Kind.DAY, 60, free = true),
    ZONE("zone", R.string.NgramLookZone, R.drawable.msg_recent, Kind.ZONE, free = true),
    GREETING("greeting", R.string.NgramLookGreeting, R.drawable.menu_feature_status, Kind.TEXT, 200, free = true),
    EFFECT("effect", R.string.NgramLookEffect, R.drawable.menu_feature_premium, Kind.EFFECT),
    CHAT("chat", R.string.NgramLookChat, R.drawable.menu_feature_reactions, Kind.EFFECT),
    ROW("row", R.string.NgramLookRow, R.drawable.msg_list, Kind.TONE),
    CARD("card", R.string.NgramLookCard, R.drawable.msg_photo_text_framed, Kind.TONE),
    TURNING("turning", R.string.NgramLookTurning, R.drawable.msg_photo_rotate, Kind.FLAG),

    GUESTS("guests", R.string.NgramLookGuests, R.drawable.msg_edit, Kind.FLAG, free = true),
    HIDDEN("hidden", R.string.NgramLookGuests, R.drawable.msg_edit, Kind.TEXT, 900, free = true),

    // only the author of Ngram gives these
    LEVEL("level", R.string.NgramLookLevel, R.drawable.msg_stats, Kind.NUMBER, given = true),
    POINTS("points", R.string.NgramLookPoints, R.drawable.menu_feature_paid, Kind.NUMBER, given = true),
    THANKS("thanks", R.string.NgramLookThanks, R.drawable.msg_reactions, Kind.NUMBER, given = true),
    NUMBER("number", R.string.NgramLookNumber, R.drawable.msg_groups, Kind.NUMBER, given = true),
    CHECKED("checked", R.string.NgramLookChecked, R.drawable.menu_factcheck, Kind.FLAG, given = true),
    LETTER("letter", R.string.NgramLookLetter, R.drawable.msg2_email, Kind.TEXT, 500, given = true),
    EARLY("early", R.string.NgramLookEarly, R.drawable.menu_unlock, Kind.FLAG, given = true);

    enum class Kind { PHOTO, TONE, FRAME, DECOR, EFFECT, TEXT, LINES, LINKS, FLAG, NUMBER, ZONE, DAY }

    companion object {
        private val byKey = entries.associateBy { it.key }

        fun of(key: String) = byKey[key]
    }
}
