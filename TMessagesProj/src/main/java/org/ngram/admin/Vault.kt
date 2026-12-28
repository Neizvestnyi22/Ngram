/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.content.Context
import org.json.JSONObject
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.DispatchQueue
import org.telegram.messenger.MessagesController
import org.telegram.messenger.MessagesStorage
import org.telegram.messenger.UserConfig
import org.telegram.messenger.Utilities
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_update
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A channel in Telegram as a place for the board. A public one is read by every copy of Ngram without joining. A private
 * one is seen by its admins only: it also holds their remarks, and what is meant for everybody is copied to GitHub.
 * The whole board is written anew as a few messages with one number and the old ones are deleted after that, so a
 * reader gets either the old board or the new one and never a half of it.
 */
internal object Vault {
    /** The [mark] tells the board from the copy of the settings, should both be in one channel. */
    class Place(val name: String, val id: Long, val mark: String = MARK) {
        val open get() = name.isNotEmpty()

        override fun toString() = "$name:$id"
    }

    class Refused(val text: String) : IOException(text)
    class Left : IOException()

    private const val MARK = "ngram"
    private const val PIECE = 3600
    private const val WAIT = 20L
    private val HEAD = Regex("([a-z-]+) (\\d+) (\\d+)/(\\d+) ([0-9a-f]{16})\n")

    /** The questions wait for their answers here, so nothing else is held up. */
    val queue by lazy { DispatchQueue("ngramBoard") }

    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_vault", Context.MODE_PRIVATE) }

    fun place(text: String?): Place? {
        val parts = text?.split(':') ?: return null
        val id = parts.getOrNull(1)?.toLongOrNull() ?: return null
        return if (parts.size == 2 && id > 0 && (parts[0].isEmpty() || parts[0].matches(NAME))) Place(parts[0], id) else null
    }

    val NAME = Regex("[A-Za-z][A-Za-z0-9_]{4,31}")

