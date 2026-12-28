/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.util.Xml
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLoader
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_iv
import org.telegram.ui.Components.MarkdownParser
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.Calendar
import java.util.TimeZone
import java.util.zip.ZipFile

/** Documents, tables, slides and books are read on the phone and shown as an article, without other apps. PDF, Markdown and code open by themselves already. */
object Documents {
    private val KINDS = setOf("docx", "xlsx", "pptx", "odt", "ods", "odp", "epub", "fb2", "csv", "tsv", "zip", "jar", "html", "htm", "eml", "rtf")
    private const val LARGEST = 40L * 1024 * 1024
    private const val PART = 24L * 1024 * 1024
    private const val LETTERS = 900_000
    private const val ROWS = 600
    private const val COLUMNS = 16

    private fun kind(message: MessageObject) = FileLoader.getDocumentFileName(message.document).orEmpty().substringAfterLast('.', "").lowercase()

    @JvmStatic
    fun on(message: MessageObject?): Boolean = message?.document != null && Features.on(Feature.DOCUMENTS) && kind(message) in KINDS && message.document.size <= LARGEST

    /** Runs in the background; null when the file could not be read. */
    @JvmStatic
    fun page(message: MessageObject, file: File?): TLRPC.WebPage? {
        if (file == null || file.length() > LARGEST) return null
        val name = FileLoader.getDocumentFileName(message.document).orEmpty()
        val out = Text()
        when (val kind = kind(message)) {
            "csv", "tsv" -> table(csv(text(file.inputStream().use { it.readAtMost(PART) }), kind == "tsv"), out)
            "html", "htm" -> page(text(file.inputStream().use { it.readAtMost(PART) }), out)
            "eml" -> letter(text(file.inputStream().use { it.readAtMost(PART) }), out)
            "rtf" -> rich(file.inputStream().use { it.readAtMost(PART) }, out)
            "fb2" -> file.inputStream().use { book(it, out) }
            else -> ZipFile(file).use { zip ->
                when (kind) {
                    "docx" -> word(zip, out)
                    "xlsx" -> sheets(zip, out)
                    "pptx" -> slides(zip, out)
                    "epub" -> epub(zip, out)
                    "zip", "jar" -> list(zip, out)
                    else -> open(zip, out)
                }
            }
        }
        val body = out.toString().trim()
        if (body.isEmpty()) return null
        val page = TL_iv.TL_page()
        page.local = file
        page.url = name
        MarkdownParser.parse(body, page.blocks)
        return TLRPC.TL_webPage().apply {
            url = name
            display_url = name
            title = name
            flags = flags or TLObject.FLAG_2 or TLObject.FLAG_10
            cached_page = page
        }
    }

    /** Markdown is only the way to the article: whatever the document holds must not turn into marks of its own. */
    private class Text {
        private val out = StringBuilder()
        private var cut = false
        val full get() = out.length > LETTERS

        fun block(words: CharSequence, start: String = "") {
            if (words.isBlank()) return
            if (full) {
                if (!cut) out.append("\n\n*").append(safe(getString(R.string.NgramDocumentCut))).append("*\n\n")
                cut = true
                return
            }
            out.append("\n\n").append(start).append(words.trim())
        }

        fun line(words: CharSequence, start: String) {
            if (!full && words.isNotBlank()) out.append('\n').append(start).append(words.trim())
        }

        fun gap() { out.append("\n\n") }

        override fun toString() = out.toString()
    }

    private fun safe(text: String): String = buildString(text.length + 8) {
        for (c in text) {
            if (c in "\\`*_[]<>#|$~!") append('\\')
            append(if (c == '\n' || c == '\r') ' ' else c)
        }
    }

    private fun marked(text: String, bold: Boolean, italic: Boolean): String {
        val words = text.trim()
        if (words.isEmpty() || !bold && !italic) return safe(text)
        val mark = if (bold && italic) "***" else if (bold) "**" else "*"
        return text.takeWhile { it.isWhitespace() }.replace('\n', ' ') + mark + safe(words) + mark + text.takeLastWhile { it.isWhitespace() }.replace('\n', ' ')
    }

    private fun InputStream.readAtMost(most: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val part = ByteArray(32 * 1024)
        while (out.size() < most) {
            val n = read(part)
            if (n < 0) break
            out.write(part, 0, n)
        }
        return out.toByteArray()
    }

