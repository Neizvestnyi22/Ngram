/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import org.telegram.messenger.MessageObject
import org.telegram.tgnet.TLRPC

/** A post of a channel: a video, a photo or an album of them. */
class Clip(messages: List<MessageObject>) {

    /** In the order of the album. */
    var messages: List<MessageObject> = messages.sortedBy { it.id }
        private set

    /** An album found by a search may come without some of its parts. */
    var whole = messages.first().groupId == 0L

    val group = messages.first().groupId
    val dialog = messages.first().dialogId
    val channel = -dialog
    val id get() = messages.first().id
    val date get() = messages.first().messageOwner.date

    /** The message of the album that holds the reactions. */
    val main get() = messages.firstOrNull { !it.messageOwner.reactions?.results.isNullOrEmpty() } ?: messages.first()
    val captioned get() = messages.firstOrNull { !it.messageOwner.message.isNullOrEmpty() }
    val text get() = captioned?.messageOwner?.message
    val views get() = messages.maxOf { it.messageOwner.views }
    val forwards get() = messages.maxOf { it.messageOwner.forwards }
    val reactions get() = main.messageOwner.reactions?.results?.sumOf { it.count } ?: 0
    val replies get() = messages.firstNotNullOfOrNull { it.messageOwner.replies?.takeIf { all -> all.comments } }

    /** What is on the screen when the clip opens. */
    var part = 0

    var topic: ClipsTopic? = null

    /** What is said in the video, when it has been listened to. */
    var speech: String? = null

    /** The topic is only what the channel is thought to be about: the cover may say better. */
    var guessed = false

    /** How well it fits what the user asked the AI for, from 0 to 10. Null: the AI has not been asked. */
    var fit: Int? = null

    /** The same file may come from many channels. Zero: unknown. */
    val file get() = messages.first().let { it.document?.id ?: (it.messageOwner.media as? TLRPC.TL_messageMediaPhoto)?.photo?.id ?: 0L }

    private var cut: Pair<String?, Set<String>>? = null

    /** The words of the text for the taste, cut once: the order is counted often. */
    val stems: Set<String>
        get() {
            val now = text ?: speech
            return cut?.takeIf { it.first == now }?.second ?: Taste.stems(now).keys.also { cut = now to it }
        }

    /** Why it was chosen: a number of Reason in clips.rs. */
    var reason = 0

    fun complete(all: List<MessageObject>) {
        whole = true
        val old = messages.getOrNull(part)
        val known = messages.map { it.id }.toSet()
        messages = (messages + all.filter { it.id !in known }).sortedBy { it.id }
        part = messages.indexOf(old).coerceAtLeast(0)
    }

    companion object {
        /** Posts out of [messages], in the order in which they were met. */
        fun of(messages: List<MessageObject>): List<Clip> {
            val albums = LinkedHashMap<Any, ArrayList<MessageObject>>()
            for (message in messages) {
                val key: Any = if (message.groupId != 0L) message.dialogId to message.groupId else message.dialogId to message.id.toLong() + Long.MIN_VALUE
                albums.getOrPut(key) { ArrayList() }.add(message)
            }
            return albums.values.map { Clip(it) }
        }
    }
}
