/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.photos

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.ImageReceiver
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesStorage
import org.telegram.messenger.AndroidUtilities
import org.telegram.tgnet.TLRPC

/**
 * Looks for photos of a chat by what is on them. The recognition runs on the device (ML Kit); what was seen is remembered,
 * so the second search is quick. Only small previews are loaded.
 */
class PhotoFinder(private val account: Int, private val dialog: Long, private val listener: Listener) {

    interface Listener {
        fun onFound(message: MessageObject, seen: String)
        fun onProgress(done: Int, total: Int)
        fun onEnd(failed: Boolean)
    }

    private val labeler = ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(.55f).build())
    private val receiver = ImageReceiver()
    private val watchdog = Runnable { next() }
    private var photos: List<MessageObject> = emptyList()
    private var wanted: List<Set<String>> = emptyList()
    private var at = -1
    private var errors = 0
    private var stopped = false

    fun start(query: String) {
        wanted = PhotoWords.find(query)
        receiver.setAllowLoadingOnAttachedOnly(false)
        receiver.setDelegate { image, set, thumb, _ -> if (set && !thumb) image.bitmap?.let { look(it) } }
        val storage = MessagesStorage.getInstance(account)
        storage.storageQueue.postRunnable {
            val list = ArrayList<MessageObject>()
            try {
                val cursor = storage.database.queryFinalized("SELECT data, mid FROM media_v4 WHERE uid = $dialog AND type = 0 ORDER BY date DESC LIMIT 2000")
                while (cursor.next() && list.size < LIMIT) {
                    val data = cursor.byteBufferValue(0) ?: continue
                    val message = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false)
                    data.reuse()
                    if (message?.media !is TLRPC.TL_messageMediaPhoto || message.media.photo == null || message.media.spoiler || message.media.ttl_seconds != 0) continue
                    message.id = cursor.intValue(1)
                    message.dialog_id = dialog
                    list.add(MessageObject(account, message, false, false))
                }
                cursor.dispose()
            } catch (e: Exception) {
                FileLog.e(e)
            }
            AndroidUtilities.runOnUIThread {
                photos = list
                next()
            }
        }
    }

    fun stop() {
        if (stopped) return
        stopped = true
        AndroidUtilities.cancelRunOnUIThread(watchdog)
        receiver.setDelegate(null)
        receiver.clearImage()
        labeler.close()
    }

    private fun next() {
        AndroidUtilities.cancelRunOnUIThread(watchdog)
        while (!stopped) {
            if (++at >= photos.size) {
                listener.onProgress(photos.size, photos.size)
                listener.onEnd(errors > 3 && errors >= photos.size / 2)
                return
            }
            listener.onProgress(at, photos.size)
            val message = photos[at]
            val known = remembered(message)
            if (known != null) {
                match(message, known)
                continue
            }
            val size = FileLoader.getClosestPhotoSizeWithSize(message.messageOwner.media.photo.sizes, 320) ?: continue
            AndroidUtilities.runOnUIThread(watchdog, 6000)
            receiver.setImage(ImageLocation.getForPhoto(size, message.messageOwner.media.photo), null, null, "jpg", message, 1)
            return
        }
    }

    private fun look(bitmap: Bitmap) {
        val message = photos.getOrNull(at) ?: return
        val mine = at
        AndroidUtilities.cancelRunOnUIThread(watchdog)
        val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return next()
        labeler.process(InputImage.fromBitmap(copy, 0)).addOnCompleteListener { task ->
            copy.recycle()
            if (stopped || mine != at) return@addOnCompleteListener
            if (task.isSuccessful) {
                val labels = task.result.joinToString("|") { it.text.lowercase() }
                memory.edit().putString(key(message), labels).apply()
                match(message, labels)
            } else {
                errors++
            }
            next()
        }
    }

    private fun match(message: MessageObject, labels: String) {
        val seen = labels.split('|')
        if (wanted.isNotEmpty() && wanted.all { word -> seen.any { it in word } }) {
            listener.onFound(message, wanted.mapNotNull { word -> seen.firstOrNull { it in word } }.distinct().joinToString(", "))
        }
    }

    private fun key(message: MessageObject) = message.messageOwner.media.photo.id.toString()
    private fun remembered(message: MessageObject) = memory.getString(key(message), null)

    companion object {
        private const val LIMIT = 500
        private val memory by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_photo_labels", Context.MODE_PRIVATE) }
    }
}
