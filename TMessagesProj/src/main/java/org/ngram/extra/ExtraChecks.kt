/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.ngram.debug.Checks.same
import org.ngram.feed.News
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.MessageObject
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_iv
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Documents that are read on the phone and the counting behind the news. */
internal object ExtraChecks {
    private fun read(name: String, write: (File) -> Unit): String {
        val file = File(ApplicationLoader.applicationContext.cacheDir, "check_$name")
        write(file)
        val message = MessageObject(UserConfig.selectedAccount, TLRPC.TL_message().apply {
            id = 1
            peer_id = TLRPC.TL_peerUser().apply { user_id = 1 }
            from_id = peer_id
            message = ""
            media = TLRPC.TL_messageMediaDocument().apply {
                document = TLRPC.TL_document().apply { mime_type = "application/octet-stream"; size = file.length(); attributes.add(TLRPC.TL_documentAttributeFilename().apply { file_name = name }) }
            }
        }, false, false)
        if (!Documents.on(message)) return "off"
        return try {
            Documents.page(message, file)?.cached_page?.blocks.orEmpty().joinToString("|") { words(it) }
        } catch (e: Exception) {
            e.toString()
        } finally {
            file.delete()
        }
    }

    private fun words(any: Any?): String = when (any) {
        null -> ""
        is String -> any
        is TL_iv.RichText -> org.telegram.ui.ArticleViewer.getPlainText(any)?.toString().orEmpty()
        is List<*> -> any.joinToString(" ") { words(it) }
        else -> any.javaClass.fields.filter { !java.lang.reflect.Modifier.isStatic(it.modifiers) && (TL_iv.RichText::class.java.isAssignableFrom(it.type) || List::class.java.isAssignableFrom(it.type)) }.joinToString(" ") { words(it.get(any)) }.trim()
    }

    /** What an own AI answers, through the reader of the editor. */
    private fun article() = org.telegram.messenger.AndroidUtilities.runOnUIThread {
        val html = "<h1>Coffee</h1><p>A <b>short</b> story</p><ul><li>beans</li><li>water</li></ul><ol><li>grind</li></ol><blockquote>Slowly</blockquote>" +
            "<table><tr><th>Kind</th><th>Time</th></tr><tr><td>V60</td><td>3 min</td></tr></table><hr><p>End</p>"
        val context = org.telegram.ui.LaunchActivity.instance ?: return@runOnUIThread
        val kinds = org.telegram.ui.iv.RichEditorListView.articleOf(context, org.telegram.messenger.UserConfig.selectedAccount, null, html).blocks.map { it.javaClass.simpleName.removePrefix("pageBlock") }
        android.util.Log.i("NgramCheck", "article of own AI: $kinds")
    }

    /** Writes a saved chat made of invented messages, to be looked at in a browser. */
    private fun page() {
        val account = org.telegram.messenger.UserConfig.selectedAccount
        fun one(number: Int, from: Long, words: String, date: Int, more: TLRPC.TL_message.() -> Unit = {}) = org.telegram.messenger.MessageObject(account, TLRPC.TL_message().apply {
            id = number
            from_id = TLRPC.TL_peerUser().apply { user_id = from }
            peer_id = TLRPC.TL_peerUser().apply { user_id = 1 }
            dialog_id = 1
            message = words
            this.date = date
            media = TLRPC.TL_messageMediaEmpty()
            more()
        }, false, false)
        for (html in listOf(true, false)) File(org.telegram.messenger.ApplicationLoader.applicationContext.filesDir, if (html) "ngram_page.html" else "ngram_page.txt").writer().use { out ->
            ChatPage(out, html, { if (it == 1L) "Alice Winter" else "Bob <script>" }, { null }).run {
                begin("Alice & Bob")
                add(one(1, 1, "Hello! See https://example.com and <b>this</b>", 1_790_000_000) {
                    entities.add(TLRPC.TL_messageEntityBold().apply { offset = 0; length = 5 })
                    entities.add(TLRPC.TL_messageEntityItalic().apply { offset = 3; length = 6 })
                    entities.add(TLRPC.TL_messageEntityUrl().apply { offset = 11; length = 19 })
                }, null)
                add(one(2, 2, "An answer\nin two lines", 1_790_000_100) { reply_to = TLRPC.TL_messageReplyHeader().apply { reply_to_msg_id = 1 } }, null)
                add(one(3, 2, "bad", 1_790_100_000) { entities.add(TLRPC.TL_messageEntityTextUrl().apply { offset = 0; length = 3; url = "javascript:alert(1)" }) }, null)
                add(one(4, 1, "", 1_790_100_050), ChatPage.Attached("files/report.pdf", "report.pdf", 1_500_000))
                add(one(5, 1, "", 1_790_100_060), ChatPage.Attached(null, "film.mp4", 900_000_000))
                end()
            }
        }
    }

