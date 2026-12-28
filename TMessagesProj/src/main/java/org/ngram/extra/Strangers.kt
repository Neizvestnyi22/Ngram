/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ContactsController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.NotificationsController
import java.util.concurrent.ConcurrentHashMap

/** The first words of a stranger are looked through for what the user does not want to hear about; such chats go quietly to the archive, nobody is deleted or blocked. */
object Strangers {
    private val seen: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    var words: String
        get() = ExtraConfig.text("strangers")
        set(value) { ExtraConfig.put("strangers", value); parsed = null }

    @Volatile private var parsed: List<String>? = null
    private fun list() = parsed ?: words.lowercase().split(',', '\n').map { it.trim() }.filter { it.length > 1 }.also { parsed = it }

    /** Called for every chat with new messages, so the usual answer has to be quick. */
    @JvmStatic
    fun came(account: Int, dialog: Long, messages: List<MessageObject>?) {
        val key = dialog * 100 + account
        if (dialog <= 0 || messages.isNullOrEmpty() || key in seen || !Features.on(Feature.STRANGERS) || list().isEmpty()) return
        val controller = MessagesController.getInstance(account)
        val user = controller.getUser(dialog) ?: return
        if (user.self || user.contact || user.mutual_contact || user.bot || user.verified || ContactsController.getInstance(account).isContact(dialog)) { seen.add(key); return }
        // somebody whom the user has answered is not a stranger any more
        if (messages.any { it.isOut }) { seen.add(key); return }
        val low = messages.joinToString("\n") { it.messageOwner?.message.orEmpty() }.lowercase()
        if (list().none { it in low }) return
        seen.add(key)
        AndroidUtilities.runOnUIThread({
            NotificationsController.getInstance(account).muteUntil(dialog, 0, Int.MAX_VALUE)
            controller.addDialogToFolder(arrayListOf(dialog), 1, 0, null, 0)
        }, 500)
    }
}
