/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.menu
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory

/** One entry in the menu of a chat for all that can be done with the chat as a whole: the menu itself stays short. */
object ChatTools {
    private fun choices(chat: ChatActivity): List<Triple<Int, Int, () -> Unit>> {
        val dialog = chat.dialogId
        val account = chat.currentAccount
        return listOfNotNull(
            Triple(R.string.FtNumbers, R.drawable.msg_stats) { chat.presentFragment(NumbersActivity(dialog)); Unit }.takeIf { Features.on(Feature.NUMBERS) },
            Triple(R.string.FtChatCard, R.drawable.msg_info) { chat.presentFragment(ChatCardActivity(dialog)); Unit }.takeIf { ChatCardActivity.on() },
            Triple(R.string.FtChatCopy, R.drawable.msg_download) { chat.presentFragment(ChatCopyActivity(dialog)); Unit }.takeIf { ChatCopy.on() && ChatCopy.may(account, dialog) },
            Triple(R.string.FtFind, R.drawable.msg_search) { chat.presentFragment(FindActivity(dialog)); Unit }.takeIf { FindActivity.on() },
            Triple(R.string.FtTeams, R.drawable.msg_mention) { Teams.open(chat) }.takeIf { Teams.on(chat) },
            Triple(R.string.FtAutoLoad, R.drawable.msg_download) { chat.presentFragment(AutoLoadActivity(dialog)); Unit }.takeIf { AutoLoad.on() },
            Triple(R.string.NgramOwedForgive, R.drawable.msg_markread) { OwedRing.forgive(account, dialog) }.takeIf { Features.on(Feature.OWED_RING) && dialog > 0 },
            Triple(R.string.NgramReadChat, R.drawable.msg_voice_speaker) { ReadAloud.readOn(chat) }.takeIf { ReadAloud.on(chat) },
            Triple(R.string.FtSpeak, R.drawable.msg_voice_unmuted) { chat.presentFragment(SpeakActivity(chat, chat.chatActivityEnterView?.fieldText?.toString().orEmpty())); Unit }.takeIf { SpeakActivity.on() && chat.canSendMessage() },
            Triple(R.string.FtPinHere, R.drawable.msg_pin) { PinHere.open(chat) }.takeIf { PinHere.on(chat) },
            Triple(R.string.FtSecondWindow, R.drawable.msg_openin) { SecondWindow.open(chat) }.takeIf { SecondWindow.on() },
            Triple(R.string.FtGiftNote, R.drawable.msg_gift_premium) { GiftNote.ask(chat) }.takeIf { GiftNote.on(chat) },
            Triple(R.string.FtTraces, R.drawable.msg_clear) { MyTraces.open(chat) }.takeIf { MyTraces.on(chat) },
            (if (dialog in AutoRead.chosen(account)) Triple(R.string.NgramAutoReadStop, R.drawable.msg_markunread) { read(chat, false) } else Triple(R.string.NgramAutoReadStart, R.drawable.msg_markread) { read(chat, true) })
                .takeIf { Features.on(Feature.AUTO_READ) && chat.currentUser?.self != true },
            Triple(R.string.NgramLaterLeave, R.drawable.msg_leave) { Later.askLeave(chat, dialog) }.takeIf { Later.mayLeave(chat.currentChat) },
            Triple(R.string.NgramLater, R.drawable.msg_recent) { chat.presentFragment(LaterActivity()); Unit }.takeIf { Later.all().isNotEmpty() },
        )
    }

    private fun read(chat: ChatActivity, on: Boolean) {
        AutoRead.set(chat.currentAccount, chat.dialogId, on)
        BulletinFactory.of(chat).createSimpleBulletin(R.raw.chats_infotip, getString(if (on) R.string.NgramAutoReadOn else R.string.NgramAutoReadOff)).show()
    }

    @JvmStatic
    fun on(chat: ChatActivity) = !DialogObject.isEncryptedDialog(chat.dialogId) && !chat.isInPreviewMode && choices(chat).isNotEmpty()

    @JvmStatic
    fun open(chat: ChatActivity) {
        // the window opens once the menu it was called from has closed
        AndroidUtilities.runOnUIThread({ chat.menu(getString(R.string.NgramChatTools), choices(chat)) }, 120)
    }
}
