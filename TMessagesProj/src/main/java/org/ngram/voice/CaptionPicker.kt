/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.voice

import android.content.Context
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.ui.Pick
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.VideoPlayerCaptions
import org.telegram.ui.Dictation.DictationAsr
import org.telegram.ui.Dictation.LiveCaptions
import java.util.Locale

/** One choice for the captions of videos, stories and clips: none, as spoken, or in another language. */
object CaptionPicker {

    @JvmStatic
    fun translates() = Features.on(Feature.INTERPRETER)

    /** Whether the words of calls can be shown and translated: the phone does all of it. */
    @JvmStatic
    fun inCalls() = translates() && LiveCaptions.isAvailable()

    /** Whether captions can be offered where Telegram itself has none. */
    @JvmStatic
    fun offered(account: Int) = translates() && DictationAsr.isLocalTranscriptionAvailable(account)

    /** The words of secret and protected chats are not sent to a translator. */
    @JvmStatic
    fun canTranslate(message: MessageObject?): Boolean {
        if (!translates()) return false
        val owner = message?.messageOwner ?: return true
        return !DialogObject.isEncryptedDialog(message.dialogId) && !owner.noforwards && !MessagesController.getInstance(message.currentAccount).isPeerNoForwards(message.dialogId)
    }

    @JvmStatic
    fun state(on: Boolean, translate: Boolean): String {
        val to = SpeechConfig.captions
        return when {
            !on -> getString(R.string.NgramCaptionsNone)
            to.isEmpty() || !translate -> getString(R.string.NgramInterpreterCaptionsOff)
            else -> title(to)
        }
    }

    /**
     * [now] is null while there are no captions, empty while they are as spoken, otherwise the language.
     * The answer is given in the same way.
     */
    @JvmStatic
    fun dialog(context: Context, resources: Theme.ResourcesProvider?, now: String?, none: Boolean, spoken: Boolean, translate: Boolean, speech: Boolean = false, chosen: Utilities.Callback<String?>): AlertDialog =
        dialog(context, resources, now, none, spoken, if (translate) LANGUAGES else emptyList(), getString(R.string.NgramCaptionsAbout), speech = speech, chosen = chosen)

    /** The same for calls, whose words stay on the phone. [done] runs once it has been changed. */
    @JvmStatic
    fun calls(context: Context, resources: Theme.ResourcesProvider?, done: Runnable): AlertDialog =
        dialog(context, resources, if (LiveCaptions.isEnabled()) SpeechConfig.calls else null, true, true, PhoneTranslator.languages, getString(R.string.NgramCallsAbout)) { to ->
            if (to != null) SpeechConfig.calls = to
            LiveCaptions.setEnabled(to != null)
            done.run()
        }

    private fun dialog(
        context: Context, resources: Theme.ResourcesProvider?, now: String?, none: Boolean, spoken: Boolean, languages: List<String>, about: String, file: Boolean = false, speech: Boolean = false, chosen: Utilities.Callback<String?>,
    ): AlertDialog {
        val codes = ArrayList<String?>()
        if (none) codes.add(null)
        if (spoken) codes.add("")
        if (file) codes.add(FILE)
        if (speech) codes.add(SPEECH)
        if (languages.isNotEmpty()) {
            val first = (listOf(now.takeIf { it != FILE && it != SPEECH }, Locale.getDefault().language) + SpeechConfig.recent).filter { !it.isNullOrEmpty() }.map { Words.base(it!!) }.distinct().filter { it in languages }
            codes.addAll(first)
            codes.addAll((languages - first.toSet()).sortedBy(::title))
        }
        val names = codes.map {
            when (it) {
                null -> getString(R.string.NgramCaptionsNone)
                "" -> getString(R.string.NgramInterpreterCaptionsOff)
                FILE -> getString(R.string.NgramCaptionsFile)
                SPEECH -> getString(R.string.NgramCaptionsSpokenPick)
                else -> title(it)
            }
        }
        return Pick.one(context, resources, getString(R.string.NgramCaptions), names, codes.indexOf(now), message = about) { chosen.run(codes[it]) }!!
    }

