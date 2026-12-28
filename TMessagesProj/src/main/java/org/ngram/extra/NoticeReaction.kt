/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AccountInstance
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.DialogObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.MediaDataController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLRPC
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble

/** A button under a notification that puts a reaction on the last message without opening the chat. */
class NoticeReaction : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        ApplicationLoader.postInitApplication()
        val account = intent.getIntExtra("currentAccount", -1)
        val dialog = intent.getLongExtra("dialog_id", 0)
        val message = intent.getIntExtra("message_id", 0)
        val reaction = intent.getStringExtra("reaction")
        if (dialog == 0L || message <= 0 || reaction.isNullOrEmpty() || !UserConfig.isValidAccount(account)) return
        val waiting = goAsync()
        val accountInstance = AccountInstance.getInstance(account)
        // a chat that was not opened since the start is known only to the storage on the phone
        accountInstance.messagesStorage.storageQueue.postRunnable {
            try {
                val storage = accountInstance.messagesStorage
                val user = if (dialog > 0) storage.getUserSync(dialog) else null
                val chat = if (dialog < 0) storage.getChatSync(-dialog) else null
                org.telegram.messenger.AndroidUtilities.runOnUIThread {
                    val controller = accountInstance.messagesController
                    if (user != null) controller.putUser(user, true)
                    if (chat != null) controller.putChat(chat, true)
                    send(accountInstance, dialog, message, reaction, intent.getIntExtra("max_id", message)) { waiting.finish() }
                }
            } catch (e: Exception) {
                FileLog.e(e)
                waiting.finish()
            }
        }
    }

    private fun send(account: AccountInstance, dialog: Long, message: Int, reaction: String, newest: Int, done: () -> Unit) {
        val controller = account.messagesController
        val request = TLRPC.TL_messages_sendReaction()
        request.peer = controller.getInputPeer(dialog)
        request.msg_id = message
        request.flags = request.flags or 1
        request.reaction.add(ReactionsLayoutInBubble.VisibleReaction.fromEmojicon(reaction).toTLReaction())
        if (request.peer is TLRPC.TL_inputPeerEmpty) return done()
        account.connectionsManager.sendRequest(request, { response, error ->
            if (response is TLRPC.Updates) controller.processUpdates(response, false)
            org.telegram.messenger.AndroidUtilities.runOnUIThread {
                if (error == null && markRead) controller.markDialogAsRead(dialog, newest, newest, 0, false, 0, 0, true, 0)
                done()
            }
        }, ConnectionsManager.RequestFlagFailOnServerErrors)
    }

    companion object {
        var markRead: Boolean
            get() = ExtraConfig.flag("notice_reaction_read", true)
            set(value) = ExtraConfig.put("notice_reaction_read", value)

        /** Empty: the reaction that a double tap puts. */
        var own: String
            get() = ExtraConfig.text("notice_reaction")
            set(value) = ExtraConfig.put("notice_reaction", value)

        val CHOICES = listOf("👍", "❤", "🔥", "😁", "👏", "🙏", "🎉", "🤝", "💯", "👌", "😢", "🤔")

        /** Null where a reaction cannot be put. */
        @JvmStatic
        fun action(account: Int, dialog: Long, last: MessageObject?, newest: Int, id: Int): NotificationCompat.Action? {
            if (!Features.on(Feature.NOTICE_REACTION) || last == null || last.id <= 0 || last.isOut || last.isStoryPush || last.isStoryReactionPush) return null
            if (dialog == 0L || DialogObject.isEncryptedDialog(dialog) || last.isReactionPush) return null
            val controller = AccountInstance.getInstance(account).messagesController
            var reaction = own.ifEmpty { MediaDataController.getInstance(account).doubleTapReaction.orEmpty() }
            // a premium emoji is only a number here: it cannot be written on a button
            if (reaction.isEmpty() || reaction.startsWith("animated_")) reaction = "❤"
            if (dialog < 0) {
                val full = controller.getChatFull(-dialog)
                when (val allowed = full?.available_reactions) {
                    is TLRPC.TL_chatReactionsNone -> return null
                    is TLRPC.TL_chatReactionsSome -> {
                        val emoji = allowed.reactions.mapNotNull { (it as? TLRPC.TL_reactionEmoji)?.emoticon }
                        if (emoji.isEmpty()) return null
                        if (reaction !in emoji) reaction = emoji.first()
                    }
                    else -> {}
                }
            }
            val context = ApplicationLoader.applicationContext
            val intent = Intent(context, NoticeReaction::class.java)
                .setAction("org.ngram.REACT.$account.$dialog")
                .putExtra("currentAccount", account).putExtra("dialog_id", dialog).putExtra("message_id", last.id)
                .putExtra("max_id", newest).putExtra("reaction", reaction)
            val press = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            return NotificationCompat.Action.Builder(R.drawable.msg_reactions, formatString(R.string.NgramReactWith, reaction), press)
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_THUMBS_UP).setShowsUserInterface(false).build()
        }
    }
}
