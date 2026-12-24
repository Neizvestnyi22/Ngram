/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.ban

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.Spannable
import android.text.Spanned
import android.text.TextPaint
import android.text.style.ReplacementSpan
import org.json.JSONArray
import org.json.JSONObject
import org.ngram.core.NgramCore
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessageObject
import org.telegram.ui.ActionBar.Theme
import java.util.concurrent.ConcurrentHashMap

/** Words that the user does not want to read in a chat. Kept on the device, nobody else learns about them. */
object WordBan {

    /** [replacement] is null for a strip over the word; [until] is in seconds, 0 is forever. */
    class Ban(@JvmField val word: String, @JvmField val replacement: String?, @JvmField val similar: Boolean, @JvmField val until: Int)

    /** Stands over a banned word. The text of the message stays as it is. */
    class Span(@JvmField val ban: Ban) : ReplacementSpan() {
        override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
            if (fm != null) paint.getFontMetricsInt(fm)
            return Math.ceil(width(paint, text, start, end).toDouble()).toInt()
        }

        private fun width(paint: Paint, text: CharSequence, start: Int, end: Int) =
            if (ban.replacement != null) paint.measureText(ban.replacement) else paint.measureText(text, start, end)

        override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            if (ban.replacement != null) {
                canvas.drawText(ban.replacement, x, y.toFloat(), paint)
                return
            }
            val width = width(paint, text, start, end)
            val height = paint.textSize * .92f
            val center = y - paint.textSize * .34f
            strip.color = Theme.multAlpha(paint.color, .82f)
            canvas.save()
            canvas.rotate(if (ban.word.length % 2 == 0) -1.2f else 1.2f, x + width / 2f, center)
            canvas.drawRoundRect(x - dp(1f), center - height / 2f, x + width + dp(1f), center + height / 2f, dp(2.5f).toFloat(), dp(2.5f).toFloat(), strip)
            canvas.restore()
        }
    }

    private val strip = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val chats = ConcurrentHashMap<String, List<Ban>>()
    /** Messages whose words are shown until the app is closed. */
    private val shown = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var used = false

    private val preferences by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_word_bans", Context.MODE_PRIVATE) }

    private fun key(account: Int, dialog: Long) = "${account}_$dialog"
    private fun key(message: MessageObject) = "${message.currentAccount}_${message.dialogId}_${message.id}"

    @JvmStatic
    fun of(account: Int, dialog: Long): List<Ban> {
        val now = System.currentTimeMillis() / 1000
        return chats.getOrPut(key(account, dialog)) { read(key(account, dialog)) }.filter { it.until == 0 || it.until > now }
    }

    private fun read(key: String): List<Ban> {
        val saved = preferences.getString(key, null) ?: return emptyList()
        return try {
            val list = JSONArray(saved)
            List(list.length()) {
                val ban = list.getJSONObject(it)
                Ban(ban.getString("word"), if (ban.has("with")) ban.getString("with") else null, ban.optBoolean("similar", true), ban.optInt("until"))
            }
        } catch (e: Exception) {
            FileLog.e(e)
            emptyList()
        }
    }

    private fun save(account: Int, dialog: Long, bans: List<Ban>) {
        val key = key(account, dialog)
        chats[key] = bans
        val list = JSONArray()
        for (ban in bans) {
            list.put(JSONObject().put("word", ban.word).put("similar", ban.similar).put("until", ban.until).also { if (ban.replacement != null) it.put("with", ban.replacement) })
        }
        preferences.edit().apply { if (bans.isEmpty()) remove(key) else putString(key, list.toString()) }.apply()
    }

    @JvmStatic
    fun add(account: Int, dialog: Long, ban: Ban) = save(account, dialog, of(account, dialog).filterNot { it.word.equals(ban.word, true) } + ban)

    @JvmStatic
    fun remove(account: Int, dialog: Long, word: String) = save(account, dialog, of(account, dialog).filterNot { it.word.equals(word, true) })

    /** Covers the banned words of an incoming message. */
    @JvmStatic
    fun apply(message: MessageObject, text: CharSequence?) {
        if (text !is Spannable) return
        if (used) for (old in text.getSpans(0, text.length, Span::class.java)) text.removeSpan(old)
        if (message.isOutOwner || !Features.on(Feature.WORD_BAN)) return
        val bans = of(message.currentAccount, message.dialogId)
        if (bans.isEmpty() || isShown(message)) return
        val plain = text.toString()
        for (ban in bans) {
            val places = NgramCore.ban(plain, arrayOf(ban.word), ban.similar)
            for (i in 0 until places.size / 2) {
                val start = places[i * 2]
                val end = places[i * 2 + 1]
                if (end > text.length || text.getSpans(start, end, ReplacementSpan::class.java).isNotEmpty()) continue
                text.setSpan(Span(ban), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                used = true
            }
        }
    }

    /** The bans that a message falls under, each once. */
    @JvmStatic
    fun inMessage(message: MessageObject): List<Ban> {
        if (message.isOutOwner || !Features.on(Feature.WORD_BAN)) return emptyList()
        val text = (if (message.type == MessageObject.TYPE_TEXT) message.messageText else message.caption)?.toString() ?: return emptyList()
        return of(message.currentAccount, message.dialogId).filter { NgramCore.ban(text, arrayOf(it.word), it.similar).isNotEmpty() }
    }

    @JvmStatic
    fun isShown(message: MessageObject) = shown.isNotEmpty() && key(message) in shown

    @JvmStatic
    fun setShown(message: MessageObject, show: Boolean) {
        if (show) shown.add(key(message)) else shown.remove(key(message))
    }

    /** The word to ban of a selected text, or null when it is not one word. */
    @JvmStatic
    fun word(selected: CharSequence?): String? {
        val word = selected?.toString()?.trim { !it.isLetterOrDigit() } ?: return null
        return if (word.length in 2..40 && word.none { it.isWhitespace() }) word else null
    }
}
