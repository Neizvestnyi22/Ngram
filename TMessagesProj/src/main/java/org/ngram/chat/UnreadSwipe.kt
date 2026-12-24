/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.chat

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.tgnet.TLObject
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.AvatarDrawable
import org.telegram.ui.Components.BackupImageView
import org.telegram.ui.Components.CubicBezierInterpolator
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.ScaleStateListAnimator
import org.telegram.ui.TopicsFragment

/**
 * Pulling a chat up past its last message brings a row of the chats with unread messages from under the input. A tap
 * opens a chat in place of this one, holding it shows a preview.
 */
class UnreadSwipe(private val chat: ChatActivity, private val container: FrameLayout) {

    private class Item(val id: Long, val peer: TLObject, val name: String, val count: Int, val muted: Boolean)

    private var panel: Panel? = null
    private var offset = 0f
    private var armed = false

    val isOpen: Boolean get() = panel != null && offset == 0f

    /** The list has nowhere to go and is dragged by [dy]. True when the drag was taken. */
    fun pull(dy: Int, list: View): Boolean {
        if (dy < 0 && offset <= 0f || isOpen) return false
        if (offset == 0f) {
            if (!Features.on(Feature.UNREAD_SWIPE)) return false
            panel = Panel(container.context, unread()).also {
                container.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            }
        }
        offset = (offset + dy * .65f).coerceIn(0f, dp(150f).toFloat())
        if (offset == 0f) {
            remove()
            return true
        }
        val over = offset >= THRESHOLD
        if (over != armed) {
            armed = over
            if (over) haptic(list)
        }
        panel?.setProgress((offset / THRESHOLD).coerceAtMost(1f))
        return true
    }

    /** The finger left the list. */
    fun release(cancelled: Boolean) {
        val panel = panel ?: return
        if (offset == 0f) return
        val open = armed && !cancelled && panel.hasChats
        offset = 0f
        armed = false
        if (open) panel.settle() else close()
    }

    /** True when there was something to close. */
    fun close(): Boolean {
        val closing = panel ?: return false
        panel = null
        offset = 0f
        armed = false
        closing.leave { container.removeView(closing) }
        return true
    }

    fun remove() {
        panel?.let { container.removeView(it) }
        panel = null
        offset = 0f
        armed = false
    }

