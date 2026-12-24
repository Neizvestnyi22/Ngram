/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.notes

import android.text.InputFilter
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.widget.EditText
import android.widget.FrameLayout
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.Emoji
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AlertsCreator
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.URLSpanReplacement
import java.text.SimpleDateFormat
import java.util.Date

/**
 * A note to a word and a capsule that opens at a chosen time. Both travel inside a link, after the #, which is never sent
 * to a server when the link is opened. Other apps show an ordinary link. A capsule is not encrypted: it is a game, not a safe.
 */
object NoteLink {

    private const val PAGE = "https://github.com/Neizvestnyi22/Ngram"
    private const val NOTE = "$PAGE#note="
    private const val CAPSULE = "$PAGE#capsule="
    private const val NOTE_LIMIT = 300
    private const val CAPSULE_LIMIT = 600

    @JvmStatic
    fun isOffered() = Features.on(Feature.NOTES)

    private fun pack(text: String) = Base64.encodeToString(text.toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    private fun unpack(text: String): String? = try {
        String(Base64.decode(text, Base64.URL_SAFE)).takeIf { it.isNotBlank() }
    } catch (e: IllegalArgumentException) {
        null
    }

    /** Shows what a link holds. Returns false for every other link. */
    @JvmStatic
    fun open(fragment: BaseFragment, url: String?, word: CharSequence?): Boolean {
        val context = fragment.context
        if (url == null || context == null || !isOffered()) return false
        if (url.startsWith(NOTE)) {
            val note = unpack(url.substring(NOTE.length)) ?: return false
            show(fragment, word ?: getString(R.string.NgramNote), note)
            return true
        }
        if (url.startsWith(CAPSULE)) {
            val parts = url.substring(CAPSULE.length).split('.')
            val opens = parts.getOrNull(0)?.toLongOrNull() ?: return false
            val text = parts.getOrNull(1)?.let(::unpack) ?: return false
            if (System.currentTimeMillis() / 1000 < opens) {
                show(fragment, getString(R.string.NgramCapsule), formatString(R.string.NgramCapsuleClosed, LocaleController.formatDateTime(opens, true)))
            } else {
                show(fragment, getString(R.string.NgramCapsuleOpen), text)
            }
            return true
        }
        return false
    }

    private fun show(fragment: BaseFragment, title: CharSequence, text: String) {
        val message = SpannableStringBuilder(text)
        MessageObject.addLinks(false, message)
        fragment.showDialog(
            AlertDialog.Builder(fragment.context, fragment.resourceProvider)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(getString(R.string.OK), null)
                .create()
        )
    }

    /** Asks for a note to the selected words and puts it on them. */
    @JvmStatic
    fun write(field: EditText, start: Int, end: Int, resources: Theme.ResourcesProvider?) {
        val text = field.text
        if (start < 0 || end > text.length || start >= end) return
        val old = text.getSpans(start, end, URLSpanReplacement::class.java).firstOrNull { it.url.startsWith(NOTE) }
        val input = EditText(field.context)
        input.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
        input.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resources))
        input.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, resources))
        input.hint = getString(R.string.NgramNoteHint)
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        input.maxLines = 6
        input.gravity = Gravity.TOP
        input.filters = arrayOf(InputFilter.LengthFilter(NOTE_LIMIT))
        input.background = Theme.createRoundRectDrawable(dp(12f), Theme.getColor(Theme.key_windowBackgroundGray, resources))
        input.setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
        old?.let { input.setText(unpack(it.url.substring(NOTE.length)) ?: "") }
        val box = FrameLayout(field.context)
        box.addView(input, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.TOP, 20f, 4f, 20f, 4f))
        val dialog = AlertDialog.Builder(field.context, resources)
            .setTitle(formatString(R.string.NgramNoteTo, text.subSequence(start, end).toString().take(30)))
            .setView(box)
            .setPositiveButton(getString(R.string.Done)) { _, _ ->
                if (end > field.text.length) return@setPositiveButton
                old?.let { field.text.removeSpan(it) }
                val note = input.text.toString().trim()
                if (note.isNotEmpty()) cover(field, start, end, NOTE + pack(note))
            }
            .setNegativeButton(getString(R.string.Cancel), null)
            .create()
        dialog.setOnShowListener {
            input.requestFocus()
            input.setSelection(input.text.length)
            AndroidUtilities.showKeyboard(input)
        }
        dialog.show()
    }

    /** Turns the selected text into a capsule. */
    @JvmStatic
    fun seal(field: EditText, start: Int, end: Int, resources: Theme.ResourcesProvider?) {
        if (start < 0 || end > field.text.length || start >= end) return
        val text = field.text.substring(start, end).trim()
        if (text.isEmpty()) return
        if (text.length > CAPSULE_LIMIT) {
            AlertDialog.Builder(field.context, resources)
                .setTitle(getString(R.string.NgramCapsule))
                .setMessage(formatString(R.string.NgramCapsuleLong, CAPSULE_LIMIT))
                .setPositiveButton(getString(R.string.OK), null)
                .show()
            return
        }
        val hour = System.currentTimeMillis() / 1000 + 3600
        AlertsCreator.createDatePickerDialog(field.context, getString(R.string.NgramCapsule), getString(R.string.NgramCapsuleSeal), hour) { _, date, _ ->
            if (end > field.text.length || date <= 0) return@createDatePickerDialog
            // The text stays in the chat, so the date is a full one: "today" would be wrong tomorrow.
            val day = SimpleDateFormat("d MMM yyyy, HH:mm", LocaleController.getInstance().currentLocale)
            val name = "🔒 " + formatString(R.string.NgramCapsuleUntil, day.format(Date(date * 1000L)))
            field.text.replace(start, end, name)
            cover(field, start, start + name.length, "$CAPSULE$date.${pack(text)}")
        }
    }

    private fun cover(field: EditText, start: Int, end: Int, url: String) =
        field.text.setSpan(URLSpanReplacement(url), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
}
