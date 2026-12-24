/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.chat

import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MessageObject
import org.telegram.ui.Cells.ChatMessageCell
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble
import org.telegram.ui.Components.ReactionsContainerLayout
import kotlin.math.abs

/**
 * The second tap of a double tap turns into a reaction picker when it is held: a row opens above the finger, the
 * reaction over the finger is the choice, lifting the finger sets it and bringing it down takes the choice back.
 * A plain double tap keeps setting the quick reaction.
 */
class HoldToReact(private val chat: ChatActivity, private val list: View, private val cancelTouches: Runnable) {

    private enum class State { IDLE, WAITING, SLIDING, GRID }

    private var state = State.IDLE
    private var message: MessageObject? = null
    private var quickReaction: Runnable? = null
    private var row: ReactionsContainerLayout? = null
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var armed = false
    private var edge = 0

    private val open = Runnable { openRow() }

    private val scroll = object : Runnable {
        override fun run() {
            val row = row ?: return
            if (state != State.SLIDING || edge == 0) return
            if (row.slideScroll(edge * dp(4f))) {
                pick()
                list.postOnAnimation(this)
            }
        }
    }

    /** The second tap went down at [x], [y] of the list. */
    fun begin(message: MessageObject, x: Float, y: Float, quick: Runnable): Boolean {
        if (state != State.IDLE || !Features.on(Feature.HOLD_TO_REACT)) return false
        this.message = message
        quickReaction = quick
        downX = x
        downY = y
        lastX = x
        lastY = y
        armed = false
        edge = 0
        state = State.WAITING
        AndroidUtilities.runOnUIThread(open, HOLD_MS)
        return true
    }

    /** Sees every touch of the list first. True: the touch belongs to the picker. */
    fun onTouch(event: MotionEvent): Boolean {
        when (state) {
            State.IDLE, State.GRID -> return false
            State.WAITING -> {
                when (event.actionMasked) {
                    MotionEvent.ACTION_UP -> giveUp(true)
                    MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> giveUp(false)
                    MotionEvent.ACTION_MOVE -> {
                        val slop = ViewConfiguration.get(list.context).scaledTouchSlop
                        if (abs(event.x - downX) > slop || abs(event.y - downY) > slop) giveUp(true)
                    }
                }
                return false
            }
            State.SLIDING -> {
                when (event.actionMasked) {
                    MotionEvent.ACTION_MOVE -> {
                        lastX = event.x
                        lastY = event.y
                        if (!armed && (abs(lastX - downX) > dp(10f) || lastY < downY - dp(10f))) armed = true
                        if (armed) pick()
                    }
                    MotionEvent.ACTION_UP -> release()
                    MotionEvent.ACTION_CANCEL -> close()
                }
                return true
            }
        }
    }

    private fun giveUp(react: Boolean) {
        AndroidUtilities.cancelRunOnUIThread(open)
        val quick = quickReaction
        state = State.IDLE
        quickReaction = null
        message = null
        if (react) quick?.run()
    }

    private fun openRow() {
        val container = chat.fragmentView as? FrameLayout
        val target = message
        if (state != State.WAITING || container == null || target == null || !list.isAttachedToWindow) {
            giveUp(false)
            return
        }
        val row = ReactionsContainerLayout(
            ReactionsContainerLayout.TYPE_DEFAULT, chat, container.context, chat.currentAccount, chat.resourceProvider
        )
        row.setPadding(dp(4f), dp(4f), dp(4f), dp(22f))
        row.setDelegate(object : ReactionsContainerLayout.ReactionsContainerDelegate {
            override fun onReactionClicked(
                view: View?, reaction: ReactionsLayoutInBubble.VisibleReaction?, longpress: Boolean, addToRecent: Boolean
            ) {
                react(target, row, view, reaction, longpress, addToRecent)
            }

            override fun onEmojiWindowDismissed() = close()
        })
        row.layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, dp(52f) + dp(22f))    // setMessage reads them
        row.setMessage(target, chat.getReactionsChatInfo(target), false)
        if (row.visibility != View.VISIBLE || row.itemsCount == 0) {
            giveUp(true)
            return
        }

