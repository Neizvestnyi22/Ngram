/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import org.ngram.core.NgramCore
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AccountInstance
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLoader
import org.telegram.messenger.SendMessagesHelper
import org.telegram.messenger.SharedConfig
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ChatActivity
import org.telegram.utils.recorder.audio.VoiceFileWriter
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Work on the sound of any file the phone can play: the sound itself is changed in Rust, here it is only taken out and put in. */
object Sound {
    class Wish(
        var from: Long = 0, var to: Long = 0, var speed: Float = 1f, var pitch: Int = 0, var bass: Int = 0, var treble: Int = 0,
        var room: Int = 0, var around: Boolean = false, var even: Boolean = false,
    ) {
        val plain get() = speed == 1f && pitch == 0 && bass == 0 && treble == 0 && room == 0 && !around && !even
    }

    class Learnt(val gain: Float, val from: Long, val to: Long, val wave: IntArray, val length: Long)
    class About(val title: String, val performer: String, val cover: ByteArray, val video: Boolean, val length: Long)

    class Stopped : Exception()

    fun about(source: File): About {
        val it = MediaMetadataRetriever()
        try {
            it.setDataSource(source.path)
            return About(
                it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty(), it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty(),
                it.embeddedPicture ?: ByteArray(0), it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes",
                it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0,
            )
        } finally {
            it.release()
        }
    }

    fun learn(source: File, points: Int, going: () -> Boolean): Learnt {
        var meter: NgramCore.Ear? = null
        var last = 0L
        try {
            decode(source, 0, 0, { rate, channels -> meter = NgramCore.Ear.meter(rate, channels) }) { samples, ms ->
                if (!going()) throw Stopped()
                last = ms
                meter?.pass(samples)
            }
            val all = meter?.learnt(points)?.takeIf { it.size > 3 } ?: throw IOException("No sound")
            return Learnt(all[0] / 1000f, all[1].toLong(), all[2].toLong(), all.copyOfRange(3, all.size), last)
        } finally {
            meter?.last()
        }
    }

