/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.Field
import org.ngram.look.LookActivity
import org.ngram.look.Looks
import org.ngram.look.Perk
import org.ngram.look.fields
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.tgnet.TLRPC
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** What somebody in a chat is busy with, and the usual words for it. */
enum class TypingKind(val words: Int, val icon: Int, val still: Boolean = false, val sends: Boolean = false) {
    TEXT(R.string.NgramTypingText, R.drawable.msg_edit),
    VOICE(R.string.NgramTypingVoice, R.drawable.input_mic),
    VOICE_SENT(R.string.NgramTypingVoiceSent, R.drawable.input_mic, sends = true),
    ROUND(R.string.NgramTypingRound, R.drawable.input_video),
    ROUND_SENT(R.string.NgramTypingRoundSent, R.drawable.input_video, sends = true),
    PHOTO(R.string.NgramTypingPhoto, R.drawable.msg_photos, sends = true),
    FILM(R.string.NgramTypingFilm, R.drawable.msg_video),
    VIDEO(R.string.NgramTypingVideo, R.drawable.msg_video, sends = true),
    FILE(R.string.NgramTypingFile, R.drawable.msg_sendfile, sends = true),
    STICKER(R.string.NgramTypingSticker, R.drawable.msg_sticker),
    PLACE(R.string.NgramTypingPlace, R.drawable.msg_location, still = true),
    CONTACT(R.string.NgramTypingContact, R.drawable.msg_contact, still = true),
    FUN(R.string.NgramTypingFun, R.drawable.msg_emoji_smiles),
    GAME(R.string.NgramTypingGame, R.drawable.msg_bots);

    companion object {
        fun of(action: TLRPC.SendMessageAction?) = when (action) {
            is TLRPC.TL_sendMessageRecordAudioAction -> VOICE
            is TLRPC.TL_sendMessageUploadAudioAction -> VOICE_SENT
            is TLRPC.TL_sendMessageRecordRoundAction -> ROUND
            is TLRPC.TL_sendMessageUploadRoundAction -> ROUND_SENT
            is TLRPC.TL_sendMessageUploadPhotoAction -> PHOTO
            is TLRPC.TL_sendMessageRecordVideoAction -> FILM
            is TLRPC.TL_sendMessageUploadVideoAction -> VIDEO
            is TLRPC.TL_sendMessageUploadDocumentAction -> FILE
            is TLRPC.TL_sendMessageChooseStickerAction -> STICKER
            is TLRPC.TL_sendMessageGeoLocationAction -> PLACE
            is TLRPC.TL_sendMessageChooseContactAction -> CONTACT
            is TLRPC.TL_sendMessageEmojiInteractionSeen -> FUN
            is TLRPC.TL_sendMessageGamePlayAction -> GAME
            else -> TEXT
        }
    }
}

/** One's own words instead of the usual ones, and the phrase that a writer has chosen for everybody with Ngram. */
object TypingWords {
    const val LONGEST = 40

    fun own(kind: TypingKind): String? = ExtraConfig.text("typing_word_${kind.name}").ifEmpty { null }

    fun keep(kind: TypingKind, words: String?) = ExtraConfig.put("typing_word_${kind.name}", words.orEmpty().replace('\n', ' ').trim().take(LONGEST))

    /** The words for [user], or null when the usual ones do. */
    fun of(user: Long, kind: TypingKind): String? = when {
        !Features.on(Feature.TYPING_WORDS) -> null
        kind == TypingKind.TEXT -> Looks.value(user, Perk.TYPES)?.replace('\n', ' ') ?: own(kind)
        else -> own(kind)
    }

    /** The line for a list of chats and for the header; [name] is given in a group. */
    @JvmStatic
    fun line(user: Long, name: String?, action: TLRPC.SendMessageAction?, usual: CharSequence?): CharSequence? {
        val words = of(user, TypingKind.of(action)) ?: return usual
        return if (name.isNullOrEmpty()) words else "$name $words"
    }
}

class TypingWordsActivity : BasePreferencesActivity() {
    override fun getTitle(): String = getString(R.string.FtTypingWords)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asHeader(getString(R.string.NgramTypingWordsHere)))
        for (kind in TypingKind.entries) items.add(UItem.asButton(KIND + kind.ordinal, kind.icon, usual(kind), TypingWords.own(kind).orEmpty()))
        items.add(UItem.asShadow(getString(R.string.NgramTypingWordsHereInfo)))
        items.add(UItem.asHeader(getString(R.string.NgramTypingWordsAll)))
        items.add(UItem.asButton(MINE, R.drawable.msg_openprofile, getString(R.string.NgramLookTypes), Looks.value(userConfig.clientUserId, Perk.TYPES).orEmpty()))
        items.add(UItem.asShadow(getString(R.string.NgramTypingWordsAllInfo)))
        if (TypingKind.entries.any { TypingWords.own(it) != null }) {
            items.add(UItem.asButton(RESET, R.drawable.msg_reset, getString(R.string.Reset)).red())
            items.add(UItem.asShadow(null))
        }
    }

    private fun usual(kind: TypingKind) = getString(kind.words).replaceFirstChar(Char::uppercaseChar)

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            MINE -> presentFragment(LookActivity())
            RESET -> {
                TypingKind.entries.forEach { TypingWords.keep(it, null) }
                listView?.adapter?.update(true)
            }
            else -> TypingKind.entries.getOrNull(item.id - KIND)?.let { kind ->
                fields(usual(kind), getString(R.string.NgramTypingWordsEmpty), listOf(Field(getString(kind.words), TypingWords.LONGEST, needed = false)), start = listOf(TypingWords.own(kind))) { (words) ->
                    TypingWords.keep(kind, words)
                    listView?.adapter?.update(true)
                }
            }
        }
    }

    private companion object {
        const val MINE = 1
        const val RESET = 2
        const val KIND = 10
    }
}
