/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.app.Activity
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.FileLog
import org.telegram.messenger.MediaController

/** Chosen photos and videos go to the bin of the phone, where they can be taken back for thirty days. The phone itself asks for a yes. */
object GalleryTrash {
    private const val CODE = 4317

    @JvmStatic
    fun on() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Features.on(Feature.GALLERY_TRASH)

    private fun uri(entry: MediaController.PhotoEntry): Uri? =
        if (entry.imageId <= 0) null else android.content.ContentUris.withAppendedId(if (entry.isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, entry.imageId.toLong())

    @JvmStatic
    fun may(entries: Collection<Any?>) = on() && entries.isNotEmpty() && entries.all { it is MediaController.PhotoEntry && uri(it) != null }

    @JvmStatic
    @RequiresApi(Build.VERSION_CODES.R)
    fun ask(activity: Activity, entries: Collection<Any?>) {
        val all = entries.filterIsInstance<MediaController.PhotoEntry>().mapNotNull(::uri)
        if (all.isEmpty()) return
        try {
            activity.startIntentSenderForResult(MediaStore.createTrashRequest(activity.contentResolver, all, true).intentSender, CODE, null, 0, 0, 0)
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }
}