    /** The choice for what is being watched. [ready] runs once the captions are wanted, before they start. */
    @JvmStatic
    fun watching(context: Context, resources: Theme.ResourcesProvider?, captions: VideoPlayerCaptions, translate: Boolean, ready: Runnable?): AlertDialog {
        val on = captions.isActive || ready != null && VideoPlayerCaptions.isWanted()
        return dialog(context, resources, if (on) (if (translate) SpeechConfig.captions else "") else null, true, true, translate, captions.canChoose()) { to ->
            if (to == SPEECH) return@dialog AndroidUtilities.runOnUIThread { speech(context, resources, captions).show() }
            // what cannot be translated says nothing about the language of the others
            if (to != null && translate) SpeechConfig.captions = to
            if (to != null) ready?.run()
            captions.want(to != null)
        }
    }

    /** For the player: also a file with subtitles. [captions] is null where speech cannot be heard on this phone. */
    @JvmStatic
    fun video(
        context: Context, resources: Theme.ResourcesProvider?, captions: VideoPlayerCaptions?, translate: Boolean, file: Boolean, fromFile: Utilities.Callback<Boolean>, listening: Runnable,
    ): AlertDialog {
        val now = if (file) FILE else if (captions == null || !captions.isActive && !captions.isWaiting) null else if (translate) SpeechConfig.captions else ""
        val about = getString(if (captions == null) R.string.NgramCaptionsNotHere else R.string.NgramCaptionsAbout)
        return dialog(context, resources, now, true, captions != null, if (captions != null && translate) LANGUAGES else emptyList(), about, true, captions?.canChoose() == true) { to ->
            if (to == SPEECH) return@dialog AndroidUtilities.runOnUIThread { speech(context, resources, captions!!).show() }
            if (to == FILE) return@dialog fromFile.run(true)
            fromFile.run(false)
            if (to != null && translate) SpeechConfig.captions = to
            captions?.want(to != null)
            if (captions?.isWaiting == true) listening.run()
        }
    }

    /** Music or few words keep the phone from telling the language by ear: then the user says it. */
    @JvmStatic
    fun speech(context: Context, resources: Theme.ResourcesProvider?, captions: VideoPlayerCaptions): AlertDialog {
        val known = DictationAsr.languages().map(Words::base).distinct()
        val first = (SpeechConfig.spoken + Locale.getDefault().language + "en").map(Words::base).distinct().filter { it in known }
        val codes = first + (known - first.toSet()).sortedBy(::title)
        val about = getString(if (codes.isEmpty()) R.string.NgramCaptionsLater else R.string.NgramCaptionsSpokenAbout)
        return Pick.one(context, resources, getString(R.string.NgramCaptionsSpoken), codes.map(::title), SpeechConfig.spoken.firstOrNull()?.let { codes.indexOf(Words.base(it)) } ?: -1, message = about) { i ->
            SpeechConfig.spoken = listOf(codes[i]) + SpeechConfig.spoken
            captions.speak(codes[i])
        }!!
    }

    private const val SPEECH = "speech"
    private const val FILE = "file"

    private val LANGUAGES = listOf(
        "ar", "bg", "cs", "da", "de", "el", "en", "es", "et", "fa", "fi", "fr", "he", "hi", "hr", "hu", "id", "it", "ja", "ka", "kk", "ko",
        "lt", "lv", "ms", "nl", "no", "pl", "pt", "ro", "ru", "sk", "sl", "sr", "sv", "th", "tr", "uk", "ur", "uz", "vi", "zh"
    )

    private fun title(code: String): String = Locale.forLanguageTag(code).let { it.getDisplayLanguage(it).replaceFirstChar(Char::uppercase) }
}