    private fun haptic(view: View) {
        try {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)
        } catch (ignore: Exception) {
        }
    }

    private fun unread(): List<Item> {
        val controller = chat.messagesController
        val result = ArrayList<Item>()
        for (dialog in controller.allDialogs) {
            if (dialog.folder_id != 0 || dialog.id == chat.dialogId || DialogObject.isEncryptedDialog(dialog.id)) continue
            val count = controller.getDialogUnreadCount(dialog)
            if (count == 0 && !dialog.unread_mark && dialog.unread_mentions_count == 0) continue
            val peer: TLObject = (if (dialog.id > 0) controller.getUser(dialog.id) else controller.getChat(-dialog.id)) ?: continue
            result.add(Item(dialog.id, peer, DialogObject.getName(chat.currentAccount, dialog.id), count, controller.isDialogMuted(dialog.id, 0)))
        }
        // the dialogs come newest first, the sort keeps that order inside both halves
        return result.sortedBy { it.muted }.take(LIMIT)
    }

    private fun fragment(id: Long): org.telegram.ui.ActionBar.BaseFragment {
        val args = Bundle()
        if (id > 0) args.putLong("user_id", id) else args.putLong("chat_id", -id)
        return if (id < 0 && chat.messagesController.isForum(id)) TopicsFragment.getTopicsOrChat(chat, args) else ChatActivity(args)
    }

    private inner class Panel(context: Context, items: List<Item>) : FrameLayout(context) {
        val hasChats = items.isNotEmpty()
        private val card = LinearLayout(context)
        private var ready = false

        init {
            card.orientation = LinearLayout.VERTICAL
            card.background = Theme.createRoundRectDrawable(dp(22f), chat.getThemedColor(Theme.key_actionBarDefaultSubmenuBackground))
            card.elevation = dp(4f).toFloat()
            card.clipToOutline = true
            card.isClickable = true
            val title = TextView(context)
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
            title.typeface = AndroidUtilities.bold()
            title.setTextColor(chat.getThemedColor(Theme.key_actionBarDefaultSubmenuItemIcon))
            title.text = getString(if (hasChats) R.string.NgramUnreadChats else R.string.NgramUnreadNone)
            title.gravity = if (hasChats) Gravity.START else Gravity.CENTER
            card.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 16f, 12f, 16f, if (hasChats) 4f else 12f))
            if (hasChats) {
                val row = LinearLayout(context)
                row.setPadding(dp(8f), 0, dp(8f), dp(8f))
                for (item in items) row.addView(cell(context, item), LayoutHelper.createLinear(72, LayoutHelper.WRAP_CONTENT))
                val scroll = HorizontalScrollView(context)
                scroll.isHorizontalScrollBarEnabled = false
                scroll.addView(row)
                card.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
            }
            addView(card, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.BOTTOM, 8f, 0f, 8f, 0f))
            card.visibility = INVISIBLE
        }

        private fun cell(context: Context, item: Item): View {
            val cell = LinearLayout(context)
            cell.orientation = LinearLayout.VERTICAL
            cell.gravity = Gravity.CENTER_HORIZONTAL
            cell.setPadding(0, dp(6f), 0, dp(4f))
            val holder = object : FrameLayout(context) {
                private val badge = Paint(Paint.ANTI_ALIAS_FLAG)
                override fun dispatchDraw(canvas: Canvas) {
                    super.dispatchDraw(canvas)
                    if (item.count > 0) return
                    // marked as unread: a dot without a number
                    badge.color = chat.getThemedColor(if (item.muted) Theme.key_chats_unreadCounterMuted else Theme.key_chats_unreadCounter)
                    canvas.drawCircle(width - dp(8f).toFloat(), dp(8f).toFloat(), dp(6f).toFloat(), badge)
                }
            }
            val avatar = BackupImageView(context)
            avatar.setRoundRadius(dp(27f))
            val drawable = AvatarDrawable()
            drawable.setInfo(chat.currentAccount, item.peer)
            avatar.setForUserOrChat(item.peer, drawable)
            holder.addView(avatar, LayoutHelper.createFrame(54, 54f))
            if (item.count > 0) {
                val count = TextView(context)
                count.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f)
                count.typeface = AndroidUtilities.bold()
                count.gravity = Gravity.CENTER
                count.minWidth = dp(20f)
                count.setPadding(dp(5f), 0, dp(5f), 0)
                count.setTextColor(chat.getThemedColor(Theme.key_chats_unreadCounterText))
                count.background = Theme.createRoundRectDrawable(dp(10f), chat.getThemedColor(if (item.muted) Theme.key_chats_unreadCounterMuted else Theme.key_chats_unreadCounter))
                count.text = if (item.count > 999) "999+" else item.count.toString()
                holder.addView(count, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 20f, Gravity.TOP or Gravity.END, 0f, 0f, 0f, 0f))
            }
            cell.addView(holder, LayoutHelper.createLinear(58, 56, Gravity.CENTER_HORIZONTAL))
            val name = TextView(context)
            name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
            name.setTextColor(chat.getThemedColor(Theme.key_actionBarDefaultSubmenuItem))
            name.maxLines = 1
            name.ellipsize = TextUtils.TruncateAt.END
            name.gravity = Gravity.CENTER
            name.text = item.name
            cell.addView(name, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 4f, 2f, 4f, 0f))
            cell.contentDescription = item.name
            ScaleStateListAnimator.apply(cell)
            cell.setOnClickListener {
                remove()
                chat.presentFragment(fragment(item.id), true)
            }
            cell.setOnLongClickListener {
                if (chat.messagesController.isForum(item.id)) return@setOnLongClickListener false
                chat.presentFragmentAsPreview(fragment(item.id))
                true
            }
            return cell
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            // over the input, whatever its height and the keyboard are
            val input = chat.chatActivityEnterView
            var bottom = height - dp(8f)
            if (input != null && input.isShown && input.height > 0) {
                val at = IntArray(2)
                input.getLocationInWindow(at)
                val top = at[1]
                getLocationInWindow(at)
                bottom = (top - at[1] - dp(8f)).coerceIn(card.height, height)
            } else {
                bottom -= dp(56f)
            }
            card.layout(card.left, bottom - card.height, card.right, bottom)
            if (!ready) {
                ready = true
                card.visibility = VISIBLE
                setProgress((offset / THRESHOLD).coerceAtMost(1f))
            }
        }

        fun setProgress(progress: Float) {
            if (!ready) return
            card.alpha = progress
            card.translationY = dp(48f) * (1f - progress)
            card.scaleX = .9f + .1f * progress
            card.scaleY = card.scaleX
        }

        fun settle() {
            card.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start()
        }

        fun leave(end: Runnable) {
            card.animate().alpha(0f).translationY(dp(48f).toFloat()).scaleX(.9f).scaleY(.9f).setDuration(180).setInterpolator(CubicBezierInterpolator.EASE_OUT).withEndAction(end).start()
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            // while the finger still pulls, the touches belong to the list
            if (!isOpen) return false
            if (event.actionMasked == MotionEvent.ACTION_DOWN) close()
            return true
        }
    }

    companion object {
        private val THRESHOLD = dp(84f).toFloat()
        private const val LIMIT = 24
    }
}
