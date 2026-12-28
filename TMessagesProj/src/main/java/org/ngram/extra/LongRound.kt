/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import org.telegram.messenger.Utilities
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.ceil

/** Telegram takes round videos up to a minute. A longer one is recorded in one go and leaves as several, one after another. */
object LongRound {
    private const val LONGEST_PART_US = 58_000_000L
    const val USUAL_MS = 60_000L
    val MINUTES = intArrayOf(2, 3, 5, 10)

    var minutes: Int
        get() = ExtraConfig.int("long_round", 5)
        set(value) = ExtraConfig.put("long_round", value)

    @JvmStatic
    fun longestMs(): Long = if (Features.on(Feature.LONG_ROUND)) minutes.coerceIn(1, 10) * 60_000L else USUAL_MS

    interface Done {
        /** The files with their lengths in milliseconds; the source alone if it could not be cut. */
        fun parts(files: List<File>, lengths: LongArray)
    }

    @JvmStatic
    fun cut(source: File, lengthMs: Long, done: Done) {
        Utilities.globalQueue.postRunnable {
            val parts = ArrayList<Pair<File, Long>>()
            try {
                cut(source, lengthMs * 1000, parts)
                source.delete()
            } catch (e: Throwable) {
                FileLog.e(e)
                parts.forEach { it.first.delete() }
                parts.clear()
                parts.add(source to lengthMs)
            }
            AndroidUtilities.runOnUIThread { done.parts(parts.map { it.first }, LongArray(parts.size) { parts[it].second }) }
        }
    }

    /** Nothing is encoded again: a part starts at a picture that stands on its own. */
    private fun cut(source: File, lengthUs: Long, out: ArrayList<Pair<File, Long>>) {
        // equal parts, so that no second-long tail is left
        val wanted = lengthUs / ceil(lengthUs / LONGEST_PART_US.toDouble()).toLong()
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(source.absolutePath)
            val formats = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
            val video = formats.indexOfFirst { it.getString(MediaFormat.KEY_MIME)!!.startsWith("video/") }
            require(video >= 0)
            var size = 1 shl 20
            for (i in formats.indices) {
                extractor.selectTrack(i)
                if (formats[i].containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) size = maxOf(size, formats[i].getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
            }
            val buffer = ByteBuffer.allocateDirect(size)
            val info = MediaCodec.BufferInfo()
            val tracks = IntArray(formats.size)
            val written = LongArray(formats.size)
            var start = 0L
            var newest = 0L

            fun close() {
                val open = muxer ?: return
                muxer = null
                open.stop()
                open.release()
                out[out.size - 1] = out.last().first to (newest - start) / 1000
            }

            while (true) {
                val track = extractor.sampleTrackIndex
                if (track < 0) break
                val time = extractor.sampleTime
                val key = extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                if (muxer == null || track == video && key && time - start >= wanted && lengthUs - time > 1_000_000) {
                    if (muxer == null && track != video) { // sound before the first picture
                        extractor.advance()
                        continue
                    }
                    close()
                    val file = File(source.parentFile, source.nameWithoutExtension + "_" + (out.size + 1) + ".mp4")
                    out.add(file to 0L)
                    muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { next ->
                        formats.forEachIndexed { i, format -> tracks[i] = next.addTrack(format) }
                        next.start()
                    }
                    start = time
                    written.fill(-1)
                }
                buffer.clear()
                val length = extractor.readSampleData(buffer, 0)
                // the sound runs a little ahead of the pictures; times in a track may only grow
                val at = time - start
                if (length > 0 && at >= 0 && at > written[track]) {
                    info.set(0, length, at, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    muxer!!.writeSampleData(tracks[track], buffer, info)
                    written[track] = at
                    newest = maxOf(newest, time)
                }
                extractor.advance()
            }
            close()
            require(out.isNotEmpty())
        } finally {
            try {
                muxer?.release()
            } catch (ignore: Exception) {
            }
            extractor.release()
        }
    }
}