    private fun text(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (e: CharacterCodingException) {
        String(bytes, Charset.forName("windows-1251"))
    }.removePrefix("\uFEFF")

    /** The size is counted while unpacking: what an archive says about itself is not to be trusted. */
    private fun ZipFile.part(name: String): ByteArray? = getEntry(name)?.let { entry -> getInputStream(entry).use { it.readAtMost(PART) } }

    private fun parser(bytes: ByteArray): XmlPullParser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        setInput(bytes.inputStream(), null)
    }

    private inline fun walk(xml: XmlPullParser, open: (String) -> Unit, close: (String) -> Unit, words: (String) -> Unit) {
        while (true) {
            when (xml.next()) {
                XmlPullParser.START_TAG -> open(xml.name.substringAfter(':'))
                XmlPullParser.END_TAG -> close(xml.name.substringAfter(':'))
                XmlPullParser.TEXT -> words(xml.text.orEmpty())
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    private fun XmlPullParser.value(name: String): String? = (0 until attributeCount).firstOrNull { getAttributeName(it).substringAfter(':') == name }?.let(::getAttributeValue)

    private fun table(rows: List<List<String>>, out: Text) {
        val full = rows.filter { row -> row.any { it.isNotBlank() } }
        if (full.isEmpty()) return
        val wide = full.maxOf { row -> row.indexOfLast { it.isNotBlank() } + 1 }.coerceAtMost(COLUMNS)
        fun line(row: List<String>) = (0 until wide).joinToString(" | ", "| ", " |") { safe(row.getOrNull(it).orEmpty().trim()).ifEmpty { " " } }
        out.gap()
        out.line(line(full[0]), "")
        out.line("|" + " --- |".repeat(wide), "")
        for (row in full.drop(1).take(ROWS)) out.line(line(row), "")
        out.gap()
        if (full.size > ROWS + 1) out.block(safe(formatString(R.string.NgramDocumentRows, ROWS, full.size - 1)))
    }

    private fun csv(text: String, tabs: Boolean): List<List<String>> {
        val first = text.lineSequence().firstOrNull().orEmpty()
        val mark = if (tabs) '\t' else listOf(';', ',', '\t').maxBy { c -> first.count { it == c } }
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length && rows.size < ROWS * 20) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                c == '"' && (quoted || cell.isEmpty()) -> quoted = !quoted
                !quoted && c == mark -> { row.add(cell.toString()); cell.clear() }
                !quoted && c == '\n' -> { row.add(cell.toString()); cell.clear(); rows.add(row); row = ArrayList() }
                c != '\r' -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) rows.add(row.apply { add(cell.toString()) })
        return rows
    }

    private fun word(zip: ZipFile, out: Text) {
        val xml = parser(zip.part("word/document.xml") ?: return)
        val line = StringBuilder()
        var level = 0
        var item = false
        var bold = false
        var italic = false
        var inRun = false
        var inText = false
        var tables = 0
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        fun off() = xml.value("val").let { it == "0" || it == "false" }
        walk(xml, { tag ->
            when (tag) {
                "p" -> { line.clear(); level = 0; item = false }
                "pStyle" -> xml.value("val").orEmpty().lowercase().let { style -> level = if (style == "title") 1 else Regex("(?:heading|заголовок)?\\s*([1-6])$").matchEntire(style)?.groupValues?.get(1)?.toInt() ?: 0 }
                "numPr" -> item = true
                "r" -> { inRun = true; bold = false; italic = false }
                "b" -> if (inRun) bold = !off()
                "i" -> if (inRun) italic = !off()
                "t" -> inText = true
                "tab", "br" -> if (inRun) line.append(' ')
                "tbl" -> if (tables++ == 0) rows.clear()
                "tr" -> if (tables == 1) row = ArrayList()
                "tc" -> if (tables == 1) cell.clear()
            }
        }, { tag ->
            when (tag) {
                "t" -> inText = false
                "r" -> inRun = false
                "p" -> when {
                    tables > 0 -> cell.append(line).append(' ')
                    level > 0 -> out.block(line, "#".repeat(level) + " ")
                    item -> out.line(line, "- ")
                    else -> out.block(line)
                }
                "tc" -> if (tables == 1) row.add(cell.toString())
                "tr" -> if (tables == 1) rows.add(row)
                "tbl" -> if (--tables == 0) table(rows, out)
            }
        }) { words -> if (inText) line.append(if (tables > 0) words else marked(words, bold && level == 0, italic)) }
    }

    private fun sheets(zip: ZipFile, out: Text) {
        val shared = ArrayList<String>()
        zip.part("xl/sharedStrings.xml")?.let { bytes ->
            val xml = parser(bytes)
            val one = StringBuilder()
            var inText = false
            walk(xml, { if (it == "si") one.clear() else if (it == "t") inText = true }, { if (it == "si") shared.add(one.toString()) else if (it == "t") inText = false }) { if (inText) one.append(it) }
        }
        // styles that show a number as a day
        val days = HashSet<Int>()
        zip.part("xl/styles.xml")?.let { bytes ->
            val xml = parser(bytes)
            val own = HashSet<Int>()
            var inside = false
            var at = 0
            walk(xml, { tag ->
                when (tag) {
                    "numFmt" -> if (Regex("[dy]|m{3}", RegexOption.IGNORE_CASE).containsMatchIn(xml.value("formatCode").orEmpty().replace(Regex("\\[[^]]*]|\"[^\"]*\""), ""))) xml.value("numFmtId")?.toIntOrNull()?.let(own::add)
                    "cellXfs" -> inside = true
                    "xf" -> if (inside) { val id = xml.value("numFmtId")?.toIntOrNull() ?: 0; if (id in 14..17 || id == 22 || id in own) days.add(at); at++ }
                }
            }, { if (it == "cellXfs") inside = false }) {}
        }
        val names = ArrayList<String>()
        zip.part("xl/workbook.xml")?.let { bytes -> parser(bytes).let { xml -> walk(xml, { if (it == "sheet") names.add(xml.value("name").orEmpty()) }, {}) {} } }
        val files = zip.entries().asSequence().map { it.name }.filter { Regex("xl/worksheets/sheet\\d+\\.xml").matches(it) }.sortedBy { it.filter(Char::isDigit).toInt() }.toList()
        for ((i, file) in files.withIndex()) {
            val rows = ArrayList<List<String>>()
            var row = ArrayList<String>()
            var column = 0
            var type = ""
            var style = 0
            val value = StringBuilder()
            var inValue = false
            val xml = parser(zip.part(file) ?: continue)
            walk(xml, { tag ->
                when (tag) {
                    "row" -> row = ArrayList()
                    "c" -> {
                        value.clear()
                        type = xml.value("t").orEmpty()
                        style = xml.value("s")?.toIntOrNull() ?: 0
                        column = xml.value("r")?.takeWhile { it.isLetter() }?.fold(0) { all, c -> all * 26 + (c.uppercaseChar() - 'A' + 1) }?.minus(1) ?: row.size
                    }
                    "v", "t" -> inValue = true
                }
            }, { tag ->
                when (tag) {
                    "v", "t" -> inValue = false
                    "c" -> if (column in 0 until COLUMNS) {
                        while (row.size < column) row.add("")
                        val raw = value.toString()
                        row.add(when {
                            type == "s" -> shared.getOrNull(raw.toIntOrNull() ?: -1).orEmpty()
                            type == "b" -> if (raw == "1") "✓" else "✗"
                            type.isEmpty() && style in days -> raw.toDoubleOrNull()?.let(::day) ?: raw
                            type.isEmpty() || type == "n" -> number(raw)
                            else -> raw
                        })
                    }
                    "row" -> if (rows.size <= ROWS * 20) rows.add(row)
                }
            }) { if (inValue) value.append(it) }
            if (rows.isEmpty()) continue
            if (files.size > 1) out.block(safe(names.getOrNull(i).orEmpty().ifEmpty { "${i + 1}" }), "## ")
            table(rows, out)
        }
    }

    /** 0.30000000000000004 is only the way the file keeps 0.3. */
    private fun number(raw: String) = if (raw.length < 16) raw else raw.toBigDecimalOrNull()?.round(java.math.MathContext(12))?.stripTrailingZeros()?.toPlainString() ?: raw

    private fun day(number: Double): String {
        val at = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = Math.round((number - 25569) * 86400) * 1000 }
        val date = "%02d.%02d.%d".format(at.get(Calendar.DAY_OF_MONTH), at.get(Calendar.MONTH) + 1, at.get(Calendar.YEAR))
        return if (number % 1.0 == 0.0) date else date + " %02d:%02d".format(at.get(Calendar.HOUR_OF_DAY), at.get(Calendar.MINUTE))
    }

