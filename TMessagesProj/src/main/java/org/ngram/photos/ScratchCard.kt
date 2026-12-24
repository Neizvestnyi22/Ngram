/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.photos

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import org.ngram.notes.Marks
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dpf2
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.ChatMessageCell
import org.telegram.ui.Components.CubicBezierInterpolator
import java.util.BitSet
import java.util.Random
import kotlin.math.hypot

/** A photo under a cover that is rubbed off with a finger. */
object ScratchCard {

    /** The last one is a plain cover. */
    @JvmField
    val NAMES = arrayOf("👍", "👎", "❤️", "🔥", "🎉", "💩", "🎁")
    private val COLORS = arrayOf(
        intArrayOf(0xFF4FACFE.toInt(), 0xFF2B6BE8.toInt()), intArrayOf(0xFF8E9EAB.toInt(), 0xFF4B5A67.toInt()),
        intArrayOf(0xFFFF758C.toInt(), 0xFFE0356B.toInt()), intArrayOf(0xFFFFB347.toInt(), 0xFFF0522B.toInt()),
        intArrayOf(0xFFA770EF.toInt(), 0xFFF2709C.toInt()), intArrayOf(0xFFB08968.toInt(), 0xFF6F4E37.toInt()),
        intArrayOf(0xFFD5D8DE.toInt(), 0xFF9AA0AA.toInt())
    )
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val emoji = Paint(Paint.ANTI_ALIAS_FLAG)
    private var hint = true

    /** Asks which cover to put on a photo that is about to be sent. */
    @JvmStatic
    fun choose(context: Context, resources: Theme.ResourcesProvider?, chosen: (Int) -> Unit) {
        val items = Array<CharSequence>(NAMES.size) { if (it == 6) getString(R.string.NgramScratchPlain) else NAMES[it] }
        AlertDialog.Builder(context, resources)
            .setTitle(getString(R.string.FtScratch))
            .setItems(items) { _, which -> chosen(which) }
            .show()
    }

    /** Drawn over the blurred photo in the chat. The caller has clipped the canvas. */
    @JvmStatic
    fun drawCover(canvas: Canvas, message: MessageObject?, left: Float, top: Float, width: Float, height: Float): Boolean {
        val cover = Marks.cover(message)
        if (cover < 0) return false
        hint = !message!!.isSending    // the cancel button is in the middle then
        paint(canvas, cover, RectF(left, top, left + width, top + height), message.id.toLong())
        return true
    }

    private fun paint(canvas: Canvas, cover: Int, place: RectF, seed: Long) {
        val colors = COLORS[cover]
        fill.shader = LinearGradient(place.left, place.top, place.right, place.bottom, colors[0], colors[1], Shader.TileMode.CLAMP)
        canvas.drawRect(place, fill)
        fill.shader = null
        if (cover != 6) {
            val random = Random(seed)
            val step = dpf2(46f)
            var y = place.top + step / 2f
            var row = 0
            while (y < place.bottom + step / 2f) {
                var x = place.left + if (row % 2 == 0) step / 2f else 0f
                while (x < place.right + step / 2f) {
                    emoji.textSize = dpf2(17f) + random.nextFloat() * dpf2(9f)
                    emoji.alpha = 215
                    canvas.save()
                    canvas.rotate(random.nextFloat() * 50f - 25f, x, y)
                    canvas.drawText(NAMES[cover], x - emoji.measureText(NAMES[cover]) / 2f, y + emoji.textSize / 3f, emoji)
                    canvas.restore()
                    x += step
                }
                y += step * .86f
                row++
            }
        }
        if (!hint) return
        val text = getString(R.string.NgramScratchHint)
        emoji.textSize = dpf2(14f)
        emoji.alpha = 255
        emoji.color = -1
        emoji.typeface = AndroidUtilities.bold()
        val width = emoji.measureText(text)
        if (width + dpf2(40f) < place.width()) {
            fill.color = 0x66000000
            val plate = RectF(place.centerX() - width / 2f - dpf2(12f), place.centerY() - dpf2(15f), place.centerX() + width / 2f + dpf2(12f), place.centerY() + dpf2(15f))
            canvas.drawRoundRect(plate, dpf2(15f), dpf2(15f), fill)
            canvas.drawText(text, place.centerX() - width / 2f, place.centerY() + dpf2(5f), emoji)
            fill.color = -1
        }
    }

