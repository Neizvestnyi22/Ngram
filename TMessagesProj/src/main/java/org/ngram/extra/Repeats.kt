/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R

/** The same words sent by one person again and again are shown once; the rest become a short mark that opens from the menu. */
object Repeats {
    private const val NEAR = 10 * 60
    private const val MOST = 600

    private class Seen(val id: Int, var date: Int)

    private val seen = object : LinkedHashMap<String, Seen>(64, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Seen>) = size > MOST
    }
    private val opened = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private fun name(message: MessageObject) = "${message.currentAccount}_${message.dialogId}_${message.id}"

    /** Groups only: in a private chat a person repeats for a reason. */
    @JvmStatic
    @Synchronized
    fun isRepeat(message: MessageObject): Boolean {
        if (message.messageOwner == null || message.dialogId >= 0 || message.isOut || message.id <= 0 || !Features.on(Feature.FOLD_REPEATS)) return false
        val from = message.fromChatId
        val plain = message.messageOwner.message.orEmpty().trim().lowercase()
        if (from == message.dialogId || plain.length < 3) return false
        val key = "${message.currentAccount}|${message.dialogId}|$from|$plain"
        val first = seen[key]
        val date = message.messageOwner.date
        if (first == null || first.id == message.id || kotlin.math.abs(first.date - date) > NEAR) {
            seen[key] = Seen(message.id, date)
            return false
        }
        first.date = date
        return true
    }

    @JvmStatic
    fun isOpened(message: MessageObject) = opened.isNotEmpty() && name(message) in opened

    @JvmStatic
    fun open(message: MessageObject) {
        opened.add(name(message))
        message.applyNewText()
    }

    @JvmStatic
    fun fold(message: MessageObject, text: CharSequence?): CharSequence? {
        if (text.isNullOrEmpty() || !isRepeat(message) || isOpened(message)) return text
        val words = "↻ " + getString(R.string.NgramRepeat)
        return SpannableString(words).apply { setSpan(StyleSpan(android.graphics.Typeface.ITALIC), 0, words.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }
}
