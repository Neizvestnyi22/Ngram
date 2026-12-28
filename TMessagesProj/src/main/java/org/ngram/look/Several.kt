/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.SystemClock
import org.ngram.admin.ReadyBadge
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.UserConfig
import org.telegram.ui.Components.AnimatedEmojiDrawable
import org.telegram.ui.Components.AnimatedEmojiSpan
import java.util.concurrent.ConcurrentHashMap

/**
 * Next to a name there is room for one emoji. Several badges share it: they take turns. In place of a number of an
 * emoji there is a number that stands for all of them; Telegram's own numbers are never that small.
 */
object Several {
    private val byList = ConcurrentHashMap<List<Long>, Long>()
    private val byNumber = ConcurrentHashMap<Long, List<Long>>()

    fun sign(all: List<Long>): Long = when (all.size) {
        0 -> 0
        1 -> all[0]
        else -> byList.getOrPut(all) { (Long.MIN_VALUE + 1000 + byList.size).also { byNumber[it] = all } }
    }

    @JvmStatic
    fun of(number: Long): List<Long>? = if (number >= 0) null else byNumber[number]

    /** What to draw for a number: null when it is an ordinary emoji. */
    @JvmStatic
    fun drawable(number: Long, holder: AnimatedEmojiSpan.InvalidateHolder, account: Int?): Drawable? =
        of(number)?.let { Turns(number, it, holder, account ?: UserConfig.selectedAccount) } ?: ReadyBadge.of(number)?.drawable()

    /** Whether the [drawable] is already the one for this number. */
    @JvmStatic
    fun shows(drawable: Drawable?, number: Long) = drawable is Turns && drawable.number == number || drawable is ReadyBadge.Seal && drawable.badge.number == number
}

private class Turns(val number: Long, private val all: List<Long>, private val holder: AnimatedEmojiSpan.InvalidateHolder, private val account: Int) : Drawable() {
    private val drawables = arrayOfNulls<Drawable>(all.size)
    private var ticking = false
    private var seen = 0L
    private var alpha = 255
    private var filter: ColorFilter? = null

    /** Runs while it is looked at. What scrolls away stops being drawn and is let go. */
    private val tick = object : Runnable {
        override fun run() {
            if (SystemClock.uptimeMillis() - seen > STAYS * 2) {
                ticking = false
                for (one in drawables) (one as? AnimatedEmojiDrawable)?.removeView(holder)
                drawables.fill(null)
                return
            }
            holder.invalidate()
            val into = SystemClock.uptimeMillis() % STAYS
            AndroidUtilities.runOnUIThread(this, if (into < CHANGES) 16 else STAYS - into)
        }
    }

    private fun one(i: Int): Drawable = drawables[i] ?: (ReadyBadge.of(all[i])?.drawable() ?: AnimatedEmojiDrawable.make(account, AnimatedEmojiDrawable.CACHE_TYPE_EMOJI_STATUS, all[i]).also { it.addView(holder) })
        .also { drawables[i] = it }

    override fun draw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        seen = now
        if (!ticking) {
            ticking = true
            AndroidUtilities.runOnUIThread(tick, STAYS - now % STAYS)
        }
        val i = (now / STAYS % all.size).toInt()
        val part = (now % STAYS / CHANGES.toFloat()).coerceAtMost(1f)
        if (part < 1) paint(canvas, one((i + all.size - 1) % all.size), 1 - part)
        paint(canvas, one(i), part)
    }

    private fun paint(canvas: Canvas, one: Drawable, part: Float) {
        one.bounds = bounds
        one.alpha = (alpha * part).toInt()
        one.colorFilter = filter
        canvas.save()
        val size = .6f + .4f * part
        canvas.scale(size, size, bounds.exactCenterX(), bounds.exactCenterY())
        one.draw(canvas)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        this.alpha = alpha
    }

    override fun setColorFilter(filter: ColorFilter?) {
        this.filter = filter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
    override fun getIntrinsicWidth() = AndroidUtilities.dp(20f)
    override fun getIntrinsicHeight() = AndroidUtilities.dp(20f)

    private companion object {
        const val STAYS = 3000L
        const val CHANGES = 260L
    }
}