    fun run() {
        same("html", read("a.html") { it.writeText("<html><head><title>x</title></head><body><h1>Head</h1><p>One <b>two</b></p><script>no()</script></body></html>") }, "Head|One two")
        same("letter", read("a.eml") { it.writeText("From: Ann <a@b.c>\r\nSubject: =?UTF-8?B?0J/RgNC40LLQtdGC?=\r\nContent-Type: text/plain; charset=UTF-8\r\nContent-Transfer-Encoding: quoted-printable\r\n\r\nCaf=C3=A9 is =\r\nopen\r\n") }.let { it.startsWith("Привет|") && it.endsWith("Café is open") }, true)
        same("rtf", read("a.rtf") { it.writeText("{\\rtf1\\ansi\\ansicpg1251{\\fonttbl{\\f0 Arial;}}\\f0 Hello \\u1084?\\'e8\\'f0\\par Second}") }, "Hello мир|Second")
        same("docx", read("a.docx") { file ->
            ZipOutputStream(file.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("word/document.xml"))
                zip.write("<w:document xmlns:w=\"w\"><w:body><w:p><w:r><w:t>First line</w:t></w:r></w:p><w:p><w:r><w:t>Second *line*</w:t></w:r></w:p></w:body></w:document>".toByteArray())
                zip.closeEntry()
            }
        }, "First line|Second *line*")
        same("csv", read("a.csv") { it.writeText("a,b\n1,\"x, y\"\n") }.contains("x, y"), true)

        same("markdown becomes a page", ArticleAi.page("# Title\n\nA **bold** word\n\n- one\n- two"), "<h1>Title</h1><p>A <b>bold</b> word</p><ul><li>one</li><li>two</li></ul>")
        same("no private details in a search", AiWeb.clean("weather  for @anna +380 67 123 45 67 a@b.co in Kyiv"), "weather for in Kyiv")
        same("read aloud by sentences", Reader.sentences("One two. Three! \uD83D\uDE00").size, 2)
        same("a link is only its site", ReadAloud.words("see https://www.example.org/a/b?c=1 now", emptyList()), "see example.org now")
        same("what is hidden is not said", ReadAloud.words("it was Tom", listOf(7 until 10)), "it was")
        same("no half of an emoji", ExteraServer.words("a".repeat(99) + "\uD83D\uDE00"), "a".repeat(99))
        same("a whole emoji stays", ExteraServer.words("b\u202E\uD83D\uDE00"), "b\uD83D\uDE00")
        same("words of a page", AiWeb.words("<head><style>a{}</style></head><h1>Title</h1><script>x</script><p>A &amp; B</p>"), "Title\nA & B")
        same("no pages at home", listOf("192.168.1.1", "10.0.0.1", "127.0.0.1", "169.254.1.1", "100.64.0.1", "8.8.8.8").map { AiWeb.open(java.net.InetAddress.getByName(it)) }, listOf(false, false, false, false, false, true))
        same("a page stays", ArticleAi.page("<h2>A</h2><p>b</p>"), "<h2>A</h2><p>b</p>")
        article()
        page()
        fun mark(e: TLRPC.MessageEntity, from: Int, long: Int) = e.apply { offset = from; length = long }
        same("a post as text", PostFile.text("Big news here\nsaid he", listOf(mark(TLRPC.TL_messageEntityBold(), 0, 9), mark(TLRPC.TL_messageEntityItalic(), 4, 4), mark(TLRPC.TL_messageEntityTextUrl().apply { url = "https://a.b" }, 9, 4), mark(TLRPC.TL_messageEntityBlockquote(), 14, 7))),
            "**Big _news_** [here](https://a.b)\n> said he")

        val news = "The city opened a new bridge over the river today after three years of work, and thousands of people came to see it"
        fun apart(a: String, b: String) = java.lang.Long.bitCount((News.print(a) ?: 0) xor (News.print(b) ?: 0))
        same("the same news", apart(news, "🔥 $news! https://t.me/other/12 @other") <= 6, true)
        same("other news", apart(news, "Scientists have found a way to store energy in cheap iron for months, which may help power stations in winter") > 6, true)
        same("a short text has no print", News.print("Good morning"), null)
        same("first sentence", News.first("The city has opened a new bridge over the river. It is long."), "The city has opened a new bridge over the river.")
        same("topic", News.topic("Yesterday the company Nvidia showed Rubin chips"), "Nvidia Rubin")
        same("topic without a call", News.topic("Марсоход прошёл отметку в 30 километров. Подписывайтесь @coffee_and_code"), "Марсоход километров")
        same("nothing but a call", News.topic("Подписывайтесь на канал!"), "")
        same("minutes", News.minutes("a".repeat(3300)), 3)
    }
}
