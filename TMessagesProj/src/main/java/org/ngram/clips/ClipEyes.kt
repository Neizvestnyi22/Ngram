/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeler
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import org.ngram.core.NgramCore
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.ImageReceiver
import org.telegram.messenger.LiteMode

/**
 * Tells what a clip is about by its cover, when there are no words to tell by. The recognition runs on the phone (ML Kit),
 * one small cover at a time; nothing is sent anywhere.
 */
class ClipEyes(private val unknown: (Clip) -> Unit, private val seen: (Clip) -> Unit) {

    private var labeler: ImageLabeler? = null
    private var receiver: ImageReceiver? = null
    private val waiting = ArrayDeque<Clip>()
    private var now: Clip? = null
    private val watchdog = Runnable { finish(null) }

    fun look(clip: Clip) {
        if (clip.topic != null && !clip.guessed || LiteMode.isPowerSaverApplied()) return
        if (!ClipsConfig.eyes) {
            unknown(clip)
            return
        }
        val known = if (clip.file != 0L) memory[clip.file] else null
        if (known != null) {
            val topic = ClipsTopic.at(known)
            if (topic != null) clip.topic = topic else unknown(clip)
            return
        }
        waiting.addLast(clip)
        // the newest matter more: the old ones may have been scrolled past
        while (waiting.size > MOST) waiting.removeFirst()
        if (now == null) next()
    }

    fun forget() {
        waiting.clear()
        now = null
        AndroidUtilities.cancelRunOnUIThread(watchdog)
        receiver?.clearImage()
    }

    fun close() {
        forget()
        receiver?.setDelegate(null)
        receiver = null
        labeler?.close()
        labeler = null
    }

    private fun next() {
        while (true) {
            val clip = waiting.removeFirstOrNull() ?: return
            val message = clip.messages.first()
            val location = message.photoThumbs?.let { FileLoader.getClosestPhotoSizeWithSize(it, 320) }?.let { ImageLocation.getForObject(it, message.photoThumbsObject) }
            if (location == null) {
                unknown(clip)
                continue
            }
            now = clip
            AndroidUtilities.runOnUIThread(watchdog, 6000)
            val receiver = receiver ?: ImageReceiver().also {
                it.setAllowLoadingOnAttachedOnly(false)
                it.setDelegate { image, set, thumb, _ -> if (set && !thumb) image.bitmap?.let(::recognise) }
                receiver = it
            }
            // the same picture again would not call back
            receiver.clearImage()
            receiver.setImage(location, null, null, "jpg", message, 1)
            return
        }
    }

    private fun recognise(bitmap: Bitmap) {
        val clip = now ?: return
        AndroidUtilities.cancelRunOnUIThread(watchdog)
        val copy = if (bitmap.isRecycled) null else bitmap.copy(Bitmap.Config.ARGB_8888, false)
        if (copy == null) {
            finish(null)
            return
        }
        try {
            val labeler = labeler ?: ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(.55f).build()).also { labeler = it }
            labeler.process(InputImage.fromBitmap(copy, 0)).addOnCompleteListener { task ->
                copy.recycle()
                if (now !== clip) return@addOnCompleteListener
                val labels = if (task.isSuccessful) task.result else null
                finish(labels?.let { all -> NgramCore.seenTopic(all.map { it.text }.toTypedArray(), FloatArray(all.size) { all[it].confidence }) })
            }
        } catch (e: Exception) {
            FileLog.e(e)
            finish(null)
        }
    }

    /** Null: the picture has not come or could not be looked at. */
    private fun finish(topic: Int?) {
        AndroidUtilities.cancelRunOnUIThread(watchdog)
        val clip = now
        now = null
        if (clip != null) {
            if (topic != null && clip.file != 0L) memory[clip.file] = topic
            val found = topic?.let(ClipsTopic::at)
            FileLog.d("Clips: the cover of ${clip.channel}/${clip.id}: ${found ?: topic}")
            if (found != null) {
                clip.topic = found
                clip.guessed = false
                seen(clip)
            } else {
                unknown(clip)
            }
        }
        if (now == null) next()
    }

    private companion object {
        const val MOST = 40

        /** What the files have turned out to be about, for the next refresh. */
        val memory = object : LinkedHashMap<Long, Int>(64, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Int>) = size > 600
        }
    }
}
