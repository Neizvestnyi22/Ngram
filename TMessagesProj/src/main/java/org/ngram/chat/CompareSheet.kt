/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.chat

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.AndroidUtilities.dpf2
import org.telegram.messenger.FileLoader
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.ImageReceiver
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.Components.LayoutHelper

/** Two photos of an album laid over each other, with a divider to drag. */
class CompareSheet(fragment: BaseFragment, before: MessageObject, after: MessageObject) : BottomSheet(fragment.context, false, fragment.resourceProvider) {

    init {
        setTitle(getString(R.string.NgramCompare), true)
        val box = FrameLayout(context)
        box.addView(Pair(context, before, after), LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.TOP, 12f, 4f, 12f, 16f))
        setCustomView(box)
        setCanDismissWithSwipe(false)
    }

    private class Pair(context: Context, before: MessageObject, after: MessageObject) : View(context) {
        private val images = listOf(before, after).map { message ->
            ImageReceiver(this).apply {
                val big = FileLoader.getClosestPhotoSizeWithSize(message.photoThumbs, AndroidUtilities.getPhotoSize())
                val small = FileLoader.getClosestPhotoSizeWithSize(message.photoThumbs, 40)
                setAspectFit(false)
                setImage(ImageLocation.getForObject(big, message.photoThumbsObject), null, ImageLocation.getForObject(small, message.photoThumbsObject), "40_40_b", 0, "jpg", message, 1)
            }
        }
        private val ratio = FileLoader.getClosestPhotoSizeWithSize(before.photoThumbs, AndroidUtilities.getPhotoSize())
            ?.let { if (it.w > 0) it.h / it.w.toFloat() else 1f }?.coerceIn(.5f, 1.6f) ?: 1f
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = -1
            setShadowLayer(dpf2(3f), 0f, 0f, 0x66000000)
        }
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = -1
            textSize = dpf2(13f)
            typeface = AndroidUtilities.bold()
        }
        private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x73000000 }
        private val names = listOf(getString(R.string.NgramBefore), getString(R.string.NgramAfter))
        private var divider = .5f

        init {
            setLayerType(LAYER_TYPE_HARDWARE, null)
        }

        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val width = MeasureSpec.getSize(widthSpec)
            val height = (width * ratio).toInt().coerceAtMost((AndroidUtilities.displaySize.y * .68f).toInt())
            setMeasuredDimension(width, height)
            images.forEach {
                it.setImageCoords(0f, 0f, width.toFloat(), height.toFloat())
                it.setRoundRadius(dp(14f))
            }
        }

        override fun onDraw(canvas: Canvas) {
            val x = width * divider
            images[0].draw(canvas)
            canvas.save()
            canvas.clipRect(x, 0f, width.toFloat(), height.toFloat())
            images[1].draw(canvas)
            canvas.restore()
            for (i in 0..1) {
                val text = names[i]
                val size = label.measureText(text)
                val left = if (i == 0) dpf2(10f) else width - dpf2(26f) - size
                val shown = if (i == 0) x > left + size + dpf2(16f) else x < left
                if (!shown) continue
                canvas.drawRoundRect(left, dpf2(10f), left + size + dpf2(16f), dpf2(34f), dpf2(12f), dpf2(12f), shade)
                canvas.drawText(text, left + dpf2(8f), dpf2(26.5f), label)
            }
            canvas.drawRect(x - dpf2(1f), 0f, x + dpf2(1f), height.toFloat(), line)
            canvas.drawCircle(x, height / 2f, dpf2(17f), line)
            label.color = 0xFF222222.toInt()
            canvas.drawText("‹ ›", x - label.measureText("‹ ›") / 2f, height / 2f + dpf2(4.5f), label)
            label.color = -1
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            parent.requestDisallowInterceptTouchEvent(true)
            divider = (event.x / width).coerceIn(0f, 1f)
            invalidate()
            return true
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            images.forEach { it.onAttachedToWindow() }
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            images.forEach { it.onDetachedFromWindow() }
        }
    }
}