    /** A covered photo was pressed. */
    @JvmStatic
    fun open(cell: ChatMessageCell): Boolean {
        val cover = Marks.cover(cell.messageObject)
        val bitmap = cell.photoImage.bitmap
        val root = AndroidUtilities.findActivity(cell.context)?.window?.decorView as? ViewGroup
        if (cover < 0 || bitmap == null || bitmap.isRecycled || root == null) return false
        root.addView(Card(cell, cover, bitmap, root), ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return true
    }

    @SuppressLint("ViewConstructor")
    private class Card(private val cell: ChatMessageCell, private val cover: Int, private val photo: Bitmap, private val root: ViewGroup) : View(cell.context) {
        private val message = cell.messageObject
        private val from = RectF()
        private val to = RectF()
        private val now = RectF()
        private val clip = Path()
        private val image = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val eraser = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            style = Paint.Style.STROKE
            strokeWidth = dpf2(44f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val film: Bitmap
        private val filmCanvas: Canvas
        private val rubbed = BitSet(GRID * GRID)
        private var film0 = 1f
        private var progress = 0f
        private var lastX = 0f
        private var lastY = 0f
        private var rubbing = false
        private var leaving = false
        private var lastTick = 0

        init {
            val place = IntArray(2)
            val base = IntArray(2)
            cell.getLocationInWindow(place)
            root.getLocationInWindow(base)
            val source = cell.photoImage
            val x = place[0] - base[0] + source.imageX
            val y = place[1] - base[1] + source.imageY
            from.set(x, y, x + source.imageWidth, y + source.imageHeight)
            val width = root.width - dpf2(32f)
            val scale = minOf(width / from.width(), root.height * .62f / from.height())
            val w = from.width() * scale
            val h = from.height() * scale
            to.set((root.width - w) / 2f, (root.height - h) / 2f, (root.width + w) / 2f, (root.height + h) / 2f)
            film = Bitmap.createBitmap(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            filmCanvas = Canvas(film)
            paint(filmCanvas, cover, RectF(0f, 0f, w, h), message.id.toLong())
            animateTo(1f) {}
        }

        private fun animateTo(value: Float, end: () -> Unit) {
            val start = progress
            val animator = android.animation.ValueAnimator.ofFloat(0f, 1f).setDuration(320)
            animator.interpolator = CubicBezierInterpolator.EASE_OUT_QUINT
            animator.addUpdateListener {
                progress = AndroidUtilities.lerp(start, value, it.animatedValue as Float)
                invalidate()
            }
            animator.addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) = end()
            })
            animator.start()
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(((progress * 150).toInt() shl 24))
            AndroidUtilities.lerp(from, to, progress, now)
            clip.rewind()
            clip.addRoundRect(now, dpf2(14f), dpf2(14f), Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clip)
            if (!photo.isRecycled) {
                val scale = maxOf(now.width() / photo.width, now.height() / photo.height)
                val w = photo.width * scale
                val h = photo.height * scale
                canvas.drawBitmap(photo, null, RectF(now.centerX() - w / 2f, now.centerY() - h / 2f, now.centerX() + w / 2f, now.centerY() + h / 2f), image)
            }
            image.alpha = (film0 * 255).toInt()
            canvas.drawBitmap(film, null, now, image)
            image.alpha = 255
            canvas.restore()
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (leaving) return true
            val x = event.x - to.left
            val y = event.y - to.top
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    rubbing = to.contains(event.x, event.y)
                    if (!rubbing) leave(false) else rub(x, y, x, y)
                }
                MotionEvent.ACTION_MOVE -> if (rubbing) {
                    rub(lastX, lastY, x, y)
                    if (rubbed.cardinality() > GRID * GRID * .81f) leave(true)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (rubbing) {
                    rubbing = false
                    if (rubbed.cardinality() >= GRID * GRID / 2) leave(true)
                }
            }
            lastX = x
            lastY = y
            return true
        }

        private fun rub(x0: Float, y0: Float, x1: Float, y1: Float) {
            filmCanvas.drawLine(x0, y0, x1 + .1f, y1, eraser)
            val radius = eraser.strokeWidth / 2f
            val steps = (hypot(x1 - x0, y1 - y0) / (radius / 2f)).toInt() + 1
            val cellWidth = film.width / GRID.toFloat()
            val cellHeight = film.height / GRID.toFloat()
            for (step in 0..steps) {
                val x = AndroidUtilities.lerp(x0, x1, step / steps.toFloat())
                val y = AndroidUtilities.lerp(y0, y1, step / steps.toFloat())
                for (row in ((y - radius) / cellHeight).toInt().coerceAtLeast(0)..((y + radius) / cellHeight).toInt().coerceAtMost(GRID - 1)) {
                    for (column in ((x - radius) / cellWidth).toInt().coerceAtLeast(0)..((x + radius) / cellWidth).toInt().coerceAtMost(GRID - 1)) {
                        if (hypot((column + .5f) * cellWidth - x, (row + .5f) * cellHeight - y) < radius) rubbed.set(row * GRID + column)
                    }
                }
            }
            val tick = rubbed.cardinality() / 12
            if (tick != lastTick) {
                lastTick = tick
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)
            }
            invalidate()
        }

        private fun leave(open: Boolean) {
            if (leaving) return
            leaving = true
            if (open) {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                val fade = android.animation.ValueAnimator.ofFloat(film0, 0f).setDuration(260)
                fade.addUpdateListener {
                    film0 = it.animatedValue as Float
                    invalidate()
                }
                fade.start()
                postDelayed({
                    if (cell.messageObject === message) cell.startRevealMedia() else message.isMediaSpoilersRevealed = true
                    animateTo(0f, ::remove)
                }, 700)
            } else {
                animateTo(0f, ::remove)
            }
        }

        private fun remove() {
            root.post {
                root.removeView(this)
                film.recycle()
            }
        }
    }

    private const val GRID = 24
}
