/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.voice

import android.content.Context
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import org.ngram.core.NgramCore
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.messenger.Utilities
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.ItemOptions
import org.telegram.utils.recorder.audio.VoiceFileWriter
import java.io.File
import java.io.IOException

/**
 * The effect button of the recorded voice preview. The recording itself is never changed: an effect is a second
 * file next to it, so any effect can be heard, swapped or taken off until the message is sent.
 */
class VoiceEffects(context: Context, private val resourcesProvider: Theme.ResourcesProvider?, private val host: Host) {

    interface Host {
        fun document(): TLRPC.Document?
        fun path(): String?
        fun menuContainer(): ViewGroup?

        /** The preview must play and send [path] from now on. */
        fun onVoiceReplaced(path: String, duration: Double, waveform: ByteArray?)
    }

    private class Take(val path: String, val size: Long, val duration: Double, val waveform: ByteArray?)

    private var effect = NgramCore.Voice.NONE
    private var original: Take? = null
    private var request = 0

    val button = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER
        setImageResource(R.drawable.msg_mask)
        contentDescription = getString(R.string.NgramVoiceEffect)
        background = Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, resourcesProvider), Theme.RIPPLE_MASK_CIRCLE_20DP)
        setOnClickListener { if (host.path() != null && host.document() != null && alpha > 0.5f) openMenu() }
    }

    init {
        updateColor()
    }

    private fun updateColor() {
        val color = if (effect == NgramCore.Voice.NONE) Theme.key_chat_messagePanelIcons else Theme.key_featuredStickers_addButton
        button.colorFilter = PorterDuffColorFilter(Theme.getColor(color, resourcesProvider), PorterDuff.Mode.SRC_IN)
    }

    /** Appears and leaves together with the track. */
    fun follow(track: View?) {
        val target = if (track == null || track.visibility != View.VISIBLE || host.document() == null) 0f else track.alpha
        if (button.alpha != target) button.alpha = target
    }

    /** A new preview: after "record more" the chosen effect goes onto the longer recording too. */
    fun onPreview() {
        request++
        dropProcessed()
        original = null
        updateColor()
        if (effect != NgramCore.Voice.NONE) apply(effect)
    }

    /** The recording goes on or a new one starts from the untouched sound. */
    fun onRecordMore() {
        request++
        dropProcessed()
        original = null
    }

    /** The message leaves with the file that is playing now: the untouched recording is no longer needed. */
    fun onSend() {
        request++
        val source = original ?: return
        original = null
        for (kind in NgramCore.Voice.CHIPMUNK..NgramCore.Voice.CAVE) {
            val version = processedFile(source.path, kind)
            if (version.path != host.path()) version.delete()
        }
        if (source.path != host.path()) {
            FileLoader.getInstance(UserConfig.selectedAccount).cancelFileUpload(source.path, false)
            File(source.path).delete()
        }
    }

    /** The preview is closed. */
    fun reset() {
        request++
        effect = NgramCore.Voice.NONE
        original = null
        button.alpha = 0f
        updateColor()
    }

    /** The recording is thrown away together with its versions. */
    fun onDelete() {
        original?.let { File(it.path).delete() }
        dropProcessed()
    }

    private fun dropProcessed() {
        val source = original ?: return
        for (kind in NgramCore.Voice.CHIPMUNK..NgramCore.Voice.CAVE) processedFile(source.path, kind).delete()
    }

    private fun processedFile(path: String, kind: Int) = File(path.removeSuffix(".ogg") + "_fx$kind.ogg")

    private fun openMenu() {
        val container = host.menuContainer() ?: return
        val options = ItemOptions.makeOptions(container, resourcesProvider, button)
        for ((kind, title) in TITLES) {
            options.addChecked(kind == effect, getString(title)) {
                if (kind != effect) apply(kind)
            }
        }
        options.show()
    }

    private fun apply(kind: Int) {
        val document = host.document() ?: return
        val path = host.path() ?: return
        val source = original ?: run {
            val audio = document.attributes.firstOrNull { it is TLRPC.TL_documentAttributeAudio } ?: return
            Take(path, document.size, audio.duration, audio.waveform).also { original = it }
        }
        effect = kind
        updateColor()
        val token = ++request
        if (kind == NgramCore.Voice.NONE) {
            use(document, source)
            return
        }
        button.animate().rotationBy(360f).setDuration(500).start()
        Utilities.globalQueue.postRunnable {
            val target = processedFile(source.path, kind)
            val take = try {
                val seconds = process(File(source.path), target, kind)
                Take(target.path, target.length(), seconds, VoiceFileWriter.waveform(target))
            } catch (e: Throwable) {
                FileLog.e(e)
                target.delete()
                null
            }
            AndroidUtilities.runOnUIThread {
                if (token != request || host.document() !== document) {
                    if (original?.path != source.path) target.delete()
                    return@runOnUIThread
                }
                if (take != null) {
                    use(document, take)
                } else {
                    effect = NgramCore.Voice.NONE
                    updateColor()
                    use(document, source)
                    AndroidUtilities.shakeView(button)
                }
            }
        }
    }

    private fun use(document: TLRPC.Document, take: Take) {
        document.size = take.size
        for (attribute in document.attributes) {
            if (attribute is TLRPC.TL_documentAttributeAudio) {
                attribute.duration = take.duration
                attribute.waveform = take.waveform
            }
        }
        host.onVoiceReplaced(take.path, take.duration, take.waveform)
    }

    companion object {

        @JvmStatic
        fun enabled() = Features.on(Feature.VOICE_CHANGER) && NgramCore.available

        private val TITLES = listOf(
            NgramCore.Voice.NONE to R.string.NgramVoiceNone,
            NgramCore.Voice.CHIPMUNK to R.string.NgramVoiceChipmunk,
            NgramCore.Voice.ROBOT to R.string.NgramVoiceRobot,
            NgramCore.Voice.ECHO to R.string.NgramVoiceEcho,
            NgramCore.Voice.GIANT to R.string.NgramVoiceGiant,
            NgramCore.Voice.WALKIE_TALKIE to R.string.NgramVoiceWalkie,
            NgramCore.Voice.CAVE to R.string.NgramVoiceCave,
        )

        /** Decodes [source], changes the voice and encodes it to [target]. Returns the length in seconds. */
        private fun process(source: File, target: File, kind: Int): Double {
            var written = 0L
            VoiceFileWriter(target).use { writer ->
                val voice = NgramCore.Voice(kind, VoiceFileWriter.SAMPLE_RATE)
                try {
                    decode(source) { samples, count ->
                        val changed = voice.push(samples, count)
                        written += changed.size
                        writer.write(changed)
                    }
                } finally {
                    val tail = voice.finish()
                    written += tail.size
                    writer.write(tail)
                }
                writer.finish()
            }
            if (written == 0L) throw IOException("Empty recording")
            return written.toDouble() / VoiceFileWriter.SAMPLE_RATE
        }

        private inline fun decode(source: File, sink: (ShortArray, Int) -> Unit) {
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                extractor.setDataSource(source.path)
                val track = (0 until extractor.trackCount).firstOrNull {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                } ?: throw IOException("No sound in the recording")
                extractor.selectTrack(track)
                val format = extractor.getTrackFormat(track)
                codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
                codec.configure(format, null, null, 0)
                codec.start()
                var channels = 1
                var fed = false
                var done = false
                val info = MediaCodec.BufferInfo()
                while (!done) {
                    if (!fed) {
                        val input = codec.dequeueInputBuffer(10_000)
                        if (input >= 0) {
                            val size = extractor.readSampleData(codec.getInputBuffer(input)!!, 0)
                            if (size < 0) {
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
                        channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        if (codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) != VoiceFileWriter.SAMPLE_RATE) {
                            throw IOException("Unexpected sample rate")
                        }
                    } else if (output >= 0) {
                        if (info.size > 0) {
                            val data = codec.getOutputBuffer(output)!!.order(java.nio.ByteOrder.nativeOrder())
                            data.position(info.offset).limit(info.offset + info.size)
                            val shorts = data.asShortBuffer()
                            val samples = ShortArray(shorts.remaining() / channels) { shorts.get(it * channels) }
                            sink(samples, samples.size)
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
    }
}
