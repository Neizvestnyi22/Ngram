/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.photos

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import org.ngram.notes.Marks
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.AndroidUtilities.dpf2
import org.telegram.messenger.FileLoader
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.ImageReceiver
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Stories.recorder.ButtonWithCounterView
import kotlin.math.abs

/** Chooses a part of a photo to reply to, or shows the part that somebody has replied to. */
class RegionSheet private constructor(private val chat: ChatActivity, private val message: MessageObject, private val shown: RectF?) : BottomSheet(chat.context, false, chat.resourceProvider) {

    init {
        setTitle(getString(if (shown == null) R.string.NgramRegionTitle else R.string.NgramRegionShown), true)
        setCanDismissWithSwipe(false)
        val column = LinearLayout(context)
        column.orientation = LinearLayout.VERTICAL
        val photo = Region(context)
        column.addView(photo, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 12, 2, 12, 10))
        val button = ButtonWithCounterView(context, resourcesProvider)
        button.setText(getString(if (shown == null) R.string.Reply else R.string.NgramRegionGo), false)
        button.setOnClickListener {
            dismiss()
            if (shown == null) {
                chat.showFieldPanelForReply(message)
                Marks.reply(currentAccount, message, RectF(photo.region))
                chat.chatActivityEnterView?.openKeyboard()
            } else {
                chat.scrollToMessageId(message.id, 0, true, 0, true, 0)
            }
        }
        column.addView(button, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16f, 0f, 16f, 10f))
        setCustomView(column)
    }

    private inner class Region(context: Context) : View(context) {
        val region = RectF(shown ?: RectF(.25f, .25f, .75f, .75f))
        private val size = FileLoader.getClosestPhotoSizeWithSize(message.photoThumbs, AndroidUtilities.getPhotoSize())
        private val image = ImageReceiver(this)
        private val place = RectF()
        private val frame = RectF()
        private val path = Path()
        private val dim = Paint().apply { color = 0x99000000.toInt() }
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = -1
            style = Paint.Style.STROKE
            strokeWidth = dpf2(2.5f)
            strokeCap = Paint.Cap.ROUND
        }
        private var left = false
        private var right = false
        private var top = false
        private var bottom = false
        private var lastX = 0f
        private var lastY = 0f

        init {
            val small = FileLoader.getClosestPhotoSizeWithSize(message.photoThumbs, 40)
            image.setImage(ImageLocation.getForObject(size, message.photoThumbsObject), null, ImageLocation.getForObject(small, message.photoThumbsObject), "40_40_b", 0, "jpg", message, 1)
        }

        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val width = MeasureSpec.getSize(widthSpec)
            val ratio = if (size != null && size.w > 0) size.h / size.w.toFloat() else 1f
            val limit = AndroidUtilities.displaySize.y * .62f
            val height = minOf(width * ratio, limit)
            val shownWidth = height / ratio
            place.set((width - shownWidth) / 2f, 0f, (width + shownWidth) / 2f, height)
            image.setImageCoords(place.left, place.top, place.width(), place.height())
            image.setRoundRadius(dp(8f))
            setMeasuredDimension(width, height.toInt())
        }

        private fun update() = frame.set(
            place.left + region.left * place.width(), place.top + region.top * place.height(),
            place.left + region.right * place.width(), place.top + region.bottom * place.height()
        )

        override fun onDraw(canvas: Canvas) {
            update()
            image.draw(canvas)
            path.rewind()
            path.fillType = Path.FillType.EVEN_ODD
            path.addRoundRect(place, dpf2(8f), dpf2(8f), Path.Direction.CW)
            path.addRoundRect(frame, dpf2(8f), dpf2(8f), Path.Direction.CW)
            canvas.drawPath(path, dim)
            if (shown != null) {
                canvas.drawRoundRect(frame, dpf2(8f), dpf2(8f), line)
                return
            }
            val corner = minOf(dpf2(18f), frame.width() / 3f, frame.height() / 3f)
            for (x in 0..1) for (y in 0..1) {
                val cx = if (x == 0) frame.left else frame.right
                val cy = if (y == 0) frame.top else frame.bottom
                canvas.drawLine(cx, cy, cx + if (x == 0) corner else -corner, cy, line)
                canvas.drawLine(cx, cy, cx, cy + if (y == 0) corner else -corner, line)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (shown != null) return false
            val x = ((event.x - place.left) / place.width()).coerceIn(0f, 1f)
            val y = ((event.y - place.top) / place.height()).coerceIn(0f, 1f)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent.requestDisallowInterceptTouchEvent(true)
                    update()
                    val near = dpf2(26f)
                    val inside = event.x > frame.left - near && event.x < frame.right + near && event.y > frame.top - near && event.y < frame.bottom + near
                    left = inside && abs(event.x - frame.left) < near && abs(event.x - frame.left) <= abs(event.x - frame.right)
                    right = inside && !left && abs(event.x - frame.right) < near
                    top = inside && abs(event.y - frame.top) < near && abs(event.y - frame.top) <= abs(event.y - frame.bottom)
                    bottom = inside && !top && abs(event.y - frame.bottom) < near
                    if (!inside) move(x - region.centerX(), y - region.centerY())
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = x - lastX
                    val dy = y - lastY
                    if (left || right || top || bottom) {
                        if (left) region.left = (region.left + dx).coerceIn(0f, region.right - MINIMUM)
                        if (right) region.right = (region.right + dx).coerceIn(region.left + MINIMUM, 1f)
                        if (top) region.top = (region.top + dy).coerceIn(0f, region.bottom - MINIMUM)
                        if (bottom) region.bottom = (region.bottom + dy).coerceIn(region.top + MINIMUM, 1f)
                    } else {
                        move(dx, dy)
                    }
                }
            }
            lastX = x
            lastY = y
            invalidate()
            return true
        }

        private fun move(dx: Float, dy: Float) = region.offset(dx.coerceIn(-region.left, 1f - region.right), dy.coerceIn(-region.top, 1f - region.bottom))

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            image.onAttachedToWindow()
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            image.onDetachedFromWindow()
        }
    }

    companion object {
        private const val MINIMUM = .08f

        @JvmStatic
        fun choose(chat: ChatActivity, message: MessageObject) {
            chat.showDialog(RegionSheet(chat, message, null))
        }

        /** The header of a reply was pressed. */
        @JvmStatic
        fun open(chat: ChatActivity, reply: MessageObject?): Boolean {
            val region = Marks.region(reply) ?: return false
            val original = reply?.replyMessageObject ?: return false
            if (!original.isPhoto || original.hasMediaSpoilers() && !original.isMediaSpoilersRevealed) return false
            chat.showDialog(RegionSheet(chat, original, region))
            return true
        }
    }
}
