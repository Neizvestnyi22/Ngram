/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.guard

import org.ngram.admin.Board
import org.ngram.debug.Checks.same

/** Checks of the warnings, and of the letters that only the author can open. */
internal object GuardChecks {
    fun run() {
        val author = Envelope.pair()
        val other = Envelope.pair()
        val text = Reports.write(-77, "Канал \u202Eзлой\n2", "bad_channel", Guard.Kind.SCAM, "Просит код из SMS")
        val sealed = Envelope.seal(text, listOf(other.public, author.public), 10)
        same("letter opens", Envelope.open(sealed, author.private, author.public, 10), text)
        same("for each reader", Envelope.open(sealed, other.private, other.public, 10), text)
        val stranger = Envelope.pair()
        same("not for a stranger", Envelope.open(sealed, stranger.private, stranger.public, 10), null)
        same("sent again by another", Envelope.open(sealed, author.private, author.public, 11), null)
        val i = sealed.length - 5
        same("changed on the way", Envelope.open(sealed.replaceRange(i, i + 1, if (sealed[i] == 'A') "B" else "A"), author.private, author.public, 10), null)
        same("cut", Envelope.open(sealed.take(60), author.private, author.public, 10), null)
        same("nonsense", Envelope.open("hello", author.private, author.public, 10), null)
        same("says nothing", "bad_channel" in sealed, false)
        same("key is read back", Envelope.reader(Envelope.write(author.public)) == author.public, true)
        same("not a key", Envelope.reader("AAAA"), null)
        val longest = Envelope.seal(Reports.write(-1, "ж".repeat(200), "a".repeat(32), Guard.Kind.OTHER, "ж".repeat(900)), listOf(author.public, other.public, stranger.public), 1)
        same("the longest fits", longest.length < 3900, true)
        val report = Reports.read(text, 1, 10, "A", 5)
        same("report", report?.let { "${it.dialog} ${it.title} ${it.username} ${it.kind}" }, "-77 Канал злой 2 bad_channel SCAM")
        same("bad name", Reports.read("""{"d":5,"n":"a/b?c","k":"NOPE"}""", 1, 1, "", 1)?.let { "${it.username} ${it.kind} ${it.title}" }, "null OTHER 5")
        same("no number", Reports.read("""{"t":"x"}""", 1, 1, "", 1), null)

        val board = Board.parse("""{"marks":{"-5":{"block":true,"kind":"SPAM","why":" ads ","at":3},"6":{"kind":"MISTAKE"},"x":{}},"seals":["short"]}""")
        same("warnings", board.marks.entries.sortedBy { it.key }.map { "${it.key} ${it.value.block} ${it.value.kind} ${it.value.why}" }, listOf("-5 true SPAM ads", "6 false OTHER null"))
        same("keys that are none", board.seals, emptyList<String>())
        val mark = Guard.Mark(true, Guard.Kind.VIRUS, "x", 9, 20)
        same("written and read", Guard.Mark.parse(mark.write()).let { "${it.block} ${it.kind} ${it.why} ${it.at} ${it.until}" }, "true VIRUS x 9 20")
        same("Telegram is safe", listOf(777000L, 42777L, 489000L, 0L).all(Guard::isSafe), true)
    }
}
