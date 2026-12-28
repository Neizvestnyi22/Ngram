/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.app.Activity
import android.content.Intent
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.menu
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.BubbleActivity
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory

/** The same chat in a second window: Android divides the screen itself, so two chats are on it at once. */
object SecondWindow {
    fun on() = Features.on(Feature.SECOND_WINDOW)

    fun open(chat: ChatActivity) {
        val activity: Activity = chat.parentActivity ?: return
        val dialog = chat.dialogId
        val intent = Intent(activity, BubbleActivity::class.java).setAction("com.tmessages.openchat" + Math.random() + Int.MAX_VALUE)
        if (dialog > 0) intent.putExtra("userId", dialog) else intent.putExtra("chatId", -dialog)
        intent.putExtra("currentAccount", chat.currentAccount).putExtra("ngramBeside", true)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
        try {
            activity.startActivity(intent)
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }
}

/** Pins the open chat in the common list or in one of the folders without leaving it. */
object PinHere {
    fun on(chat: ChatActivity) = Features.on(Feature.PIN_HERE) && chat.messagesController.dialogs_dict.get(chat.dialogId) != null

    fun open(chat: ChatActivity) {
        val controller = chat.messagesController
        val dialog = chat.dialogId
        val folders = controller.dialogFilters.orEmpty().filter { !it.isDefault }
        fun done(pinned: Boolean) { BulletinFactory.of(chat).createSimpleBulletin(if (pinned) R.raw.ic_pin else R.raw.ic_unpin, getString(if (pinned) R.string.NgramPinDone else R.string.NgramPinOff)).show() }
        val main = controller.dialogs_dict.get(dialog)?.pinned == true
        val choices = ArrayList<Triple<Int, Int, () -> Unit>>()
        choices.add(Triple(R.string.FtPinHere, if (main) R.drawable.msg_unpin else R.drawable.msg_pin) { if (controller.pinDialog(dialog, !main, null, 0)) done(!main) else BulletinFactory.of(chat).createErrorBulletin(getString(R.string.NgramPinFull)).show() })
        for (folder in folders) {
            val pinned = folder.pinnedDialogs.indexOfKey(dialog) >= 0
            choices.add(Triple(R.string.FtPinHere, if (pinned) R.drawable.msg_unpin else R.drawable.msg_pin) {
                // a folder shows a pinned chat even if its rules would leave it out
                if (pinned) folder.pinnedDialogs.delete(dialog) else {
                    folder.pinnedDialogs.put(dialog, (0 until folder.pinnedDialogs.size()).minOfOrNull { folder.pinnedDialogs.valueAt(it) }?.minus(1) ?: 0)
                    folder.neverShow.remove(dialog)
                    if (dialog !in folder.alwaysShow) folder.alwaysShow.add(dialog)
                }
                org.telegram.ui.FilterCreateActivity.saveFilterToServer(folder, folder.flags, folder.name, folder.entities, folder.title_noanimate, folder.color, folder.emoticon, folder.alwaysShow, folder.neverShow, folder.pinnedDialogs, false, false, true, true, false, chat) { done(!pinned) }
            })
        }
        chat.menu(getString(R.string.FtPinHere), choices, listOf(getString(if (main) R.string.NgramPinTake else R.string.NgramPinMain)) + folders.map { it.name })
    }
}
