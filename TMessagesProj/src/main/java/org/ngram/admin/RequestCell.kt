/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.content.Context
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BackupImageView
import org.telegram.ui.Components.LayoutHelper

/** A request as a card: what it is, about what, who has sent it, what is asked, and under it the two answers. */
internal class RequestCell(context: Context, private val provider: Theme.ResourcesProvider?) : LinearLayout(context) {
    val picture = BackupImageView(context)
    private val kind = text(13f, Theme.key_windowBackgroundWhiteBlueHeader).apply { typeface = AndroidUtilities.bold(); maxLines = 1 }
    private val date = text(13f, Theme.key_windowBackgroundWhiteGrayText2).apply { maxLines = 1 }
    private val title = text(16f, Theme.key_windowBackgroundWhiteBlackText).apply { typeface = AndroidUtilities.bold(); maxLines = 2 }
    private val rows = LinearLayout(context).apply { orientation = VERTICAL }
    private val head = LinearLayout(context)
    private val yes = button(true)
    private val no = button(false)
    private val more = ImageView(context).apply {
        setImageResource(R.drawable.ic_ab_other)
        scaleType = ImageView.ScaleType.CENTER
        setColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon, provider))
        background = Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, provider), Theme.RIPPLE_MASK_CIRCLE_20DP)
        contentDescription = getString(R.string.AccDescrMoreOptions)
    }

    init {
        orientation = VERTICAL
        setPadding(dp(16f), dp(12f), dp(10f), dp(10f))
        head.addView(picture, LayoutHelper.createLinear(48, 48, 0f, 2f, 12f, 0f))
        head.addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(LinearLayout(context).apply {
                addView(kind, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 0, 0, 8, 0))
                addView(date, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0f, 0f, 6f, 0f))
            }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
            addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 3f, 6f, 0f))
        }, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f))
        addView(head, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
        addView(rows, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 6f, 6f, 0f))
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(yes, LayoutHelper.createLinear(0, 38, 1f, 0, 0, 8, 0))
            addView(no, LayoutHelper.createLinear(0, 38, 1f, 0, 0, 2, 0))
            addView(more, LayoutHelper.createLinear(40, 40))
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 10f, 0f, 0f))
    }

    private fun text(size: Float, color: Int) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
        setTextColor(Theme.getColor(color, provider))
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun button(main: Boolean) = text(14f, if (main) Theme.key_featuredStickers_buttonText else Theme.key_text_RedRegular).apply {
        typeface = AndroidUtilities.bold()
        gravity = Gravity.CENTER
        maxLines = 1
        setPadding(dp(8f), 0, dp(8f), 0)
        val own = Theme.getColor(if (main) Theme.key_featuredStickers_addButton else Theme.key_text_RedRegular, provider)
        background = if (main) Theme.createSimpleSelectorRoundRectDrawable(dp(10f), own, Theme.getColor(Theme.key_featuredStickers_addButtonPressed, provider))
        else Theme.createSimpleSelectorRoundRectDrawable(dp(10f), Theme.multAlpha(own, .1f), Theme.multAlpha(own, .2f))
    }

    fun set(what: String, at: String, name: String, facts: List<Pair<String, String>>, accept: String, refuse: String) {
        kind.text = what
        date.text = at
        title.text = name
        rows.removeAllViews()
        for ((label, value) in facts) if (value.isNotBlank()) rows.addView(LinearLayout(context).apply {
            addView(text(14f, Theme.key_windowBackgroundWhiteGrayText2).apply { this.text = label; maxLines = 2 }, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, .32f, 0, 0, 10, 0))
            addView(text(14f, Theme.key_windowBackgroundWhiteBlackText).apply { this.text = value; maxLines = 6 }, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, .68f))
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 3f, 0f, 3f))
        yes.text = accept
        no.text = refuse
    }

    fun answers(open: () -> Unit, accept: () -> Unit, refuse: () -> Unit, other: () -> Unit) {
        head.setOnClickListener { open() }
        yes.setOnClickListener { accept() }
        no.setOnClickListener { refuse() }
        more.setOnClickListener { other() }
    }
}

/** The kinds of requests side by side, each with how many of them wait. */
internal class RequestTabs(context: Context, private val provider: Theme.ResourcesProvider?, private val chosen: (Request.Kind?) -> Unit) : HorizontalScrollView(context) {
    private val row = LinearLayout(context)

    init {
        isHorizontalScrollBarEnabled = false
        clipToPadding = false
        setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
        addView(row)
    }

    fun set(all: List<Request>, now: Request.Kind?) {
        row.removeAllViews()
        for (kind in listOf<Request.Kind?>(null) + Request.Kind.entries) {
            val count = if (kind == null) all.size else all.count { it.kind == kind }
            if (kind != null && count == 0 && kind != now) continue
            row.addView(TextView(context).apply {
                text = getString(kind?.title ?: R.string.NgramRequestsAll) + if (count > 0) " $count" else ""
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
                typeface = AndroidUtilities.bold()
                gravity = Gravity.CENTER
                isSelected = kind == now
                setPadding(dp(13f), 0, dp(13f), 0)
                val blue = Theme.getColor(Theme.key_featuredStickers_addButton, provider)
                setTextColor(if (kind == now) blue else Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2, provider))
                background = Theme.createSimpleSelectorRoundRectDrawable(dp(16f), if (kind == now) Theme.multAlpha(blue, .12f) else 0, Theme.multAlpha(blue, .15f))
                setOnClickListener { chosen(kind) }
            }, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 32, 0f, 0f, 4f, 0f))
        }
    }
}
