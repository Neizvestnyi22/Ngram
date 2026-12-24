/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.chat

import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.ngram.core.NgramCore
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.AvatarDrawable
import org.telegram.ui.Components.BackupImageView
import org.telegram.ui.Components.CubicBezierInterpolator
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.ScaleStateListAnimator
import kotlin.math.abs

/**
 * While a question is typed in a group, looks for its answer in the messages stored on the phone and shows it over the
 * input. Nothing leaves the device.
 */
class AnsweredHint(private val chat: ChatActivity, private val container: FrameLayout) {

    private class Stored(val messages: List<TLRPC.Message>, val at: Long)

    private var stored: Stored? = null
    private var asked = ""
    private var refused = ""
    private val seen = HashSet<Int>()
    private var answers: List<TLRPC.Message> = emptyList()
    private var pill: Pill? = null
    private var turn = 0

    private val search = Runnable { search() }

    fun onText(text: CharSequence?, allowed: Boolean) {
        val now = text?.toString()?.trim() ?: ""
        AndroidUtilities.cancelRunOnUIThread(search)
        turn++
        if (now.isEmpty()) {
            refused = ""
            seen.clear()
        } else if (refused.isNotEmpty() && !now.startsWith(refused)) {
            refused = ""
        }
        asked = now
        if (!allowed || now.length !in 6..300 || refused.isNotEmpty() || !Features.on(Feature.ALREADY_ANSWERED) || !NgramCore.available) {
            show(emptyList())
            return
        }
        AndroidUtilities.runOnUIThread(search, 450)
    }

    fun destroy() {
        AndroidUtilities.cancelRunOnUIThread(search)
        turn++
        pill?.let { container.removeView(it) }
        pill = null
        stored = null
    }

    private fun search() {
        val mine = turn
        val question = asked
        val storage = chat.messagesStorage
        val dialog = chat.dialogId
        val topic = chat.topicId
        val forum = chat.isTopic
        val account = chat.currentAccount
        val kept = stored?.takeIf { System.currentTimeMillis() - it.at < 60_000 }
        storage.storageQueue.postRunnable {
            val from = kept ?: Stored(read(dialog, topic, forum, account), System.currentTimeMillis())
            Utilities.globalQueue.postRunnable {
                val list = from.messages
                val places = HashMap<Int, Int>(list.size)
                list.forEachIndexed { index, message -> places[message.id] = index }
                val replies = IntArray(list.size) { places[list[it].reply_to?.reply_to_msg_id ?: 0] ?: -1 }
                val senders = LongArray(list.size) { MessageObject.getFromChatId(list[it]) }
                val found = NgramCore.answers(question, Array(list.size) { list[it].message }, senders, replies, LIMIT).map { list[it] }
                AndroidUtilities.runOnUIThread {
                    stored = from
                    if (mine == turn) show(found.filter { it.id !in seen })
                }
            }
        }
    }

