/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.tgnet.TLRPC

/**
 * Writes a saved chat: a page for any browser or plain text. All that comes from messages is put into the page as text only,
 * and the page may load nothing from the internet.
 */
class ChatPage(private val out: Writer, private val html: Boolean, private val name: (Long) -> String, private val face: (Long) -> String?) {
    /** A file next to the page: [path] is null when it was not saved. */
    class Attached(val path: String?, val title: String, val size: Long)

    private val clock = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val day = SimpleDateFormat("d MMMM yyyy", Locale.getDefault())
    private val stamp = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
    private val faces = HashSet<Long>()
    private var lastDay = ""
    private var lastFrom = 0L
    private var lastDate = 0

    // the beginnings of the last messages, for the answers to them
    private val said = object : LinkedHashMap<Int, String>(512, .75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, String>?) = size > 4000
    }

    fun begin(title: String) {
        if (!html) return out.run { write(title + "\n\n") }
        out.write(top(title))
        out.write("<header><h1>${esc(title)}</h1><input id=q type=search placeholder=\"${esc(getString(R.string.Search))}\"></header><main>")
    }

    fun end() {
        if (html) out.write("</main><script nonce=ngram>$SEARCH</script></body></html>")
    }

    fun add(message: MessageObject, attached: Attached?) {
        val owner = message.messageOwner
        val date = Date(owner.date * 1000L)
        val text = owner.message.orEmpty()
        val from = message.senderId
        val service = owner is TLRPC.TL_messageService
        val extra = extra(message)
        val brief = text.ifEmpty { attached?.title ?: message.messageText?.toString().orEmpty() }.lineSequence().first().take(80)
        val answered = (owner.reply_to as? TLRPC.TL_messageReplyHeader)?.reply_to_msg_id ?: 0
        val forwarded = if (owner.fwd_from != null) message.forwardedName.orEmpty() else ""
        val reactions = owner.reactions?.results.orEmpty().joinToString("  ") { ((it.reaction as? TLRPC.TL_reactionEmoji)?.emoticon ?: "★") + " " + it.count }
        if (!service) said[owner.id] = name(from) + ": " + brief

        if (!html) {
            out.write("[${stamp.format(date)}] ")
            if (service) out.write(message.messageText?.toString().orEmpty())
            else {
                out.write(name(from) + ":")
                if (forwarded.isNotEmpty()) out.write(" ↪ $forwarded:")
                said[answered]?.let { out.write(" ↩ «$it»") }
                attached?.let { out.write(" [" + it.title + (it.path?.let { path -> ", $path" } ?: "") + "]") }
                if (extra.isNotEmpty()) out.write(" $extra")
                if (text.isNotEmpty()) out.write(" $text")
                if (reactions.isNotEmpty()) out.write("  ($reactions)")
            }
            out.write("\n")
            return
        }
        val today = day.format(date)
        if (today != lastDay) {
            lastDay = today
            lastFrom = 0
            out.write("<div class=day>${esc(today)}</div>")
        }
        if (service) {
            lastFrom = 0
            return out.write("<div class=note id=m${owner.id}>${esc(message.messageText?.toString().orEmpty())}</div>")
        }
        val same = from == lastFrom && owner.date - lastDate < 600
        lastFrom = from
        lastDate = owner.date
        val colour = ((from % 7 + 7) % 7).toInt()
        out.write("<div class=\"m${if (message.isOutOwner) " o" else ""}${if (same) " s" else ""}\" id=m${owner.id}>")
        if (!same) {
            if (faces.add(from)) face(from)?.let { out.write("<style>.f$from{background-image:url(data:image/jpeg;base64,$it);color:transparent}</style>") }
            out.write("<div class=\"a c$colour f$from\">${esc(letters(name(from)))}</div>")
        }
        out.write("<div class=b>")
        if (!same) out.write("<div class=\"n t$colour\">${esc(name(from))}</div>")
        if (forwarded.isNotEmpty()) out.write("<div class=w>↪ ${esc(forwarded)}</div>")
        if (answered != 0) out.write("<a class=r href=\"#m$answered\">↩ ${esc(said[answered] ?: "…")}</a>")
        attached?.let { out.write(media(message, it)) }
        if (extra.isNotEmpty()) out.write("<div class=x>${if (extra.startsWith("https://")) "<a href=\"${esc(extra)}\" rel=noreferrer>${esc(extra)}</a>" else esc(extra)}</div>")
        if (text.isNotEmpty()) out.write("<div class=x>${rich(text, owner.entities.orEmpty())}</div>")
        if (reactions.isNotEmpty()) out.write("<div class=e>${esc(reactions)}</div>")
        out.write("<div class=d title=\"${esc(stamp.format(date))}\">${clock.format(date)}</div></div></div>\n")
    }

    private fun media(message: MessageObject, one: Attached): String {
        val label = esc(one.title) + if (one.size > 0) " · " + AndroidUtilities.formatFileSize(one.size) else ""
        val path = one.path?.let { esc(it) } ?: return "<div class=p>$label</div>"
        return when {
            message.isPhoto || message.isSticker && path.endsWith(".webp") -> "<a href=\"$path\"><img loading=lazy src=\"$path\" alt=\"\"${if (message.isSticker) " class=k" else ""}></a>"
            message.isVideo || message.isRoundVideo || message.isGif -> "<video controls preload=none src=\"$path\"${if (message.isRoundVideo) " class=v" else ""}></video>"
            message.isVoice || message.isMusic -> "<div class=p>$label</div><audio controls preload=none src=\"$path\"></audio>"
            else -> "<a class=p href=\"$path\">$label</a>"
        }
    }

    /** What a message has besides words and files. */
    private fun extra(message: MessageObject): String = when (val media = message.messageOwner.media) {
        is TLRPC.TL_messageMediaPoll -> media.poll?.let { poll -> poll.question?.text.orEmpty() + poll.answers.joinToString("") { "\n• " + it.text?.text.orEmpty() } }.orEmpty()
        is TLRPC.TL_messageMediaContact -> listOf(media.first_name, media.last_name, media.phone_number).filter { !it.isNullOrEmpty() }.joinToString(" ")
        is TLRPC.TL_messageMediaGeo, is TLRPC.TL_messageMediaVenue, is TLRPC.TL_messageMediaGeoLive -> media.geo?.let { "https://www.openstreetmap.org/?mlat=${it.lat}&mlon=${it._long}#map=16/${it.lat}/${it._long}" }.orEmpty()
        is TLRPC.TL_messageMediaDice -> media.emoticon + " " + media.value
        else -> ""
    }

    companion object {
        fun esc(text: String) = buildString(text.length + 16) {
            for (c in text) when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(c)
            }
        }

        private fun letters(name: String) = name.split(' ').filter { it.isNotEmpty() }.take(2).joinToString("") { it.substring(0, it.offsetByCodePoints(0, 1)) }.uppercase()

        /** Marks of a message may lie over each other: the text is cut where any of them begins or ends, so the tags are always whole. */
        fun rich(text: String, marks: List<TLRPC.MessageEntity>): String {
            if (marks.isEmpty()) return esc(text)
            val cuts = java.util.TreeSet(listOf(0, text.length))
            for (it in marks) {
                cuts.add(it.offset.coerceIn(0, text.length))
                cuts.add((it.offset + it.length).coerceIn(0, text.length))
            }
            return buildString {
                cuts.zipWithNext { from, to ->
                    val ends = ArrayList<String>()
                    for (mark in marks) {
                        if (mark.offset > from || mark.offset + mark.length < to) continue
                        val (open, close) = tag(mark, text.substring(mark.offset.coerceIn(0, text.length), (mark.offset + mark.length).coerceIn(0, text.length))) ?: continue
                        append(open)
                        ends.add(close)
                    }
                    append(esc(text.substring(from, to)))
                    ends.asReversed().forEach(::append)
                }
            }
        }

        private fun tag(mark: TLRPC.MessageEntity, text: String): Pair<String, String>? = when (mark) {
            is TLRPC.TL_messageEntityBold -> "<b>" to "</b>"
            is TLRPC.TL_messageEntityItalic -> "<i>" to "</i>"
            is TLRPC.TL_messageEntityUnderline -> "<u>" to "</u>"
            is TLRPC.TL_messageEntityStrike -> "<s>" to "</s>"
            is TLRPC.TL_messageEntitySpoiler -> "<span class=h tabindex=0>" to "</span>"
            is TLRPC.TL_messageEntityCode, is TLRPC.TL_messageEntityPre -> "<code>" to "</code>"
            is TLRPC.TL_messageEntityBlockquote -> "<span class=q>" to "</span>"
            is TLRPC.TL_messageEntityTextUrl -> link(mark.url.orEmpty())
            is TLRPC.TL_messageEntityUrl -> link(if ("://" in text) text else "https://$text")
            is TLRPC.TL_messageEntityEmail -> link("mailto:$text")
            is TLRPC.TL_messageEntityMention -> link("https://t.me/" + text.removePrefix("@"))
            else -> null
        }

        private fun link(address: String) = if (SAFE.any { address.startsWith(it, true) }) "<a href=\"${esc(address)}\" rel=noreferrer>" to "</a>" else null

        private val SAFE = arrayOf("https://", "http://", "mailto:", "tg://")

        /** The list of the saved chats. */
        fun index(title: String, chats: List<Triple<String, String, Int>>) = buildString {
            append(top(title)).append("<header><h1>").append(esc(title)).append("</h1></header><main>")
            for ((name, path, count) in chats) append("<a class=l href=\"").append(esc(path)).append("\"><b>").append(esc(name)).append("</b><span>").append(count).append("</span></a>")
            append("</main></body></html>")
        }

        private fun top(title: String) = "<!doctype html><html><head><meta charset=utf-8><meta name=viewport content=\"width=device-width,initial-scale=1\">" +
            "<meta http-equiv=Content-Security-Policy content=\"default-src 'none'; img-src 'self' data: file: blob:; media-src 'self' file: blob:; style-src 'unsafe-inline'; script-src 'nonce-ngram'\">" +
            "<title>${esc(title)}</title><style>$STYLE</style></head><body>"

        private const val SEARCH = "var q=document.getElementById('q'),t;q.oninput=function(){clearTimeout(t);t=setTimeout(function(){var w=q.value.toLowerCase();" +
            "document.querySelectorAll('.m,.note,.day').forEach(function(e){e.hidden=!!w&&(e.className=='day'||e.textContent.toLowerCase().indexOf(w)<0)})},200)}"

        private const val STYLE = ":root{--g:#e6ebee;--c:#fff;--o:#eeffde;--t:#111;--s:#7d8b95;--a:#2481cc}" +
            "@media(prefers-color-scheme:dark){:root{--g:#0e1621;--c:#182533;--o:#2b5278;--t:#f1f4f6;--s:#8b9cab;--a:#6ab3f3}}" +
            "*{box-sizing:border-box}body{margin:0;background:var(--g);color:var(--t);font:15px/1.4 system-ui,sans-serif}[hidden]{display:none!important}" +
            "header{position:sticky;top:0;z-index:2;background:var(--c);display:flex;gap:16px;align-items:center;padding:10px 16px;box-shadow:0 1px 3px #0002}" +
            "h1{font-size:18px;margin:0;flex:1;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}" +
            "input{border:0;border-radius:16px;padding:8px 14px;background:var(--g);color:inherit;font:inherit;width:42%;max-width:280px}" +
            "main{max-width:760px;margin:auto;padding:12px}.day,.note{width:max-content;max-width:90%;margin:12px auto;padding:3px 12px;border-radius:12px;background:#0003;color:#fff;font-size:13px;text-align:center}" +
            ".m{position:relative;padding-left:46px;margin-top:8px;display:flex}.m.s{margin-top:3px}.m.o .b{background:var(--o)}.m:target .b{outline:2px solid var(--a)}" +
            ".a{position:absolute;left:0;top:0;width:36px;height:36px;border-radius:50%;color:#fff;font:600 14px/36px system-ui;text-align:center;background-size:cover}" +
            ".b{background:var(--c);border-radius:12px;padding:7px 11px;max-width:560px;overflow-wrap:anywhere}.n{font-weight:600}.w,.d,.e{color:var(--s);font-size:13px}.d{text-align:right;font-size:12px}" +
            ".x{white-space:pre-wrap}.r{display:block;border-left:3px solid var(--a);padding:1px 8px;margin:3px 0;font-size:13px;text-decoration:none;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}" +
            "a{color:var(--a)}img,video{max-width:100%;max-height:420px;border-radius:8px;display:block;margin:3px 0}.k{max-height:180px}.v{width:240px;height:240px;object-fit:cover;border-radius:50%}audio{width:280px;max-width:100%}" +
            ".p{display:block;color:var(--a);padding:3px 0}code{background:#8882;border-radius:4px;padding:1px 4px}.q{border-left:3px solid var(--a);padding-left:8px}.h{background:var(--s);color:transparent;border-radius:4px}.h:hover,.h:focus{background:#8883;color:inherit}" +
            ".l{display:flex;justify-content:space-between;background:var(--c);padding:12px 16px;border-radius:12px;margin:6px 0;text-decoration:none}.l span{color:var(--s)}" +
            ".c0{background-color:#e17076}.c1{background-color:#faa774}.c2{background-color:#a695e7}.c3{background-color:#7bc862}.c4{background-color:#6ec9cb}.c5{background-color:#65aadd}.c6{background-color:#ee7aae}" +
            ".t0{color:#d3545b}.t1{color:#d87b29}.t2{color:#8a72dd}.t3{color:#4fad2d}.t4{color:#1fa3a5}.t5{color:#368ad1}.t6{color:#d4557f}"
    }
}