    private fun slides(zip: ZipFile, out: Text) {
        val files = zip.entries().asSequence().map { it.name }.filter { Regex("ppt/slides/slide\\d+\\.xml").matches(it) }.sortedBy { it.filter(Char::isDigit).toInt() }.toList()
        for ((i, file) in files.withIndex()) {
            out.block("${i + 1}", "### ")
            val xml = parser(zip.part(file) ?: continue)
            val line = StringBuilder()
            var title = false
            var inText = false
            walk(xml, { tag ->
                when (tag) {
                    "sp" -> title = false
                    "ph" -> title = xml.value("type").orEmpty().let { it == "title" || it == "ctrTitle" }
                    "p" -> line.clear()
                    "t" -> inText = true
                    "br" -> line.append(' ')
                }
            }, { if (it == "t") inText = false else if (it == "p") out.block(if (title && line.isNotBlank()) "**${line.trim()}**" else line) }) { if (inText) line.append(safe(it)) }
        }
    }

    /** Files of LibreOffice: texts, tables and slides are written alike. */
    private fun open(zip: ZipFile, out: Text) {
        val xml = parser(zip.part("content.xml") ?: return)
        val line = StringBuilder()
        var level = 0
        var inside = 0
        var list = 0
        var tables = 0
        var slide = 0
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var again = 1
        walk(xml, { tag ->
            when (tag) {
                "h" -> { line.clear(); level = xml.value("outline-level")?.toIntOrNull()?.coerceIn(1, 6) ?: 2; inside++ }
                "p" -> { line.clear(); level = 0; inside++ }
                "s" -> line.append(" ".repeat((xml.value("c")?.toIntOrNull() ?: 1).coerceIn(1, 40)))
                "tab", "line-break" -> line.append(' ')
                "list" -> list++
                "page" -> out.block("${++slide}", "### ")
                "table" -> if (tables++ == 0) { rows.clear(); xml.value("name")?.let { if (slide == 0) out.block(safe(it), "## ") } }
                "table-row" -> row = ArrayList()
                "table-cell", "covered-table-cell" -> { cell.clear(); again = xml.value("number-columns-repeated")?.toIntOrNull()?.coerceIn(1, COLUMNS) ?: 1 }
            }
        }, { tag ->
            when (tag) {
                "h", "p" -> {
                    inside--
                    when {
                        tables > 0 -> cell.append(line).append(' ')
                        level > 0 -> out.block(safe(line.toString()), "#".repeat(level) + " ")
                        list > 0 -> out.line(safe(line.toString()), "- ")
                        else -> out.block(safe(line.toString()))
                    }
                }
                "list" -> list--
                "table-cell", "covered-table-cell" -> repeat(again) { if (row.size < COLUMNS) row.add(cell.toString()) }
                "table-row" -> if (rows.size <= ROWS * 20) rows.add(row)
                "table" -> if (--tables == 0) table(rows, out)
            }
        }) { if (inside > 0) line.append(it) }
    }

