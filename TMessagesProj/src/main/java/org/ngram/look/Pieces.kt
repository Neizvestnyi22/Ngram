/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import org.telegram.messenger.DispatchQueue
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLoader
import org.telegram.messenger.MediaController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.SendMessagesHelper
import org.telegram.messenger.VideoEditedInfo
import org.telegram.messenger.video.MediaCodecVideoConvertor
import org.telegram.tgnet.TLRPC
import java.io.File

/**
 * What stands on a wall besides words. Each photo, video, round video and voice message is a message of its own in the open group,
 * and the post names their numbers: a round video cannot carry words, and so all of them go the same way.
 */
internal object Pieces {
    enum class Kind { PHOTO, VIDEO, ROUND, VOICE }

    /** What the user has chosen or recorded and has not sent yet. */
    class Draft(val kind: Kind, val path: String, val picture: String?, val length: Double, val wave: ByteArray? = null, val info: VideoEditedInfo? = null)

    /** Ready to be uploaded. */
    class Ready(val draft: Draft, val file: File, val thumb: File?, val w: Int, val h: Int, val length: Double) {
        /** Only what was made for the wall goes away; the user's own files stay. */
        fun forget() {
            thumb?.delete()
            if (file.path != draft.path || draft.kind == Kind.VOICE || draft.kind == Kind.ROUND) file.delete()
        }
    }

    class TooBig : Exception()

    val queue by lazy { DispatchQueue("ngramWall") }

