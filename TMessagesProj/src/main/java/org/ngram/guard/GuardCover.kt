/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.guard

import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.LayoutHelper

/** Lies over a chat about which the author warns, until the user says that they want to see it. */
class GuardCover private constructor(private val screen: BaseFragment, private val dialog: Long, private val mark: Guard.Mark) : FrameLayout(screen.context) {
    private val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(28f), dp(48f), dp(28f), dp(32f))
    }

    init {
        isClickable = true
        setBackgroundColor(screen.getThemedColor(Theme.key_windowBackgroundWhite))
        // above whatever the chat adds later; without a shadow
        translationZ = dp(200f).toFloat()
        outlineProvider = null
        column.addView(ImageView(context).apply {
            setImageResource(R.drawable.msg_report)
            setColorFilter(screen.getThemedColor(Theme.key_text_RedRegular))
            contentDescription = null
        }, LayoutHelper.createLinear(64, 64, Gravity.CENTER_HORIZONTAL, 0, 0, 0, 16))
        words(mark.title, 21f, Theme.key_windowBackgroundWhiteBlackText, true)
        words(MessagesController.getInstance(screen.currentAccount).getUserOrChat(dialog)?.let { DialogObject.getName(it) }.orEmpty(), 16f, Theme.key_windowBackgroundWhiteGrayText)
        words(mark.words, 16f, Theme.key_windowBackgroundWhiteBlackText)
        if (mark.until > 0) words(formatString(R.string.NgramAdminUntil, org.ngram.admin.TermSheet.moment(mark.until)), 14f, Theme.key_windowBackgroundWhiteGrayText)
        words(getString(R.string.NgramGuardFrom), 14f, Theme.key_windowBackgroundWhiteGrayText)
        button(R.string.NgramGuardLeave, true) { screen.finishFragment() }
        button(R.string.NgramGuardOpen, false) {
            Guard.open(dialog, mark)
            (parent as? ViewGroup)?.removeView(this)
        }
        if (Reports.there) button(R.string.NgramGuardMistake, false) { GuardMenu.words(screen, dialog, Guard.Kind.MISTAKE) }
        addView(ScrollView(context).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(0, AndroidUtilities.statusBarHeight, 0, AndroidUtilities.navigationBarHeight)
            addView(FrameLayout(context).apply { addView(column, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER)) })
        }, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
    }

    private fun words(text: String, size: Float, color: Int, bold: Boolean = false) {
        if (text.isEmpty()) return
        column.addView(TextView(context).apply {
            this.text = text
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
            setTextColor(screen.getThemedColor(color))
            if (bold) typeface = AndroidUtilities.bold()
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 0f, 0f, 12f))
    }

    private fun button(name: Int, main: Boolean, action: () -> Unit) = column.addView(TextView(context).apply {
        text = getString(name)
        gravity = Gravity.CENTER
        typeface = AndroidUtilities.bold()
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
        setPadding(dp(16f), 0, dp(16f), 0)
        setTextColor(screen.getThemedColor(if (main) Theme.key_featuredStickers_buttonText else Theme.key_windowBackgroundWhiteBlueText))
        background = if (main) Theme.createSimpleSelectorRoundRectDrawable(dp(24f), screen.getThemedColor(Theme.key_featuredStickers_addButton), screen.getThemedColor(Theme.key_featuredStickers_addButtonPressed))
        else Theme.createSelectorDrawable(screen.getThemedColor(Theme.key_listSelector), Theme.RIPPLE_MASK_ALL)
        setOnClickListener { action() }
    }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0f, if (main) 12f else 4f, 0f, 0f))

    companion object {
        /** Each time a chat comes to the front: the warning may have come or gone since. */
        @JvmStatic
        fun update(screen: BaseFragment, container: ViewGroup?, dialog: Long) {
            if (container == null) return
            val old = (0 until container.childCount).firstNotNullOfOrNull { container.getChildAt(it) as? GuardCover }
            val mark = Guard.mark(dialog)?.takeIf { it.block && !Guard.opened(dialog, it) }
            if (old != null && mark != null && old.mark.at == mark.at) return
            if (old != null) container.removeView(old)
            if (mark == null) return
            AndroidUtilities.hideKeyboard(container)
            container.addView(GuardCover(screen, dialog, mark), LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        }

        /** A plain warning is told once, over the open chat. */
        @JvmStatic
        fun warn(screen: BaseFragment, dialog: Long) {
            val mark = Guard.mark(dialog)?.takeIf { !it.block && !Guard.opened(dialog, it) } ?: return
            val shown = screen.showDialog(
                AlertDialog.Builder(screen.parentActivity ?: return).setTitle(mark.title).setMessage(mark.words + "\n\n" + getString(R.string.NgramGuardFrom))
                    .setPositiveButton(getString(R.string.NgramGuardClear), null).setNegativeButton(getString(R.string.NgramGuardLeave)) { _, _ -> screen.finishFragment() }.create()
            )
            if (shown != null) Guard.open(dialog, mark)
        }
    }
}
