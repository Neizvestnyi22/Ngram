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
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MediaController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.SendMessagesHelper
import org.telegram.messenger.Utilities
import org.telegram.messenger.VideoEditedInfo
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.AlertsCreator
import org.telegram.ui.Components.BulletinFactory
import java.io.File

/** Sends what is there as something else: a video as a round one, its sound as a voice message, a picture in another format or as a sticker. */
object Reshape {
    private const val SIDE = 400
    /** Telegram takes round videos up to a minute; the last frame must not step over it. */
    private const val LONGEST_MS = 59_500L

    @JvmStatic
    fun canRound(chat: ChatActivity?) = chat != null && Features.on(Feature.RESHAPE) && (chat.currentChat == null || ChatObject.canSendRoundVideo(chat.currentChat))

    /** Keeps the part and the place chosen in the editor; a square is cut out of the middle of it. */
    @JvmStatic
    fun round(chat: ChatActivity, path: String, given: VideoEditedInfo?, silent: Boolean) {
        Utilities.globalQueue.postRunnable {
            val info = if (!File(path).exists()) null else given ?: SendMessagesHelper.createCompressionSettings(path, 0)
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
        val loader = FileLoader.getInstance(chat.currentAccount)
        fun File?.there() = this?.takeIf { it.exists() && it.length() > 0 }
        loader.getPathToMessage(message.messageOwner).there()?.let { return it }
        if (!message.isPhoto) return null
        // a photo may have two large sizes: the path above is that of the finest one, while the chat shows and loads the usual one
        val shown = FileLoader.getClosestPhotoSizeWithSize(message.photoThumbs, AndroidUtilities.getPhotoSize()) ?: return null
        return loader.getPathToAttach(shown).there() ?: loader.getPathToAttach(shown, true).there()
    }

    private fun picture(message: MessageObject) = message.isPhoto || (message.isSticker && !message.isAnimatedSticker) || (message.document?.mime_type?.startsWith("image/") == true && !message.isAnimatedSticker)

    /** Asks no files: it is called while the menu of a message opens. */
    @JvmStatic
    fun on(chat: ChatActivity, message: MessageObject?) = message != null && message.id > 0 && !message.needDrawBluredPreview() && !message.messageOwner.noforwards && !chat.isSecretChat &&
        (Features.on(Feature.RESHAPE) && (message.isVideo || picture(message)) || SoundActivity.on() && (message.isMusic || message.isVoice || message.isRoundVideo || message.isVideo))

    /** Calls [then] with the file; what is not on the phone yet is loaded first, with the progress on the screen. */
    internal fun bring(chat: ChatActivity, message: MessageObject, then: (File) -> Unit) {
        file(chat, message)?.let { return then(it) }
        val context = chat.parentActivity ?: return
        val loader = FileLoader.getInstance(chat.currentAccount)
        val center = NotificationCenter.getInstance(chat.currentAccount)
        val document = message.document
        val size = if (document != null) null else FileLoader.getClosestPhotoSizeWithSize(message.photoThumbs, AndroidUtilities.getPhotoSize())
        val name = FileLoader.getAttachFileName(document ?: size)
        val place = size?.let { ImageLocation.getForObject(it, message.photoThumbsObject) }
        fun wrong() { BulletinFactory.of(chat).createErrorBulletin(getString(R.string.NgramReshapeLoad)).show() }
        if (name.isNullOrEmpty() || document == null && place == null) return wrong()

        val dialog = AlertDialog(context, AlertDialog.ALERT_TYPE_LOADING, chat.resourceProvider)
        dialog.setMessage(getString(R.string.Loading))
        val events = intArrayOf(NotificationCenter.fileLoaded, NotificationCenter.fileLoadFailed, NotificationCenter.fileLoadProgressChanged)
        var over = false
        lateinit var observer: NotificationCenter.NotificationCenterDelegate
        fun end() {
            over = true
            for (event in events) center.removeObserver(observer, event)
            dialog.dismiss()
        }
        observer = NotificationCenter.NotificationCenterDelegate { event, _, args ->
            if (over || args.getOrNull(0) != name) return@NotificationCenterDelegate
            when (event) {
                NotificationCenter.fileLoaded -> {
                    val got = file(chat, message) ?: (args.getOrNull(1) as? File)?.takeIf { it.length() > 0 }
                    end()
                    // the person may have gone from the chat meanwhile
                    if (chat.parentActivity != null) if (got != null) then(got) else wrong()
                }
                NotificationCenter.fileLoadFailed -> {
                    end()
                    if (chat.parentActivity != null) wrong()
                }
                else -> {
                    val all = (args.getOrNull(2) as? Long)?.takeIf { it > 0 } ?: return@NotificationCenterDelegate
                    dialog.setProgress((100 * (args[1] as Long) / all).toInt().coerceIn(0, 100))
                }
            }
        }
        for (event in events) center.addObserver(observer, event)
        dialog.setCanCancel(true)
        dialog.setOnCancelListener {
            if (over) return@setOnCancelListener
            end()
            if (document != null) loader.cancelLoadFile(document) else loader.cancelLoadFile(size)
        }
        dialog.show()
        if (document != null) loader.loadFile(document, message, FileLoader.PRIORITY_HIGH, 0) else loader.loadFile(place, message, "jpg", FileLoader.PRIORITY_HIGH, 0)
    }

    private fun row(title: Int, icon: Int, on: Boolean, action: () -> Unit): Triple<Int, Int, () -> Unit>? = if (on) Triple(title, icon, action) else null

    @JvmStatic
    fun open(chat: ChatActivity, message: MessageObject) {
        val current = chat.currentChat
        val photos = current == null || ChatObject.canSendPhoto(current)
        val files = current == null || ChatObject.canSendDocument(current)
        val moving = message.isVideo
        val still = picture(message)
        chat.menu(getString(R.string.FtReshape), listOfNotNull(
            row(R.string.NgramReshapeRound, R.drawable.msg_videocall, moving && canRound(chat)) { bring(chat, message) { file -> round(chat, file.path, null, false) } },
            row(R.string.NgramReshapeSound, R.drawable.msg_voice_unmuted, !still && SoundActivity.on()) { bring(chat, message) { file -> chat.presentFragment(SoundActivity(file, chat, message.getMusicTitle(false).orEmpty().takeIf { message.isMusic }.orEmpty(), message.getMusicAuthor(false).orEmpty().takeIf { message.isMusic }.orEmpty())) } },
            row(R.string.FtPhotoFx, R.drawable.msg_customize, still && photos && EffectsActivity.on()) { bring(chat, message) { file -> chat.presentFragment(EffectsActivity(file, chat)) } },
            row(R.string.FtMosaic, R.drawable.msg_stories_add, still && MosaicActivity.on()) { bring(chat, message) { file -> chat.presentFragment(MosaicActivity(file)) } },
            row(R.string.NgramReshapePhoto, R.drawable.msg_photos, still && !message.isPhoto && photos) { bring(chat, message) { file -> picture(chat, file, Bitmap.CompressFormat.JPEG, "jpg", true) } },
            row(R.string.NgramReshapeSticker, R.drawable.msg_sticker, still && !message.isSticker && (current == null || ChatObject.canSendStickers(current))) { bring(chat, message) { file -> sticker(chat, file) } },
            row(R.string.NgramReshapePng, R.drawable.msg_sendfile, still && files) { bring(chat, message) { file -> picture(chat, file, Bitmap.CompressFormat.PNG, "png", false) } },
            row(R.string.NgramReshapeJpg, R.drawable.msg_sendfile, still && files) { bring(chat, message) { file -> picture(chat, file, Bitmap.CompressFormat.JPEG, "jpg", false) } },
            row(R.string.NgramReshapeWebp, R.drawable.msg_sendfile, still && files) { bring(chat, message) { file -> @Suppress("DEPRECATION") picture(chat, file, Bitmap.CompressFormat.WEBP, "webp", false) } },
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
