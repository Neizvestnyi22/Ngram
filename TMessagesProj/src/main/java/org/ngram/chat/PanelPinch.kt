/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.chat

import android.content.Context
import android.graphics.Rect
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ApplicationLoader
import org.telegram.ui.Components.CubicBezierInterpolator
import org.telegram.ui.Components.RecyclerListView
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Two fingers resize the emoji, the stickers and the GIFs of the panel. Each grid remembers its own size. */
class PanelPinch(private val panel: View, private val host: Host) {

    interface Host {
        /** Null while there is no such grid. */
        fun grid(type: Int): RecyclerListView?
        /** What an item shows, to find it again after the grid is laid out anew. */
        fun anchor(type: Int, view: View): Any?
        fun relayout(type: Int, anchor: Any?, top: Int)
        fun cancelTouches(event: MotionEvent)
    }

    private var type = -1
    private var list: RecyclerListView? = null
    private var active = false
    private var consuming = false
    private var from = 0f
    private var passed = 1f

    /** Returns true when the event belongs to the pinch and must not go further. */
    fun onTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                active = false
                consuming = false
                type = -1
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (event.pointerCount == 2 && !consuming && Features.on(Feature.PANEL_PINCH)) {
                from = distance(event)
                find(event)
            }
            MotionEvent.ACTION_MOVE -> if (type >= 0 && event.pointerCount >= 2) {
                val now = distance(event)
                if (!active && from > 0 && abs(now - from) > ViewConfiguration.get(panel.context).scaledTouchSlop * 1.5f) {
                    active = true
                    consuming = true
                    from = now
                    passed = 1f
                    val cancel = MotionEvent.obtain(event)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    host.cancelTouches(cancel)
                    cancel.recycle()
                    panel.parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (active) follow(event, now / from)
            }
            MotionEvent.ACTION_POINTER_UP -> if (event.pointerCount == 2) settle()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                settle()
                type = -1
                if (consuming) {
                    consuming = false
                    return true
                }
            }
        }
        return consuming
    }

    private fun distance(event: MotionEvent) = hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1))

    private fun find(event: MotionEvent) {
        val at = IntArray(2)
        panel.getLocationInWindow(at)
        val x = (at[0] + (event.getX(0) + event.getX(1)) / 2f).toInt()
        val y = (at[1] + (event.getY(0) + event.getY(1)) / 2f).toInt()
        val visible = Rect()
        type = -1
        for (candidate in 0..2) {
            val grid = host.grid(candidate) ?: continue
            if (!grid.isShown || grid.width == 0) continue
            grid.getLocationInWindow(at)
            visible.set(at[0], at[1], at[0] + grid.width, at[1] + grid.height)
            if (!visible.contains(x, y)) continue
            type = candidate
            list = grid
            return
        }
    }

    private fun follow(event: MotionEvent, total: Float) {
        val grid = list ?: return
        val at = IntArray(2)
        val own = IntArray(2)
        panel.getLocationInWindow(own)
        (grid.parent as View).getLocationInWindow(at)
        val x = own[0] + (event.getX(0) + event.getX(1)) / 2f - at[0] - grid.left
        val y = own[1] + (event.getY(0) + event.getY(1)) / 2f - at[1] - grid.top
        grid.animate().cancel()

        val level = level(type)
        val scale = total / passed
        val larger = if (level > 0) sizes(type)[level] / sizes(type)[level - 1] else 0f
        val smaller = if (level < sizes(type).size - 1) sizes(type)[level + 1] / sizes(type)[level] else 0f
        // a level is taken half way to it, and the grid goes on from there under the fingers
        if (larger > 0f && scale > sqrt(larger)) {
            passed *= larger
            change(grid, level - 1, x, y)
        } else if (smaller > 0f && scale < 1f / sqrt(smaller)) {
            passed /= smaller
            change(grid, level + 1, x, y)
        }
        val shown = (total / passed).coerceIn(.6f, 1.6f)
        grid.pivotX = x
        grid.pivotY = y
        grid.scaleX = shown
        grid.scaleY = shown
    }

    private fun change(grid: RecyclerListView, level: Int, x: Float, y: Float) {
        val item = grid.findChildViewUnder(x, y)
        val anchor = item?.let { host.anchor(type, it) }
        val top = item?.top ?: 0
        preferences.edit().putInt("size_$type", level).apply()
        saved[type] = level
        grid.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        host.relayout(type, anchor, top)
    }

    private fun settle() {
        if (!active) return
        active = false
        list?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(220)?.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT)?.start()
    }

    companion object {
        const val EMOJI = 0
        const val STICKERS = 1
        const val GIFS = 2

        // columns of a grid against the usual number, from the largest items to the smallest
        private val EMOJI_SIZES = floatArrayOf(.625f, 1f, 1.5f)
        private val STICKER_SIZES = floatArrayOf(.2f, .6f, 1f, 1.2f, 1.6f)
        private val GIF_SIZES = floatArrayOf(.42f, .66f, 1f, 1.33f, 1.8f)

        private val preferences by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_panel", Context.MODE_PRIVATE) }
        private val saved = intArrayOf(-1, -1, -1)

        private fun sizes(type: Int) = when (type) {
            EMOJI -> EMOJI_SIZES
            STICKERS -> STICKER_SIZES
            else -> GIF_SIZES
        }

        private fun level(type: Int): Int {
            if (saved[type] < 0) saved[type] = preferences.getInt("size_$type", sizes(type).indexOfFirst { it == 1f }).coerceIn(0, sizes(type).size - 1)
            return saved[type]
        }

        private fun size(type: Int) = if (Features.on(Feature.PANEL_PINCH)) sizes(type)[level(type)] else 1f

        @JvmStatic
        fun columns(type: Int, usual: Int): Int = max(1, (usual * size(type)).roundToInt())

        @JvmStatic
        fun gifRow(): Int = (dp(100f) / size(GIFS)).toInt()

        /** The height of a sticker row of a list [width] wide. */
        @JvmStatic
        fun stickerRow(width: Int, columns: Int): Int =
            if (size(STICKERS) == 1f || width == 0) dp(82f) else (width.toFloat() / columns * 82f / 72f).toInt().coerceAtMost(dp(260f))

        @JvmStatic
        fun emojiScale(): Float = 1f / size(EMOJI)

        /** The side of a sticker in dp. */
        @JvmStatic
        fun stickerSide(row: Int): Int = (row / dp(1f) * 66 / 82).coerceAtLeast(24)
    }
}
