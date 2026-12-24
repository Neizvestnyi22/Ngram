/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.core

import android.graphics.Bitmap
import org.telegram.messenger.FileLog

/** The Rust library `ngram-core`. Without it (an unusual processor) every call returns an empty result and the features switch off. */
object NgramCore {

    @JvmStatic
    val available: Boolean = try {
        System.loadLibrary("ngram_core")
        true
    } catch (e: Throwable) {
        FileLog.e(e)
        false
    }

    class Price(@JvmField val start: Int, @JvmField val end: Int, @JvmField val amount: Double, @JvmField val code: String)

    /** Banned places of [text] as start, end, start, end… */
    @JvmStatic
    fun ban(text: String, words: Array<String>, similar: Boolean): IntArray =
        if (!available || text.isEmpty() || words.isEmpty()) IntArray(0) else nativeBan(text, words, similar) ?: IntArray(0)

    @JvmStatic
    fun prices(text: String): List<Price> {
        // most messages have no digits: spare them the call
        if (!available || text.none { it in '0'..'9' }) return emptyList()
        val found = nativePrices(text)
        if (found.isNullOrEmpty()) return emptyList()
        return found.split('\n').map { line ->
            val (start, end, amount, code) = line.split(' ')
            Price(start.toInt(), end.toInt(), amount.toDouble(), code)
        }
    }

    /** Positions of the messages that answer [question], best first; the messages go from the oldest to the newest. */
    @JvmStatic
    fun answers(question: String, texts: Array<String>, from: LongArray, replyTo: IntArray, limit: Int): IntArray =
        if (!available || texts.isEmpty()) IntArray(0) else nativeAnswers(question, texts, from, replyTo, limit) ?: IntArray(0)

    /** Blurs [bitmap] in place. False: the bitmap does not suit, nothing has changed. */
    @JvmStatic
    fun blur(bitmap: Bitmap?, radius: Int): Boolean = bitmap != null && available && nativeBlur(bitmap, radius)

    /** Draws the chat background. False: the bitmap or the colours do not suit, nothing has changed. */
    @JvmStatic
    fun gradient(bitmap: Bitmap?, phase: Int, progress: Float, colors: IntArray): Boolean =
        bitmap != null && available && colors.size >= 4 && nativeGradient(bitmap, phase, progress, colors)

    /** A voice effect applied while the sound goes by. Not for use from two threads at once. */
    class Voice(effect: Int, rate: Int) {
        private var handle = if (available) nativeVoiceCreate(effect, rate) else 0L

        val ready get() = handle != 0L

        @Synchronized
        fun push(samples: ShortArray, count: Int): ShortArray =
            if (handle == 0L) samples.copyOf(count) else nativeVoicePush(handle, samples, count) ?: ShortArray(0)

        /** The end of the sound (echo, release beep). The object can not be used after it. */
        @Synchronized
        fun finish(): ShortArray {
            val last = handle
            handle = 0L
            return if (last == 0L) ShortArray(0) else nativeVoiceFinish(last) ?: ShortArray(0)
        }

        companion object {
            const val NONE = 0
            const val CHIPMUNK = 1
            const val ROBOT = 2
            const val ECHO = 3
            const val GIANT = 4
            const val WALKIE_TALKIE = 5
            const val CAVE = 6
        }
    }

    @JvmStatic private external fun nativeBan(text: String, words: Array<String>, similar: Boolean): IntArray?
    @JvmStatic private external fun nativePrices(text: String): String?
    @JvmStatic private external fun nativeAnswers(question: String, texts: Array<String>, from: LongArray, replyTo: IntArray, limit: Int): IntArray?
    @JvmStatic private external fun nativeBlur(bitmap: Bitmap, radius: Int): Boolean
    @JvmStatic private external fun nativeGradient(bitmap: Bitmap, phase: Int, progress: Float, colors: IntArray): Boolean
    @JvmStatic private external fun nativeVoiceCreate(effect: Int, rate: Int): Long
    @JvmStatic private external fun nativeVoicePush(handle: Long, samples: ShortArray, count: Int): ShortArray?
    @JvmStatic private external fun nativeVoiceFinish(handle: Long): ShortArray?
}
