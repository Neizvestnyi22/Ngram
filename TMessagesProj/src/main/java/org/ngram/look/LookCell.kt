/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.ngram.admin.Board
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AnimatedEmojiDrawable
import org.telegram.ui.Components.LayoutHelper

/** The part of a profile that comes from Ngram: the song, what the author has given, what the owner says, and the wall. */
class LookCell(context: Context, private val provider: Theme.ResourcesProvider?) : LinearLayout(context) {
    private val song = SongView(context, provider)
    private val given = LinearLayout(context).apply { orientation = VERTICAL }
    private val own = LinearLayout(context).apply { orientation = VERTICAL }
    private val wall = WallRow(context, provider)
    private var shown = 0L

    /** Opens the wall, with a question when it was pressed. */
    var onWall: ((question: String?) -> Unit)? = null

    init {
        orientation = VERTICAL
        setPadding(0, dp(11f), 0, dp(11f))
        addView(song, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 0f, 0f, 6f))
        for (part in listOf(given, own)) addView(part, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 0f, 0f, 4f))
        addView(wall, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
    }

    fun set(dialog: Long) {
        val look = Looks.of(dialog)
        shown = dialog
        song.set(dialog)
        fun wall() { wall.visibility = if (wall.set(UserConfig.selectedAccount, dialog) { onWall?.invoke(it) }) View.VISIBLE else View.GONE }
        wall()
        if (Wall.isOpen(dialog)) Wall.load(UserConfig.selectedAccount, dialog, false) { if (it && shown == dialog) wall() }

        val prizes = LookFacts.prizes(dialog)
        fill(given, R.string.NgramShownGiven, LookFacts.given(dialog), look, prizes)
        fill(own, R.string.NgramShownOwn, LookFacts.own(dialog), look)
        val card = Palette.of(look?.get(Perk.CARD))
        background = if (card == null) null else GradientDrawable(GradientDrawable.Orientation.TL_BR, card.colors.map { Theme.multAlpha(it, .22f) }.toIntArray())
    }

    private fun fill(part: LinearLayout, title: Int, facts: List<LookFacts.Fact>, look: Look?, prizes: List<LookFacts.Prize> = emptyList()) {
        part.removeAllViews()
        part.visibility = if (facts.isEmpty() && prizes.isEmpty()) View.GONE else View.VISIBLE
        if (part.visibility == View.GONE) return
        part.addView(text(getString(title), 14f, Theme.key_windowBackgroundWhiteBlueHeader).apply { typeface = AndroidUtilities.bold() }, line(4f, 4f))
        for (prize in prizes.take(DETAILED)) part.addView(prize(prize), line(4f, 5f))
        rest(part, prizes.drop(DETAILED))
        for (fact in facts) part.addView(fact(fact, look), line(4f, 4f))
    }

    private fun line(top: Float, bottom: Float) = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21f, top, 21f, bottom)

    /** What it is stands on the left, what it says on the right. */
    private fun fact(fact: LookFacts.Fact, look: Look?) = LinearLayout(context).apply {
        addView(text(fact.label, 14f, Theme.key_windowBackgroundWhiteGrayText2).apply { maxLines = 3 }, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, .38f, 0, 1, 12, 0))
        val box = LinearLayout(context)
        if (fact.perk == Perk.TITLE) {
            val palette = Palette.of(look?.get(Perk.NAME)) ?: Palette.of(look?.get(Perk.CARD)) ?: Palette.OCEAN
            box.addView(text(fact.value, 13f, Theme.key_windowBackgroundWhiteBlackText).apply {
                typeface = AndroidUtilities.bold()
                maxLines = 2
                setTextColor(0xFFFFFFFF.toInt())
                setPadding(dp(10f), dp(2f), dp(10f), dp(3f))
                background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, palette.profile.let { intArrayOf(it.getBgColor1(true), it.getBgColor2(true)) }).apply { cornerRadius = dp(12f).toFloat() }
            }, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT))
        } else box.addView(text(fact.value, 15f, Theme.key_windowBackgroundWhiteBlackText).apply { maxLines = 4 }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
        addView(box, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, .62f))
    }

    private fun prize(prize: LookFacts.Prize) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        prize.icon()?.let { addView(picture(it, null), LayoutHelper.createLinear(38, 38, 0f, 0f, 12f, 0f)) }
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(text(prize.kind, 13f, Theme.key_windowBackgroundWhiteGrayText2).apply { maxLines = 1 })
            addView(text(prize.name, 15f, Theme.key_windowBackgroundWhiteBlackText).apply { typeface = AndroidUtilities.bold(); maxLines = 2 })
            if (prize.words.isNotEmpty()) addView(text(prize.words, 13f, Theme.key_windowBackgroundWhiteGrayText2).apply { maxLines = 2 })
        }, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f))
    }

    /** Those that have no line of their own are still seen, and named. */
    private fun rest(part: LinearLayout, prizes: List<LookFacts.Prize>) {
        if (prizes.isEmpty()) return
        val row = LinearLayout(context)
        for (prize in prizes) prize.icon()?.let { row.addView(picture(it, prize.name), LayoutHelper.createLinear(32, 32, 0f, 0f, 8f, 0f)) }
        part.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(dp(21f), 0, dp(21f), 0)
            addView(row)
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 34, 0f, 4f, 0f, 2f))
        part.addView(text(formatString(R.string.NgramShownMore, prizes.size, prizes.joinToString { it.name }), 13f, Theme.key_windowBackgroundWhiteGrayText2).apply { maxLines = 2 }, line(0f, 5f))
    }

    private fun text(words: CharSequence, size: Float, color: Int) = TextView(context).apply {
        text = words
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
        setTextColor(Theme.getColor(color, provider))
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun picture(icon: Drawable, name: String?) = ImageView(context).apply {
        setImageDrawable(icon)
        contentDescription = name
        if (icon is AnimatedEmojiDrawable) addOnAttachStateChangeListener(object : OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = icon.addView(v)
            override fun onViewDetachedFromWindow(v: View) = icon.removeView(v)
        })
    }

    companion object {
        private const val DETAILED = 3

        fun tags(text: String) = text.split(Regex("[\\s,;#]+")).filter { it.length > 1 }.distinct().take(12)

        @JvmStatic
        fun wanted(dialog: Long): Boolean {
            if (Board.badges(dialog).isNotEmpty() || Listening.of(dialog) != null) return true
            val look = Looks.of(dialog) ?: return false
            return look.medals.isNotEmpty() || SHOWN.any { look[it] != null }
        }

        private val SHOWN = LookSheet.FACTS + LookSheet.LINKS + listOf(Perk.TITLE, Perk.STATUS, Perk.QUOTE, Perk.LINKS, Perk.TAGS, Perk.ASK, Perk.DAY, Perk.ZONE, Perk.LEVEL, Perk.POINTS, Perk.THANKS, Perk.NUMBER, Perk.CHECKED, Perk.GUESTS)
    }
}
