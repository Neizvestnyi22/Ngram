/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.TextPaint
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.Paint.ColorPickerBottomSheet

/** A round colour that can be pressed; the chosen one has a line around it. */
internal fun colorDot(context: Context, icon: Drawable, name: String, marked: Boolean, line: Int, action: () -> Unit) = ImageView(context).apply {
    setImageDrawable(icon)
    scaleType = ImageView.ScaleType.FIT_XY
    val inside = dp(if (marked) 9f else 6f)
    setPadding(inside, inside, inside, inside)
    contentDescription = name
    if (marked) background = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setStroke(dp(2f), line)
    }.let { InsetDrawable(it, dp(4f)) }
    setOnClickListener { action() }
}

internal fun askColor(context: Context, provider: Theme.ResourcesProvider?, now: Int, then: (Int) -> Unit) {
    ColorPickerBottomSheet(context, provider).setColor(now).setPipetteDelegate(object : ColorPickerBottomSheet.PipetteDelegate {
        override fun onStartColorPipette() {}
        override fun onStopColorPipette() {}
        override fun getContainerView(): ViewGroup? = null
        override fun getSnapshotDrawingView(): View? = null
        override fun isPipetteAvailable() = false
        override fun isPipetteVisible() = false
        override fun onDrawImageOverCanvas(bitmap: Bitmap?, canvas: Canvas?) {}
        override fun onColorSelected(color: Int) {}
    }).setColorListener { then(it or Color.BLACK) }.show()
}

/** Colours of one's own in a row: a touch changes one, a long touch takes it away. */
internal fun ownColors(row: LinearLayout, colors: MutableList<Int>, provider: Theme.ResourcesProvider?, changed: () -> Unit) {
    val context = row.context
    row.removeAllViews()
    colors.forEachIndexed { i, color ->
        val round = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
        val view = colorDot(context, round, "#%06X".format(java.util.Locale.ROOT, color and 0xFFFFFF), false, 0) { askColor(context, provider, color) { colors[i] = it; changed() } }
        view.setOnLongClickListener {
            if (colors.size > 1) {
                colors.removeAt(i)
                changed()
            }
            true
        }
        row.addView(view, LayoutHelper.createLinear(48, 48))
    }
    if (colors.size < Palette.MOST) row.addView(ImageView(context).apply {
        setImageResource(R.drawable.msg_add)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = getString(R.string.Add)
        setColorFilter(Theme.getColor(Theme.key_dialogTextGray3, provider))
        background = Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, provider), Theme.RIPPLE_MASK_CIRCLE_20DP)
        setOnClickListener { askColor(context, provider, colors.last()) { colors.add(it); changed() } }
    }, LayoutHelper.createLinear(48, 48))
}

/** Up to four colours of one's own for a name, a background or whatever else has a tone. */
class ToneSheet(screen: BaseFragment, title: String, now: String?, chosen: (String?) -> Unit) : BottomSheet(screen.parentActivity, true, screen.resourceProvider) {
    private val colors = Palette.read(now).ifEmpty { Palette.of(now)?.colors?.toList() }.orEmpty().ifEmpty { Palette.OCEAN.colors.toList() }.take(Palette.MOST).toMutableList()
    private val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private val preview = Preview(context, DialogObject.getName(UserConfig.getInstance(UserConfig.selectedAccount).currentUser).orEmpty())

    init {
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16f), 0, 0)
        }
        column.addView(words(title, 20f, Theme.key_dialogTextBlack).apply { typeface = AndroidUtilities.bold() }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 0f, 22f, 12f))
        column.addView(preview, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 96, 16f, 0f, 16f, 8f))
        column.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(dp(14f), 0, dp(14f), 0)
            addView(row)
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 52))
        column.addView(words(getString(R.string.NgramFrameOwnHint), 13f, Theme.key_dialogTextGray3).apply { gravity = Gravity.CENTER }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 4f, 22f, 4f))
        column.addView(words(getString(R.string.Done), 15f, Theme.key_featuredStickers_buttonText).apply {
            gravity = Gravity.CENTER
            typeface = AndroidUtilities.bold()
            background = Theme.createSimpleSelectorRoundRectDrawable(dp(12f), getThemedColor(Theme.key_featuredStickers_addButton), getThemedColor(Theme.key_featuredStickers_addButtonPressed))
            setOnClickListener {
                dismiss()
                chosen(Palette.write(colors))
            }
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16f, 8f, 16f, 8f))
        setCustomView(column)
        fill()
    }

    private fun words(text: String, size: Float, color: Int) = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
        setTextColor(getThemedColor(color))
    }

    private fun fill() {
        ownColors(row, colors, resourcesProvider, ::fill)
        preview.colors = (if (colors.size == 1) colors + colors else colors).toIntArray()
    }

    /** The colours as a background and as letters. */
    private class Preview(context: Context, private val name: String) : View(context) {
        private val ground = Paint(Paint.ANTI_ALIAS_FLAG)
        private val letters = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = dp(22f).toFloat()
            typeface = AndroidUtilities.bold()
        }
        var colors = IntArray(2)
            set(value) {
                field = value
                invalidate()
            }

        override fun onDraw(canvas: Canvas) {
            val wide = width.toFloat()
            val high = height / 2f
            ground.shader = LinearGradient(0f, 0f, wide, 0f, colors, null, Shader.TileMode.CLAMP)
            canvas.drawRoundRect(0f, 0f, wide, high, dp(12f).toFloat(), dp(12f).toFloat(), ground)
            val text = android.text.TextUtils.ellipsize(name, letters, wide, android.text.TextUtils.TruncateAt.END).toString()
            val long = letters.measureText(text)
            letters.shader = LinearGradient((wide - long) / 2, 0f, (wide + long) / 2, 0f, colors, null, Shader.TileMode.CLAMP)
            canvas.drawText(text, (wide - long) / 2, high + high * .72f, letters)
        }
    }
}
