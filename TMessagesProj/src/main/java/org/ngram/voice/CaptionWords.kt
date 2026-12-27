/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.voice

import android.os.SystemClock
import org.telegram.ui.Stories.recorder.StoryCaptions

/** The captions of a video in the language that was chosen for them. */
object CaptionWords {

    private val ready = object : LinkedHashMap<String, String>(64, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) = size > 400
    }
    private val asked = HashSet<String>()
    private var failedAt = 0L
    private var lookedAt = 0L
    private var toldAt = 0L
    private var failed = false

    /** The translated line, or null while there is none: then the caption stays as it is spoken. */
    @JvmStatic
    fun of(now: StoryCaptions.Segment): CharSequence? {
        val to = SpeechConfig.captions
        return if (to.isEmpty() || !CaptionPicker.translates()) null else ready["$to:${now.text}"]
    }

    /** The line of the moment [ms] and the next ones are translated before they are said. Called with every frame. */
    @JvmStatic
    fun ahead(segments: List<StoryCaptions.Segment>?, ms: Long) {
        val to = SpeechConfig.captions
        val time = SystemClock.elapsedRealtime()
        if (to.isEmpty() || segments == null || time - lookedAt < 200 || !CaptionPicker.translates()) return
        lookedAt = time
        val first = segments.indexOfFirst { it.end > ms }
        if (first >= 0) for (i in first until minOf(segments.size, first + 4)) ask(segments[i].text.toString(), to)
    }

    /** Whether the viewer is to be told that there is no translation: once in a while, not with every line. */
    @JvmStatic
    fun tells(): Boolean {
        if (!failed) return false
        failed = false
        val time = SystemClock.elapsedRealtime()
        if (toldAt != 0L && time - toldAt < 60_000) return false
        toldAt = time
        return true
    }

    private fun ask(text: String, to: String) {
        val key = "$to:$text"
        if (text.isBlank() || key in ready || asked.size > 6 || SystemClock.elapsedRealtime() - failedAt < 5_000 && failedAt != 0L || !asked.add(key)) return
        Words.translate(text, "auto", to) {
            asked.remove(key)
            // without a connection it is tried again in a while
            if (it != null) {
                ready[key] = it
            } else {
                failedAt = SystemClock.elapsedRealtime()
                failed = true
            }
        }
    }
}