    /** [sink] gets the samples of all channels in turn and the moment in milliseconds where they stand. */
    private inline fun decode(source: File, from: Long, to: Long, format: (Int, Int) -> Unit, sink: (ShortArray, Long) -> Unit) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(source.path)
            val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: throw IOException("No sound")
            extractor.selectTrack(track)
            val given = extractor.getTrackFormat(track)
            if (from > 0) extractor.seekTo(from * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            codec = MediaCodec.createDecoderByType(given.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(given, null, null, 0)
            codec.start()
            var rate = given.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = given.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            var told = false
            var fed = false
            var done = false
            val info = MediaCodec.BufferInfo()
            while (!done) {
                if (!fed) {
                    val input = codec.dequeueInputBuffer(10_000)
                    if (input >= 0) {
                        val size = extractor.readSampleData(codec.getInputBuffer(input)!!, 0)
                        if (size < 0 || (to > 0 && extractor.sampleTime > to * 1000)) {
                            codec.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            fed = true
                        } else {
                            codec.queueInputBuffer(input, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val output = codec.dequeueOutputBuffer(info, 10_000)
                if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (!told) {
                        rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                    }
                } else if (output >= 0) {
                    if (info.size > 0) {
                        if (!told) {
                            format(rate, channels)
                            told = true
                        }
                        val data = codec.getOutputBuffer(output)!!.order(ByteOrder.nativeOrder())
                        data.position(info.offset).limit(info.offset + info.size)
                        val shorts = data.asShortBuffer()
                        val at = info.presentationTimeUs / 1000
                        // a piece may begin before the wanted moment or end after it
                        val skip = if (at < from) ((from - at) * rate / 1000 * channels).coerceAtMost(shorts.remaining().toLong()).toInt() else 0
                        val keep = if (to > 0) ((to - at).coerceAtLeast(0) * rate / 1000 * channels).coerceAtMost(shorts.remaining().toLong()).toInt() else shorts.remaining()
                        if (keep > skip) {
                            shorts.position(skip)
                            sink(ShortArray(keep - skip).also { shorts.get(it) }, at)
                        }
                    }
                    codec.releaseOutputBuffer(output, false)
                    done = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                }
            }
        } finally {
            try {
                codec?.stop()
            } catch (e: IllegalStateException) {
                FileLog.e(e)
            }
            codec?.release()
            extractor.release()
        }
    }

    /** Gives the length in seconds. [progress] gets hundredths and may stop the work by throwing. */
    private fun through(source: File, wish: Wish, gain: Float, rateTo: Int, channelsTo: Int, progress: (Int) -> Unit, sink: (ShortArray) -> Unit): Double {
        var studio: NgramCore.Ear? = null
        var count = 0L
        val length = (wish.to - wish.from).coerceAtLeast(1)
        try {
            decode(source, wish.from, wish.to, { rate, channels ->
                studio = NgramCore.Ear.studio(rate, channels, rateTo, channelsTo, floatArrayOf(wish.speed, wish.pitch.toFloat(), wish.bass.toFloat(), wish.treble.toFloat(), wish.room / 100f, if (wish.around) 1f else 0f, if (wish.even) gain else 1f))
            }) { samples, at ->
                progress(((at - wish.from) * 100 / length).toInt().coerceIn(0, 99))
                val out = studio!!.pass(samples)
                count += out.size
                sink(out)
            }
        } finally {
            val tail = studio?.last()
            if (tail != null && count > 0) {
                count += tail.size
                sink(tail)
            }
        }
        if (count == 0L) throw IOException("No sound")
        return count.toDouble() / channelsTo / rateTo
    }

    fun voice(source: File, target: File, wish: Wish, gain: Float, progress: (Int) -> Unit): Double = VoiceFileWriter(target).use { writer ->
        through(source, wish, gain, VoiceFileWriter.SAMPLE_RATE, 1, progress, writer::write).also { writer.finish() }
    }

    fun music(source: File, target: File, wish: Wish, gain: Float, progress: (Int) -> Unit): Double {
        val rate = 44100
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val muxer = MediaMuxer(target.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        var given = 0L
        val info = MediaCodec.BufferInfo()
        fun drain(end: Boolean) {
            while (true) {
                val at = encoder.dequeueOutputBuffer(info, if (end) 10_000 else 0)
                if (at == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(encoder.outputFormat)
                    muxer.start()
                } else if (at >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) muxer.writeSampleData(track, encoder.getOutputBuffer(at)!!, info)
                    encoder.releaseOutputBuffer(at, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                } else if (!end) return
            }
        }
        try {
            encoder.configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 2).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            val seconds = through(source, wish, gain, rate, 2, progress) { samples ->
                var from = 0
                while (from < samples.size) {
                    drain(false)
                    val at = encoder.dequeueInputBuffer(10_000)
                    if (at < 0) continue
                    val into = encoder.getInputBuffer(at)!!.order(ByteOrder.nativeOrder())
                    into.clear()
                    val part = minOf(samples.size - from, into.remaining() / 2 and 1.inv())
                    into.asShortBuffer().put(samples, from, part)
                    encoder.queueInputBuffer(at, 0, part * 2, given / 2 * 1_000_000 / rate, 0)
                    given += part
                    from += part
                }
            }
            while (true) {
                val at = encoder.dequeueInputBuffer(10_000)
                if (at >= 0) {
                    encoder.queueInputBuffer(at, 0, 0, given / 2 * 1_000_000 / rate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    break
                }
                drain(false)
            }
            drain(true)
            muxer.stop()
            return seconds
        } finally {
            try {
                encoder.stop()
            } catch (e: IllegalStateException) {
                FileLog.e(e)
            }
            encoder.release()
            try {
                muxer.release()
            } catch (e: IllegalStateException) {
                FileLog.e(e)
            }
        }
    }

    /** [seconds] and names go along with the file, so that it looks right before anybody has loaded it. */
    fun send(chat: ChatActivity, file: File, seconds: Double, voice: Boolean, title: String, performer: String, cover: ByteArray) {
        val document = TLRPC.TL_document()
        document.file_reference = ByteArray(0)
        document.dc_id = Int.MIN_VALUE
        document.id = SharedConfig.getLastLocalId().toLong()
        document.user_id = UserConfig.getInstance(chat.currentAccount).getClientUserId()
        document.date = ConnectionsManager.getInstance(chat.currentAccount).currentTime
        document.mime_type = if (voice) "audio/ogg" else "audio/mp4"
        document.size = file.length()
        document.attributes.add(TLRPC.TL_documentAttributeAudio().apply {
            duration = seconds
            this.voice = voice
            if (voice) {
                waveform = VoiceFileWriter.waveform(file)
                if (waveform != null) flags = flags or 4
            } else {
                this.title = title
                this.performer = performer
                flags = flags or 3
            }
        })
        if (!voice) {
            document.attributes.add(TLRPC.TL_documentAttributeFilename().apply { file_name = file.name })
            if (cover.isNotEmpty()) android.graphics.BitmapFactory.decodeByteArray(cover, 0, cover.size)?.let { bitmap ->
                ImageLoader.scaleAndSaveImage(bitmap, 320f, 320f, 80, false)?.let {
                    document.thumbs.add(it)
                    document.flags = document.flags or 1
                }
            }
        }
        org.telegram.ui.Components.AlertsCreator.ensurePaidMessageConfirmation(chat.currentAccount, chat.dialogId, 1) { stars ->
            val params = SendMessagesHelper.SendMessageParams.of(document, null, file.path, chat.dialogId, chat.replyMessage, chat.threadMessage, null, null, null, null, true, 0, 0, 0, null, null, false)
            params.payStars = stars
            params.monoForumPeer = chat.sendMonoForumPeerId
            AccountInstance.getInstance(chat.currentAccount).sendMessagesHelper.sendMessage(params)
            chat.hideFieldPanel(false)
        }
    }

    fun folder() = File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), "ngram_sound").apply { mkdirs() }

    /** Keeps music and voices of the player equally loud. */
    @JvmStatic
    fun even(): AudioProcessor = object : BaseAudioProcessor() {
        private var level: NgramCore.Ear? = null

        override fun onConfigure(format: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
            if (format.encoding == androidx.media3.common.C.ENCODING_PCM_16BIT && Features.on(Feature.EVEN_SOUND) && NgramCore.available) format else AudioProcessor.AudioFormat.NOT_SET

        override fun queueInput(input: ByteBuffer) {
            val count = input.remaining() / 2
            if (count == 0) return
            val samples = ShortArray(count)
            input.order(ByteOrder.nativeOrder()).asShortBuffer().get(samples)
            input.position(input.limit())
            val out = level?.pass(samples)?.takeIf { it.size == count } ?: samples
            val buffer = replaceOutputBuffer(count * 2)
            buffer.asShortBuffer().put(out)
            buffer.position(0).limit(count * 2)
        }

        override fun onFlush() {
            level?.last()
            level = if (isActive) NgramCore.Ear.level(inputAudioFormat.sampleRate, inputAudioFormat.channelCount) else null
        }

        override fun onReset() {
            level?.last()
            level = null
        }
    }
}
