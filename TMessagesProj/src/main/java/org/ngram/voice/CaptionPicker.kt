/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.voice

import android.content.Context
import org.ngram.features.Feature
import org.ngram.features.Features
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
import java.util.Locale

/** One choice for the captions of videos, stories and clips: none, as spoken, or in another language. */
object CaptionPicker {

    @JvmStatic
    fun translates() = Features.on(Feature.INTERPRETER)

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
            else -> InterpreterActivity.title(to)
        }
    }

    /**
     * [now] is null while there are no captions, empty while they are as spoken, otherwise the language.
     * The answer is given in the same way.
     */
    @JvmStatic
    fun dialog(context: Context, resources: Theme.ResourcesProvider?, now: String?, none: Boolean, spoken: Boolean, translate: Boolean, chosen: Utilities.Callback<String?>): AlertDialog {
        val codes = ArrayList<String?>()
        if (none) codes.add(null)
        if (spoken) codes.add("")
        if (translate) {
            val first = listOf(now, Locale.getDefault().language, SpeechConfig.mine, SpeechConfig.theirs).filter { !it.isNullOrEmpty() }.map { Words.base(it!!) }.distinct().filter { it in InterpreterActivity.LANGUAGES }
            codes.addAll(first)
            codes.addAll((InterpreterActivity.LANGUAGES - first.toSet()).sortedBy(InterpreterActivity::title))
        }
        val names = codes.map {
            val name = when (it) {
                null -> getString(R.string.NgramCaptionsNone)
                "" -> getString(R.string.NgramInterpreterCaptionsOff)
                else -> InterpreterActivity.title(it)
            }
            if (it == now) "$name  ✓" else name
        }
        return AlertDialog.Builder(context, resources)
            .setTitle(getString(R.string.NgramCaptions))
            .setMessage(getString(R.string.NgramCaptionsAbout))
            .setItems(names.toTypedArray<CharSequence>()) { _, i -> chosen.run(codes[i]) }
            .create()
    }

    /** The choice for what is being watched. [ready] runs once the captions are wanted, before they start. */
    @JvmStatic
    fun watching(context: Context, resources: Theme.ResourcesProvider?, captions: VideoPlayerCaptions, translate: Boolean, ready: Runnable?): AlertDialog {
        val on = captions.isActive || ready != null && VideoPlayerCaptions.isWanted()
        return dialog(context, resources, if (on) (if (translate) SpeechConfig.captions else "") else null, true, true, translate) { to ->
            // what cannot be translated says nothing about the language of the others
            if (to != null && translate) SpeechConfig.captions = to
            if (to != null) ready?.run()
            captions.want(to != null)
        }
    }
}
