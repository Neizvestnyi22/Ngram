/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.LayoutHelper

/** What a channel is about: several topics, the one chosen first is the main one. The app proposes, the user decides. */
class TopicSheet(context: Context, provider: Theme.ResourcesProvider?, title: String, start: List<ClipsTopic>, private val second: String?, private val other: String? = null, private val done: (List<ClipsTopic>, now: Boolean) -> Unit) :
    BottomSheet(context, false, provider) {

    private val chosen = ArrayList(start)

    /** After the first tap the answer that comes later does not change the choice. */
    private var touched = start.isNotEmpty()
    private val about = TextView(context)
    private val chips = ClipsTopic.sorted.map { it to TextView(context) }
    private val send = button()
    private val keep = button()

    init {
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16f), 0, dp(8f))
        }
        column.addView(TextView(context).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f)
            setTextColor(getThemedColor(Theme.key_dialogTextBlack))
            typeface = AndroidUtilities.bold()
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 0f, 22f, 4f))
        column.addView(TextView(context).apply {
            text = formatString(R.string.NgramRecommendPick, Picks.MOST_TOPICS)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            setTextColor(getThemedColor(Theme.key_dialogTextGray3))
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 0f, 22f, 4f))
        about.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        about.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlueText4))
        about.visibility = View.GONE
        column.addView(about, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 0f, 22f, 4f))
        val flow = Flow(context)
        for ((topic, chip) in chips) {
            chip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            chip.gravity = Gravity.CENTER
            chip.setPadding(dp(13f), dp(8f), dp(13f), dp(8f))
            chip.setOnClickListener {
                touched = true
                if (!chosen.remove(topic)) {
                    if (chosen.size >= Picks.MOST_TOPICS) {
                        AndroidUtilities.shakeView(chip)
                        return@setOnClickListener
                    }
                    chosen.add(topic)
                }
                paint()
            }
            flow.addView(chip)
        }
        column.addView(ScrollView(context).apply { addView(flow, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { setMargins(dp(16f), dp(6f), dp(16f), dp(8f)) })
        send.text = second ?: getString(R.string.Done)
        send.setTextColor(getThemedColor(Theme.key_featuredStickers_buttonText))
        send.background = Theme.createSimpleSelectorRoundRectDrawable(dp(12f), getThemedColor(Theme.key_featuredStickers_addButton), getThemedColor(Theme.key_featuredStickers_addButtonPressed))
        send.setOnClickListener { finish(true) }
        column.addView(send, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16f, 0f, 16f, 4f))
        if (second != null) {
            keep.text = other ?: getString(R.string.NgramRecommendAdd)
            keep.setTextColor(getThemedColor(Theme.key_featuredStickers_addButton))
            keep.background = Theme.createSelectorDrawable(getThemedColor(Theme.key_listSelector), 2)
            keep.setOnClickListener { finish(false) }
            column.addView(keep, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 16f, 0f, 16f, 0f))
        }
        setCustomView(column)
        paint()
    }

    private fun button() = TextView(context).apply {
        gravity = Gravity.CENTER
        typeface = AndroidUtilities.bold()
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
    }

    private fun finish(now: Boolean) {
        if (chosen.isEmpty()) {
            AndroidUtilities.shakeView(about.takeIf { it.visibility == View.VISIBLE } ?: send)
            return
        }
        dismiss()
        done(chosen.toList(), now)
    }

    fun looking() = tell(getString(R.string.NgramRecommendLooking))

    /** What the posts of the channel have told. */
    fun propose(found: ChannelTopics.Found) {
        if (found.topics.isEmpty()) {
            tell(getString(R.string.NgramRecommendUnsure))
            return
        }
        tell(formatString(R.string.NgramRecommendSure, found.topics.joinToString(", ") { (topic, share) -> "${getString(topic.title)} $share%" }))
        if (touched) return
        chosen.clear()
        chosen.addAll(found.topics.map { it.first }.take(Picks.MOST_TOPICS))
        paint()
    }

    private fun tell(text: String) {
        about.text = text
        about.visibility = View.VISIBLE
    }

    private fun paint() {
        val accent = getThemedColor(Theme.key_featuredStickers_addButton)
        for ((topic, chip) in chips) {
            val place = chosen.indexOf(topic)
            chip.text = if (place < 0) getString(topic.title) else "${place + 1}. ${getString(topic.title)}"
            chip.typeface = if (place < 0) Typeface.DEFAULT else AndroidUtilities.bold()
            chip.setTextColor(if (place < 0) getThemedColor(Theme.key_dialogTextBlack) else getThemedColor(Theme.key_featuredStickers_buttonText))
            chip.background = Theme.createSimpleSelectorRoundRectDrawable(dp(17f), if (place < 0) Theme.multAlpha(getThemedColor(Theme.key_dialogTextBlack), .07f) else accent, Theme.multAlpha(accent, .3f))
            chip.isSelected = place >= 0
        }
        val alpha = if (chosen.isEmpty()) .5f else 1f
        send.alpha = alpha
        keep.alpha = alpha
    }

    override fun canDismissWithSwipe() = false

    /** Words in rows, as many in each as fit. */
    private class Flow(context: Context) : ViewGroup(context) {
        private fun place(width: Int, put: ((View, Int, Int) -> Unit)?): Int {
            val gap = dp(7f)
            var x = 0
            var y = 0
            var row = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (x > 0 && x + child.measuredWidth > width) {
                    x = 0
                    y += row + gap
                    row = 0
                }
                put?.invoke(child, x, y)
                x += child.measuredWidth + gap
                row = maxOf(row, child.measuredHeight)
            }
            return y + row
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED)
            setMeasuredDimension(width, place(width, null))
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val rtl = org.telegram.messenger.LocaleController.isRTL
            place(r - l) { child, x, y -> (if (rtl) r - l - x - child.measuredWidth else x).let { child.layout(it, y, it + child.measuredWidth, y + child.measuredHeight) } }
        }
    }
}
