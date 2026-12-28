/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.chat

import android.graphics.Canvas
import android.graphics.Paint
import android.text.SpannableStringBuilder
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dpf2
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AnimatedFloat
import org.telegram.ui.Components.CubicBezierInterpolator
import kotlin.math.max
import kotlin.math.roundToInt

/** How much of a channel is left to read: posts, minutes and a thin line under the title. */
class ReadingProgress(private val changed: Runnable) {
    private var most = 0
    private var left = 0
    private var seconds = 0
    private var done = false
    private var line: CharSequence? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var shown: AnimatedFloat? = null

    /** How many there were before the first of them were read. */
    fun begin(unread: Int) {
        if (!done) most = max(most, unread)
    }

    /** Every change of the number of unread posts. The time of posts that are not loaded is that of an average one. */
    fun update(unread: Int, messages: List<MessageObject>, readTo: Int) {
        val now = max(0, unread)
        if (now == left && now == 0) return
        val finished = now == 0 && left > 0
        left = now
        most = max(most, now)
        if (now > 0) {
            val waiting = messages.filter { it.id > readTo && !it.isOut && it.messageOwner?.action == null }
            val sum = waiting.sumOf { seconds(it) }
            seconds = if (waiting.isEmpty()) now * USUAL else max(1, (sum.toDouble() * max(now, waiting.size) / waiting.size).roundToInt())
            done = false
        }
        val next: CharSequence? = when {
            now > 0 -> (if (most > now && most >= WORTH) formatString(R.string.NgramReadOf, most - now, most) else formatString(R.string.NgramUnreadPosts, now)) + " · " + time(seconds)
            finished && most >= WORTH -> getString(R.string.NgramAllRead)
            else -> null
        }
        if (finished) {
            done = true
            AndroidUtilities.runOnUIThread({
                if (!done) return@runOnUIThread
                done = false
                most = 0
                line = null
                changed.run()
            }, 4000)
        }
        if (next?.toString() == line?.toString()) return
        line = next
        changed.run()
    }

    fun subtitle(): CharSequence? = line?.let { SpannableStringBuilder(it) }

    /** The line in the header; true while it is moving. */
    fun draw(canvas: Canvas, left: Float, y: Float, width: Float, color: Int, view: android.view.View) {
        if (line == null || most < WORTH) return
        val shown = shown ?: AnimatedFloat(view, 0, 420, CubicBezierInterpolator.EASE_OUT_QUINT).also { shown = it }
        val part = shown.set(1f - this.left / most.toFloat())
        val h = dpf2(2f)
        paint.color = Theme.multAlpha(color, .18f)
        canvas.drawRoundRect(left, y, left + width, y + h, h, h, paint)
        paint.color = color
        if (part > 0f) canvas.drawRoundRect(left, y, left + max(h, width * part), y + h, h, h, paint)
    }

    companion object {
        private const val WORDS_A_MINUTE = 230
        private const val USUAL = 20

        /** One or two posts need no measure. */
        private const val WORTH = 3

        @JvmStatic
        fun on() = Features.on(Feature.READING_PROGRESS)

        /** A look at a photo and half of a video are part of the reading. */
        @JvmStatic
        fun seconds(message: MessageObject): Int {
            val text = message.caption ?: message.messageOwner?.message ?: ""
            var words = 0
            var inside = false
            for (c in text) {
                val letter = c.isLetterOrDigit()
                if (letter && !inside) words++
                inside = letter
            }
            val media = when {
                message.isVideo || message.isRoundVideo || message.isVoice -> (message.duration / 2).toInt()
                message.isPhoto -> 4
                else -> 0
            }
            return words * 60 / WORDS_A_MINUTE + media
        }

        private fun time(seconds: Int): String =
            if (seconds < 60) getString(R.string.NgramLessMinute) else formatString(R.string.NgramAboutMinutes, (seconds / 60f).roundToInt())

        /** "3 min" beside the time of a long post, or null. */
        @JvmStatic
        fun mark(message: MessageObject): String? {
            if (!on()) return null
            val text = message.caption ?: message.messageOwner?.message ?: return null
            if (text.length < 700) return null
            val seconds = seconds(message)
            return if (seconds < 60) null else formatString(R.string.NgramReadMinutes, (seconds / 60f).roundToInt())
        }
    }
}
