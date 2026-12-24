/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.ban

import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController.formatPluralString
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.TextCheckCell
import org.telegram.ui.Cells.TextSettingsCell
import org.telegram.ui.Components.ItemOptions
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.ScaleStateListAnimator
import org.telegram.ui.Stories.recorder.ButtonWithCounterView

/** How a word is hidden in a chat, and for how long. */
class WordBanSheet(
    fragment: BaseFragment,
    private val dialog: Long,
    private val word: String,
    private val changed: Runnable
) : BottomSheet(fragment.context, true, fragment.resourceProvider) {

    private var replace = false
    private var similar = true
    private var days = 0

    private val preview = TextView(context)
    private val field = EditText(context)
    private val tabs = listOf(TextView(context), TextView(context))
    private val button = ButtonWithCounterView(context, resourcesProvider)

    init {
        val column = LinearLayout(context)
        column.orientation = LinearLayout.VERTICAL
        column.setPadding(0, dp(16f), 0, dp(8f))
        setTitle(getString(R.string.NgramBanTitle), true)

        preview.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 28f)
        preview.typeface = AndroidUtilities.bold()
        preview.gravity = Gravity.CENTER
        preview.setTextColor(getThemedColor(Theme.key_dialogTextBlack))
        column.addView(preview, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 56, 20f, 0f, 20f, 8f))

        val row = LinearLayout(context)
        row.background = Theme.createRoundRectDrawable(dp(18f), getThemedColor(Theme.key_windowBackgroundGray))
        tabs.forEachIndexed { index, tab ->
            tab.text = getString(if (index == 0) R.string.NgramBanStrip else R.string.NgramBanReplace)
            tab.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            tab.typeface = AndroidUtilities.bold()
            tab.gravity = Gravity.CENTER
            tab.setOnClickListener { choose(index == 1) }
            ScaleStateListAnimator.apply(tab, .03f, 1.2f)
            row.addView(tab, LayoutHelper.createLinear(0, 32, 1f, 0, 2, 2, 2, 2))
        }
        column.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36, 20f, 0f, 20f, 8f))

        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
        field.setTextColor(getThemedColor(Theme.key_dialogTextBlack))
        field.setHintTextColor(getThemedColor(Theme.key_dialogTextHint))
        field.hint = getString(R.string.NgramBanHint)
        field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        field.filters = arrayOf(InputFilter.LengthFilter(40))
        field.background = Theme.createRoundRectDrawable(dp(12f), getThemedColor(Theme.key_windowBackgroundGray))
        field.setPadding(dp(14f), 0, dp(14f), 0)
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = update()
        })
        column.addView(field, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 46, 20f, 0f, 20f, 8f))

        val like = TextCheckCell(context, resourcesProvider)
        like.setTextAndValueAndCheck(getString(R.string.NgramBanSimilar), getString(R.string.NgramBanSimilarInfo), true, true, true)
        like.background = Theme.getSelectorDrawable(false)
        like.setOnClickListener {
            similar = !similar
            like.isChecked = similar
        }
        column.addView(like, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))

        val time = TextSettingsCell(context, resourcesProvider)
        time.setTextAndValue(getString(R.string.NgramBanTime), name(days), false)
        time.background = Theme.getSelectorDrawable(false)
        time.setOnClickListener {
            val menu = ItemOptions.makeOptions(container, resourcesProvider, time)
            for (option in DAYS) {
                menu.addChecked(option == days, name(option)) {
                    days = option
                    time.setTextAndValue(getString(R.string.NgramBanTime), name(days), true, false)
                }
            }
            menu.setGravity(Gravity.RIGHT).show()
        }
        column.addView(time, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))

        button.setText(formatString(R.string.NgramBanDo, word), false)
        button.setOnClickListener { ban() }
        column.addView(button, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16f, 12f, 16f, 8f))

        setCustomView(column)
        choose(false)
    }

    private fun name(days: Int) = when (days) {
        0 -> getString(R.string.NgramBanForever)
        365 -> formatPluralString("Years", 1)
        30, 90, 180 -> formatPluralString("Months", days / 30)
        7 -> formatPluralString("Weeks", 1)
        else -> formatPluralString("Days", days)
    }

    private fun choose(replace: Boolean) {
        this.replace = replace
        tabs.forEachIndexed { index, tab ->
            val on = (index == 1) == replace
            tab.background = if (on) Theme.createRoundRectDrawable(dp(16f), getThemedColor(Theme.key_dialogBackground)) else null
            tab.setTextColor(getThemedColor(if (on) Theme.key_dialogTextBlack else Theme.key_dialogTextGray3))
        }
        field.visibility = if (replace) View.VISIBLE else View.GONE
        if (replace) {
            field.requestFocus()
            AndroidUtilities.showKeyboard(field)
        } else {
            AndroidUtilities.hideKeyboard(field)
        }
        update()
    }

    private fun update() {
        val with = field.text.toString().trim()
        if (replace) {
            preview.text = with.ifEmpty { word }
            preview.alpha = if (with.isEmpty()) .4f else 1f
        } else {
            preview.alpha = 1f
            preview.text = SpannableString(word).apply { setSpan(WordBan.Span(WordBan.Ban(word, null, true, 0)), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        }
        button.isEnabled = !replace || with.isNotEmpty()
    }

    private fun ban() {
        if (!button.isEnabled) return
        val until = if (days == 0) 0 else (System.currentTimeMillis() / 1000 + days * 86400L).toInt()
        WordBan.add(currentAccount, dialog, WordBan.Ban(word, if (replace) field.text.toString().trim() else null, similar, until))
        AndroidUtilities.hideKeyboard(field)
        dismiss()
        changed.run()
    }

    private companion object {
        val DAYS = intArrayOf(1, 7, 30, 90, 180, 365, 0)
    }
}
