/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import org.telegram.messenger.ChatObject
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC

/** Videos of channels: the ones the user follows, or the ones Telegram recommends. Nothing is stored. */
class ClipsFeed(private val account: Int, private val added: Boolean, private val changed: () -> Unit) {

    val clips = ArrayList<MessageObject>()
    var loading = false
        private set
    var ended = false
        private set

    private val requests = HashSet<Int>()
    private val known = HashSet<Long>()
    private var rate = 0
    private var last: MessageObject? = null
    private var channels: ArrayDeque<TLRPC.Chat>? = null
    private var closed = false

    fun load() {
        if (loading || ended || closed) return
        loading = true
        if (added) loadAdded() else loadRecommended()
    }

    fun close() {
        closed = true
        requests.forEach { ConnectionsManager.getInstance(account).cancelRequest(it, true) }
        requests.clear()
    }

    fun hide(message: MessageObject) {
        clips.removeAll { it.dialogId == message.dialogId }
        channels?.removeAll { it.id == -message.dialogId }
        changed()
    }

    private fun send(request: TLObject, done: (TLObject?) -> Unit) {
        var id = 0
        id = ConnectionsManager.getInstance(account).sendRequest(request) { response, _ ->
            AndroidUtilities.runOnUIThread {
                requests.remove(id)
                if (!closed) done(response)
            }
        }
        requests.add(id)
    }

    private fun loadAdded() {
        val request = TLRPC.TL_messages_searchGlobal()
        request.broadcasts_only = true
        request.q = ""
        request.filter = TLRPC.TL_inputMessagesFilterVideo()
        request.limit = 30
        val from = last
        if (from != null) {
            request.offset_id = from.id
            request.offset_rate = rate
            request.offset_peer = MessagesController.getInstance(account).getInputPeer(from.dialogId)
        } else {
            request.offset_peer = TLRPC.TL_inputPeerEmpty()
        }
        send(request) { response ->
            val result = response as? TLRPC.messages_Messages
            val all = result?.let(::read) ?: emptyList()
            last = all.lastOrNull() ?: last
            rate = result?.next_rate ?: 0
            ended = all.isEmpty() || rate == 0
            finish(all.filter(::fits))
        }
    }

    private fun loadRecommended() {
        val waiting = channels
        if (waiting == null) {
            send(TLRPC.TL_channels_getChannelRecommendations()) { response ->
                val chats = (response as? TLRPC.messages_Chats)?.chats ?: ArrayList()
                MessagesController.getInstance(account).putChats(chats, false)
                channels = ArrayDeque(chats.shuffled())
                loading = false
                if (chats.isEmpty()) {
                    ended = true
                    changed()
                } else {
                    load()
                }
            }
            return
        }
        val some = List(minOf(4, waiting.size)) { waiting.removeFirst() }
        if (some.isEmpty()) {
            ended = true
            loading = false
            changed()
            return
        }
        val found = ArrayList<List<MessageObject>>()
        var left = some.size
        for (chat in some) {
            val request = TLRPC.TL_messages_search()
            request.peer = MessagesController.getInputPeer(chat)
            request.q = ""
            request.filter = TLRPC.TL_inputMessagesFilterVideo()
            request.limit = 8
            request.saved_reaction = null
            send(request) { response ->
                (response as? TLRPC.messages_Messages)?.let { found.add(read(it).filter(::fits).take(3)) }
                if (--left == 0) finish(List(3) { place -> found.mapNotNull { it.getOrNull(place) } }.flatten())
            }
        }
    }

    private fun read(result: TLRPC.messages_Messages): List<MessageObject> {
        val controller = MessagesController.getInstance(account)
        controller.putUsers(result.users, false)
        controller.putChats(result.chats, false)
        return result.messages.map { MessageObject(account, it, false, true) }
    }

    /** Not longer than three minutes, not a square note and not a GIF. */
    private fun fits(message: MessageObject): Boolean {
        val chat = MessagesController.getInstance(account).getChat(-message.dialogId) ?: return false
        return message.isVideo && !message.isRoundVideo && message.document != null && message.duration in 1.0..180.0 &&
            ChatObject.isChannelAndNotMegaGroup(chat) && !message.isSensitive && !message.hasMediaSpoilers()
    }

    private fun finish(more: List<MessageObject>) {
        loading = false
        val before = clips.size
        for (message in more) {
            if (known.add(message.document.id)) clips.add(message)
        }
        changed()
        if (clips.size - before < 3 && !ended) load()
    }

    companion object {
        fun isAvailable(account: Int) = UserConfig.getInstance(account).isClientActivated
    }
}