    private fun book(stream: InputStream, out: Text) {
        val xml = Xml.newPullParser().apply { setInput(stream, null) }
        val line = StringBuilder()
        var titles = 0
        var skipped = 0
        var bold = 0
        var italic = 0
        var depth = 0
        var inside = 0
        walk(xml, { tag ->
            when (tag) {
                "description", "binary" -> skipped++
                "title" -> titles++
                "section" -> depth++
                "p", "v", "subtitle", "text-author" -> { line.clear(); inside++ }
                "strong" -> bold++
                "emphasis" -> italic++
            }
        }, { tag ->
            when (tag) {
                "description", "binary" -> skipped--
                "title" -> titles--
                "section" -> depth--
                "p", "v", "subtitle", "text-author" -> {
                    inside--
                    if (skipped == 0) out.block(line, if (titles > 0) "#".repeat((depth + 1).coerceIn(1, 4)) + " " else if (tag == "subtitle") "#### " else "")
                }
                "strong" -> bold--
                "emphasis" -> italic--
            }
        }) { if (inside > 0 && skipped == 0) line.append(marked(it, bold > 0 && titles == 0, italic > 0)) }
    }

    private fun epub(zip: ZipFile, out: Text) {
        val opf = zip.part("META-INF/container.xml")?.let { Regex("full-path=\"([^\"]+)\"").find(text(it))?.groupValues?.get(1) } ?: return
        val folder = opf.substringBeforeLast('/', "")
        val files = HashMap<String, String>()
        val order = ArrayList<String>()
        val xml = parser(zip.part(opf) ?: return)
        walk(xml, { tag ->
            if (tag == "item") files[xml.value("id").orEmpty()] = xml.value("href").orEmpty() else if (tag == "itemref") order.add(xml.value("idref").orEmpty())
        }, {}) {}
        for (id in order) {
            if (out.full) break
            val name = java.net.URLDecoder.decode((files[id] ?: continue).replace("+", "%2B"), "UTF-8")
            page(text(zip.part(if (folder.isEmpty()) name else "$folder/$name") ?: continue), out)
        }
    }

