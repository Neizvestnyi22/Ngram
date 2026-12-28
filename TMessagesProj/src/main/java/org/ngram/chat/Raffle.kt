/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.chat

import org.ngram.admin.Vault
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.Effect
import org.ngram.look.Field
import org.ngram.look.fields
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.UserObject
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import java.security.SecureRandom

/** Chooses winners by lot among those who have written in a group or under a post. */
object Raffle {
    @JvmStatic
    fun on(chat: ChatActivity) = Features.on(Feature.RAFFLE) && chat.currentChat != null && (chat.currentChat.megagroup || chat.isThreadChat || org.telegram.messenger.ChatObject.isChannel(chat.currentChat).not())

    @JvmStatic
    fun ask(chat: ChatActivity) = chat.fields(
        getString(R.string.FtRaffle), getString(R.string.NgramRaffleInfo),
        listOf(Field(getString(R.string.NgramRaffleCount), 3, number = true), Field(getString(R.string.NgramRaffleWord), 60, needed = false)), start = listOf("1", null),
    ) { (count, word) -> draw(chat, (count.toIntOrNull() ?: 1).coerceIn(1, 50), word) }

    private fun draw(chat: ChatActivity, count: Int, word: String) {
        val account = chat.currentAccount
        val wait = AlertDialog(chat.parentActivity ?: return, AlertDialog.ALERT_TYPE_SPINNER).apply { showDelayed(200) }
        val controller = MessagesController.getInstance(account)
        val peer = controller.getInputPeer(chat.dialogId)
        val thread = if (chat.isThreadChat) chat.threadId.toInt() else 0
        val self = org.telegram.messenger.UserConfig.getInstance(account).clientUserId
        Vault.queue.postRunnable {
            val people = LinkedHashMap<Long, String>()
            var failed = false
            try {
                var before = 0
                for (page in 0 until 30) {
                    val found = Vault.ask(account, if (thread != 0) TLRPC.TL_messages_getReplies().apply { this.peer = peer; msg_id = thread; limit = 100; offset_id = before }
                    else TLRPC.TL_messages_getHistory().apply { this.peer = peer; limit = 100; offset_id = before }) as TLRPC.messages_Messages
                    val users = found.users.associateBy { it.id }
                    for (message in found.messages) {
                        val user = users[(message.from_id as? TLRPC.TL_peerUser)?.user_id ?: continue] ?: continue
                        if (user.bot || user.deleted || user.id == self || word.isNotEmpty() && message.message?.contains(word, true) != true) continue
                        people[user.id] = UserObject.getPublicUsername(user)?.let { "@$it" } ?: UserObject.getUserName(user)
                    }
                    if (found.messages.size < 100) break
                    before = found.messages.last().id
                }
            } catch (e: Exception) {
                FileLog.e(e)
                failed = people.isEmpty()
            }
            val winners = people.values.toMutableList().also { it.shuffle(SecureRandom().asKotlin()) }.take(count)
            AndroidUtilities.runOnUIThread {
                wait.dismiss()
                if (chat.parentActivity == null) return@runOnUIThread
                if (winners.isEmpty()) {
                    BulletinFactory.of(chat).createErrorBulletin(getString(if (failed) R.string.NgramSyncNoNetwork else R.string.NgramRaffleNobody)).show()
                    return@runOnUIThread
                }
                Effect.CONFETTI.play(chat.fragmentView as? android.view.ViewGroup)
                val list = winners.mapIndexed { i, name -> "${i + 1}. $name" }.joinToString("\n")
                AlertDialog.Builder(chat.parentActivity).setTitle(formatString(R.string.NgramRaffleAmong, people.size)).setMessage(list)
                    .setPositiveButton(getString(R.string.NgramRafflePut)) { _, _ -> chat.chatActivityEnterView?.setFieldText("\uD83C\uDFC6\n$list") }
                    .setNegativeButton(getString(R.string.Close), null).show()
            }
        }
    }

    private fun SecureRandom.asKotlin() = object : kotlin.random.Random() {
        override fun nextBits(bitCount: Int) = this@asKotlin.nextInt() ushr (32 - bitCount) and (if (bitCount == 0) 0 else -1)
    }
}
