/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.chat

import android.text.TextUtils
import android.util.SparseArray
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AccountInstance
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ChatObject
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.AvatarDrawable
import org.telegram.ui.Components.BackupImageView
import org.telegram.ui.Components.LayoutHelper

/** The conversation behind a quote: every message that was answered, from the first one to this one. */
object ReplyChain {
    private const val LONGEST = 60

    /** The message above in this chat, or 0. Answers to other chats and stories end the chain. */
    private fun above(message: TLRPC.Message?): Int {
        val reply = message?.reply_to ?: return 0
        return if (reply.reply_to_peer_id != null || reply.story_id != 0) 0 else reply.reply_to_msg_id
    }

    private fun above(message: MessageObject, loaded: SparseArray<MessageObject>): MessageObject? =
        above(message.messageOwner).takeIf { it != 0 }?.let { loaded.get(it) ?: message.replyMessageObject?.takeIf { r -> r.id == it } }

    /** How many messages are above, as far as they are loaded; the chain is worth opening from two. */
    @JvmStatic
    fun depth(message: MessageObject?, loaded: SparseArray<MessageObject>): Int {
        if (message == null || !Features.on(Feature.REPLY_CHAIN)) return 0
        var depth = 0
        var now: MessageObject = message
        while (depth < LONGEST) {
            val next = above(now, loaded)
            // the first message of a topic is not an answer
            if (next == null || next.messageOwner?.action is TLRPC.TL_messageActionTopicCreate) return if (next == null && depth > 0 && above(now.messageOwner) != 0) depth + 1 else depth
            depth++
            now = next
        }
        return depth
    }

    @JvmStatic
    fun open(chat: ChatActivity, message: MessageObject, loaded: SparseArray<MessageObject>) {
        val chain = arrayListOf(message)
        while (chain.size < LONGEST) chain.add(above(chain.last(), loaded) ?: break)
        val sheet = Sheet(chat, message)
        sheet.show(chain)
        chat.showDialog(sheet)
        more(chat, chain, sheet)
    }

    /** What is not loaded in the chat comes from the phone, and only then from the server. */
    private fun more(chat: ChatActivity, chain: ArrayList<MessageObject>, sheet: Sheet) {
        val id = above(chain.last().messageOwner)
        if (id == 0 || chain.size >= LONGEST || chain.any { it.id == id }) return sheet.loaded()
        val account = chat.currentAccount
        val instance = AccountInstance.getInstance(account)
        fun add(message: TLRPC.Message?) = AndroidUtilities.runOnUIThread {
            if (message == null || message is TLRPC.TL_messageEmpty || message.action is TLRPC.TL_messageActionTopicCreate) return@runOnUIThread sheet.loaded()
            chain.add(MessageObject(account, message, true, true))
            sheet.show(chain)
            more(chat, chain, sheet)
        }
        val storage = instance.messagesStorage
        storage.storageQueue.postRunnable {
            val saved = storage.getMessage(chat.dialogId, id.toLong())
            if (saved != null) return@postRunnable add(saved)
            val channel = instance.messagesController.getInputChannel(-chat.dialogId).takeIf { ChatObject.isChannel(-chat.dialogId, account) }
            val request = if (channel != null) TLRPC.TL_channels_getMessages().also {
                it.channel = channel
                it.id.add(id)
            } else TLRPC.TL_messages_getMessages().also { it.id.add(id) }
            instance.connectionsManager.sendRequest(request) { response, _ ->
                val answer = response as? TLRPC.messages_Messages
                if (answer != null) AndroidUtilities.runOnUIThread {
                    instance.messagesController.putUsers(answer.users, false)
                    instance.messagesController.putChats(answer.chats, false)
                }
                add(answer?.messages?.firstOrNull())
            }
        }
    }

    private class Sheet(private val chat: ChatActivity, private val from: MessageObject) : BottomSheet(chat.context, false, chat.resourceProvider) {
        private val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        private val scroll = NestedScrollView(context)
        private val title = text(20f, Theme.key_dialogTextBlack, true)
        private val wait = text(14f, Theme.key_dialogTextGray3, false).apply { text = getString(R.string.Loading) }

        init {
            val column = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(18f), 0, dp(8f))
            }
            column.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 0f, 22f, 8f))
            column.addView(wait, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 0f, 22f, 8f))
            scroll.addView(rows)
            column.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
            setCustomView(column)
        }

        fun loaded() {
            wait.visibility = View.GONE
        }

        fun show(chain: List<MessageObject>) {
            title.text = LocaleController.formatString(R.string.NgramChainTitle, chain.size)
            rows.removeAllViews()
            val list = chain.asReversed()
            list.forEachIndexed { i, message -> rows.addView(row(message, i > 0, i < list.lastIndex)) }
            // the message that was tapped is the last one
            scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        }

        private fun row(message: MessageObject, up: Boolean, down: Boolean): View {
            val account = AccountInstance.getInstance(chat.currentAccount).messagesController
            val sender = message.fromChatId
            val who = if (sender > 0) account.getUser(sender) else account.getChat(-sender)
            val row = FrameLayout(context)
            val color = getThemedColor(Theme.key_featuredStickers_addButton)
            fun thread(height: Int, gravity: Int, top: Float) = row.addView(
                View(context).apply { background = Theme.createRoundRectDrawable(dp(1f), Theme.multAlpha(color, .35f)) },
                LayoutHelper.createFrame(2, height.toFloat(), gravity or Gravity.LEFT, 39f, top, 0f, 0f),
            )
            if (up) thread(8, Gravity.TOP, 0f)
            if (down) thread(LayoutHelper.MATCH_PARENT, Gravity.TOP, 50f)
            row.addView(BackupImageView(context).apply {
                setRoundRadius(dp(18f))
                setForUserOrChat(who, AvatarDrawable().apply { setInfo(who) })
            }, LayoutHelper.createFrame(36, 36f, Gravity.TOP or Gravity.LEFT, 22f, 11f, 0f, 0f))
            val words = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            val head = LinearLayout(context)
            head.addView(text(14f, Theme.key_featuredStickers_addButton, true).apply {
                text = when (who) {
                    is TLRPC.User -> org.telegram.messenger.UserObject.getUserName(who)
                    is TLRPC.Chat -> who.title
                    else -> ""
                }
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.END
            }, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f))
            head.addView(text(12f, Theme.key_dialogTextGray3, false).apply {
                text = LocaleController.formatDateAudio(message.messageOwner.date.toLong(), false)
            }, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 8f, 1f, 0f, 0f))
            words.addView(head)
            words.addView(text(15f, Theme.key_dialogTextBlack, false).apply {
                text = message.caption?.takeIf { it.isNotBlank() } ?: message.messageText
                maxLines = if (message.id == from.id) 8 else 4
                ellipsize = TextUtils.TruncateAt.END
            }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 2f, 0f, 0f))
            row.addView(words, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.TOP, 70f, 9f, 20f, 9f))
            row.background = Theme.createSelectorDrawable(getThemedColor(Theme.key_listSelector), Theme.RIPPLE_MASK_ALL)
            row.setOnClickListener {
                dismiss()
                chat.scrollToMessageId(message.id, from.id, true, 0, true, 0)
            }
            return row
        }

        private fun text(size: Float, color: Int, bold: Boolean) = TextView(context).apply {
            textSize = size
            setTextColor(getThemedColor(color))
            if (bold) typeface = AndroidUtilities.bold()
        }
    }
}
