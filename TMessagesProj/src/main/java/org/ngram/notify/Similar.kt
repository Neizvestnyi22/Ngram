/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.notify

import android.content.Context
import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.ScaleStateListAnimator
import org.telegram.ui.Stories.recorder.ButtonWithCounterView
import java.util.concurrent.ConcurrentHashMap

/** Posts of a muted channel that notify all the same: those with the chosen words. */
object Similar {

    private val preferences by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_similar", Context.MODE_PRIVATE) }
    private val cache = ConcurrentHashMap<String, List<String>>()

    private fun key(account: Int, dialog: Long) = "${account}_$dialog"

    fun words(account: Int, dialog: Long): List<String> = cache.getOrPut(key(account, dialog)) {
        preferences.getString(key(account, dialog), null)?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()
    }

    fun set(account: Int, dialog: Long, words: List<String>) {
        cache[key(account, dialog)] = words
        preferences.edit().apply { if (words.isEmpty()) remove(key(account, dialog)) else putString(key(account, dialog), words.joinToString("\n")) }.apply()
    }

    /** Called for every message that comes to a muted chat. */
    @JvmStatic
    fun passes(message: MessageObject?): Boolean {
        val owner = message?.messageOwner ?: return false
        if (!Features.on(Feature.UNMUTE_SIMILAR)) return false
        val words = words(message.currentAccount, message.dialogId)
        if (words.isEmpty()) return false
        val text = owner.message ?: return false
        return words.any { has(text, it) }
    }

    /** At the beginning of a word, so that "gram" does not find "program". */
    private fun has(text: String, word: String): Boolean {
        var from = 0
        while (true) {
            val at = text.indexOf(word, from, true)
            if (at < 0) return false
            if (at == 0 || !text[at - 1].isLetterOrDigit() || !word[0].isLetterOrDigit()) return true
            from = at + 1
        }
    }

    /** Names, tickers and tags go first, then the longest words. */
    fun suggest(text: String): List<String> {
        val words = Regex("[#$]?[\\p{L}\\p{N}][\\p{L}\\p{N}\\-]{2,}").findAll(text).map { it.value }.toList()
        val counts = words.groupingBy { it.lowercase() }.eachCount()
        return words.distinctBy { it.lowercase() }
            .filter { it.length >= 5 || it[0] == '#' || it[0] == '$' || it.count(Char::isUpperCase) >= 2 }
            .sortedByDescending {
                (if (it[0] == '#' || it[0] == '$') 40 else 0) + (if (it.count(Char::isUpperCase) >= 2) 20 else 0) +
                    (if (it[0].isUpperCase()) 8 else 0) + counts[it.lowercase()]!! * 5 + it.length.coerceAtMost(12)
            }
            .take(8)
    }

    class Sheet(private val fragment: BaseFragment, private val dialog: Long, text: String) : BottomSheet(fragment.context, true, fragment.resourceProvider) {
        private val chosen = LinkedHashSet(words(currentAccount, dialog))
        private val field = EditText(context)

        init {
            val column = LinearLayout(context)
            column.orientation = LinearLayout.VERTICAL
            column.setPadding(0, 0, 0, dp(8f))
            setTitle(getString(R.string.FtSimilarPosts), true)
            val info = TextView(context)
            info.text = getString(R.string.NgramSimilarInfo)
            info.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            info.setTextColor(getThemedColor(Theme.key_dialogTextGray3))
            column.addView(info, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 0f, 22f, 12f))
            val chips = Flow(context)
            for (word in chosen + suggest(text).filterNot { word -> chosen.any { it.equals(word, true) } }) chips.addView(chip(word))
            column.addView(chips, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 18f, 0f, 18f, 8f))
            field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
            field.setTextColor(getThemedColor(Theme.key_dialogTextBlack))
            field.setHintTextColor(getThemedColor(Theme.key_dialogTextHint))
            field.hint = getString(R.string.NgramSimilarHint)
            field.inputType = InputType.TYPE_CLASS_TEXT
            field.background = Theme.createRoundRectDrawable(dp(12f), getThemedColor(Theme.key_windowBackgroundGray))
            field.setPadding(dp(14f), 0, dp(14f), 0)
            column.addView(field, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 46, 20f, 4f, 20f, 8f))
            val button = ButtonWithCounterView(context, resourcesProvider)
            button.setText(getString(R.string.Save), false)
            button.setOnClickListener { save() }
            column.addView(button, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16f, 8f, 16f, 8f))
            setCustomView(column)
        }

        private fun chip(word: String) = TextView(context).apply {
            text = word
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            typeface = AndroidUtilities.bold()
            setPadding(dp(12f), dp(7f), dp(12f), dp(7f))
            fun paint() {
                val on = word in chosen
                background = Theme.createRoundRectDrawable(dp(16f), getThemedColor(if (on) Theme.key_featuredStickers_addButton else Theme.key_windowBackgroundGray))
                setTextColor(getThemedColor(if (on) Theme.key_featuredStickers_buttonText else Theme.key_dialogTextBlack))
            }
            paint()
            ScaleStateListAnimator.apply(this)
            setOnClickListener {
                if (!chosen.remove(word)) chosen.add(word)
                paint()
            }
        }

        private fun save() {
            field.text.split(',', '\n').map { it.trim() }.filter { it.length > 1 }.forEach { chosen.add(it) }
            set(currentAccount, dialog, chosen.toList())
            AndroidUtilities.hideKeyboard(field)
            dismiss()
            BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check, getString(if (chosen.isEmpty()) R.string.NgramSimilarOff else R.string.NgramSimilarOn)).show()
        }
    }

    /** Puts views in rows. */
    class Flow(context: Context) : android.view.ViewGroup(context) {
        private val gap = dp(6f)

        private inline fun walk(width: Int, place: (View, Int, Int) -> Unit): Int {
            var x = 0
            var y = 0
            var row = 0
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (x > 0 && x + child.measuredWidth > width) {
                    x = 0
                    y += row + gap
                    row = 0
                }
                place(child, x, y)
                x += child.measuredWidth + gap
                row = maxOf(row, child.measuredHeight)
            }
            return y + row
        }

        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val width = MeasureSpec.getSize(widthSpec)
            for (i in 0 until childCount) {
                getChildAt(i).measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            }
            setMeasuredDimension(width, walk(width) { _, _, _ -> })
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            walk(r - l) { child, x, y -> child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight) }
        }
    }
}
