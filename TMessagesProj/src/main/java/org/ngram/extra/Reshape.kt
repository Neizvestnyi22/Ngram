/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.graphics.Bitmap
import android.graphics.Canvas
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.menu
import org.telegram.messenger.AccountInstance
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ChatObject
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLoader
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MediaController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.messenger.SendMessagesHelper
import org.telegram.messenger.Utilities
import org.telegram.messenger.VideoEditedInfo
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.AlertsCreator
import org.telegram.ui.Components.BulletinFactory
import java.io.File

/** Sends what is there as something else: a video as a round one, its sound as a voice message, a picture in another format or as a sticker. */
object Reshape {
    private const val SIDE = 400
    private const val LONGEST_MS = 60_000L

    @JvmStatic
    fun canRound(chat: ChatActivity?) = chat != null && Features.on(Feature.RESHAPE) && (chat.currentChat == null || ChatObject.canSendRoundVideo(chat.currentChat))

    /** Keeps the part and the place chosen in the editor; a square is cut out of the middle of it. */
    @JvmStatic
    fun round(chat: ChatActivity, path: String, given: VideoEditedInfo?, silent: Boolean) {
        Utilities.globalQueue.postRunnable {
            val info = given ?: SendMessagesHelper.createCompressionSettings(path, 0)
            if (info == null || info.originalWidth <= 0 || info.originalHeight <= 0) {
                AndroidUtilities.runOnUIThread { BulletinFactory.of(chat).createErrorBulletin(getString(R.string.NgramReshapeWrong)).show() }
                return@postRunnable
            }
            val crop = info.cropState?.clone() ?: MediaController.CropState()
            val w = info.originalWidth * crop.cropPw
            val h = info.originalHeight * crop.cropPh
            val side = minOf(w, h)
            crop.cropPw *= side / w
            crop.cropPh *= side / h
            crop.transformWidth = SIDE
            crop.transformHeight = SIDE
            info.cropState = crop
            info.resultWidth = even(info.originalWidth * SIDE / side)
            info.resultHeight = even(info.originalHeight * SIDE / side)
            info.roundVideo = true
            info.muted = false
            info.bitrate = 1_000_000
            info.framerate = 30
            val length = info.originalDuration / 1000
            val from = if (info.startTime > 0) info.startTime / 1000 else 0
            val to = minOf(if (info.endTime > 0) info.endTime / 1000 else length, from + LONGEST_MS)
            info.startTime = from * 1000
            info.endTime = to * 1000
            info.estimatedDuration = to - from
            info.estimatedSize = ((to - from) * (info.bitrate + 64_000) / 8000).coerceAtLeast(1)
            AndroidUtilities.runOnUIThread {
                AlertsCreator.ensurePaidMessageConfirmation(chat.currentAccount, chat.dialogId, 1) { stars ->
                    SendMessagesHelper.prepareSendingVideo(AccountInstance.getInstance(chat.currentAccount), path, info, null, null, chat.dialogId, chat.replyMessage, chat.threadMessage, null, null, null, 0, null, !silent, 0, 0, false, false, null, null, 0, stars, chat.sendMonoForumPeerId, null)
                    chat.hideFieldPanel(false)
                }
            }
        }
    }

    private fun even(size: Float) = (size / 2).toInt() * 2

    private fun file(chat: ChatActivity, message: MessageObject): File? {
        message.messageOwner.attachPath?.takeIf { it.isNotEmpty() }?.let(::File)?.takeIf { it.exists() }?.let { return it }
        return FileLoader.getInstance(chat.currentAccount).getPathToMessage(message.messageOwner)?.takeIf { it.exists() && it.length() > 0 }
    }

    private fun picture(message: MessageObject) = message.isPhoto || (message.isSticker && !message.isAnimatedSticker) || (message.document?.mime_type?.startsWith("image/") == true && !message.isAnimatedSticker)

    /** Asks no files: it is called while the menu of a message opens. */
    @JvmStatic
    fun on(chat: ChatActivity, message: MessageObject?) = message != null && message.id > 0 && !message.needDrawBluredPreview() && !message.messageOwner.noforwards && !chat.isSecretChat &&
        (Features.on(Feature.RESHAPE) && (message.isVideo || picture(message)) || SoundActivity.on() && (message.isMusic || message.isVoice || message.isRoundVideo || message.isVideo))

    private fun row(title: Int, icon: Int, on: Boolean, action: () -> Unit): Triple<Int, Int, () -> Unit>? = if (on) Triple(title, icon, action) else null

