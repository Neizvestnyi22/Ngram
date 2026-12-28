/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.fonts

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.INavigationLayout
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Stories.recorder.ButtonWithCounterView

/** One font: how a chat looks in it, and the button that puts it on. */
class FontSheet(private val fragment: BaseFragment, private val font: Fonts.Font) : BottomSheet(fragment.context, false, fragment.resourceProvider) {

    private val samples = ArrayList<TextView>()
    private val button = ButtonWithCounterView(context, true, resourcesProvider)
    private var busy = false
    private var alphabet: TextView? = null

    init {
        val native = font.cyrillic && LocaleController.getInstance().currentLocale.language in FontsActivity.CYRILLIC
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(20f), 0, dp(12f))
        }
        val big = text(font.title, 28f, Theme.key_dialogTextBlack)
        big.gravity = Gravity.CENTER
        samples.add(big)
        column.addView(big, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 0f, 22f, 12f))
        val hello = if (native) getString(R.string.NgramFontsSample) else FontsActivity.SAMPLE
        val answer = if (native) getString(R.string.NgramFontsAnswer) else "Great! See you at 18:30, bring 2 tickets."
        column.addView(bubble(hello, false), LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT, 18, 0, 60, 6))
        column.addView(bubble(answer, true), LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.RIGHT, 60, 0, 18, 14))
        val letters = text((if (font.cyrillic) "АБВГДЕЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯ\nабвгдеёжзийклмнопрстуфхцчшщъыьэюя\n" else "") + "ABCDEFGHIJKLMNOPQRSTUVWXYZ\nabcdefghijklmnopqrstuvwxyz\n0123456789 ₽₴\$€ !?&@№%", 16f, Theme.key_dialogTextGray3)
        letters.gravity = Gravity.CENTER
        samples.add(letters)
        alphabet = letters
        column.addView(letters, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 18f, 0f, 18f, 12f))
        if (!font.cyrillic) column.addView(text(getString(R.string.NgramFontsNoCyrillicInfo), 13f, Theme.key_dialogTextGray3).apply { gravity = Gravity.CENTER },
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 28f, 0f, 28f, 12f))
        column.addView(text(if (font.own) getString(R.string.NgramFontsOwnInfo) else getString(R.string.NgramFontsFrom), 13f, Theme.key_dialogTextGray3).apply { gravity = Gravity.CENTER },
            LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 28f, 0f, 28f, 14f))
        val chosen = font.id == Fonts.current
        button.setText(getString(if (chosen) R.string.NgramFontsReset else R.string.NgramFontsUse), false)
        button.setOnClickListener { if (chosen) finish(null) else use() }
        column.addView(button, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16f, 0f, 16f, 0f))
        val under = LinearLayout(context).apply { gravity = Gravity.CENTER }
        fun small(title: String, red: Boolean, click: () -> Unit) = under.addView(text(title, 14f, if (red) Theme.key_text_RedBold else Theme.key_dialogTextBlue2).apply {
            typeface = AndroidUtilities.bold()
            gravity = Gravity.CENTER
            setPadding(dp(14f), 0, dp(14f), 0)
            background = Theme.createSelectorDrawable(getThemedColor(Theme.key_listSelector), Theme.RIPPLE_MASK_ALL)
            setOnClickListener {
                dismiss()
                click()
            }
        }, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 44))
        val shop = fragment as? FontsActivity
        if (shop != null && !font.own) small(getString(if (font.id in Fonts.favourites) R.string.NgramFontsUnlike else R.string.NgramFontsLike), false) { shop.favourite(font) }
        if (font.installed) small(getString(R.string.Delete), true) {
            Fonts.remove(font)
            if (chosen) apply(null) else shop?.changed()
        }
        if (under.childCount > 0) column.addView(under, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 6f, 0f, 0f))
        setCustomView(NestedScrollView(context).apply { addView(column) })

        // one small file for everything that is written here
        val all = samples.joinToString("") { it.text }
        for (sample in samples) sample.alpha = .3f
        Fonts.look(font, all) { face ->
            for (sample in samples) {
                if (face != null) sample.typeface = face
                if (sample === alphabet) fit(sample)
                sample.animate().alpha(1f).setDuration(150).start()
            }
            if (face == null) button.setSubText(getString(R.string.NgramFontsOffline), true)
        }
    }

    /** A wide font gets smaller letters, so that no line of the alphabet breaks. */
    private fun fit(sample: TextView) {
        val room = sample.width - sample.paddingLeft - sample.paddingRight
        val wide = sample.text.lines().maxOf { sample.paint.measureText(it) }
        if (room > 0 && wide > room) sample.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, sample.textSize * room / wide * .99f)
    }

    private fun text(words: String, size: Float, color: Int) = TextView(context).apply {
        text = words
        textSize = size
        typeface = Typeface.DEFAULT
        setTextColor(getThemedColor(color))
    }

    private fun bubble(words: String, mine: Boolean): View = text(words, 16f, if (mine) Theme.key_chat_messageTextOut else Theme.key_chat_messageTextIn).apply {
        setPadding(dp(13f), dp(8f), dp(13f), dp(8f))
        // the usual colour of someone else's bubble is that of the sheet
        background = Theme.createRoundRectDrawable(dp(16f), if (mine) getThemedColor(Theme.key_chat_outBubble) else Theme.multAlpha(getThemedColor(Theme.key_dialogTextBlack), .07f))
        samples.add(this)
    }

    private fun use() {
        if (busy) return
        if (font.installed) return finish(font)
        busy = true
        button.setLoading(true)
        Fonts.install(font, {}) { well ->
            busy = false
            button.setLoading(false)
            if (well) {
                if (isShowing) finish(font) else (fragment as? FontsActivity)?.changed()
            } else BulletinFactory.of(topBulletinContainer, resourcesProvider).createErrorBulletin(getString(R.string.NgramFontsOffline)).show()
        }
    }

    private fun finish(chosen: Fonts.Font?) {
        dismiss()
        // the screens are rebuilt when the sheet is gone
        AndroidUtilities.runOnUIThread({ apply(chosen) }, 260)
    }

    private fun apply(chosen: Fonts.Font?) {
        if (fragment is FontsActivity) return fragment.choose(chosen)
        Fonts.use(chosen)
        Theme.createCommonMessageResources()
        fragment.parentLayout?.rebuildFragments(INavigationLayout.REBUILD_FLAG_REBUILD_LAST)
    }
}
