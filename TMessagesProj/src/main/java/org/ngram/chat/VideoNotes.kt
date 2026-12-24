/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.chat

import android.app.Activity
import android.util.TypedValue
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ChatObject
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.SendMessagesHelper
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AlertsCreator
import org.telegram.ui.Components.EditTextBoldCursor
import org.telegram.ui.Components.LayoutHelper

/**
 * Notes on moments of a video, sent as one reply to it. Every line starts with its time,
 * and Telegram itself turns such times into links that open the video at that moment.
 */
object VideoNotes {

    private class Note(val second: Int, val text: String)

    private var video: String? = null
    private val notes = ArrayList<Note>()

    @JvmStatic
    fun canWrite(message: MessageObject?): Boolean {
        if (!Features.on(Feature.VIDEO_NOTES) || message == null || !message.isVideo || message.id <= 0 || message.scheduled) return false
        val dialog = message.dialogId
        val controller = MessagesController.getInstance(message.currentAccount)
        if (DialogObject.isEncryptedDialog(dialog) || message.messageOwner.noforwards || controller.isPeerNoForwards(dialog)) return false
        return dialog > 0 || ChatObject.canSendPlain(controller.getChat(-dialog))
    }

    @JvmStatic
    fun write(activity: Activity, message: MessageObject, position: Long, resources: Theme.ResourcesProvider?) {
        val key = "${message.currentAccount}_${message.dialogId}_${message.id}"
        if (video != key) {
            video = key
            notes.clear()
        }
        val second = (position / 1000).toInt().coerceAtLeast(0)
        val field = EditTextBoldCursor(activity)
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17f)
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resources))
        field.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, resources))
        field.setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, resources))
        field.setHint(getString(R.string.NgramVideoNoteHint))
        field.background = null
        field.maxLines = 5
        field.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        val box = FrameLayout(activity)
        box.addView(field, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.TOP, 24f, 4f, 24f, 4f))

        fun keep() {
            val text = field.text.toString().replace('\n', ' ').trim()
            if (text.isNotEmpty()) notes.add(Note(second, text))
        }

        val builder = AlertDialog.Builder(activity, resources)
            .setTitle(getString(R.string.NgramVideoNoteAt) + " " + AndroidUtilities.formatShortDuration(second))
            .setView(box)
            .setPositiveButton(getString(R.string.Send)) { _, _ ->
                keep()
                send(activity, message, resources)
            }
            .setNegativeButton(getString(R.string.NgramVideoNoteMore)) { _, _ -> keep() }
        if (notes.isNotEmpty()) {
            builder.setMessage(notes.sortedBy { it.second }.joinToString("\n") { line(it) })
            builder.setNeutralButton(getString(R.string.NgramVideoNoteClear)) { _, _ -> notes.clear() }
        }
        val dialog = builder.create()
        dialog.setOnShowListener {
            field.requestFocus()
            AndroidUtilities.showKeyboard(field)
        }
        dialog.show()
        field.setPadding(0, dp(8f), 0, dp(8f))
    }

    private fun line(note: Note) = AndroidUtilities.formatShortDuration(note.second) + " " + note.text

    private fun send(activity: Activity, message: MessageObject, resources: Theme.ResourcesProvider?) {
        if (notes.isEmpty()) return
        val text = notes.sortedBy { it.second }.joinToString("\n") { line(it) }
        AlertsCreator.ensurePaidMessageConfirmation(message.currentAccount, message.dialogId, 1) { stars ->
            val params = SendMessagesHelper.SendMessageParams.of(text, message.dialogId, message, null, null, true, null, null, null, true, 0, 0, null, false)
            params.payStars = stars
            SendMessagesHelper.getInstance(message.currentAccount).sendMessage(params)
            notes.clear()
        }
    }
}
