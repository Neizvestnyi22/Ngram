/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.os.SystemClock
import android.util.Base64
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.DialogObject
import org.telegram.messenger.FileLoader
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.tgnet.TLRPC

/**
 * Saves chats of the user into a file: a page or plain text, with the files next to it when they are wanted. Secret chats and
 * chats where saving is forbidden are left out.
 */
class ChatCopy(private val job: ServerWork, private val chats: List<Long>) {
    class NoSpace : IOException()

    /** What is taken along; everything is kept for the next time. */
    enum class Part(val title: Int, private val usual: Boolean) {
        FACES(R.string.NgramCopyFaces, true), PHOTOS(R.string.NgramNumbersPhotos, false), VIDEOS(R.string.NgramNumbersVideos, false),
        VOICES(R.string.NgramNumbersVoices, false), FILES(R.string.NgramNumbersFiles, false), STICKERS(R.string.StickersName, false);

        var on: Boolean
            get() = ExtraConfig.flag("copy_$name", usual)
            set(value) = ExtraConfig.put("copy_$name", value)
    }

    companion object {
        val DEPTHS = listOf(100, 1000, 10000, Int.MAX_VALUE)
        var page: Boolean
            get() = ExtraConfig.flag("copy_page", true)
            set(value) = ExtraConfig.put("copy_page", value)
        var depth: Int
            get() = ExtraConfig.int("copy_depth", 1000)
            set(value) = ExtraConfig.put("copy_depth", value)
        var limit: Int
            get() = ExtraConfig.int("copy_limit", 20)
            set(value) = ExtraConfig.put("copy_limit", value)

        fun on() = Features.on(Feature.CHAT_COPY)

        @JvmStatic
        fun may(account: Int, dialog: Long): Boolean {
            if (dialog == 0L || DialogObject.isEncryptedDialog(dialog) || DialogObject.isFolderDialogId(dialog)) return false
            return !MessagesController.getInstance(account).isPeerNoForwards(dialog)
        }

        private const val ROOM = 150L * 1024 * 1024
    }

