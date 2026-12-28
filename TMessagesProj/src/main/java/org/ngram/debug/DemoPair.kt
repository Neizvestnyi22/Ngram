/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.debug

import android.os.SystemClock
import org.json.JSONObject
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.BuildConfig
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessagesController
import org.telegram.messenger.UserConfig
import org.telegram.messenger.Utilities
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_update
import java.io.File
import java.io.OutputStream
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * "--es pair a" on one emulator and "--es pair b" on the other: a small program on the computer (Tools/ngram/relay.py) carries
 * messages between them, so that watching together is tried without accounts. Each phone sees the other one as Mark.
 */
object DemoPair {
    private const val VIDEO = 990_001
    private const val SONG = 990_002
    private var out: OutputStream? = null
    private var me = ""
    private val waiting = ConcurrentHashMap<Int, CompletableFuture<Int>>()
    private var asked = 0
    private val said = ArrayList<TLRPC.Message>()

    /** What the other phone plays, and the number of the message about it. */
    @Volatile
    private var song: Pair<Int, String>? = null

    @JvmStatic
    val on get() = BuildConfig.NGRAM_DEMO && me.isNotEmpty()

    @JvmStatic
    fun start(name: String) {
        if (on || !Demo.on()) return
        me = name
        thread(name = "pair video") {
            val video = file("pair.mp4")
            if (!video.exists()) try {
                val part = File(video.path + ".part")
                DemoClips.draw(part, 1, 640, 360, 180)
                part.renameTo(video)
            } catch (e: Exception) {
                FileLog.e(e)
            }
            FileLog.d("ngram.pair video ${video.length()}")
            // the list of chats is read first, and then both come as new messages
            SystemClock.sleep(6000)
            for (one in media()) bring { TL_update.TL_updateNewMessage().apply { message = one; pts = it; pts_count = 1 } }
        }
        thread(name = "pair") {
            while (true) {
                try {
                    Socket("10.0.2.2", 8765).use { socket ->
                        socket.tcpNoDelay = true
                        out = socket.getOutputStream()
                        write(JSONObject().put("kind", "hello").put("me", me))
                        FileLog.d("ngram.pair connected")
                        socket.getInputStream().bufferedReader().forEachLine(::hear)
                    }
                } catch (e: Exception) {
                    FileLog.e(e)
                }
                SystemClock.sleep(1000)
            }
        }
        thread(name = "pair log") {
            while (true) {
                SystemClock.sleep(500)
                AndroidUtilities.runOnUIThread {
                    val room = org.ngram.watch.Room.now ?: return@runOnUIThread
                    val screen = room.screen ?: return@runOnUIThread
                    // the moment by the clock of the room and by that of the computer, and where the player is
                    android.util.Log.i("ngram.pair", "$me room=${org.ngram.watch.Clock.now()} own=${System.currentTimeMillis()} error=${org.ngram.watch.Clock.error} pos=${screen.position} runs=${screen.running} drift=${room.drift}")
                }
            }
        }
    }

    @Synchronized
    private fun write(one: JSONObject) {
        out?.apply { write((one.toString() + "\n").toByteArray()); flush() }
    }

    private fun ask(one: JSONObject): Int {
        val number = synchronized(this) { ++asked }
        val answer = CompletableFuture<Int>().also { waiting[number] = it }
        return try {
            write(one.put("ask", number))
            answer.get(5, TimeUnit.SECONDS)
        } catch (e: Exception) {
            FileLog.e(e)
            0
        } finally {
            waiting.remove(number)
        }
    }

    private fun hear(line: String) {
        val one = JSONObject(line)
        if (one.has("answer")) {
            waiting[one.getInt("answer")]?.complete(one.optInt("id"))
            return
        }
        if (one.getString("kind") == "sing") {
            song = one.getInt("id") to one.getString("text")
            return
        }
        val kind = one.getString("kind")
        val number = one.getInt("id")
        val fresh = if (kind == "delete") null else keep(made(one, false))
        if (fresh == null) synchronized(said) { said.removeAll { it.id == number } }
        bring { step ->
            when (kind) {
                "send" -> TL_update.TL_updateNewMessage().apply { message = fresh; pts = step; pts_count = 1 }
                "edit" -> TL_update.TL_updateEditMessage().apply { message = fresh; pts = step; pts_count = 1 }
                else -> TL_update.TL_updateDeleteMessages().apply { messages.add(number); pts = step; pts_count = 1 }
            }
        }
    }

    private fun bring(make: (Int) -> TLRPC.Update) {
        AndroidUtilities.runOnUIThread {
            val update = make(Demo.next())
            val all = TLRPC.TL_updates().apply {
                updates.add(update)
                users.addAll(Demo.people())
                date = Demo.now()
            }
            Utilities.stageQueue.postRunnable { MessagesController.getInstance(UserConfig.selectedAccount).processUpdates(all, false) }
        }
    }

    private fun keep(message: TLRPC.Message): TLRPC.Message {
        synchronized(said) {
            said.removeAll { it.id == message.id }
            said.add(message)
            said.sortBy { it.id }
        }
        return message
    }

    private fun user(who: Long) = TLRPC.TL_peerUser().apply { user_id = who }

