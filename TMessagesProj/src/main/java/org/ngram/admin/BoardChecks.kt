/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import org.ngram.debug.Checks.same

/** The parts of the board that need neither the network nor an account. */
internal object BoardChecks {
    fun run() {
        val board = Board.parse(
            """{"kinds":{"k1":{"emoji":"5","text":"Friend","about":"Of the author"}},
            "badges":{"10":{"emoji":"1","text":"Own"},"-20":{"kind":"k1","text":"Mine"},"word":{"emoji":"1"},"30":{"text":"no emoji"}},
            "notices":[{"id":"a","at":5,"title":"One","url":"http://bad","loud":false,"languages":["ru"],"until":9},{"id":"b","at":0,"title":"no time"}],
            "off":["NOTICES",{"name":"SYNC_NOT_THERE"}],"update":{"version":"9.9"},"links":[{"title":"x","url":"javascript:1"},{"url":"https://a.b"}],"helpers":["7","x"]}"""
        )
        same("badges", board.badges.keys.sorted(), listOf(-20L, 10L))
        same("badge of a kind", board.badges[-20]?.first()?.let { "${it.emoji} ${it.text} ${it.about}" }, "5 Mine Of the author")
        same("notices", board.notices.map { "${it.id} ${it.url} ${it.loud}" }, listOf("a null false"))
        same("switched off", board.off.keys, setOf("NOTICES"))
        same("update", board.update?.version, "9.9")
        same("links", board.links.map { it.url }, listOf("https://a.b"))
        same("helpers", board.helpers, setOf(7L))
        same("empty board", Board.parse("{}").badges.size, 0)
        for (text in listOf("", "short", "word and ".repeat(2000), "\uD83D\uDE00".repeat(4000), " ".repeat(5000) + "x")) {
            val parts = Vault.split(text)
            same("pieces together", parts.joinToString("") == text, true)
            same("pieces fit", parts.all { it.length in 1..3700 }, true)
        }
        val days = mapOf(100L to 10, 103L to 40, 110L to 60)
        same("grown in a day", Stats.growth(days, 1, 110), 20)
        same("grown in a week", Stats.growth(days, 7, 110), 20)
        same("grown in ten days", Stats.growth(days, 10, 110), 50)
        same("nothing to compare with", Stats.growth(days, 30, 110), null)
        same("days", Stats.daily(days, 11, 110), listOf(0, 10, 10, 10, 3, 3, 3, 3, 3, 3, 3))
        same("written days", Stats.parse("1:2 x 3: 4:5"), mapOf(1L to 2, 4L to 5))
        same("private place", Vault.place(":123").toString(), ":123")
        same("open place", Vault.place("ngram_board:123")?.open, true)
        same("wrong place", Vault.place("a b:123"), null)
        val words = Words("Title").row("Name", "value").row("Empty", null).line("text").signed("*", "ngram_tag")
        val text = words.toString()
        same("words in bounds", words.entities.all { it.offset >= 0 && it.length > 0 && it.offset + it.length <= text.length }, true)
        same("empty row is left out", "Empty" in text, false)
        same("tag", text.endsWith("#ngram_tag"), true)
        val fault = Service.describe(IllegalStateException("secret text of a message"))
        same("a fault keeps no words", "secret" in fault, false)
        same("a fault names itself", "IllegalStateException" in fault, true)
    }
}