    private val account = job.account
    private val controller = MessagesController.getInstance(account)
    private val loader = FileLoader.getInstance(account)
    private val users = HashMap<Long, TLRPC.User>()
    private val groups = HashMap<Long, TLRPC.Chat>()
    private val faces = HashMap<Long, String?>()
    private var lostFaces = 0
    private val place = File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), "ngram_copy")
    private val parts = Part.entries.filter { it.on }.toSet()
    private var zip: ZipOutputStream? = null
    private var number = 0
    var count = 0
        private set

    /** The finished file. */
    fun run(): File {
        place.deleteRecursively()
        place.mkdirs()
        val many = chats.size > 1
        val withFiles = parts.any { it != Part.FACES }
        val title = if (many) "Telegram" else name(chats.first())
        val stamp = SimpleDateFormat("yyyy-MM-dd HH-mm", Locale.ROOT).format(Date())
        val end = if (page) "html" else "txt"
        val result = File(place, safe(title) + " " + stamp + "." + if (many || withFiles) "zip" else end)
        if (!many && !withFiles) {
            write(chats.first(), result, "")
            return result
        }
        try {
            ZipOutputStream(result.outputStream().buffered()).use { zip ->
                this.zip = zip
                val list = ArrayList<Triple<String, String, Int>>()
                chats.forEachIndexed { i, chat ->
                    val part = File(place, "part")
                    val before = count
                    lead = if (many) formatString(R.string.NgramCopyChat, i + 1, chats.size) + "\n" + name(chat) + "\n" else ""
                    try {
                        write(chat, part, if (many) "../" else "")
                    } catch (e: org.ngram.admin.Vault.Refused) {
                        // one chat that is closed to the user does not stop the others
                        if (!many) throw e
                        org.telegram.messenger.FileLog.e(e)
                        return@forEachIndexed
                    }
                    if (many && count == before) return@forEachIndexed
                    val path = if (many) "chats/${i + 1} ${safe(name(chat))}.$end" else "messages.$end"
                    list.add(Triple(name(chat), path, count - before))
                    zip.setLevel(Deflater.DEFAULT_COMPRESSION)
                    put(path, part)
                }
                if (many && page) {
                    zip.putNextEntry(ZipEntry("index.html"))
                    zip.write(ChatPage.index("Telegram", list.map { Triple(it.first, it.second.split('/').joinToString("/") { part -> android.net.Uri.encode(part) }, it.third) }).toByteArray())
                    zip.closeEntry()
                }
            }
        } catch (e: Throwable) {
            place.deleteRecursively()
            throw e
        }
        File(place, "part").delete()
        return result
    }

    private var lead = ""

    private fun name(id: Long): String = (if (id > 0) users[id] ?: controller.getUser(id) else groups[-id] ?: controller.getChat(-id))?.let { DialogObject.getName(it) }?.ifEmpty { null } ?: id.toString()

    private fun safe(name: String) = name.map { if (it.isLetterOrDigit() || it in " -_.()") it else ' ' }.joinToString("").replace(Regex(" +"), " ").trim(' ', '.').take(60).ifEmpty { "chat" }

    private fun room(more: Long = 0) {
        if (place.usableSpace < ROOM + more) throw NoSpace()
    }

    private fun history(chat: Long, set: TLRPC.TL_messages_getHistory.() -> Unit) =
        (job.ask { TLRPC.TL_messages_getHistory().apply { peer = controller.getInputPeer(chat); limit = 100; set() } } as TLRPC.messages_Messages).also { page ->
            page.users.forEach { users[it.id] = it }
            page.chats.forEach { groups[it.id] = it }
        }

    /** From the oldest message that is wanted to the newest one. */
    private fun write(chat: Long, file: File, up: String) {
        room()
        var last = 0
        val newest = history(chat) { limit = 1 }
        if (newest.messages.isEmpty()) return file.writeText("")
        val all = minOf(depth, maxOf(newest.count, newest.messages.size))
        if (depth < newest.count) last = history(chat) { limit = 1; add_offset = depth }.messages.firstOrNull()?.id ?: 0
        file.bufferedWriter().use { out ->
            val page = ChatPage(out, page, ::name) { if (Part.FACES in parts) face(it) else null }
            page.begin(name(chat))
            var done = 0
            while (true) {
                job.check()
                val from = last
                val got = history(chat) { offset_id = from + 1; add_offset = -100 }.messages.filter { it.id > from }.sortedBy { it.id }
                if (got.isEmpty()) break
                for (one in got) {
                    if (one is TLRPC.TL_messageEmpty) continue
                    one.dialog_id = chat
                    val message = MessageObject(account, one, users, groups, false, false)
                    page.add(message, attached(message, up))
                    count++
                    done++
                    job.say(lead + formatString(R.string.NgramNumbersRead, done) + if (done <= all) " / $all" else "")
                }
                last = got.last().id
                room()
                job.rest(150)
            }
            page.end()
        }
    }

    private fun attached(message: MessageObject, up: String): ChatPage.Attached? {
        val media = message.messageOwner.media ?: return null
        val photo = message.isPhoto && media is TLRPC.TL_messageMediaPhoto
        val document = if (media is TLRPC.TL_messageMediaDocument) message.document else null
        if (!photo && document == null) return null
        val picture = if (photo) FileLoader.getClosestPhotoSizeWithSize(message.photoThumbs, AndroidUtilities.getPhotoSize()) else null
        val size = document?.size ?: picture?.size?.toLong() ?: 0
        val part = when {
            photo -> Part.PHOTOS
            message.isVoice || message.isMusic || message.isRoundVideo -> Part.VOICES
            message.isVideo || message.isGif -> Part.VIDEOS
            message.isAnyKindOfSticker -> Part.STICKERS
            else -> Part.FILES
        }
        val own = document?.let { FileLoader.getDocumentFileName(it) }.orEmpty()
        val title = message.messageText?.toString().orEmpty().ifEmpty { getString(part.title) } + if (part == Part.FILES && own.isNotEmpty() && message.messageText?.toString() != own) " $own" else ""
        // what is to disappear is not kept
        val kept = part in parts && media.ttl_seconds == 0 && !message.isSecretMedia && !message.messageOwner.noforwards && size <= limit * 1024L * 1024L
        val path = if (kept) take(message, document, picture, size, own, part) else null
        return ChatPage.Attached(path?.let { up + it }, title, size)
    }

    private fun take(message: MessageObject, document: TLRPC.Document?, picture: TLRPC.PhotoSize?, size: Long, own: String, part: Part): String? {
        val zip = zip ?: return null
        // of a photo the same size is waited for that is loaded: a message may have a finer one as well
        val file = (if (document == null && picture != null) loader.getPathToAttach(picture) else loader.getPathToMessage(message.messageOwner)) ?: return null
        val there = wait(file, size) {
            if (document != null) loader.loadFile(document, message, FileLoader.PRIORITY_NORMAL, 0)
            else ImageLocation.getForObject(picture, message.photoThumbsObject)?.let { loader.loadFile(it, message, "jpg", FileLoader.PRIORITY_NORMAL, 0) }
        }
        if (!there) return null
        room(file.length())
        val end = own.substringAfterLast('.', "").takeIf { it.length in 1..5 && it.all(Char::isLetterOrDigit) } ?: file.extension.ifEmpty { "bin" }
        val base = if (part == Part.FILES) safe(own.substringBeforeLast('.')).replace(' ', '_') else part.name.lowercase()
        val path = "files/${++number}_$base.$end"
        // these are packed already
        zip.setLevel(Deflater.NO_COMPRESSION)
        put(path, file)
        return path
    }

    private fun put(path: String, file: File) {
        val zip = zip ?: return
        zip.putNextEntry(ZipEntry(path))
        file.inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
    }

    /** A small picture as text, once for each person. Without a connection it is not asked for again and again. */
    private fun face(id: Long): String? = faces.getOrPut(id) {
        if (lostFaces > 4) return@getOrPut null
        val who = (if (id > 0) users[id] ?: controller.getUser(id) else groups[-id] ?: controller.getChat(-id)) ?: return@getOrPut null
        val location = ImageLocation.getForUserOrChat(account, who, ImageLocation.TYPE_SMALL) ?: return@getOrPut null
        val file = loader.getPathToAttach(location.location ?: return@getOrPut null, "jpg", true) ?: return@getOrPut null
        if (!wait(file, 0) { loader.loadFile(location, who, "jpg", FileLoader.PRIORITY_HIGH, 1) }) {
            lostFaces++
            return@getOrPut null
        }
        Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
    }

    private fun wait(file: File, size: Long, load: () -> Unit): Boolean {
        fun ready() = file.exists() && file.length() > 0 && (size <= 0 || file.length() >= size)
        if (ready()) return true
        AndroidUtilities.runOnUIThread(load)
        val end = SystemClock.elapsedRealtime() + 8000 + size / 40
        while (SystemClock.elapsedRealtime() < end) {
            job.rest(100)
            if (ready()) return true
            if (!ApplicationLoader.isNetworkOnline()) return false
        }
        return false
    }
}
