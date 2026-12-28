/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.media.MediaExtractor
import android.media.MediaFormat
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.messenger.DialogObject
import org.telegram.tgnet.TLRPC
import java.io.File
import java.io.RandomAccessFile

/** More lines for the window with details of a message. */
object MessageFacts {
    class Fact(@JvmField val icon: Int, @JvmField val title: String, @JvmField val text: String)

    @JvmStatic
    fun on() = Features.on(Feature.MESSAGE_FACTS)

    private fun number(count: Int) = LocaleController.formatNumber(count.toLong(), ' ')

    @JvmStatic
    fun lines(message: MessageObject): List<Fact> {
        if (!on()) return emptyList()
        val it = message.messageOwner
        val out = ArrayList<Fact>()
        fun add(icon: Int, title: Int, text: String?) {
            if (!text.isNullOrEmpty()) out.add(Fact(icon, getString(title), text))
        }
        fun name(id: Long) = MessagesController.getInstance(message.currentAccount).getUserOrChat(id)?.let { DialogObject.getName(it) }
        add(R.drawable.msg_views, R.string.NgramFactViews, it.views.takeIf { it > 0 }?.let(::number))
        add(R.drawable.msg_forward, R.string.NgramFactForwards, it.forwards.takeIf { it > 0 }?.let(::number))
        add(R.drawable.msg_reactions, R.string.NgramFactReactions, it.reactions?.results?.sumOf { it.count }?.takeIf { it > 0 }?.let(::number))
        add(R.drawable.msg_msgbubble3, R.string.NgramFactReplies, it.replies?.replies?.takeIf { it > 0 }?.let(::number))
        add(R.drawable.msg_openprofile, R.string.NgramFactAuthor, it.post_author)
        add(R.drawable.msg_bot, R.string.NgramFactBot, it.via_bot_id.takeIf { it != 0L }?.let(::name))
        add(R.drawable.menu_reply, R.string.NgramFactReply, it.reply_to?.reply_to_msg_id?.takeIf { it > 0 }?.toString())
        add(R.drawable.msg_photos, R.string.NgramFactGroup, it.grouped_id.takeIf { it != 0L }?.toString())
        if (it.silent) add(R.drawable.input_notify_off, R.string.NgramFactSilent, getString(R.string.NgramYes))
        if (it.ttl_period > 0) add(R.drawable.msg_autodelete, R.string.NgramFactGoes, GiftDates.date(it.date + it.ttl_period))
        val letters = it.message.orEmpty()
        if (letters.isNotEmpty()) add(R.drawable.msg_message, R.string.NgramFactLetters, "${letters.codePointCount(0, letters.length)} / ${letters.split(Regex("\\s+")).count { it.isNotEmpty() }}")
        (it.media as? TLRPC.TL_messageMediaPoll)?.let { media ->
            add(R.drawable.msg_message, R.string.NgramFactVoters, media.results?.total_voters?.let(::number))
            add(R.drawable.msg_customize, R.string.NgramFactPoll, listOfNotNull(
                getString(if (media.poll.public_voters) R.string.NgramFactPublic else R.string.NgramFactSecret), getString(R.string.NgramFactQuiz).takeIf { media.poll.quiz },
                getString(R.string.NgramFactSeveral).takeIf { media.poll.multiple_choice }, getString(R.string.NgramFactClosed).takeIf { media.poll.closed },
            ).joinToString(", "))
            if (media.poll.close_date > 0) add(R.drawable.msg_mute_period, R.string.NgramFactCloses, GiftDates.date(media.poll.close_date))
        }
        message.document?.attributes?.forEach { one ->
            if (one is TLRPC.TL_documentAttributeSticker) add(R.drawable.msg_emoji_stickers, R.string.NgramFactEmoji, one.alt)
            if (one is TLRPC.TL_documentAttributeVideo && one.supports_streaming) add(R.drawable.msg_played, R.string.NgramFactStream, getString(R.string.NgramYes))
        }
        return out
    }

    /** How the file is packed; read from the file itself, so it is asked aside. */
    @JvmStatic
    fun packed(message: MessageObject, path: String?): String? {
        if (path.isNullOrEmpty() || !File(path).exists() || !(message.isVideo || message.isRoundVideo || message.isMusic || message.isVoice || message.isGif)) return null
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(path)
            val parts = ArrayList<String>()
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                val name = NAMES[mime] ?: mime.substringAfter('/').uppercase()
                if (mime.startsWith("video/")) {
                    parts.add(name + if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) " " + format.getInteger(MediaFormat.KEY_FRAME_RATE) + " fps" else "")
                } else if (mime.startsWith("audio/")) {
                    val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    parts.add(name + " " + format.getInteger(MediaFormat.KEY_SAMPLE_RATE) / 1000f + " kHz " + if (channels == 1) "mono" else if (channels == 2) "stereo" else "$channels ch")
                }
            }
            if (message.isRoundVideo) client(message, path)?.let(parts::add)
            parts.joinToString(", ").ifEmpty { null }
        } catch (e: Exception) {
            FileLog.e(e)
            null
        } finally {
            extractor.release()
        }
    }

    private val NAMES = mapOf("video/avc" to "H.264", "video/hevc" to "H.265", "video/av01" to "AV1", "video/x-vnd.on2.vp9" to "VP9", "audio/mp4a-latm" to "AAC", "audio/opus" to "Opus", "audio/mpeg" to "MP3", "audio/flac" to "FLAC")

    /** Every system leaves its own words in the file it writes. */
    private fun client(message: MessageObject, path: String): String? {
        if (message.documentName.orEmpty().startsWith("round_")) return "Telegram Desktop"
        val text = RandomAccessFile(path, "r").use { file ->
            val part = ByteArray(minOf(file.length(), 65536L).toInt())
            file.readFully(part)
            val end = ByteArray(part.size)
            file.seek(file.length() - end.size)
            file.readFully(end)
            String(part, Charsets.ISO_8859_1) + String(end, Charsets.ISO_8859_1)
        }
        return when {
            "Core Media" in text -> "iOS / macOS"
            "Lavf" in text -> "FFmpeg"
            "VideoHandle" in text || "SoundHandle" in text || "com.android" in text -> "Android"
            else -> null
        }
    }

    /** The quality that photos are packed with before they are sent; 0: as Telegram does. */
    @JvmStatic
    var photoQuality: Int
        get() = ExtraConfig.int("photo_quality", 0)
        set(value) = ExtraConfig.put("photo_quality", value)

    @JvmStatic
    fun quality(usual: Int) = photoQuality.takeIf { it > 0 && Features.on(Feature.PHOTO_QUALITY) } ?: usual
}
