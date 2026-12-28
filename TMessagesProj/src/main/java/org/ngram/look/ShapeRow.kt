/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.NotificationCenter
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.ScaleStateListAnimator

/** The outlines of avatars to choose from, drawn as they are. */
class ShapeRow(context: Context) : HorizontalScrollView(context) {
    init {
        isHorizontalScrollBarEnabled = false
        clipToPadding = false
        setPadding(dp(12f), 0, dp(12f), 0)
        val line = LinearLayout(context)
        for (shape in AvatarShape.Shape.entries) line.addView(Tile(context, shape), LayoutHelper.createLinear(62, 74))
        addView(line)
    }

    private inner class Tile(context: Context, private val shape: AvatarShape.Shape) : View(context) {
        private val path = Path()
        private val rect = RectF()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            contentDescription = getString(shape.title)
            ScaleStateListAnimator.apply(this)
            setOnClickListener {
                AvatarShape.shape = shape
                (parent as LinearLayout).run { for (i in 0 until childCount) getChildAt(i).invalidate() }
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.reloadInterface)
            }
        }

        override fun onDraw(canvas: Canvas) {
            val chosen = AvatarShape.shape == shape
            val side = dp(44f).toFloat()
            rect.set((width - side) / 2, (height - side) / 2, (width + side) / 2, (height + side) / 2)
            AvatarShape.draw(shape, path, rect)
            paint.style = Paint.Style.FILL
            paint.color = Theme.getColor(if (chosen) Theme.key_featuredStickers_addButton else Theme.key_switchTrack)
            canvas.drawPath(path, paint)
        }
    }
}