    private val TAG = Regex("<(/?)([a-zA-Z][a-zA-Z0-9:]*)[^>]*>|<!--.*?-->|<[!?][^>]*>", RegexOption.DOT_MATCHES_ALL)
    private val SIGN = Regex("&(#x?[0-9a-fA-F]+|[a-zA-Z]+);")
    private val SIGNS = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "mdash" to "—", "ndash" to "–", "laquo" to "«", "raquo" to "»", "hellip" to "…", "ldquo" to "“", "rdquo" to "”", "lsquo" to "‘", "rsquo" to "’", "copy" to "©", "shy" to "")

    private fun signs(text: String) = SIGN.replace(text) { m ->
        val name = m.groupValues[1]
        when {
            name.startsWith("#x") -> name.drop(2).toIntOrNull(16)
            name.startsWith("#") -> name.drop(1).toIntOrNull()
            else -> return@replace SIGNS[name] ?: m.value
        }?.takeIf { Character.isValidCodePoint(it) }?.let { String(Character.toChars(it)) }.orEmpty()
    }

    /** Chapters of books are not always strict XML, so tags are simply looked through. */
    private fun page(html: String, out: Text) {
        val from = html.indexOf("<body", ignoreCase = true).coerceAtLeast(0)
        val line = StringBuilder()
        var start = ""
        var bold = 0
        var italic = 0
        var skipped = 0
        var at = from
        fun flush() {
            if (start == "- ") out.line(line, start) else out.block(line, start)
            line.clear()
            start = ""
        }
        fun words(to: Int) {
            if (to > at && skipped == 0) line.append(marked(signs(html.substring(at, to)).replace(Regex("\\s+"), " "), bold > 0 && start.isEmpty(), italic > 0))
        }
        for (m in TAG.findAll(html, from)) {
            words(m.range.first)
            at = m.range.last + 1
            val closing = m.groupValues[1] == "/"
            when (val tag = m.groupValues[2].lowercase()) {
                "p", "div", "blockquote", "section", "ul", "ol", "tr", "table" -> flush()
                "h1", "h2", "h3", "h4", "h5", "h6" -> { flush(); if (!closing) start = "#".repeat(tag[1].digitToInt()) + " " }
                "li" -> { flush(); if (!closing) start = "- " }
                "br", "td" -> line.append(' ')
                "b", "strong" -> bold = (bold + if (closing) -1 else 1).coerceAtLeast(0)
                "i", "em" -> italic = (italic + if (closing) -1 else 1).coerceAtLeast(0)
                "style", "script" -> skipped = if (closing) 0 else 1
            }
        }
        words(html.length)
        flush()
    }

    /** A saved letter: who, when, what about, and the first part that has words. */
    private fun letter(raw: String, out: Text) {
        val all = raw.replace("\r\n", "\n")
        fun heads(part: String) = part.substringBefore("\n\n").replace(Regex("\n[ \t]+"), " ").lines().mapNotNull { line -> line.indexOf(':').takeIf { it > 0 }?.let { line.take(it).lowercase() to line.drop(it + 1).trim() } }.toMap()
        fun words(text: String) = WORD.replace(text.replace(Regex("\\?=\\s+=\\?"), "?==?")) { m ->
            try {
                val bytes = if (m.groupValues[2].equals("b", true)) android.util.Base64.decode(m.groupValues[3], android.util.Base64.DEFAULT) else quoted(m.groupValues[3].replace('_', ' '))
                String(bytes, charset(m.groupValues[1]))
            } catch (e: IllegalArgumentException) {
                m.groupValues[3]
            }
        }
        val top = heads(all)
        top["subject"]?.let { out.block(words(it), "# ") }
        for (name in listOf("from", "to", "date")) top[name]?.let { out.block(name.replaceFirstChar(Char::uppercase) + ": " + safe(words(it))) }
        fun body(part: String, deep: Int): Pair<Boolean, String>? {
            val head = heads(part)
            val kind = head["content-type"].orEmpty()
            val rest = part.substringAfter("\n\n", "")
            val edge = Regex("boundary=\"?([^\";]+)", RegexOption.IGNORE_CASE).find(kind)?.groupValues?.get(1)
            if (edge != null && deep < 5) {
                val inside = rest.split("--$edge").drop(1).filter { !it.startsWith("--") }.mapNotNull { body(it.trimStart('\n'), deep + 1) }
                return inside.firstOrNull { it.first } ?: inside.firstOrNull()
            }
            if (kind.isNotEmpty() && !kind.startsWith("text/", true)) return null
            val set = Regex("charset=\"?([^\";\\s]+)", RegexOption.IGNORE_CASE).find(kind)?.groupValues?.get(1) ?: "UTF-8"
            val text = try {
                when (head["content-transfer-encoding"].orEmpty().lowercase()) {
                    "base64" -> String(android.util.Base64.decode(rest, android.util.Base64.DEFAULT), charset(set))
                    "quoted-printable" -> String(quoted(rest.replace("=\n", "")), charset(set))
                    else -> rest
                }
            } catch (e: IllegalArgumentException) {
                rest
            }
            return kind.contains("html", true) to text
        }
        body(all, 0)?.let { (html, text) -> if (html) page(text, out) else text.split(Regex("\n\\s*\n")).forEach { out.block(safe(it.replace('\n', ' '))) } }
    }

    private fun quoted(text: String): ByteArray {
        val out = java.io.ByteArrayOutputStream(text.length)
        var i = 0
        while (i < text.length) {
            val code = if (text[i] == '=' && i + 2 < text.length) text.substring(i + 1, i + 3).toIntOrNull(16) else null
            if (code != null) { out.write(code); i += 3 } else { out.write(text[i].toString().toByteArray()); i++ }
        }
        return out.toByteArray()
    }

    /** Only the words and the paragraphs of RTF: its tables of fonts, colours and pictures are skipped. */
    private fun rich(bytes: ByteArray, out: Text) {
        val raw = String(bytes, Charsets.ISO_8859_1)
        var set = Charsets.ISO_8859_1
        Regex("\\\\ansicpg(\\d+)").find(raw)?.let { m -> runCatching { set = charset("windows-" + m.groupValues[1]) } }
        val line = StringBuilder()
        val skipped = ArrayDeque<Boolean>()
        var skip = false
        var after = 0
        fun flush() { if (line.isNotBlank()) out.block(safe(line.toString().trim())); line.clear() }
        for (m in RICH.findAll(raw)) {
            val (word, number, code, sign, brace) = m.destructured
            when {
                brace == "{" -> skipped.addLast(skip)
                brace == "}" -> skip = skipped.removeLastOrNull() ?: false
                word.isNotEmpty() -> when (word) {
                    "fonttbl", "colortbl", "stylesheet", "info", "pict", "object", "header", "footer", "themedata", "datastore", "latentstyles" -> skip = true
                    "par", "line", "row", "sect", "page" -> if (!skip) flush()
                    "tab", "cell" -> if (!skip) line.append(' ')
                    "u" -> if (!skip) { line.append(number.toIntOrNull()?.toChar() ?: ' '); after = 1 }
                }
                code.isNotEmpty() -> if (after > 0) after-- else if (!skip) line.append(String(byteArrayOf(code.toInt(16).toByte()), set))
                sign == "*" -> skip = true
                sign.isNotEmpty() -> if (!skip) line.append(if (sign == "~") " " else if (sign in "\\{}") sign else "")
                else -> if (!skip && m.value != "\n" && m.value != "\r") { if (after > 0) after-- else line.append(m.value) }
            }
        }
        flush()
    }

    private val WORD = Regex("=\\?([^?]+)\\?([bBqQ])\\?([^?]*)\\?=")
    private val RICH = Regex("\\\\([a-z]+)(-?\\d+)? ?|\\\\'([0-9a-fA-F]{2})|\\\\([^a-z'])|([{}])|[^\\\\{}]")

    private fun list(zip: ZipFile, out: Text) {
        val all = zip.entries().asSequence().filter { !it.isDirectory }.toList()
        out.block(safe(formatString(R.string.NgramDocumentFiles, all.size, AndroidUtilities.formatFileSize(all.sumOf { it.size.coerceAtLeast(0) }))))
        table(listOf(listOf(getString(R.string.NgramDocumentName), getString(R.string.NgramDocumentSize))) + all.sortedBy { it.name.lowercase() }.map { listOf(it.name, AndroidUtilities.formatFileSize(it.size.coerceAtLeast(0))) }, out)
    }
}