        val listPosition = IntArray(2)
        val containerPosition = IntArray(2)
        list.getLocationInWindow(listPosition)
        container.getLocationInWindow(containerPosition)
        val offsetX = listPosition[0] - containerPosition[0]
        val offsetY = listPosition[1] - containerPosition[1]
        val fingerX = downX + offsetX
        val fingerY = downY + offsetY
        val margin = dp(8f)
        val width = (row.totalWidth + dp(8f)).coerceAtMost(container.width - margin * 2)
        val height = dp(52f) + row.topOffset.toInt() + dp(22f)
        val left = (fingerX - width / 2f).coerceIn(margin.toFloat(), (container.width - margin - width).toFloat().coerceAtLeast(margin.toFloat()))
        var top = fingerY - dp(34f) - height
        if (top < offsetY + list.paddingTop) top = fingerY + dp(56f)
        row.setBubbleOffset(
            if (LocaleController.isRTL) (fingerX - left).coerceIn(dp(30f).toFloat(), width - dp(30f).toFloat())
            else (fingerX - left - width).coerceIn(dp(30f).toFloat() - width, -dp(30f).toFloat())
        )
        container.addView(row, FrameLayout.LayoutParams(width, height))
        row.x = left
        row.y = top
        this.row = row

        state = State.SLIDING
        quickReaction = null
        cancelTouches.run()
        list.parent?.requestDisallowInterceptTouchEvent(true)
        haptic(HapticFeedbackConstants.LONG_PRESS)
        row.startEnterAnimation(false)
    }

    /** The finger's place in the row, or null when it was brought back down. */
    private fun rowX(row: ReactionsContainerLayout): Float? {
        if (lastY > downY + dp(48f) && row.y < downY) return null
        val a = IntArray(2)
        val b = IntArray(2)
        list.getLocationInWindow(a)
        (row.parent as View).getLocationInWindow(b)
        return lastX + a[0] - b[0] - row.x
    }

    private fun pick() {
        val row = row ?: return
        val x = rowX(row)
        if (row.slideTo(x ?: Float.NaN) && x != null) haptic(HapticFeedbackConstants.CLOCK_TICK)
        val side = when {
            x == null -> 0
            x > row.width - dp(30f) -> 1
            x < dp(30f) -> -1
            else -> 0
        }
        if (side != edge) {
            edge = side
            list.removeCallbacks(scroll)
            if (side != 0) list.postOnAnimation(scroll)
        }
    }

    private fun release() {
        val row = row ?: return close()
        val x = if (armed) rowX(row) else null
        edge = 0
        if (x != null && row.slideOverExpand(x)) {
            state = State.GRID
            row.slideTo(Float.NaN)
            row.slideExpand()
            return
        }
        if (x != null) row.slideRelease()
        close()
    }

    private fun react(
        target: MessageObject, row: ReactionsContainerLayout, view: View?,
        reaction: ReactionsLayoutInBubble.VisibleReaction?, longpress: Boolean, addToRecent: Boolean
    ) {
        var x = 0f
        var y = 0f
        val cell = chat.findMessageCell(target.id, true)
        if (cell is ChatMessageCell) {
            val bubble = cell.reactionsLayoutInBubble
            bubble.getReactionButton(reaction)?.let {
                x = bubble.x + it.x + it.width / 2f
                y = bubble.y + it.y + it.height / 2f
            }
        }
        chat.selectReaction(cell, target, row, view, x, y, reaction, false, longpress, addToRecent, false)
        if (state == State.GRID) row.dismissParent(true)
    }

    /** Takes the row away. Nothing is set by it. */
    fun close() {
        AndroidUtilities.cancelRunOnUIThread(open)
        list.removeCallbacks(scroll)
        state = State.IDLE
        message = null
        quickReaction = null
        edge = 0
        val old = row ?: return
        row = null
        old.animate().alpha(0f).setDuration(180).withEndAction { AndroidUtilities.removeFromParent(old) }.start()
    }

    private fun haptic(kind: Int) {
        try {
            list.performHapticFeedback(kind, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)
        } catch (ignore: Exception) {
        }
    }

    private companion object {
        const val HOLD_MS = 200L
    }
}
