/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.sync

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.browser.Browser
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Stories.recorder.ButtonWithCounterView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Connects GitHub in three steps: a page that is already filled in, what to press on it, and one button that takes the
 * token from the clipboard. It stays open while the browser is in front, so it is shown with [show] and not by the fragment.
 */
class TokenSheet(
    fragment: BaseFragment,
    title: String,
    private val kind: Kind,
    /** Tries the token. Answers with what is wrong, or null. */
    private val connect: (String, (String?) -> Unit) -> Unit,
    private val byHand: () -> Unit,
) : BottomSheet(fragment.parentActivity, false, fragment.resourceProvider) {

    enum class Kind(val begins: String) {
        /** May only read and write the user's gists. */
        SYNC("ghp_"),
        /** May only change the files of the repository that is chosen on the page. */
        PANEL("github_pat_");

        fun page(repository: String): String {
            // GitHub does not take the same name twice
            val name = "Ngram " + SimpleDateFormat("dd.MM.yy HH:mm", Locale.US).format(Date())
            return when (this) {
                SYNC -> Uri.parse("https://github.com/settings/tokens/new").buildUpon()
                    .appendQueryParameter("scopes", "gist").appendQueryParameter("description", name)
                PANEL -> Uri.parse("https://github.com/settings/personal-access-tokens/new").buildUpon()
                    .appendQueryParameter("name", name).appendQueryParameter("description", "The panel of Ngram")
                    .appendQueryParameter("target_name", repository.substringBefore('/'))
                    .appendQueryParameter("expires_in", "90").appendQueryParameter("contents", "write")
            }.build().toString()
        }
    }

    private val wrong = text("", 14f, Theme.key_text_RedRegular)
    private val paste = ButtonWithCounterView(context, true, resourcesProvider)
    private var busy = false

    init {
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22f), dp(20f), dp(22f), dp(12f))
        }
        fun add(view: View, top: Float) = column.addView(view, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, top, 0f, 0f))
        add(text(title, 20f, Theme.key_dialogTextBlack).apply { typeface = AndroidUtilities.bold() }, 0f)
        add(text(getString(R.string.NgramTokenStep1), 15f, Theme.key_dialogTextBlack), 14f)
        val open = ButtonWithCounterView(context, true, resourcesProvider)
        open.setText(getString(R.string.NgramTokenOpen), false)
        open.setOnClickListener {
            wrong.visibility = View.GONE
            Browser.openUrlInSystemBrowser(context, kind.page(org.ngram.admin.Admin.REPO))
        }
        column.addView(open, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0f, 10f, 0f, 0f))
        add(text(getString(if (kind == Kind.PANEL) R.string.NgramTokenStep2Panel else R.string.NgramTokenStep2), 15f, Theme.key_dialogTextBlack), 18f)
        add(text(formatString(R.string.NgramTokenStep3, kind.begins), 15f, Theme.key_dialogTextBlack), 14f)
        paste.setText(getString(R.string.NgramTokenPaste), false)
        paste.setOnClickListener { take() }
        column.addView(paste, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0f, 10f, 0f, 0f))
        wrong.visibility = View.GONE
        add(wrong, 10f)
        add(text(getString(R.string.NgramTokenSafe), 13f, Theme.key_dialogTextGray3), 14f)
        val hand = text(getString(R.string.NgramTokenByHand), 15f, Theme.key_dialogTextBlue2).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12f), 0, dp(12f))
            background = Theme.getSelectorDrawable(false)
            setOnClickListener {
                dismiss()
                byHand()
            }
        }
        add(hand, 4f)
        setCustomView(ScrollView(context).apply { addView(column) })
    }

    private fun text(value: String, size: Float, color: Int) = TextView(context).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
        setTextColor(getThemedColor(color))
        setLineSpacing(dp(2f).toFloat(), 1f)
    }

    private fun take() {
        if (busy) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val copied = try {
            clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        } catch (e: Exception) {
            ""
        }
        val token = TOKEN.find(copied)?.value ?: return tell(getString(R.string.NgramTokenNone))
        if (!token.startsWith(kind.begins)) return tell(getString(R.string.NgramTokenOther))
        busy = true
        wrong.visibility = View.GONE
        paste.setLoading(true)
        connect(token) { problem ->
            busy = false
            paste.setLoading(false)
            if (problem != null) {
                tell(problem)
            } else {
                forget(clipboard)
                dismiss()
            }
        }
    }

    /** Nobody else needs the token now. */
    private fun forget(clipboard: ClipboardManager) = try {
        if (Build.VERSION.SDK_INT >= 28) clipboard.clearPrimaryClip() else clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
    } catch (e: Exception) {
        // some phones do not let the clipboard be cleared
    }

    private fun tell(problem: String) {
        wrong.text = problem
        wrong.visibility = View.VISIBLE
        AndroidUtilities.shakeView(wrong)
    }

    private companion object {
        val TOKEN = Regex("github_pat_[A-Za-z0-9_]{20,}|gh[a-z]_[A-Za-z0-9]{20,}")
    }
}