    /** Runs on the storage queue. The oldest message goes first. */
    private fun read(dialog: Long, topic: Long, forum: Boolean, account: Int): List<TLRPC.Message> {
        val result = ArrayList<TLRPC.Message>()
        val since = System.currentTimeMillis() / 1000 - 14 * 86400
        try {
            val cursor = chat.messagesStorage.database.queryFinalized("SELECT data, mid FROM messages_v2 WHERE uid = $dialog AND date > $since ORDER BY mid DESC LIMIT 1000")
            while (cursor.next()) {
                val data = cursor.byteBufferValue(0) ?: continue
                val message = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false)
                data.reuse()
                if (message == null || message.action != null && message.action !is TLRPC.TL_messageActionEmpty || TextUtils.isEmpty(message.message)) continue
                message.id = cursor.intValue(1)
                if (forum && MessageObject.getTopicId(account, message, true) != topic) continue
                result.add(message)
            }
            cursor.dispose()
        } catch (e: Exception) {
            FileLog.e(e)
        }
        result.reverse()
        return result
    }

    private fun show(found: List<TLRPC.Message>) {
        answers = found
        if (found.isEmpty()) {
            pill?.leave(0f)
            pill = null
            return
        }
        val pill = pill ?: Pill().also {
            pill = it
            container.addView(it, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 44f, Gravity.BOTTOM or Gravity.END, 8f, 0f, 8f, 0f))
            it.enter()
        }
        pill.set(found.first(), found.size)
    }

    private fun open() {
        val answer = answers.firstOrNull() ?: return
        seen.add(answer.id)
        chat.scrollToMessageId(answer.id, 0, true, 0, true, 0)
        show(answers.drop(1))
        if (answers.isEmpty()) refused = asked
    }

    private inner class Pill : LinearLayout(container.context) {
        private val avatar = BackupImageView(context)
        private val text = TextView(context)
        private val more = TextView(context)
        private var downX = 0f
        private var swiping = false

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6f), 0, dp(12f), 0)
            background = Theme.createRoundRectDrawable(dp(22f), chat.getThemedColor(Theme.key_actionBarDefaultSubmenuBackground))
            elevation = dp(3f).toFloat()
            avatar.setRoundRadius(dp(16f))
            addView(avatar, LayoutHelper.createLinear(32, 32))
            val column = LinearLayout(context)
            column.orientation = VERTICAL
            val title = TextView(context)
            title.text = getString(R.string.NgramAnswered)
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
            title.typeface = AndroidUtilities.bold()
            title.setTextColor(chat.getThemedColor(Theme.key_featuredStickers_addButton))
            column.addView(title)
            text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            text.setTextColor(chat.getThemedColor(Theme.key_actionBarDefaultSubmenuItem))
            text.maxLines = 1
            text.ellipsize = TextUtils.TruncateAt.END
            text.maxWidth = dp(220f)
            column.addView(text)
            addView(column, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 8f, 0f, 0f, 0f))
            more.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
            more.typeface = AndroidUtilities.bold()
            more.gravity = Gravity.CENTER
            more.minWidth = dp(22f)
            more.setTextColor(chat.getThemedColor(Theme.key_featuredStickers_buttonText))
            more.background = Theme.createRoundRectDrawable(dp(11f), chat.getThemedColor(Theme.key_featuredStickers_addButton))
            addView(more, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 22, 8f, 0f, 0f, 0f))
            ScaleStateListAnimator.apply(this, .03f, 1.2f)
            setOnClickListener { open() }
        }

        fun set(message: TLRPC.Message, count: Int) {
            val id = MessageObject.getFromChatId(message)
            val controller = chat.messagesController
            val peer = if (id > 0) controller.getUser(id) else controller.getChat(-id)
            val drawable = AvatarDrawable()
            if (peer != null) drawable.setInfo(chat.currentAccount, peer)
            avatar.setForUserOrChat(peer, drawable)
            text.text = message.message.lineSequence().first { it.isNotBlank() }
            more.text = count.toString()
            more.visibility = if (count > 1) View.VISIBLE else View.GONE
        }

        fun enter() {
            alpha = 0f
            translationX = 0f
            scaleX = .8f
            scaleY = .8f
            animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start()
        }

        fun leave(to: Float) {
            isClickable = false
            animate().alpha(0f).translationX(to).setDuration(160).withEndAction { container.removeView(this) }.start()
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            val input = chat.chatActivityEnterView ?: return
            val at = IntArray(2)
            input.getLocationInWindow(at)
            val top = at[1]
            container.getLocationInWindow(at)
            // over the input, whatever its height is
            translationY = (top - at[1] - dp(8f) - bottom).toFloat()
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    swiping = false
                    parent.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    if (!swiping && abs(dx) > ViewConfiguration.get(context).scaledTouchSlop) {
                        swiping = true
                        val cancel = MotionEvent.obtain(event)
                        cancel.action = MotionEvent.ACTION_CANCEL
                        super.dispatchTouchEvent(cancel)
                        cancel.recycle()
                    }
                    if (swiping) {
                        translationX = dx
                        alpha = 1f - (abs(dx) / width).coerceAtMost(.8f)
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (swiping) {
                    swiping = false
                    if (abs(translationX) > width * .3f) {
                        refused = asked
                        if (pill === this) pill = null
                        leave(if (translationX > 0) width.toFloat() else -width.toFloat())
                    } else {
                        animate().translationX(0f).alpha(1f).setDuration(160).start()
                    }
                    return true
                }
            }
            return super.dispatchTouchEvent(event)
        }
    }

    private companion object {
        const val LIMIT = 5
    }
}
