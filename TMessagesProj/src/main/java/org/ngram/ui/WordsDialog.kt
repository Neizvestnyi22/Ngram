/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.ui

import android.text.InputType
import android.util.TypedValue
import android.widget.LinearLayout
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.EditTextBoldCursor
import org.telegram.ui.Components.LayoutHelper

/** Asks for words separated by commas. */
object WordsDialog {
    @JvmStatic
    fun show(fragment: BaseFragment, title: String, words: String, hintText: String = getString(R.string.NgramClipsWordsHint), save: (String) -> Unit) {
        val context = fragment.context ?: return
        val colors = fragment.resourceProvider
        val edit = EditTextBoldCursor(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17f)
            setText(words)
            setTextColor(Theme.getColor(Theme.key_dialogTextBlack, colors))
            setHintColor(Theme.getColor(Theme.key_groupcreate_hintText, colors))
            hint = hintText
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 6
            background = Theme.createEditTextDrawable(context, true)
            setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, colors))
            setPadding(0, dp(6f), 0, dp(8f))
        }
        val box = LinearLayout(context)
        box.addView(edit, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24f, 6f, 24f, 10f))
        val dialog = AlertDialog.Builder(context, colors)
            .setTitle(title)
            .setView(box)
            .setPositiveButton(getString(R.string.Done)) { _, _ -> save(edit.text.toString()) }
            .setNegativeButton(getString(R.string.Cancel), null)
            .create()
        dialog.setOnShowListener {
            edit.requestFocus()
            edit.setSelection(edit.length())
            AndroidUtilities.showKeyboard(edit)
        }
        fragment.showDialog(dialog) { AndroidUtilities.hideKeyboard(edit) }
    }
}
