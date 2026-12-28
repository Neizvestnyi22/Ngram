/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.feed

import android.content.Context
import org.telegram.messenger.ApplicationLoader
import org.telegram.tgnet.TLRPC
import java.util.Collections

/** What the user does not want to see in the news and in the feed. Counted on the phone; ads are not touched. */
object PostFilter {

    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_posts", Context.MODE_PRIVATE) }

    /** Grows with every change: a list made with an older one is out of date. */
    @JvmStatic
    val version get() = changes + News.changes + org.ngram.guard.Guard.version

    @Volatile
    private var changes = 0

    @Volatile
    private var ready: Rules? = null

    /** Albums whose caption is refused: their other pictures have no text of their own. */
    private val albums: MutableSet<Long> = Collections.synchronizedSet(HashSet())

    private class Rules(val words: List<String>, val reposts: Boolean, val textOnly: Boolean) {
        val empty = words.isEmpty() && !reposts && !textOnly
    }

    private fun rules() = ready ?: Rules(words.map { it.lowercase() }, hideReposts, hideTextOnly).also { ready = it }

    private fun change(edit: android.content.SharedPreferences.Editor.() -> Unit) {
        store.edit().apply(edit).apply()
        ready = null
        albums.clear()
        changes++
    }

    var words: List<String>
        get() = store.getString("words", "")!!.split('\n').filter { it.isNotEmpty() }
        set(value) = change { putString("words", value.joinToString("\n")) }

    var hideReposts: Boolean
        get() = store.getBoolean("reposts", false)
        set(value) = change { putBoolean("reposts", value) }

    var hideTextOnly: Boolean
        get() = store.getBoolean("text_only", false)
        set(value) = change { putBoolean("text_only", value) }

    @JvmStatic
    fun hides(message: TLRPC.Message?): Boolean {
        if (message == null) return false
        if (org.ngram.guard.Guard.hides(org.telegram.messenger.UserConfig.selectedAccount, org.telegram.messenger.MessageObject.getDialogId(message))) return true
        val rules = rules()
        if (message.grouped_id != 0L && message.grouped_id in albums) return true
        val hidden = News.hides(message) || rules.reposts && message.fwd_from != null ||
            rules.textOnly && (message.media == null || message.media is TLRPC.TL_messageMediaEmpty || message.media is TLRPC.TL_messageMediaWebPage) ||
            !message.message.isNullOrEmpty() && rules.words.isNotEmpty() && message.message.lowercase().let { text -> rules.words.any { it in text } }
        if (hidden && message.grouped_id != 0L) albums.add(message.grouped_id)
        return hidden
    }

    /** The caption of an album may come after its pictures, so the whole page is looked through once more. */
    @JvmStatic
    fun clean(messages: MutableList<TLRPC.Message>) {
        messages.forEach { hides(it) }
        messages.removeAll { hides(it) }
    }
}
