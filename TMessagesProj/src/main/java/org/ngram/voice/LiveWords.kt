/*
 * This is the source code of Ngram for Android, a fork of exteraGram.
 * It is licensed under GNU GPL v. 3 or later, see LICENSE.
 */
package org.ngram.voice

import android.os.SystemClock
import android.widget.Toast
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R

/**
 * The sentences of a call in the language that was chosen for them. A sentence is shown at once as it is spoken and gives
 * way to its translation, which follows while the sentence still grows. Nothing is sent anywhere: see [PhoneTranslator].
 * Everything happens on the main thread.
 */
class LiveWords(private val loading: Runnable, private val show: Show) {

    fun interface Show {
        /** Sentence [id] of [peer] reads [text]; [ended]: nothing more comes to it. */
        fun show(peer: Long, id: Long, text: String, ended: Boolean)
    }

    private class Line(val peer: Long, val id: Long) {
        var text = ""
        var ended = false
        /** What was sent to the translator last and what came back. */
        var asked = ""
        var words: String? = null
        var busy = false
        var at = 0L
        var later: Runnable? = null
    }

    private val lines = LinkedHashMap<Long, Line>()
    private var pausedUntil = 0L
    private var toldAt = 0L

    /** What everybody spoke last. */
    private val spoken = HashMap<Long, String>()
    private val to get() = if (CaptionPicker.inCalls()) SpeechConfig.calls else ""

    fun heard(peer: Long, id: Long, text: String, ended: Boolean) {
        val target = to
        if (target.isEmpty()) return show.show(peer, id, text, ended)
        val line = lines.getOrPut(id) { Line(peer, id) }
        line.text = text
        line.ended = ended
        // it has been heard anew, in another language
        if (text.isBlank()) line.words = null
        say(line)
        ask(line, target)
        while (lines.size > 40) lines.remove(lines.keys.first())
    }

    fun clear() {
        lines.values.forEach { it.later?.let(AndroidUtilities::cancelRunOnUIThread) }
        lines.clear()
        spoken.clear()
        PhoneTranslator.close()
    }

    /** A sentence that still waits for its translation must not disappear. */
    private fun say(line: Line) = show.show(line.peer, line.id, line.words ?: line.text, line.ended && !line.busy && (line.asked == line.text || line.text.isBlank() || paused))

    private val paused get() = SystemClock.elapsedRealtime() < pausedUntil

    private fun ask(line: Line, target: String) {
        line.later?.let(AndroidUtilities::cancelRunOnUIThread)
        line.later = null
        // the first words change too much
        if (line.busy || line.text.isBlank() || line.text == line.asked || !line.ended && line.text.length < 12 || paused) return
        val wait = if (line.ended) 0 else line.at + EVERY - SystemClock.elapsedRealtime()
        if (wait > 0) {
            line.later = Runnable { ask(line, target) }.also { AndroidUtilities.runOnUIThread(it, wait) }
            return
        }
        line.at = SystemClock.elapsedRealtime()
        line.asked = line.text
        line.busy = true
        PhoneTranslator.translate(line.text, spoken[line.peer], target, loading::run) { words, from ->
            line.busy = false
            // the call is over or another language has been chosen
            if (lines[line.id] !== line) return@translate
            if (from != null) spoken[line.peer] = from
            if (words != null) line.words = words else failed()
            say(line)
            if (to == target) ask(line, target)
        }
    }

    /** Without a connection the words stay as they are spoken, and it is tried again in a while. */
    private fun failed() {
        val now = SystemClock.elapsedRealtime()
        pausedUntil = now + 5_000
        if (toldAt != 0L && now - toldAt < 60_000) return
        toldAt = now
        Toast.makeText(ApplicationLoader.applicationContext, getString(R.string.NgramInterpreterNoTranslation), Toast.LENGTH_SHORT).show()
    }

    private companion object {
        /** How often a sentence that still grows is translated, in milliseconds. */
        const val EVERY = 900L
    }
}
