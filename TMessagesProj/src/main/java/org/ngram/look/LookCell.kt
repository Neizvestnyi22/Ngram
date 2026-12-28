/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.content.Context
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.ngram.admin.Board
import org.ngram.admin.ReadyBadge
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AnimatedEmojiDrawable
import org.telegram.ui.Components.LayoutHelper

/** The row in a profile: the title, the status, badges and medals side by side, and a few facts. */
class LookCell(context: Context, private val provider: Theme.ResourcesProvider?) : LinearLayout(context) {
    private val title = text(13f, Theme.key_windowBackgroundWhiteBlackText).apply {
        typeface = AndroidUtilities.bold()
        setPadding(dp(10f), dp(3f), dp(10f), dp(4f))
    }
    private val status = text(15f, Theme.key_windowBackgroundWhiteBlackText)
    private val facts = text(13f, Theme.key_windowBackgroundWhiteGrayText2)
    private val row = LinearLayout(context)
    private val scroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        clipToPadding = false
        setPadding(dp(18f), 0, dp(18f), 0)
        addView(row)
    }

    init {
        orientation = VERTICAL
        setPadding(0, dp(11f), 0, dp(11f))
        addView(title, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.START, 21, 0, 21, 6))
        addView(status, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21f, 0f, 21f, 4f))
        addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 38, 0f, 2f, 0f, 4f))
        addView(facts, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21f, 0f, 21f, 0f))
    }

    private fun text(size: Float, color: Int) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
        setTextColor(Theme.getColor(color, provider))
        maxLines = 3
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun TextView.put(words: CharSequence?) {
        text = words
        visibility = if (words.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    fun set(dialog: Long) {
        val look = Looks.of(dialog)
        title.put(look?.get(Perk.TITLE))
        val palette = Palette.of(look?.get(Perk.NAME)) ?: Palette.of(look?.get(Perk.CARD)) ?: Palette.OCEAN
        title.setTextColor(0xFFFFFFFF.toInt())
        title.background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, palette.profile.let { intArrayOf(it.getBgColor1(true), it.getBgColor2(true)) }).apply { cornerRadius = dp(12f).toFloat() }
        status.put(look?.get(Perk.STATUS))
        row.removeAllViews()
        for (badge in Board.badges(dialog)) picture(ReadyBadge.of(badge.emoji)?.drawable() ?: AnimatedEmojiDrawable.make(UserConfig.selectedAccount, AnimatedEmojiDrawable.CACHE_TYPE_MESSAGES, badge.emoji), badge.name)
        for (medal in look?.medals.orEmpty()) medal.drawable()?.let { picture(it, medal.name) }
        scroll.visibility = if (row.childCount == 0) View.GONE else View.VISIBLE
        facts.put(facts(look).joinToString("  ·  "))
        val card = Palette.of(look?.get(Perk.CARD))
        background = if (card == null) null else android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, card.colors.map { Theme.multAlpha(it, .22f) }.toIntArray())
    }

    private fun picture(icon: Drawable, name: String?) {
        val view = ImageView(context)
        view.setImageDrawable(icon)
        view.contentDescription = name
        if (icon is AnimatedEmojiDrawable) view.addOnAttachStateChangeListener(object : OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = icon.addView(v)
            override fun onViewDetachedFromWindow(v: View) = icon.removeView(v)
        })
        row.addView(view, LayoutHelper.createLinear(34, 34, 3f, 2f, 5f, 2f))
    }

    companion object {
        fun facts(look: Look?): List<String> = if (look == null) emptyList() else listOfNotNull(
            look[Perk.CHECKED]?.let { "✓ " + getString(R.string.NgramLookCheckedBy) },
            look[Perk.LEVEL]?.let { formatString(R.string.NgramLookLevelIs, it) },
            look[Perk.POINTS]?.let { formatString(R.string.NgramLookPointsIs, it) },
            look[Perk.THANKS]?.let { formatString(R.string.NgramLookThanksIs, it) },
            look[Perk.NUMBER]?.let { "№ $it" },
            look[Perk.DAY]?.let { Edits.words(Perk.DAY, it) }?.ifEmpty { null },
            look[Perk.ZONE]?.let { formatString(R.string.NgramLookZoneIs, Edits.clock(it)) },
            look[Perk.TAGS]?.let(::tags)?.joinToString(" ") { "#$it" }?.ifEmpty { null },
        )

        fun tags(text: String) = text.split(Regex("[\\s,;#]+")).filter { it.length > 1 }.distinct().take(12)

        /** One badge already stands next to the name; the words of all of them have a line of their own. */
        @JvmStatic
        fun wanted(dialog: Long): Boolean {
            if (Board.badges(dialog).size > 1) return true
            val look = Looks.of(dialog) ?: return false
            return look.medals.isNotEmpty() || SHOWN.any { look[it] != null }
        }

        private val SHOWN = listOf(Perk.TITLE, Perk.STATUS, Perk.QUOTE, Perk.LINKS, Perk.TAGS, Perk.ASK, Perk.DAY, Perk.ZONE, Perk.LEVEL, Perk.POINTS, Perk.THANKS, Perk.NUMBER, Perk.CHECKED, Perk.GUESTS)
    }
}
