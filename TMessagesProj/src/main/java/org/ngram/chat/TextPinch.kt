/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.chat

import android.content.Context
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.TextView
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.R
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.SharedConfig
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.ChatMessageCell
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.CubicBezierInterpolator
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RecyclerListView
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Two fingers on the messages change the size of the text in this chat; photos keep their own zoom. */
class TextPinch(private val chat: ChatActivity, private val list: RecyclerListView, private val cancelTouches: Runnable) {
    private var from = 0f
    private var startPercent = 100
    private var percent = 100
    private var active = false
    private var appliedAt = 0L
    private var pill: TextView? = null
    private val hide = Runnable { pill?.animate()?.alpha(0f)?.scaleX(.8f)?.scaleY(.8f)?.setDuration(200)?.start() }

    /** Sees every touch of the list first. True: the touch belongs to the pinch. */
    fun onTouch(event: MotionEvent): Boolean {
        if (active) {
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> if (event.pointerCount > 1 && from > 0f) move(startPercent * distance(event) / from)
                MotionEvent.ACTION_POINTER_UP -> from = 0f
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    active = false
                    apply(true)
                    save(chat, percent)
                    AndroidUtilities.runOnUIThread(hide, 700)
                }
            }
            return true
        }
        if (event.actionMasked != MotionEvent.ACTION_POINTER_DOWN || event.pointerCount != 2 || !Features.on(Feature.TEXT_PINCH)) return false
        if (chat.actionBar.isActionModeShowed || onMedia(event.getX(0), event.getY(0)) || onMedia(event.getX(1), event.getY(1))) return false
        active = true
        from = distance(event).coerceAtLeast(dp(24f).toFloat())
        startPercent = percent(chat)
        percent = startPercent
        cancelTouches.run()
        list.stopScroll()
        AndroidUtilities.cancelRunOnUIThread(hide)
        show()
        return true
    }

    private fun distance(event: MotionEvent) = hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1))

    private fun onMedia(x: Float, y: Float): Boolean {
        val cell = list.findChildViewUnder(x, y) as? ChatMessageCell ?: return false
        val message = cell.messageObject ?: return false
        if (!message.isPhoto && !message.isVideo && !message.isGif && !message.isRoundVideo) return false
        val image = cell.photoImage
        return image != null && image.isInsideImage(x - cell.x, y - cell.y)
    }

    private fun move(to: Float) {
        var next = to.roundToInt().coerceIn(SMALLEST, LARGEST)
        if (abs(next - 100) <= 5) next = 100
        if (next == percent) return
        if (next == 100 || next == SMALLEST || next == LARGEST) list.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        percent = next
        show()
        apply(false)
    }

    /** Every step lays the visible messages out again, so a slow phone gets fewer of them. */
    private fun apply(last: Boolean) {
        val now = System.currentTimeMillis()
        if (!last && now - appliedAt < 90) return
        appliedAt = now
        val x = list.width / 2f
        val y = list.height / 2f
        val middle = list.findChildViewUnder(x, y)
        val holder = middle?.let { list.getChildViewHolder(it) }
        val before = middle?.let { it.top + it.height / 2 } ?: 0
        if (!use(chat, percent)) return
        chat.onTabletSplitChanged()
        // the message between the fingers stays between them
        if (holder != null) list.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                list.viewTreeObserver.removeOnPreDrawListener(this)
                val view = holder.itemView
                if (view.parent !== list) return true
                val moved = view.top + view.height / 2 - before
                if (moved != 0) list.scrollBy(0, moved)
                return moved == 0
            }
        })
    }

    private fun show() {
        val parent = chat.fragmentView as? FrameLayout ?: return
        val pill = pill ?: TextView(parent.context).also {
            pill = it
            it.textSize = 15f
            it.typeface = AndroidUtilities.bold()
            it.gravity = Gravity.CENTER
            it.setPadding(dp(16f), 0, dp(16f), 0)
            it.setTextColor(0xFFFFFFFF.toInt())
            it.background = Theme.createRoundRectDrawable(dp(18f), 0xB0000000.toInt())
            it.alpha = 0f
            parent.addView(it, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 36, Gravity.CENTER))
        }
        pill.text = if (percent == 100) getString(R.string.NgramTextUsual) else "Aa  $percent %"
        pill.animate().cancel()
        pill.animate().alpha(1f).scaleX(1f).scaleY(1f).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).setDuration(160).start()
        pill.bringToFront()
    }

    companion object {
        const val SMALLEST = 70
        const val LARGEST = 200

        private val preferences by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_text_size", Context.MODE_PRIVATE) }
        private var owner: ChatActivity? = null
        private var base = 0

        private fun key(chat: ChatActivity) = "${chat.currentAccount}_${chat.dialogId}"

        private fun percent(chat: ChatActivity) = if (Features.on(Feature.TEXT_PINCH)) preferences.getInt(key(chat), 100) else 100

        private fun save(chat: ChatActivity, percent: Int) = preferences.edit().apply {
            if (percent == 100) remove(key(chat)) else putInt(key(chat), percent)
        }.apply()

        /** The size is one for the app: the chat on the screen borrows it. True: it has changed. */
        private fun use(chat: ChatActivity, percent: Int): Boolean {
            if (owner == null) base = SharedConfig.fontSize
            owner = if (percent == 100) null else chat
            return set((base * percent / 100f).roundToInt().coerceIn(8, 48))
        }

        private fun set(size: Int): Boolean {
            if (size == SharedConfig.fontSize) return false
            SharedConfig.fontSize = size
            Theme.createCommonMessageResources()
            return true
        }

        /** The chat comes to the screen. */
        @JvmStatic
        fun enter(chat: ChatActivity) {
            if (use(chat, percent(chat))) chat.onTabletSplitChanged()
        }

        @JvmStatic
        fun leave(chat: ChatActivity) {
            if (owner !== chat) return
            owner = null
            set(base)
        }
    }
}
