/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import org.telegram.messenger.MessageObject
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_keyboard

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

    val seconds get() = messages.first().duration.toFloat().coerceAtLeast(0f)

    /** The language of the caption as far as its letters tell. */
    val language: String? by lazy { text?.let(::languageOf) }

    /** The main one of the [topics]. */
    var topic: ClipsTopic? = null
        set(value) {
            if (fixed) return
            field = value
            topics = if (value == null) emptyList() else listOf(value) + (if (value in topics) topics - value else emptyList())
        }

    /** Everything it is about, the main one first. A post about a recipe from a journey is about both. */
    var topics: List<ClipsTopic> = emptyList()
        private set

    /** Somebody has said what it is about: neither the words nor the cover change that. */
    var fixed = false
        private set

    fun fix(all: List<ClipsTopic>) {
        fixed = false
        about(all)
        guessed = false
        fixed = true
    }

    fun about(all: List<ClipsTopic>) {
        if (fixed) return
        topics = all
        topic = all.firstOrNull()
    }

    private var counted: Pair<String?, Int>? = null

    /** How many hashtags the caption has. */
    val tags: Int
        get() {
            val now = text
            return counted?.takeIf { it.first == now }?.second ?: (if (now == null || '#' !in now) 0 else HASHTAG.findAll(now).count()).also { counted = now to it }
        }

    val forwarded get() = messages.first().messageOwner.fwd_from != null

    /** Calls somewhere: by a button with a link or by an invitation to a private channel. */
    val calls: Boolean
        get() = messages.any { message ->
            (message.messageOwner.reply_markup as? TLRPC.TL_replyInlineMarkup)?.rows?.any { row -> row.buttons.any { it.type is TL_keyboard.TL_inlineButtonTypeUrl } } == true ||
                message.messageOwner.entities?.any { it is TLRPC.TL_messageEntityTextUrl && INVITE in it.url.orEmpty() } == true
        } || text?.contains(INVITE) == true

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
        /** A tag has a letter in it: #1 is only a number. */
        private val HASHTAG = Regex("(?<![\\p{L}\\p{N}_&/])#[\\p{N}_]*\\p{L}[\\p{L}\\p{N}_]*")
        private const val INVITE = "t.me/+"

        /** A guess by the letters: enough to tell apart the languages that one user meets. */
        fun languageOf(text: String): String? {
            val letters = text.lowercase().filter { it.isLetter() }.take(400)
            if (letters.length < 12) return null
            fun share(test: (Char) -> Boolean) = letters.count(test) / letters.length.toFloat()
            return when {
                share { it in 'а'..'я' || it in "ёіїєґўјљњћџђ" } > .5f -> when {
                    letters.any { it in "їєґ" } || letters.any { it == 'і' } && letters.none { it in "ыў" } -> "uk"
                    'ў' in letters -> "be"
                    letters.any { it in "јљњћџђ" } -> "sr"
                    else -> "ru"
                }
                share { it in '\u0600'..'\u06FF' } > .5f -> if (letters.any { it in "پچژگ" }) "fa" else "ar"
                share { it in '\u0590'..'\u05FF' } > .5f -> "he"
                share { it in '\u0900'..'\u097F' } > .5f -> "hi"
                share { it in '\uAC00'..'\uD7AF' } > .3f -> "ko"
                share { it in '\u3040'..'\u30FF' } > .1f -> "ja"
                share { it in '\u4E00'..'\u9FFF' } > .3f -> "zh"
                share { it in 'a'..'z' } > .6f -> if (letters.any { it in "ğışİ" }) "tr" else if (letters.any { it in "ąęłśżźćń" }) "pl" else if (letters.any { it in "ñ¿" }) "es" else if (letters.any { it in "ãõ" }) "pt" else if ('ß' in letters || letters.count { it in "äöü" } > 2) "de" else byWords(text) ?: "latin"
                else -> null
            }
        }

        private val COMMON = mapOf(
            "en" to setOf("the", "and", "of", "to", "is", "with", "for", "this", "that", "you", "are", "it"),
            "es" to setOf("el", "los", "las", "una", "que", "por", "para", "con", "del", "es", "como", "y"),
            "pt" to setOf("os", "uma", "que", "para", "com", "do", "da", "em", "mais", "por", "e", "voce"),
            "fr" to setOf("le", "les", "des", "une", "est", "et", "pour", "dans", "que", "du", "sur", "avec"),
            "de" to setOf("der", "die", "das", "und", "ist", "mit", "ein", "eine", "nicht", "von", "zu", "auf"),
            "it" to setOf("il", "gli", "una", "che", "di", "per", "con", "del", "della", "sono", "e", "non"),
            "tr" to setOf("ve", "bir", "bu", "ile", "da", "de", "daha", "olan", "gibi", "ne"),
            "pl" to setOf("i", "w", "na", "z", "do", "nie", "to", "jest", "o", "od"),
        )

        /** Latin letters without marks: the small words tell the language, when one is clearly ahead. */
        private fun byWords(text: String): String? {
            val words = text.lowercase().take(600).split(Regex("[^\\p{L}]+"))
            val found = COMMON.map { (language, common) -> language to words.count { it in common } }.sortedByDescending { it.second }
            return found[0].first.takeIf { found[0].second >= 2 && found[0].second > found[1].second }
        }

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
