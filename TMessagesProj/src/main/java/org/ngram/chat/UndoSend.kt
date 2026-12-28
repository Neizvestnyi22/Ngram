/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.chat

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.TextPaint
import android.view.View
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dpf2
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.messenger.SendMessagesHelper
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.Bulletin
import org.telegram.ui.Components.BulletinFactory
import kotlin.math.ceil

/**
 * A typed message waits a few seconds on the phone before it leaves, so that it can be taken back unseen. It is already
 * stored as unsent: if the app is closed meanwhile, Telegram sends it at the next start.
 */
object UndoSend {
    val SECONDS = intArrayOf(3, 5, 10, 20)

    private class Typed(val chat: ChatActivity, val text: CharSequence, val reply: MessageObject?)

    private class Held(val account: Int, val typed: Typed, val message: MessageObject, val send: Runnable, val since: Long, val until: Long) {
        val leave = Runnable { release(this) }
        var bulletin: Bulletin? = null
    }

    private val held = ArrayList<Held>()
    private var typed: Typed? = null
    private val preferences by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_chat", Context.MODE_PRIVATE) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val digit = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    var seconds: Int
        get() = preferences.getInt("undo_send", 5)
        set(value) = preferences.edit().putInt("undo_send", value).apply()

    /** Between these two calls the helper sends what the user has typed, not what a bot, a plugin or the share menu sends. */
    @JvmStatic
    fun begin(chat: ChatActivity?, text: CharSequence, reply: MessageObject?) {
        typed = if (chat != null && Features.on(Feature.UNDO_SEND)) Typed(chat, SpannableStringBuilder(text), reply) else null
    }

    @JvmStatic
    fun end() {
        typed = null
    }

    /** True: [send] is called later, when the time is over. */
    @JvmStatic
    fun hold(account: Int, message: MessageObject, stars: Long, send: Runnable): Boolean {
        val typed = typed ?: return false
        if (stars > 0 || message.scheduled || message.isQuickReply || message.dialogId != typed.chat.dialogId) return false
        val now = SystemClock.elapsedRealtime()
        val one = Held(account, typed, message, send, now, now + seconds * 1000L)
        held.add(one)
        AndroidUtilities.runOnUIThread(one.leave, one.until - now)
        // the field is still busy with the sending
        AndroidUtilities.runOnUIThread {
            if (one in held) one.bulletin = BulletinFactory.of(typed.chat)
                .createSimpleBulletin(R.raw.chats_archived, getString(R.string.NgramUndoSendWait), getString(R.string.Undo), seconds * 1000) { undo(one) }
                .show()
        }
        return true
    }

    private fun undo(one: Held) {
        if (one !in held) return
        // this also takes it out of the list
        SendMessagesHelper.getInstance(one.account).cancelSendingMessage(arrayListOf(one.message))
        val field = one.typed.chat.chatActivityEnterView ?: return
        val now = field.fieldText
        field.setFieldText(if (now.isNullOrBlank()) one.typed.text else SpannableStringBuilder(one.typed.text).append("\n").append(now))
        one.typed.reply?.let { if (one.typed.chat.replyMessage == null) one.typed.chat.showFieldPanelForReply(it) }
        field.openKeyboard()
    }

    private fun release(one: Held) {
        if (!held.remove(one)) return
        AndroidUtilities.cancelRunOnUIThread(one.leave)
        one.bulletin?.hide()
        one.send.run()
    }

    /** The order of messages is kept: what waits in the chat leaves before anything newer. */
    @JvmStatic
    fun release(account: Int, dialog: Long) {
        if (held.isNotEmpty()) for (one in held.filter { it.account == account && it.message.dialogId == dialog }) release(one)
    }

    @JvmStatic
    fun releaseAll() {
        for (one in held.toList()) release(one)
    }

    @JvmStatic
    fun forget(account: Int, messages: List<MessageObject>) {
        if (held.isEmpty()) return
        for (one in held.filter { it.account == account && messages.any { m -> m.id == it.message.id } }) {
            held.remove(one)
            AndroidUtilities.cancelRunOnUIThread(one.leave)
            one.bulletin?.hide()
        }
    }

    /** The seconds that are left, instead of the clock of an unsent message. */
    @JvmStatic
    fun draw(canvas: Canvas, clock: Rect, color: Int, alpha: Float, message: MessageObject?, view: View): Boolean {
        if (held.isEmpty() || message == null) return false
        val one = held.firstOrNull { it.message.id == message.id && it.message.dialogId == message.dialogId } ?: return false
        val left = one.until - SystemClock.elapsedRealtime()
        if (left <= 0) return false
        val x = clock.exactCenterX()
        val y = clock.exactCenterY()
        val r = dpf2(6.3f)
        line.strokeWidth = dpf2(1.5f)
        line.color = Theme.multAlpha(color, .25f * alpha)
        canvas.drawCircle(x, y, r, line)
        line.color = Theme.multAlpha(color, alpha)
        canvas.drawArc(x - r, y - r, x + r, y + r, -90f, 360f * left / (one.until - one.since), false, line)
        digit.color = line.color
        digit.textSize = dpf2(8f)
        digit.typeface = AndroidUtilities.bold()
        canvas.drawText(ceil(left / 1000f).toInt().toString(), x, y + dpf2(2.9f), digit)
        view.postInvalidateOnAnimation()
        return true
    }
}
