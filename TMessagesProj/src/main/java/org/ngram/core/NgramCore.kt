/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.core

import android.graphics.Bitmap
import org.telegram.messenger.FileLog
import java.nio.ByteBuffer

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
        return amounts(nativePrices(text))
    }

    /** Measures ("8 miles", "72°F") and times with a zone ("3 PM EST"): these have "@" and the zone for a code and are minutes. */
    @JvmStatic
    fun measures(text: String): List<Price> {
        if (!available || text.none { it in '0'..'9' }) return emptyList()
        return amounts(nativeMeasures(text))
    }

    class Link(@JvmField val host: String, @JvmField val domain: String, @JvmField val signs: Int, @JvmField val like: String, @JvmField val clean: String)

    /** Where a web address leads, what is suspicious about it (see link.rs) and how it is without marks for following; null when it is not a web address. */
    fun link(address: String): Link? {
        val (host, domain, signs, like, clean) = (if (available) nativeLink(address) else null)?.split('\n')?.takeIf { it.size == 5 } ?: return null
        return Link(host, domain, signs.toInt(), like, clean)
    }

    class FontFile(@JvmField val family: String, @JvmField val weight: Int, @JvmField val italic: Boolean, @JvmField val cyrillic: Boolean, @JvmField val latin: Boolean)

    /** What a font file holds, or null when it is broken or is no font. Reads the file: not on the main thread. */
    fun font(path: String): FontFile? {
        val (family, weight, italic, cyrillic, latin) = (if (available) nativeFont(path) else null)?.split('|')?.takeIf { it.size == 5 } ?: return null
        return FontFile(family, weight.toInt(), italic == "true", cyrillic == "true", latin == "true")
    }

    private fun amounts(found: String?) = if (found.isNullOrEmpty()) emptyList() else found.split('\n').map { line ->
        val (start, end, amount, code) = line.split(' ')
        Price(start.toInt(), end.toInt(), amount.toDouble(), code)
    }

    /** Positions of the messages that answer [question], best first; the messages go from the oldest to the newest. */
    @JvmStatic
    fun answers(question: String, texts: Array<String>, from: LongArray, replyTo: IntArray, limit: Int): IntArray =
        if (!available || texts.isEmpty()) IntArray(0) else nativeAnswers(question, texts, from, replyTo, limit) ?: IntArray(0)

    /** `__id__`, `__name__` and the rest of a Python plugin. Null: the file needs the parser written in Python. */
    @JvmStatic
    fun pluginMetadata(path: String): HashMap<String, String>? {
        val flat = (if (available) nativePluginMetadata(path) else null) ?: return null
        val out = HashMap<String, String>()
        if (flat.isEmpty()) return out
        val parts = flat.split('\u0000')
        for (i in 0 until parts.size - 1 step 2) out[parts[i]] = parts[i + 1]
        return out
    }

    /** The best order of clips and then the reason of each, see clips.rs for the ten [numbers]. Null: no library, keep the order. */
    fun rankClips(numbers: FloatArray, channels: LongArray, topics: IntArray, weights: FloatArray, seed: Long, recent: LongArray): IntArray? =
        if (available) nativeRankClips(numbers, channels, topics, weights, seed, recent) else null

    /** From dislike to liking of a clip after [watched] ms of its [length], see taste.rs. */
    fun verdict(watched: Float, length: Float, usual: Float): Float = if (available) nativeVerdict(watched, length, usual) else 0f

    /** The part of a clip that the user watches as a rule, after one more of them. */
    fun usual(before: Float, watched: Float, length: Float): Float = if (available) nativeUsual(before, watched, length) else before

    /** Which topics to ask for, the best first. */
    fun topics(texts: Array<String>, titles: Array<String>): IntArray? = if (available) nativeTopics(texts, titles)?.takeIf { it.size == texts.size } else null

    /** How many numbers [about] gives for a post. */
    const val MOST_TOPICS = 3

    /** All the topics of the posts, [MOST_TOPICS] numbers for each: the main one first, then -1; -2 is an advertisement. */
    fun about(texts: Array<String>, titles: Array<String>): IntArray? = if (available) nativeAbout(texts, titles)?.takeIf { it.size == texts.size * MOST_TOPICS } else null

    /** What a channel is about by its name, by what it says of itself and by its [posts]: how sure it is in percent, then pairs of a topic and its share in percent. */
    fun channelTopics(title: String, description: String, posts: Array<String>): IntArray? = if (available) nativeChannelTopics(title, description, posts)?.takeIf { it.size % 2 == 1 } else null

    /** What a picture is about by the names of the things on it; -1: they do not tell. */
    fun seenTopic(names: Array<String>, sure: FloatArray): Int = if (available) nativeSeenTopic(names, sure) else -1

    /** What is said in a video is about; -1: not clear. */
    fun heardTopic(text: String): Int = if (available) nativeHeardTopic(text) else -1

    /** The parts of a sound (16 kHz, mono) worth recognising, at most [most] samples, and whether it is music, see hearing.rs. */
    class Heard(val voices: FloatArray, val music: Boolean)

    fun hear(sound: FloatArray, most: Int): Heard {
        val kind = IntArray(1)
        val voices = (if (available) nativeHear(sound, most, kind) else null) ?: if (sound.size <= most) sound else sound.copyOf(most)
        return Heard(voices, kind[0] == 1)
    }

    fun pickTopics(scores: FloatArray, tries: FloatArray, explore: Float, seed: Long): IntArray =
        (if (available) nativePickTopics(scores, tries, explore, seed) else null)?.takeIf { it.size == scores.size } ?: scores.indices.shuffled().toIntArray()

    /** The levels of the frequency bands of the last 2048 samples, see sound.rs. Returns the loudness; negative: count them in Java. */
    @JvmStatic
    fun bands(ring: FloatArray, start: Int, from: IntArray, to: IntArray, levels: FloatArray): Float =
        if (available) nativeBands(ring, start, from, to, levels) else -1f

    @JvmStatic
    fun autocorrelation(values: FloatArray, count: Int, lags: Int, out: FloatArray): Boolean =
        available && nativeAutocorrelation(values, count, lags, out)

    /** The wave of a voice message. Null: the C code takes over. */
    @JvmStatic
    fun waveform(samples: ShortArray, count: Int): ByteArray? = if (available) nativeWaveform(samples, count) else null

    /** Blurs [bitmap] in place. False: the bitmap does not suit, nothing has changed. */
    @JvmStatic
    fun blur(bitmap: Bitmap?, radius: Int): Boolean = bitmap != null && available && nativeBlur(bitmap, radius)

    /** Draws the chat background. False: the bitmap or the colours do not suit, nothing has changed. */
    @JvmStatic
    fun gradient(bitmap: Bitmap?, phase: Int, progress: Float, colors: IntArray): Boolean =
        bitmap != null && available && colors.size >= 4 && nativeGradient(bitmap, phase, progress, colors)

    // The rest of image.cpp. False or a negative number: the bitmap does not suit, nothing has changed, the C++ code takes over.

    @JvmStatic
    fun quickBlur(bitmap: Any?, radius: Int): Boolean = available && bitmap is Bitmap && nativeQuickBlur(bitmap, radius)

    @JvmStatic
    fun needsInvert(bitmap: Any?): Int = if (available && bitmap is Bitmap) nativeNeedsInvert(bitmap) else -1

    @JvmStatic
    fun dither(bitmap: Bitmap?, colors: IntArray?, x0: Int, y0: Int, x1: Int, y1: Int): Boolean =
        available && bitmap != null && colors != null && colors.size == 2 && nativeDither(bitmap, colors, x0, y0, x1, y1)

    @JvmStatic
    fun copy(from: Bitmap?, to: Bitmap?): Boolean = available && from != null && to != null && nativeCopy(from, to)

    @JvmStatic
    fun extractAlpha(from: Bitmap?, to: Bitmap?): Boolean = available && from != null && to != null && nativeExtractAlpha(from, to)

    @JvmStatic
    fun alphaInvert(from: Bitmap?, to: Bitmap?, intensity: Int): Boolean =
        available && from != null && to != null && nativeAlphaInvert(from, to, intensity)

    @JvmStatic
    fun multiply(from: Bitmap?, to: Bitmap?, factor: Float): Boolean = available && from != null && to != null && nativeMultiply(from, to, factor)

    @JvmStatic
    fun softLight(from: Bitmap?, to: Bitmap?, color: Int): Boolean = available && from != null && to != null && nativeSoftLight(from, to, color)

    @JvmStatic
    fun average(bitmap: Bitmap?, left: Int, top: Int, right: Int, bottom: Int): Long =
        if (available && bitmap != null) nativeAverage(bitmap, left, top, right, bottom) else -1

    @JvmStatic
    fun replyLine(bitmap: Bitmap?, first: Int, second: Int, third: Int, bar: Int, hasThird: Boolean): Boolean =
        available && bitmap != null && nativeReplyLine(bitmap, first, second, third, bar, hasThird)

    @JvmStatic
    fun qrBackdrop(bitmap: Bitmap?, ring: Bitmap?, cell: Float, count: Int, shapes: FloatArray?, colors: IntArray?, wave: FloatArray?): Boolean =
        available && bitmap != null && shapes != null && colors != null && nativeQrBackdrop(bitmap, ring, cell, count, shapes, colors, wave)

    @JvmStatic
    fun enhance(hsv: ByteBuffer?, width: Int, height: Int, out: ByteBuffer?): Boolean =
        available && hsv != null && out != null && nativeEnhance(hsv, width, height, out)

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

    /** Work on whole recordings, see studio.rs. Used by one thread at a time. */
    class Ear private constructor(private var handle: Long) {
        @Synchronized
        fun pass(samples: ShortArray): ShortArray = if (handle == 0L) EMPTY else nativePass(handle, samples, samples.size) ?: EMPTY

        /** For a meter: gain in thousandths, start and end in milliseconds, then [points] heights up to 255. */
        @Synchronized
        fun learnt(points: Int): IntArray? = if (handle == 0L) null else nativeLearnt(handle, points)

        /** The rest of the sound. The object can not be used after it. */
        @Synchronized
        fun last(): ShortArray {
            val now = handle
            handle = 0L
            return if (now == 0L) EMPTY else nativeLast(now) ?: EMPTY
        }

        companion object {
            private val EMPTY = ShortArray(0)
            fun meter(rate: Int, channels: Int) = Ear(if (available) nativeMeter(rate, channels) else 0L)
            fun level(rate: Int, channels: Int) = Ear(if (available) nativeLevel(rate, channels) else 0L)

            /** [wishes]: speed, half tones, bass, treble, room, around, gain. */
            fun studio(rate: Int, channels: Int, rateTo: Int, channelsTo: Int, wishes: FloatArray) = Ear(if (available) nativeStudio(rate, channels, rateTo, channelsTo, wishes) else 0L)
        }
    }

    /** Copies an mp3 or m4a with new tags; the sound is not touched. */
    fun tag(source: String, target: String, title: String, performer: String, words: String, cover: ByteArray): Boolean =
        available && nativeTag(arrayOf(source, target, title, performer, words), cover)

    /** Draws an effect over the dots of a picture, see fx.rs. */
    fun fx(dots: IntArray, width: Int, height: Int, kind: Int, strength: Float, seed: Int): Boolean = available && nativeFx(dots, width, height, kind, strength, seed)

    @JvmStatic private external fun nativeFx(dots: IntArray, width: Int, height: Int, kind: Int, strength: Float, seed: Int): Boolean
    @JvmStatic private external fun nativeMeter(rate: Int, channels: Int): Long
    @JvmStatic private external fun nativeLevel(rate: Int, channels: Int): Long
    @JvmStatic private external fun nativeStudio(rate: Int, channels: Int, rateTo: Int, channelsTo: Int, wishes: FloatArray): Long
    @JvmStatic private external fun nativePass(handle: Long, samples: ShortArray, count: Int): ShortArray?
    @JvmStatic private external fun nativeLearnt(handle: Long, count: Int): IntArray?
    @JvmStatic private external fun nativeLast(handle: Long): ShortArray?
    @JvmStatic private external fun nativeTag(texts: Array<String>, cover: ByteArray): Boolean

    @JvmStatic private external fun nativeBan(text: String, words: Array<String>, similar: Boolean): IntArray?
    @JvmStatic private external fun nativePrices(text: String): String?
    @JvmStatic private external fun nativeMeasures(text: String): String?
    @JvmStatic private external fun nativeFont(path: String): String?
    @JvmStatic private external fun nativeAnswers(question: String, texts: Array<String>, from: LongArray, replyTo: IntArray, limit: Int): IntArray?
    @JvmStatic private external fun nativeVerdict(watched: Float, length: Float, usual: Float): Float
    @JvmStatic private external fun nativeUsual(before: Float, watched: Float, length: Float): Float
    @JvmStatic private external fun nativeTopics(texts: Array<String>, titles: Array<String>): IntArray?
    @JvmStatic private external fun nativeAbout(texts: Array<String>, titles: Array<String>): IntArray?
    @JvmStatic private external fun nativeChannelTopics(title: String, description: String, posts: Array<String>): IntArray?
    @JvmStatic private external fun nativeHear(sound: FloatArray, most: Int, kind: IntArray): FloatArray?
    @JvmStatic private external fun nativeHeardTopic(text: String): Int
    @JvmStatic private external fun nativeSeenTopic(names: Array<String>, sure: FloatArray): Int
    @JvmStatic private external fun nativePickTopics(scores: FloatArray, tries: FloatArray, explore: Float, seed: Long): IntArray?
    @JvmStatic private external fun nativeRankClips(numbers: FloatArray, channels: LongArray, topics: IntArray, weights: FloatArray, seed: Long, recent: LongArray): IntArray?
    @JvmStatic private external fun nativeBands(ring: FloatArray, start: Int, from: IntArray, to: IntArray, levels: FloatArray): Float
    @JvmStatic private external fun nativeAutocorrelation(values: FloatArray, count: Int, lags: Int, out: FloatArray): Boolean
    @JvmStatic private external fun nativeWaveform(samples: ShortArray, count: Int): ByteArray?
    @JvmStatic private external fun nativePluginMetadata(path: String): String?
    @JvmStatic private external fun nativeBlur(bitmap: Bitmap, radius: Int): Boolean
    @JvmStatic private external fun nativeGradient(bitmap: Bitmap, phase: Int, progress: Float, colors: IntArray): Boolean
    @JvmStatic private external fun nativeQuickBlur(bitmap: Bitmap, radius: Int): Boolean
    @JvmStatic private external fun nativeNeedsInvert(bitmap: Bitmap): Int
    @JvmStatic private external fun nativeDither(bitmap: Bitmap, colors: IntArray, x0: Int, y0: Int, x1: Int, y1: Int): Boolean
    @JvmStatic private external fun nativeCopy(from: Bitmap, to: Bitmap): Boolean
    @JvmStatic private external fun nativeExtractAlpha(from: Bitmap, to: Bitmap): Boolean
    @JvmStatic private external fun nativeAlphaInvert(from: Bitmap, to: Bitmap, intensity: Int): Boolean
    @JvmStatic private external fun nativeMultiply(from: Bitmap, to: Bitmap, factor: Float): Boolean
    @JvmStatic private external fun nativeSoftLight(from: Bitmap, to: Bitmap, color: Int): Boolean
    @JvmStatic private external fun nativeAverage(bitmap: Bitmap, left: Int, top: Int, right: Int, bottom: Int): Long
    @JvmStatic private external fun nativeReplyLine(bitmap: Bitmap, first: Int, second: Int, third: Int, bar: Int, hasThird: Boolean): Boolean
    @JvmStatic private external fun nativeQrBackdrop(bitmap: Bitmap, ring: Bitmap?, cell: Float, count: Int, shapes: FloatArray, colors: IntArray, wave: FloatArray?): Boolean
    @JvmStatic private external fun nativeEnhance(hsv: ByteBuffer, width: Int, height: Int, out: ByteBuffer): Boolean
    @JvmStatic private external fun nativeLink(address: String): String?
    @JvmStatic private external fun nativeVoiceCreate(effect: Int, rate: Int): Long
    @JvmStatic private external fun nativeVoicePush(handle: Long, samples: ShortArray, count: Int): ShortArray?
    @JvmStatic private external fun nativeVoiceFinish(handle: Long): ShortArray?
}
