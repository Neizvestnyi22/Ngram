/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.ui

import android.content.Context
import android.widget.LinearLayout
import android.widget.ScrollView
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.RadioColorCell

/** A window where one thing of several is chosen; what is chosen now has a mark. */
object Pick {
    /** [selected] is the place of the present choice, -1 when it is none of these. [about] stands under each name in small letters. */
    fun one(
        context: Context?, resources: Theme.ResourcesProvider?, title: CharSequence, names: List<CharSequence>, selected: Int, about: List<CharSequence>? = null, message: CharSequence? = null, done: (Int) -> Unit,
    ): AlertDialog? {
        if (context == null) return null
        var window: AlertDialog? = null
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        names.forEachIndexed { i, name ->
            list.addView(RadioColorCell(context, resources).apply {
                setPadding(dp(4f), 0, dp(4f), 0)
                if (about == null) setTextAndValue(name, i == selected) else setTextAndText2AndValue(name, about[i], i == selected)
                background = Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, resources), Theme.RIPPLE_MASK_ALL)
                setOnClickListener {
                    window?.dismiss()
                    done(i)
                }
            })
        }
        // the window scrolls by itself; a long list opens where the present choice is
        if (selected > 6) list.post {
            (list.parent?.parent as? ScrollView)?.run { scrollTo(0, list.top + list.getChildAt(selected).top - height / 2) }
        }
        window = AlertDialog.Builder(context, resources).setTitle(title).setView(list).setNegativeButton(getString(R.string.Cancel), null).apply { message?.let(::setMessage) }.create()
        return window
    }
}
