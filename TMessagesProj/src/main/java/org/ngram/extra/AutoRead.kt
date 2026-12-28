/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.UserConfig

/** Chosen chats are read by themselves: news of a noisy group does not add to the counter. */
object AutoRead {
    private fun key(account: Int) = "auto_read_" + UserConfig.getInstance(account).getClientUserId()

    private val kept = HashMap<String, Set<Long>>()

    fun chosen(account: Int): Set<Long> = key(account).let { key -> kept.getOrPut(key) { ExtraConfig.text(key).split(' ').mapNotNullTo(LinkedHashSet()) { it.toLongOrNull() } } }

    fun set(account: Int, dialog: Long, on: Boolean) {
        val now = if (on) chosen(account) + dialog else chosen(account) - dialog
        kept[key(account)] = now
        ExtraConfig.put(key(account), now.joinToString(" ").ifEmpty { null })
        if (on) read(account, dialog)
    }

    /** New messages have come: called for every chat, so the usual answer has to be quick. */
    @JvmStatic
    fun came(account: Int, dialog: Long, messages: List<MessageObject>?) {
        if (messages.isNullOrEmpty() || dialog !in chosen(account) || !Features.on(Feature.AUTO_READ)) return
        read(account, dialog)
    }

    private fun read(account: Int, dialog: Long) {
        val controller = MessagesController.getInstance(account)
        // a forum is read topic by topic, and that is left to the person
        val it = controller.dialogs_dict.get(dialog) ?: return
        if (controller.isForum(dialog)) return
        controller.markDialogAsRead(dialog, it.top_message, it.top_message, it.last_message_date, false, 0, 0, true, 0)
    }
}
