/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.tgnet.TLRPC

/** Every chat of the account, asked from Telegram page by page: the list on the phone knows only what was scrolled. */
object AllChats {
    class One(val id: Long, val archived: Boolean, val unread: Boolean, val user: TLRPC.User?, val chat: TLRPC.Chat?)

    fun read(job: ServerWork): List<One> {
        val controller = MessagesController.getInstance(job.account)
        val found = LinkedHashMap<Long, One>()
        for (folder in 0..1) {
            val asked = TLRPC.TL_messages_getDialogs().apply { limit = 100; offset_peer = TLRPC.TL_inputPeerEmpty(); flags = 2; folder_id = folder }
            while (true) {
                val page = job.ask { asked } as TLRPC.messages_Dialogs
                val users = page.users.associateBy { it.id }
                val chats = page.chats.associateBy { it.id }
                AndroidUtilities.runOnUIThread {
                    controller.putUsers(page.users, false)
                    controller.putChats(page.chats, false)
                }
                val before = found.size
                for (dialog in page.dialogs) {
                    if (dialog is TLRPC.TL_dialogFolder) continue
                    val id = MessageObject.getPeerId(dialog.peer)
                    found.getOrPut(id) { One(id, folder == 1, dialog.unread_count > 0 || dialog.unread_mark, users[id], chats[-id]) }
                }
                job.say(formatString(R.string.NgramChatsRead, found.size))
                if (page !is TLRPC.TL_messages_dialogsSlice || found.size == before) break
                // the next page begins after the last chat whose message is known
                val last = page.dialogs.lastOrNull { it !is TLRPC.TL_dialogFolder } ?: break
                val id = MessageObject.getPeerId(last.peer)
                val message = page.messages.firstOrNull { it.id == last.top_message && MessageObject.getPeerId(it.peer_id) == id } ?: break
                asked.offset_id = message.id
                asked.offset_date = message.date
                asked.offset_peer = users[id]?.let { MessagesController.getInputPeer(it) } ?: chats[-id]?.let { MessagesController.getInputPeer(it) } ?: break
            }
        }
        return found.values.toList()
    }

    /** Secret chats live only on the phone. */
    fun secret(account: Int) = MessagesController.getInstance(account).allDialogs.toList().map { it.id }.filter { DialogObject.isEncryptedDialog(it) }.distinct()
}
