/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.widget.NestedScrollView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.browser.Browser
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.EditTextBoldCursor
import org.telegram.ui.Components.LayoutHelper

class Field(val hint: String, val longest: Int, val needed: Boolean = true, val secret: Boolean = false, val lines: Int = 1, val number: Boolean = false)

/** A window with lines to fill in; it stays open until those that are needed are filled. */
fun BaseFragment.fields(title: String, text: String?, all: List<Field>, link: Pair<String, String>? = null, start: List<String?> = emptyList(), top: View? = null, done: (List<String>) -> Unit) {
    val activity = parentActivity ?: return
    val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    if (top != null) box.addView(top, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 3f, 0f, 3f, 0f))
    val views = all.mapIndexed { i, field ->
        EditTextBoldCursor(activity).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17f)
            setTextColor(Theme.getColor(Theme.key_dialogTextBlack))
            setHintTextColor(Theme.getColor(Theme.key_dialogTextHint))
            hint = field.hint
            background = null
            setLineColors(Theme.getColor(Theme.key_dialogInputField), Theme.getColor(Theme.key_dialogInputFieldActivated), Theme.getColor(Theme.key_text_RedBold))
            inputType = if (field.number) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT or when {
                field.secret -> InputType.TYPE_TEXT_VARIATION_PASSWORD
                field.lines > 1 -> InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                else -> InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            }
            maxLines = field.lines
            filters = arrayOf(InputFilter.LengthFilter(field.longest))
            if (field.secret) imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            setPadding(0, dp(8f), 0, dp(8f))
            start.getOrNull(i)?.let { setText(it) }
        }.also { box.addView(it, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24f, 6f, 24f, 0f)) }
    }
    val builder = AlertDialog.Builder(activity).setTitle(title).setView(ScrollView(activity).apply { addView(box) })
        .setPositiveButton(getString(R.string.OK), null).setNegativeButton(getString(R.string.Cancel), null)
    if (text != null) builder.setMessage(text)
    if (link != null) builder.setNeutralButton(link.first) { _, _ -> Browser.openUrl(activity, link.second) }
    val dialog = builder.create()
    showDialog(dialog)
    if (all.any { it.secret }) dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
        val empty = all.indices.firstOrNull { all[it].needed && views[it].text.isNullOrBlank() }
        if (empty != null) {
            AndroidUtilities.shakeView(views[empty])
        } else {
            dialog.dismiss()
            done(views.map { it.text.toString().trim() })
        }
    }
    AndroidUtilities.runOnUIThread({ views[0].requestFocus(); AndroidUtilities.showKeyboard(views[0]) }, 200)
}

fun BaseFragment.sure(title: String, text: String, button: String, yes: () -> Unit) {
    showDialog(
        AlertDialog.Builder(parentActivity ?: return).setTitle(title).setMessage(text).setPositiveButton(button) { _, _ -> yes() }
            .setNegativeButton(getString(R.string.Cancel), null).create()
    )
}

/** [names] stand in for the first texts where a choice has a name of its own. */
fun BaseFragment.menu(title: String, choices: List<Triple<Int, Int, () -> Unit>>, names: List<String> = emptyList()) = menu(title, names, listOf(choices))

/** A list of what can be done, from the bottom of the screen: within reach of a thumb, parted into [groups], what takes away in red. */
@JvmName("menuOf")
fun BaseFragment.menu(title: String, names: List<String>, groups: List<List<Triple<Int, Int, () -> Unit>>>) {
    val activity = parentActivity ?: return
    val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    val sheet = BottomSheet.Builder(activity, false, resourceProvider).setTitle(title, true).setCustomView(NestedScrollView(activity).apply { addView(box) }).create()
    var at = 0
    groups.filter { it.isNotEmpty() }.forEachIndexed { g, group ->
        if (g > 0) box.addView(View(activity).apply { setBackgroundColor(Theme.getColor(Theme.key_divider, resourceProvider)) }, LinearLayout.LayoutParams(-1, 1).apply { setMargins(0, dp(6f), 0, dp(6f)) })
        for ((text, icon, act) in group) {
            box.addView(BottomSheet.BottomSheetCell(activity, 0, resourceProvider).apply {
                setTextAndIcon(names.getOrNull(at++) ?: getString(text), icon)
                if (icon in RED) Theme.getColor(Theme.key_text_RedRegular, resourceProvider).let { setTextColor(it); setIconColor(it) }
                setOnClickListener { sheet.dismiss(); act() }
            }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48))
        }
    }
    box.setPadding(0, 0, 0, dp(8f))
    showDialog(sheet)
}

private val RED = setOf(R.drawable.msg_delete, R.drawable.msg_leave, R.drawable.msg_clear, R.drawable.msg_block)