    @JvmStatic
    fun open(chat: ChatActivity, message: MessageObject) {
        val file = file(chat, message)
        if (file == null) {
            BulletinFactory.of(chat).createSimpleBulletin(R.raw.info, getString(R.string.NgramReshapeLoad)).show()
            return
        }
        val current = chat.currentChat
        val photos = current == null || ChatObject.canSendPhoto(current)
        val files = current == null || ChatObject.canSendDocument(current)
        val moving = message.isVideo
        val still = picture(message)
        chat.menu(getString(R.string.FtReshape), listOfNotNull(
            row(R.string.NgramReshapeRound, R.drawable.msg_videocall, moving && canRound(chat)) { round(chat, file.path, null, false) },
            row(R.string.NgramReshapeSound, R.drawable.msg_voice_unmuted, !still && SoundActivity.on()) { chat.presentFragment(SoundActivity(file, chat, message.getMusicTitle(false).orEmpty().takeIf { message.isMusic }.orEmpty(), message.getMusicAuthor(false).orEmpty().takeIf { message.isMusic }.orEmpty()))},
            row(R.string.FtPhotoFx, R.drawable.msg_customize, still && photos && EffectsActivity.on()) { chat.presentFragment(EffectsActivity(file, chat)) },
            row(R.string.FtMosaic, R.drawable.msg_stories_add, still && MosaicActivity.on()) { chat.presentFragment(MosaicActivity(file)) },
            row(R.string.NgramReshapePhoto, R.drawable.msg_photos, still && !message.isPhoto && photos) { picture(chat, file, Bitmap.CompressFormat.JPEG, "jpg", true) },
            row(R.string.NgramReshapeSticker, R.drawable.msg_sticker, still && !message.isSticker && (current == null || ChatObject.canSendStickers(current))) { sticker(chat, file) },
            row(R.string.NgramReshapePng, R.drawable.msg_sendfile, still && files) { picture(chat, file, Bitmap.CompressFormat.PNG, "png", false) },
            row(R.string.NgramReshapeJpg, R.drawable.msg_sendfile, still && files) { picture(chat, file, Bitmap.CompressFormat.JPEG, "jpg", false) },
            row(R.string.NgramReshapeWebp, R.drawable.msg_sendfile, still && files) { @Suppress("DEPRECATION") picture(chat, file, Bitmap.CompressFormat.WEBP, "webp", false) },
        ))
    }

    private fun aside(chat: ChatActivity, work: () -> File, done: (File) -> Unit) = Utilities.globalQueue.postRunnable {
        val made = try {
            work()
        } catch (e: Throwable) {
            FileLog.e(e)
            null
        }
        AndroidUtilities.runOnUIThread { if (made != null) done(made) else BulletinFactory.of(chat).createErrorBulletin(getString(R.string.NgramReshapeWrong)).show() }
    }

    private fun load(file: File, side: Float): Bitmap = ImageLoader.loadBitmap(file.path, null, side, side, true) ?: throw IllegalStateException("Not a picture")

    private fun picture(chat: ChatActivity, file: File, format: Bitmap.CompressFormat, extension: String, photo: Boolean) = aside(chat, {
        val bitmap = load(file, 2560f)
        // what is see-through would turn black in a JPEG
        val solid = if (format == Bitmap.CompressFormat.JPEG && bitmap.hasAlpha()) Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).also { Canvas(it).run { drawColor(-1); drawBitmap(bitmap, 0f, 0f, null) } } else bitmap
        File(Sound.folder(), "picture_${System.currentTimeMillis()}.$extension").apply { outputStream().use { solid.compress(format, 95, it) } }
    }) { made ->
        if (photo) photo(chat, made) else document(chat, made, "image/" + extension.replace("jpg", "jpeg"))
    }

    fun photo(chat: ChatActivity, made: File) {
        AlertsCreator.ensurePaidMessageConfirmation(chat.currentAccount, chat.dialogId, 1) { stars ->
            SendMessagesHelper.prepareSendingPhoto(AccountInstance.getInstance(chat.currentAccount), made.path, null, null, chat.dialogId, chat.replyMessage, chat.threadMessage, null, null, null, null, null, 0, null, null, true, 0, 0, 0, false, null, null, 0, stars, chat.sendMonoForumPeerId, null)
            chat.hideFieldPanel(false)
        }
    }

    private fun document(chat: ChatActivity, file: File, mime: String) {
        SendMessagesHelper.prepareSendingDocument(AccountInstance.getInstance(chat.currentAccount), file.path, file.path, null, null, mime, chat.dialogId, chat.replyMessage, chat.threadMessage, null, null, null, true, 0, null, null, false)
        chat.hideFieldPanel(false)
    }

    /** A sticker is a WebP with one side of 512 points; Telegram shows such a file as a sticker by itself. */
    private fun sticker(chat: ChatActivity, file: File) = aside(chat, {
        val bitmap = load(file, 1024f)
        val k = 512f / maxOf(bitmap.width, bitmap.height)
        val small = Bitmap.createScaledBitmap(bitmap, (bitmap.width * k).toInt().coerceIn(1, 512), (bitmap.height * k).toInt().coerceIn(1, 512), true)
        @Suppress("DEPRECATION")
        File(Sound.folder(), "sticker.webp").apply { outputStream().use { small.compress(Bitmap.CompressFormat.WEBP, 92, it) } }
    }) { document(chat, it, "image/webp") }
}