    /** [stopped] is asked while the answer is on its way, so that nobody waits for an answer that is not needed any more. */
    fun ask(account: Int, request: TLObject, stopped: () -> Boolean = { false }): TLObject {
        val latch = CountDownLatch(1)
        var answer: TLObject? = null
        var error: String? = null
        ConnectionsManager.getInstance(account).sendRequest(request, { response, problem ->
            answer = response
            error = problem?.text
            latch.countDown()
        }, ConnectionsManager.RequestFlagFailOnServerErrors)
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT)
        while (!latch.await(200, TimeUnit.MILLISECONDS)) {
            if (stopped()) throw Left()
            if (System.nanoTime() > end) throw IOException("No answer")
        }
        return answer ?: throw Refused(error ?: "EMPTY")
    }

    private fun input(id: Long, hash: Long) = TLRPC.TL_inputChannel().apply { channel_id = id; access_hash = hash }

    internal fun peer(account: Int, place: Place) = peer(place.id, hash(account, place))

    internal fun channel(account: Int, place: Place) = input(place.id, hash(account, place))

    private fun peer(id: Long, hash: Long) = TLRPC.TL_inputPeerChannel().apply { channel_id = id; access_hash = hash }

    /** Every account has a key of its own to a channel; it is kept, since asking for it often is not allowed. */
    private fun hash(account: Int, place: Place, again: Boolean = false): Long {
        val key = "hash_${UserConfig.getInstance(account).clientUserId}_${place.id}"
        if (!again && store.contains(key)) return store.getLong(key, 0)
        if (!place.open) {
            val chat = MessagesController.getInstance(account).getChat(place.id) ?: MessagesStorage.getInstance(account).getChatSync(place.id) ?: throw Refused("CHANNEL_PRIVATE")
            store.edit().putLong(key, chat.access_hash).apply()
            return chat.access_hash
        }
        val found = ask(account, TLRPC.TL_contacts_resolveUsername().apply { username = place.name }) as TLRPC.TL_contacts_resolvedPeer
        // the name may have gone to somebody else: the number tells
        val chat = found.chats.firstOrNull { it.id == place.id } ?: throw Refused("ANOTHER_CHANNEL")
        store.edit().putLong(key, chat.access_hash).apply()
        return chat.access_hash
    }

    private fun remember(account: Int, chat: TLRPC.Chat) =
        store.edit().putLong("hash_${UserConfig.getInstance(account).clientUserId}_${chat.id}", chat.access_hash).apply()

    /** Creates the channel: under the [name] chosen by the admin, or a private one. */
    fun create(account: Int, name: String?, title: String, about: String, group: Boolean = false): Place {
        val updates = ask(account, TLRPC.TL_channels_createChannel().apply { broadcast = !group; megagroup = group; this.title = title; this.about = about }) as TLRPC.Updates
        apply(account, updates)
        val chat = updates.chats.first()
        remember(account, chat)
        if (name == null) return Place("", chat.id)
        try {
            ask(account, TLRPC.TL_channels_updateUsername().apply { channel = input(chat.id, chat.access_hash); username = name })
        } catch (e: Refused) {
            // without a name nobody can read it: the empty channel must not stay behind
            ask(account, TLRPC.TL_channels_deleteChannel().apply { channel = input(chat.id, chat.access_hash) }).let { if (it is TLRPC.Updates) apply(account, it) }
            throw e
        }
        return Place(name, chat.id)
    }

    internal fun apply(account: Int, updates: TLRPC.Updates) {
        MessagesController.getInstance(account).processUpdates(updates, false)
        AndroidUtilities.runOnUIThread {
            MessagesController.getInstance(account).putUsers(updates.users, false)
            MessagesController.getInstance(account).putChats(updates.chats, false)
        }
        MessagesStorage.getInstance(account).putUsersAndChats(updates.users, updates.chats, true, true)
    }

    private class Piece(val message: Int, val number: Long, val index: Int, val count: Int, val sum: String, val text: String)

    private fun pieces(account: Int, place: Place): List<Piece> {
        var hash = hash(account, place)
        fun history(before: Int) = (ask(account, TLRPC.TL_messages_getHistory().apply { peer = peer(place.id, hash); limit = 100; offset_id = before }) as TLRPC.messages_Messages).messages
        val first = try {
            history(0)
        } catch (e: Refused) {
            if (!e.text.startsWith("CHANNEL_")) throw e
            hash = hash(account, place, true)
            history(0)
        }
        val found = ArrayList(find(first, place))
        // somebody may have written a lot under it
        var last = first
        var pages = 1
        while (whole(found) == null && last.size >= 100 && pages++ < 10) {
            last = history(last.last().id)
            found.addAll(find(last, place))
        }
        return found
    }

    private fun find(messages: List<TLRPC.Message>, place: Place): List<Piece> {
        return messages.mapNotNull { message ->
            val text = message.message ?: return@mapNotNull null
            val head = HEAD.matchAt(text, 0) ?: return@mapNotNull null
            val (mark, number, index, count, sum) = head.destructured
            if (mark != place.mark) return@mapNotNull null
            Piece(message.id, number.toLongOrNull() ?: return@mapNotNull null, index.toIntOrNull() ?: 0, count.toIntOrNull() ?: 0, sum, text.substring(head.range.last + 1))
        }
    }

    private fun sum(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    /** The newest board that is all there. */
    private fun whole(pieces: List<Piece>): String? {
        for ((_, parts) in pieces.groupBy { it.number }.toSortedMap(reverseOrder())) {
            val sorted = parts.distinctBy { it.index }.sortedBy { it.index }
            if (sorted.size != sorted[0].count || sorted[0].index != 1) continue
            val text = sorted.joinToString("") { it.text }
            if (sum(text) == sorted[0].sum) return text
        }
        return null
    }

    /** Null when nothing has been written yet. What has been damaged or deleted in the channel is taken from the last good copy. */
    fun read(account: Int, place: Place): String? {
        val key = "last_${place.mark}_${place.id}"
        val text = whole(pieces(account, place)) ?: return store.getString(key, null)
        if (store.getString(key, null) != text) store.edit().putString(key, text).apply()
        return text
    }

    fun write(account: Int, place: Place, all: JSONObject) {
        val old = pieces(account, place)
        val text = all.toString().replace("\\/", "/")
        val number = (old.maxOfOrNull { it.number } ?: 0) + 1
        val parts = split(text)
        if (parts.size > 50) throw Refused("TOO_LONG")
        val hash = hash(account, place)
        parts.forEachIndexed { i, part ->
            val sent = ask(account, TLRPC.TL_messages_sendMessage().apply {
                peer = peer(place.id, hash)
                message = "${place.mark} $number ${i + 1}/${parts.size} ${sum(text)}\n$part"
                random_id = Utilities.random.nextLong()
                no_webpage = true
                silent = true
            })
            if (sent is TLRPC.Updates) MessagesController.getInstance(account).processUpdates(sent, false)
        }
        // only what can be read back replaces the old one
        val now = pieces(account, place)
        if (whole(now) != text) throw Refused("NOT_READABLE")
        store.edit().putString("last_${place.mark}_${place.id}", text).apply()
        val gone = now.filter { it.number != number }.map { it.message }
        if (gone.isNotEmpty()) delete(account, place, gone)
    }

    /** On the phone and on the server. */
    private fun delete(account: Int, place: Place, messages: List<Int>) = AndroidUtilities.runOnUIThread {
        MessagesController.getInstance(account).deleteMessages(ArrayList(messages), null, null, -place.id, 0, true, 0)
    }

    // messages for people

    /** The number of the message that was written. */
    fun post(account: Int, place: Place, words: Words, quiet: Boolean = true): Int {
        val number = Utilities.random.nextLong()
        val sent = ask(account, TLRPC.TL_messages_sendMessage().apply {
            peer = peer(place.id, hash(account, place))
            message = words.toString()
            entities = words.entities
            flags = flags or 8
            random_id = number
            no_webpage = true
            silent = quiet
        })
        if (sent is TLRPC.TL_updateShortSentMessage) return sent.id
        val updates = sent as? TLRPC.Updates ?: return 0
        MessagesController.getInstance(account).processUpdates(updates, false)
        return updates.updates.filterIsInstance<TL_update.TL_updateMessageID>().firstOrNull { it.random_id == number }?.id ?: 0
    }

    /** False when there is no such message any more. */
    fun change(account: Int, place: Place, id: Int, words: Words): Boolean = try {
        val done = ask(account, TLRPC.TL_messages_editMessage().apply {
            peer = peer(place.id, hash(account, place))
            this.id = id
            message = words.toString()
            entities = words.entities
            flags = flags or 2048 or 8
            no_webpage = true
        })
        if (done is TLRPC.Updates) MessagesController.getInstance(account).processUpdates(done, false)
        true
    } catch (e: Refused) {
        if ("NOT_MODIFIED" !in e.text && "MESSAGE" !in e.text) throw e
        "NOT_MODIFIED" in e.text
    }

    fun pin(account: Int, place: Place, id: Int) {
        val done = ask(account, TLRPC.TL_messages_updatePinnedMessage().apply { peer = peer(place.id, hash(account, place)); this.id = id; silent = true })
        if (done is TLRPC.Updates) MessagesController.getInstance(account).processUpdates(done, false)
    }

    /** Deletes what is older than [before], in seconds; the settings and the messages in [keep] stay. */
    fun clean(account: Int, place: Place, before: Int, keep: Set<Int>): Int {
        val hash = hash(account, place)
        var gone = 0
        var from = 0
        repeat(20) {
            val list = (ask(account, TLRPC.TL_messages_getHistory().apply { peer = peer(place.id, hash); limit = 100; offset_id = from; offset_date = if (from == 0) before else 0 }) as TLRPC.messages_Messages).messages
            if (list.isEmpty()) return gone
            from = list.last().id
            val old = list.filter { it.date < before && it.id !in keep && it.id > 1 && HEAD.matchAt(it.message.orEmpty(), 0) == null }.map { it.id }
            if (old.isNotEmpty()) {
                delete(account, place, old)
                gone += old.size
            }
            if (list.size < 100) return gone
        }
        return gone
    }

    /** Telegram cuts spaces off the ends of a message, so a piece neither begins nor ends with one. */
    internal fun split(text: String): List<String> {
        val parts = ArrayList<String>()
        var at = 0
        while (at < text.length) {
            var end = minOf(text.length, at + PIECE)
            while (end < text.length && end > at + 1 && (text[end - 1].isWhitespace() || text[end].isWhitespace() || text[end].isLowSurrogate())) end--
            parts.add(text.substring(at, end))
            at = end
        }
        return parts
    }
}
