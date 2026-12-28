/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.tgnet.TLRPC
import java.util.Calendar

/** Counts what has been read of a chat. Nothing of the texts is kept, only numbers and the ids of posts. */
class Numbers(val dialog: Long) {
    enum class Kind(val title: Int, val icon: Int) {
        TEXT(R.string.NgramNumbersTexts, R.drawable.msg_message), PHOTO(R.string.NgramNumbersPhotos, R.drawable.msg_photos), VIDEO(R.string.NgramNumbersVideos, R.drawable.msg_video),
        VOICE(R.string.NgramNumbersVoices, R.drawable.msg_voice_unmuted), ROUND(R.string.NgramNumbersRounds, R.drawable.msg_videocall), STICKER(R.string.NgramNumbersStickers, R.drawable.msg_sticker),
        GIF(R.string.NgramNumbersGifs, R.drawable.msg_gif), MUSIC(R.string.NgramNumbersMusic, R.drawable.msg_filled_data_music), FILE(R.string.NgramNumbersFiles, R.drawable.msg_sendfile), OTHER(R.string.NgramStarsOther, R.drawable.msg_customize)
    }

    class Post(val id: Int, val date: Int, val reactions: Map<String, Int>, val views: Int, val forwards: Int, val replies: Int, val words: String) {
        val all = reactions.values.sum()
    }

    class Person(val id: Long) {
        var messages = 0
        var letters = 0
        var reactions = 0
        var voice = 0
    }

    var total = 0
        private set
    var first = 0
        private set
    var last = 0
        private set
    var voiceSeconds = 0L
        private set
    val kinds = IntArray(Kind.entries.size)
    val hours = IntArray(24)
    val days = IntArray(7)
    val people = HashMap<Long, Person>()
    val posts = ArrayList<Post>()
    val reactions = HashMap<String, Int>()
    private val calendar = Calendar.getInstance()

    fun add(message: TLRPC.Message) {
        if (message is TLRPC.TL_messageService || message is TLRPC.TL_messageEmpty) return
        total++
        first = if (first == 0) message.date else minOf(first, message.date)
        last = maxOf(last, message.date)
        calendar.timeInMillis = message.date * 1000L
        hours[calendar.get(Calendar.HOUR_OF_DAY)]++
        days[(calendar.get(Calendar.DAY_OF_WEEK) + 5) % 7]++
        val kind = kind(message)
        kinds[kind.ordinal]++
        val person = people.getOrPut(MessageObject.getPeerId(message.from_id ?: message.peer_id)) { Person(MessageObject.getPeerId(message.from_id ?: message.peer_id)) }
        person.messages++
        person.letters += message.message?.length ?: 0
        if (kind == Kind.VOICE || kind == Kind.ROUND) {
            val seconds = message.media?.document?.let { MessageObject.getDocumentDuration(it) }?.toInt() ?: 0
            person.voice += seconds
            voiceSeconds += seconds
        }
        val own = HashMap<String, Int>()
        for (one in message.reactions?.results.orEmpty()) {
            val name = when (val it = one.reaction) {
                is TLRPC.TL_reactionEmoji -> it.emoticon
                is TLRPC.TL_reactionPaid -> "⭐"
                is TLRPC.TL_reactionCustomEmoji -> CUSTOM
                else -> continue
            }
            own[name] = (own[name] ?: 0) + one.count
            reactions[name] = (reactions[name] ?: 0) + one.count
        }
        person.reactions += own.values.sum()
        if (own.isNotEmpty() || message.views > 0 || message.forwards > 0 || (message.replies?.replies ?: 0) > 0)
            posts.add(Post(message.id, message.date, own, message.views, message.forwards, message.replies?.replies ?: 0, AndroidUtilities.replaceNewLines(message.message.orEmpty().take(90)).toString()))
    }

    private fun kind(message: TLRPC.Message): Kind {
        val media = message.media
        if (media == null || media is TLRPC.TL_messageMediaEmpty || media is TLRPC.TL_messageMediaWebPage) return Kind.TEXT
        if (media is TLRPC.TL_messageMediaPhoto) return Kind.PHOTO
        val document = media.document ?: return Kind.OTHER
        return when {
            MessageObject.isVoiceDocument(document) -> Kind.VOICE
            MessageObject.isRoundVideoDocument(document) -> Kind.ROUND
            MessageObject.isStickerDocument(document) || MessageObject.isAnimatedStickerDocument(document, true) || MessageObject.isVideoStickerDocument(document) -> Kind.STICKER
            MessageObject.isGifDocument(document) -> Kind.GIF
            MessageObject.isMusicDocument(document) -> Kind.MUSIC
            MessageObject.isVideoDocument(document) -> Kind.VIDEO
            else -> Kind.FILE
        }
    }

    enum class Order(val title: Int, val of: (Post) -> Int) {
        REACTIONS(R.string.NgramNumbersByReactions, { it.all }), VIEWS(R.string.NgramNumbersByViews, { it.views }),
        FORWARDS(R.string.NgramNumbersByForwards, { it.forwards }), REPLIES(R.string.NgramNumbersByReplies, { it.replies })
    }

    /** The best posts; [emoji] empty: all reactions together. */
    fun best(order: Order, emoji: String, count: Int): List<Pair<Post, Int>> = posts
        .map { it to if (order == Order.REACTIONS && emoji.isNotEmpty()) it.reactions[emoji] ?: 0 else order.of(it) }
        .filter { it.second > 0 }.sortedByDescending { it.second }.take(count)

    companion object {
        const val CUSTOM = "✨"
    }
}