    private fun fresh(end: String) = File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), "wall_${System.nanoTime()}.$end")

    /** Takes a while, so it runs apart from the screen. A photo and a video are written anew, without the place where they were taken. */
    fun make(draft: Draft): Ready {
        val source = File(draft.path)
        if (!source.exists()) throw java.io.IOException("No file")
        return when (draft.kind) {
            Kind.VOICE -> Ready(draft, source, null, 0, 0, draft.length)
            Kind.PHOTO -> {
                val picture = ImageLoader.loadBitmap(draft.path, null, 1600f, 1600f, true) ?: throw java.io.IOException("No picture")
                val out = fresh("jpg")
                save(picture, out, 87)
                Ready(draft, out, null, picture.width, picture.height, 0.0).also { picture.recycle() }
            }
            Kind.VIDEO, Kind.ROUND -> {
                val file = if (draft.kind == Kind.ROUND) source else convert(draft)
                if (file.length() > MOST_BYTES) {
                    if (file.path != draft.path) file.delete()
                    throw TooBig()
                }
                val about = TLRPC.TL_documentAttributeVideo()
                SendMessagesHelper.fillVideoAttribute(file.path, about, null)
                val still = SendMessagesHelper.createVideoThumbnailAtTime(file.path, 0)
                val thumb = still?.let {
                    val scale = 320f / maxOf(it.width, it.height)
                    val small = if (scale < 1) Bitmap.createScaledBitmap(it, (it.width * scale).toInt().coerceAtLeast(1), (it.height * scale).toInt().coerceAtLeast(1), true) else it
                    fresh("jpg").also { out -> save(small, out, 80) }
                }
                Ready(draft, file, thumb, about.w, about.h, if (about.duration > 0) about.duration else draft.length)
            }
        }
    }

    private fun save(picture: Bitmap, out: File, quality: Int) {
        // what is see-through would turn black
        val whole = if (!picture.hasAlpha()) picture else Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ARGB_8888).also {
            Canvas(it).run { drawColor(Color.WHITE); drawBitmap(picture, 0f, 0f, null) }
        }
        out.outputStream().use { whole.compress(Bitmap.CompressFormat.JPEG, quality, it) }
        if (whole !== picture) whole.recycle()
    }

    /** In the way the app makes videos for a chat: the size of the settings, and the part that was chosen in the editor. */
    private fun convert(draft: Draft): File {
        val info = draft.info ?: SendMessagesHelper.createCompressionSettings(draft.path, 0) ?: return File(draft.path)
        val out = fresh("mp4")
        val turned = info.rotationValue == 90 || info.rotationValue == 270
        val w = if (turned) info.resultHeight else info.resultWidth
        val h = if (turned) info.resultWidth else info.resultHeight
        val from = info.startTime
        val to = info.endTime
        val length = when {
            from > 0 && to > 0 -> to - from
            to > 0 -> to
            from > 0 -> info.originalDuration - from
            else -> info.originalDuration
        }
        val again = info.avatarStartTime != -1L || info.cropState != null || info.mediaEntities != null || info.paintPath != null || info.filterState != null ||
            w != info.originalWidth || h != info.originalHeight || info.rotationValue != 0 || from != -1L || info.mixedSoundInfos.isNotEmpty()
        val params = MediaCodecVideoConvertor.ConvertVideoParams.of(
            info.originalPath ?: draft.path, out, info.videoOffset, info.rotationValue, false, info.originalWidth, info.originalHeight, w, h,
            if (info.framerate <= 0) 25 else info.framerate.coerceAtMost(30), if (info.bitrate > 0) info.bitrate else 1_500_000, info.originalBitrate, from, to, info.avatarStartTime, again, length,
            object : MediaController.VideoConvertorListener {
                override fun checkConversionCanceled() = false
                override fun didWriteData(availableSize: Long, progress: Float) {}
            }, info,
        )
        params.soundInfos.addAll(info.mixedSoundInfos)
        val wrong = try {
            MediaCodecVideoConvertor().convertVideo(params)
        } catch (e: Throwable) {
            FileLog.e(e)
            true
        }
        if (!wrong && out.length() > 0) return out
        out.delete()
        throw java.io.IOException("Not converted")
    }

    fun input(ready: Ready, file: TLRPC.InputFile, thumb: TLRPC.InputFile?): TLRPC.InputMedia {
        if (ready.draft.kind == Kind.PHOTO) return TLRPC.TL_inputMediaUploadedPhoto().apply { this.file = file }
        return TLRPC.TL_inputMediaUploadedDocument().apply {
            this.file = file
            if (thumb != null) {
                this.thumb = thumb
                flags = flags or 4
            }
            if (ready.draft.kind == Kind.VOICE) {
                mime_type = "audio/ogg"
                attributes.add(TLRPC.TL_documentAttributeAudio().apply {
                    voice = true
                    duration = ready.length
                    ready.draft.wave?.let { waveform = it; flags = flags or 4 }
                })
            } else {
                mime_type = "video/mp4"
                attributes.add(TLRPC.TL_documentAttributeVideo().apply {
                    round_message = ready.draft.kind == Kind.ROUND
                    supports_streaming = true
                    w = ready.w
                    h = ready.h
                    duration = ready.length
                })
            }
        }
    }

    /** Null for everything that has no place on a wall, such as files and stickers. */
    fun kind(message: TLRPC.Message): Kind? {
        val media = message.media ?: return null
        if (media.ttl_seconds != 0) return null
        if (media is TLRPC.TL_messageMediaPhoto) return if (media.photo is TLRPC.TL_photo) Kind.PHOTO else null
        val document = (media as? TLRPC.TL_messageMediaDocument)?.document as? TLRPC.TL_document ?: return null
        return when {
            MessageObject.isRoundVideoDocument(document) -> Kind.ROUND
            MessageObject.isVoiceDocument(document) -> Kind.VOICE
            MessageObject.isVideoDocument(document) -> Kind.VIDEO
            else -> null
        }
    }

    /** The numbers of messages as a tag carries them, and back. */
    fun write(numbers: List<Int>) = numbers.joinToString("_")

    fun read(text: String?): List<Int> = text?.split('_')?.mapNotNull { it.toIntOrNull()?.takeIf { one -> one > 0 } }?.distinct()?.take(MOST).orEmpty()

    /** The heights of a voice message, from 0 to 1: Telegram packs five bits for each. */
    fun wave(packed: ByteArray?, count: Int): FloatArray {
        val all = if (packed == null) 0 else packed.size * 8 / 5
        if (all == 0 || count <= 0) return FloatArray(count.coerceAtLeast(0))
        fun one(i: Int): Int {
            val bit = i * 5
            val low = packed!![bit / 8].toInt() and 0xFF
            val high = if (bit / 8 + 1 < packed.size) packed[bit / 8 + 1].toInt() and 0xFF else 0
            return (low or (high shl 8)) shr (bit % 8) and 31
        }
        return FloatArray(count) { i ->
            val from = i * all / count
            val to = ((i + 1) * all / count).coerceIn(from + 1, all.coerceAtLeast(from + 1))
            (from until minOf(to, all)).maxOfOrNull(::one)?.let { it / 31f } ?: 0f
        }
    }

    const val MOST = 6
    private const val MOST_BYTES = 200L shl 20
}