    private fun made(one: JSONObject, mine: Boolean) = TLRPC.TL_message().apply {
        id = one.getInt("id")
        from_id = user(if (mine) Demo.ME else Demo.MARK)
        peer_id = user(if (mine) Demo.MARK else Demo.ME)
        dialog_id = Demo.MARK
        out = mine
        flags = 256
        date = one.optInt("date", Demo.now())
        message = one.optString("text")
        if (one.optString("url").isNotEmpty()) {
            flags = flags or 128
            entities.add(TLRPC.TL_messageEntityTextUrl().apply { offset = one.getInt("from"); length = one.getInt("length"); url = one.getString("url") })
        }
        if (one.optInt("reply") != 0) {
            flags = flags or 8
            reply_to = TLRPC.TL_messageReplyHeader().apply { reply_to_msg_id = one.getInt("reply"); flags = flags or 16 }
        }
    }

    private fun write(kind: String, text: String, entities: List<TLRPC.MessageEntity>?): JSONObject {
        val link = entities?.firstNotNullOfOrNull { it as? TLRPC.TL_messageEntityTextUrl }
        return JSONObject().put("kind", kind).put("text", text).apply { if (link != null) put("url", link.url).put("from", link.offset).put("length", link.length) }
    }

    private fun mark(peer: TLRPC.InputPeer?) = peer?.user_id == Demo.MARK

    /** Null when it is not about the talk with Mark. */
    @JvmStatic
    fun answer(request: TLObject): TLObject? {
        if (!on) return null
        return when (request) {
            is TLRPC.TL_messages_sendMessage -> {
                if (!mark(request.peer)) return null
                val one = write("send", request.message, request.entities).put("reply", (request.reply_to as? TLRPC.TL_inputReplyToMessage)?.reply_to_msg_id ?: 0)
                val number = ask(one)
                if (number == 0) return null
                keep(made(one.put("id", number), true))
                TLRPC.TL_updateShortSentMessage().apply {
                    out = true
                    id = number
                    pts = Demo.next()
                    pts_count = 1
                    date = Demo.now()
                    entities = request.entities
                }
            }
            is TLRPC.TL_messages_editMessage -> {
                if (!mark(request.peer)) return null
                val one = write("edit", request.message, request.entities).put("id", request.id)
                synchronized(said) { said.firstOrNull { it.id == request.id }?.reply_to?.reply_to_msg_id?.let { one.put("reply", it) } }
                ask(one)
                val fresh = keep(made(one, true))
                TLRPC.TL_updates().apply {
                    date = Demo.now()
                    users.addAll(Demo.people())
                    updates.add(TL_update.TL_updateEditMessage().apply { message = fresh; pts = Demo.next(); pts_count = 1 })
                }
            }
            is TLRPC.TL_messages_deleteMessages -> {
                for (number in request.id) {
                    ask(JSONObject().put("kind", "delete").put("id", number))
                    synchronized(said) { said.removeAll { it.id == number } }
                }
                TLRPC.TL_messages_affectedMessages().apply { pts = Demo.next(); pts_count = 1 }
            }
            is TLRPC.TL_messages_getMessages -> TLRPC.TL_messages_messages().apply {
                messages.addAll((media() + synchronized(said) { said.toList() }).filter { it.id in request.id })
                users.addAll(Demo.people())
            }
            is TLRPC.TL_messages_getHistory -> {
                if (!mark(request.peer)) return null
                val all = (Demo.messages(Demo.MARK) + media() + synchronized(said) { said.toList() }).sortedByDescending { it.id }
                TLRPC.TL_messages_messages().apply {
                    val from = if (request.offset_id > 0) all.indexOfFirst { it.id < request.offset_id }.let { if (it < 0) all.size else it } else 0
                    messages.addAll(all.drop(maxOf(0, from + request.add_offset)).filter { it.id > request.min_id }.take(if (request.limit > 0) request.limit else 20))
                    users.addAll(Demo.people())
                    count = all.size
                }
            }
            else -> null
        }
    }

    // a video and a song that both phones have, under the same numbers; their files are laid beside by hand

    private fun file(name: String) = File(org.telegram.messenger.ApplicationLoader.applicationContext.getExternalFilesDir("pair"), name)

    private fun media(): List<TLRPC.Message> = listOf(VIDEO to "pair.mp4", SONG to "pair.wav").mapNotNull { (number, name) ->
        val from = file(name)
        if (!from.exists()) return@mapNotNull null
        val sound = number == SONG
        val document = TLRPC.TL_document().apply {
            id = number.toLong()
            access_hash = 1
            file_reference = ByteArray(0)
            dc_id = 2
            mime_type = if (sound) "audio/x-wav" else "video/mp4"
            date = Demo.now()
            attributes.add(if (sound) TLRPC.TL_documentAttributeAudio().apply { title = "Проверка"; performer = "Ngram"; duration = 180.0; flags = 3 }
            else TLRPC.TL_documentAttributeVideo().apply { supports_streaming = true; w = 640; h = 360; duration = 180.0 })
            attributes.add(TLRPC.TL_documentAttributeFilename().apply { file_name = name })
        }
        DemoClips.place(document, from)
        TLRPC.TL_message().apply {
            id = number - 45_000
            from_id = user(Demo.MARK)
            peer_id = user(Demo.ME)
            dialog_id = Demo.MARK
            flags = 256 or 512
            date = Demo.now() - 60
            message = if (sound) "" else "Фильм на вечер"
            media = TLRPC.TL_messageMediaDocument().apply { flags = 1; this.document = document; video = !sound }
        }
    }

    // what is listened to

    @JvmStatic
    fun sing(text: String): Int = ask(JSONObject().put("kind", "sing").put("text", text))

    @JvmStatic
    fun heard(user: Long): Pair<Int, String>? = if (user == Demo.MARK) song else null
}
