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
import org.ngram.admin.Board
import org.ngram.admin.ReadyBadge
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AnimatedEmojiDrawable
import org.telegram.ui.Components.AnimatedEmojiSpan
import org.telegram.ui.Components.CombinedDrawable
import java.util.concurrent.ConcurrentHashMap

/**
 * Next to a name there is room for one emoji. Several badges share it as a row, and an emoji status or a tick of
 * Telegram stands in the same row. In place of a number of an emoji there is a number that stands for all of them;
 * Telegram's own numbers are never that small.
 */
object Several {
    /** This many stand side by side. When there are more, the last place shows the rest one after another. */
    const val MOST = 4
    private const val TICK = Long.MIN_VALUE + 1
    private val byList = ConcurrentHashMap<List<Long>, Long>()
    private val byNumber = ConcurrentHashMap<Long, List<Long>>()

    @Synchronized
    fun sign(all: List<Long>): Long = when (all.size) {
        0 -> 0
        1 -> all[0]
        else -> byList.getOrPut(all) { (Long.MIN_VALUE + 1000 + byList.size).also { byNumber[it] = all } }
    }

    @JvmStatic
    fun of(number: Long): List<Long>? = if (number >= 0) null else byNumber[number]

    /** The status, the tick and all badges of a chat as one number; 0 when nothing has been given to it. */
    @JvmStatic
    fun row(status: Long, verified: Boolean, dialog: Long): Long {
        val badges = Board.badges(dialog)
        if (badges.isEmpty()) return 0
        return sign(listOfNotNull(TICK.takeIf { verified }, status.takeIf { it != 0L }) + badges.map { it.emoji })
    }

    /** How wide it is where one emoji takes [size]. */
    @JvmStatic
    fun width(drawable: Drawable?, size: Int): Int = if (drawable is Turns) width(drawable.count, size) else size

    @JvmStatic
    fun width(number: Long, size: Int): Int = width(of(number)?.size ?: 1, size)

    @JvmStatic
    fun widest(size: Int): Int = width(MOST, size)

    internal fun width(count: Int, size: Int): Int = count.coerceIn(1, MOST).let { it * size + (it - 1) * AndroidUtilities.dp(1f) }

    @JvmStatic
    fun isRow(drawable: Drawable?) = drawable is Turns

    internal fun picture(number: Long, holder: AnimatedEmojiSpan.InvalidateHolder, account: Int): Drawable =
        if (number == TICK) CombinedDrawable(Theme.dialogs_verifiedDrawable, Theme.dialogs_verifiedCheckDrawable).apply { setCustomSize(AndroidUtilities.dp(17f), AndroidUtilities.dp(17f)) }
        else ReadyBadge.of(number)?.drawable() ?: AnimatedEmojiDrawable.make(account, AnimatedEmojiDrawable.CACHE_TYPE_EMOJI_STATUS, number).also { it.addView(holder) }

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

    val count get() = all.size

    private fun one(i: Int): Drawable = drawables[i] ?: Several.picture(all[i], holder, account).also { drawables[i] = it }

    override fun draw(canvas: Canvas) {
        val size = bounds.height()
        if (size <= 0) return
        val gap = AndroidUtilities.dp(1f)
        val places = ((bounds.width() + gap) / (size + gap)).coerceIn(1, minOf(all.size, Several.MOST))
        for (i in 0 until places - 1) paint(canvas, one(i), 1f, i * (size + gap), size)
        val first = places - 1
        val rest = all.size - first
        val left = first * (size + gap)
        if (rest == 1) return paint(canvas, one(first), 1f, left, size)
        val now = SystemClock.uptimeMillis()
        seen = now
        if (!ticking) {
            ticking = true
            AndroidUtilities.runOnUIThread(tick, STAYS - now % STAYS)
        }
        val i = (now / STAYS % rest).toInt()
        val part = (now % STAYS / CHANGES.toFloat()).coerceAtMost(1f)
        if (part < 1) paint(canvas, one(first + (i + rest - 1) % rest), 1 - part, left, size)
        paint(canvas, one(first + i), part, left, size)
    }

    private fun paint(canvas: Canvas, one: Drawable, part: Float, left: Int, size: Int) {
        one.setBounds(bounds.left + left, bounds.top, bounds.left + left + size, bounds.top + size)
        one.alpha = (alpha * part).toInt()
        if (one is AnimatedEmojiDrawable) one.colorFilter = filter
        canvas.save()
        val scale = .6f + .4f * part
        canvas.scale(scale, scale, one.bounds.exactCenterX(), one.bounds.exactCenterY())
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
