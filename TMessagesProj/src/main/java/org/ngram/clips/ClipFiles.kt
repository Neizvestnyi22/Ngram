/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.content.Context
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.DispatchQueue
import org.telegram.messenger.FileLoader
import org.telegram.messenger.MessageObject
import org.telegram.tgnet.TLRPC
import org.telegram.ui.PhotoViewer
import java.io.File

/**
 * Clips are watched once and in dozens, so what they have loaded does not stay on the phone: it goes some minutes after
 * it was last seen, and the oldest goes earlier when there is too much. Files that were on the phone before are left alone.
 */
object ClipFiles {

    private const val MOST = 300L * 1024 * 1024
    private const val ROUND = 60_000L

    /** One file of the server: a document has an id, a size of a photo has only the name. */
    private class One(val stem: String, val name: String, val id: Long = 0, val dc: Int = 0, val account: Int = 0, val time: Long = 0)

    // everything below is touched only on this queue
    private val queue = DispatchQueue("clipFiles")
    private val kept by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_clipfiles", Context.MODE_PRIVATE) }
    private val shown = HashMap<String, Int>()
    private val foreign = HashSet<String>()
    private var planned = false

    /** The app has started: what was left from the last time goes. */
    fun start() {
        queue.postRunnable({ round(false) }, 8_000)
    }

    /** It is on the screen or right next to it and is not to be removed. */
    fun show(account: Int, message: MessageObject) = each(account, message) { one ->
        if (keep(one)) shown[one.stem] = (shown[one.stem] ?: 0) + 1
    }

    /** It has left the screen: its time begins now. */
    fun hide(account: Int, message: MessageObject) = each(account, message) { one ->
        val left = (shown.remove(one.stem) ?: 1) - 1
        if (left > 0) shown[one.stem] = left
        keep(one)
    }

    /** It is being loaded ahead, perhaps in vain. */
    fun ahead(account: Int, message: MessageObject) = each(account, message) { keep(it) }

    /** Everything except what is on the screen; [done] gets the number of freed bytes. */
    fun clear(done: (Long) -> Unit) = queue.postRunnable {
        val freed = round(true)
        AndroidUtilities.runOnUIThread { done(freed) }
    }

    private fun each(account: Int, message: MessageObject, what: (One) -> Unit) {
        val all = parts(account, message)
        queue.postRunnable {
            all.forEach(what)
            plan()
        }
    }

    private fun parts(account: Int, message: MessageObject): List<One> {
        val found = LinkedHashMap<String, One>()
        fun sizes(all: List<TLRPC.PhotoSize>?) = all?.forEach { size ->
            val place = size.location ?: return@forEach
            if (size is TLRPC.TL_photoStrippedSize || size is TLRPC.TL_photoPathSize || place.volume_id == 0L) return@forEach
            val stem = "${place.volume_id}_${place.local_id}"
            found[stem] = One(stem, FileLoader.getAttachFileName(size), account = account)
        }
        val media = message.messageOwner?.media
        for (document in listOfNotNull(message.document) + media?.alt_documents.orEmpty()) {
            val stem = "${document.dc_id}_${document.id}"
            found[stem] = One(stem, FileLoader.getAttachFileName(document), document.id, document.dc_id, account)
            sizes(document.thumbs)
        }
        sizes(media?.video_cover?.sizes)
        sizes(message.photoThumbs)
        return found.values.filter { it.name.isNotEmpty() }
    }

    /** False for a file that was on the phone before the clips came to it. */
    private fun keep(one: One): Boolean {
        if (one.stem in foreign) return false
        if (!kept.contains(one.stem) && places(one, false).any { it.exists() }) {
            foreign.add(one.stem)
            return false
        }
        kept.edit().putString(one.stem, "${System.currentTimeMillis()}|${one.account}|${one.id}|${one.dc}|${one.name}").apply()
        return true
    }

    private fun read(stem: String, text: Any?): One? {
        val part = (text as? String)?.split('|', limit = 5)?.takeIf { it.size == 5 } ?: return null
        return One(stem, part[4], part[2].toLongOrNull() ?: 0, part[3].toIntOrNull() ?: 0, part[1].toIntOrNull() ?: 0, part[0].toLongOrNull() ?: 0)
    }

    private fun places(one: One, unfinished: Boolean): List<File> {
        val names = if (unfinished) listOf(one.name, one.stem + ".temp", one.stem + "_64.pt", one.stem + "_64.preload", one.stem + "_64.iv") else listOf(one.name)
        val folders = intArrayOf(
            FileLoader.MEDIA_DIR_CACHE, FileLoader.MEDIA_DIR_IMAGE, FileLoader.MEDIA_DIR_VIDEO, FileLoader.MEDIA_DIR_DOCUMENT,
            FileLoader.MEDIA_DIR_FILES, FileLoader.MEDIA_DIR_IMAGE_PUBLIC, FileLoader.MEDIA_DIR_VIDEO_PUBLIC,
        ).map { FileLoader.checkDirectory(it) }.filterNotNull().distinct()
        val found = folders.flatMapTo(ArrayList()) { folder -> names.map { File(folder, it) } }
        if (one.id != 0L) {
            // a document may have been given a name of its own
            val base = FileLoader.getInstance(one.account).fileDatabase
            for (type in intArrayOf(FileLoader.MEDIA_DIR_VIDEO, FileLoader.MEDIA_DIR_DOCUMENT)) {
                val path = base.getPath(one.id, one.dc, type, true)
                if (!path.isNullOrEmpty() && !base.isLocallyCreated(path)) found.add(File(path))
            }
        }
        return found
    }

    private fun plan() {
        if (planned || ClipsConfig.keepMinutes == 0 || kept.all.isEmpty()) return
        planned = true
        queue.postRunnable({
            planned = false
            round(false)
        }, ROUND)
    }

    private fun round(all: Boolean): Long {
        val minutes = ClipsConfig.keepMinutes
        if (!all && minutes == 0) return 0
        // a video opened from a chat may be the very one
        if (!all && PhotoViewer.hasInstance() && PhotoViewer.getInstance().isVisible) {
            plan()
            return 0
        }
        val now = System.currentTimeMillis()
        val idle = kept.all.mapNotNull { (stem, text) -> read(stem, text) }.filter { it.stem !in shown }.sortedByDescending { it.time }
        var stays = 0L
        var freed = 0L
        val gone = ArrayList<One>()
        val files = HashMap<Int, ArrayList<File>>()
        for (one in idle) {
            val mine = places(one, true).filter { it.exists() }
            val size = mine.sumOf { it.length() }
            // a clock that was moved back must not keep files for ever
            val old = now - one.time > minutes * 60_000L || one.time > now + 60_000L
            if (!all && !old && stays + size <= MOST) {
                stays += size
                continue
            }
            freed += size
            gone.add(one)
            files.getOrPut(one.account) { ArrayList() }.addAll(mine)
        }
        if (gone.isNotEmpty()) {
            kept.edit().apply { gone.forEach { remove(it.stem) } }.apply()
            AndroidUtilities.runOnUIThread {
                gone.forEach { FileLoader.getInstance(it.account).cancelLoadFile(it.name) }
                files.forEach { (account, list) -> FileLoader.getInstance(account).deleteFiles(list, 0) }
            }
        }
        plan()
        return freed
    }
}
