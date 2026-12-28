/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.unwrap

import android.graphics.RectF
import org.ngram.debug.Checks.same
import org.telegram.tgnet.TLRPC
import java.util.TimeZone

/** Checks of what is found on pictures and of cards that travel inside messages. Run only by a test build. */
internal object FindChecks {
    private val now = More.time(2026, 12, 28, 12, 0, TimeZone.getDefault())!!

    private fun all(vararg lines: String, code: String? = null): List<String> {
        val high = .8f / maxOf(1, lines.size)
        return Reading.all(lines.mapIndexed { i, text -> Line(text, RectF(.1f, .1f + i * high, .9f, .1f + i * high + high * .7f)) }, code, null, null, now)
            .filter { it.kind != Found.Kind.TEXT }.map { "${it.kind} ${it.first}|${it.second}|${it.third}" }
    }

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int) = More.time(year, month, day, hour, minute, TimeZone.getDefault())

    fun run() {
        same("a date in words", all("Jazz", "31 December 2030, 19:30"), listOf("EVENT ${at(2030, 12, 31, 19, 30)}|Jazz|"))
        same("a date without a year", all("Party", "Jan 5", "7 pm"), listOf("EVENT ${at(2027, 1, 5, 19, 0)}|Party|"))
        same("a date in numbers", all("Party", "05.01.2027 18:00"), listOf("EVENT ${at(2027, 1, 5, 18, 0)}|Party|"))
        same("a date that is over", all("Party", "05.01.2020 18:00"), emptyList<String>())
        same("no such date", all("Party", "31.02.2027 18:00"), emptyList<String>())
        same("an event in a code", all(code = "BEGIN:VCALENDAR\nBEGIN:VEVENT\nSUMMARY:Jazz\nDTSTART:20301231T193000\nLOCATION:Cafe\nEND:VEVENT\nEND:VCALENDAR"), listOf("EVENT ${at(2030, 12, 31, 19, 30)}|Jazz|Cafe"))
        same("a visiting card", all(code = "BEGIN:VCARD\nVERSION:3.0\nFN:Ann Lee\nTEL;TYPE=CELL:+44 20 7946 0958\nEND:VCARD"), listOf("PHONE +442079460958|Ann Lee|"))
        same("a short visiting card", all(code = "MECARD:N:Lee,Ann;TEL:+442079460958;;"), listOf("PHONE +442079460958|Ann Lee|"))
        same("mail", all("Write to ann.lee@example.com."), listOf("MAIL ann.lee@example.com||"))
        same("a name in Telegram", listOf(all("@durov"), all("t.me/telegram"), all("t.me/telegram/12")).map { it.firstOrNull() }, listOf("PROFILE durov||", "PROFILE telegram||", "POST telegram|12|"))
        same("a parcel", all("RR 473 124 829 GB"), listOf("PARCEL RR473124829GB||"))
        same("a parcel read wrong", all("RR 473 124 828 GB"), emptyList<String>())
        same("wallets", listOf("1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa", "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNb").map(More::coinOf), listOf("Bitcoin", null))
        same("a promo code", all("Promo code: WINTER25"), listOf("CODE WINTER25||"))
        same("not a promo code", all("Promo code for friends"), emptyList<String>())
        same("a bill", all("Coffee 3.50", "TOTAL 1 204.50 EUR"), listOf("BILL 1 204.50 EUR||"))

        fun trip(kind: Found.Kind, first: String, second: String = "", third: String = "") = Carried.of(Carried(kind, first, second, third, true).link())?.let { "${it.kind} ${it.first}|${it.second}|${it.third}|${it.own}" }
        same("there and back", trip(Found.Kind.PLACE, "50.45", "30.52", "Кафе «Луна»\nКиев"), "PLACE 50.45|30.52|Кафе «Луна»\nКиев|true")
        same("a long text is cut", Carried(Found.Kind.TEXT, "слово ".repeat(600), "", "", true).link().length <= 1800, true)
        same("what is not true is not shown", listOf(trip(Found.Kind.LINK, "javascript:alert(1)"), trip(Found.Kind.LINK, "https://a.com@evil.com"), trip(Found.Kind.TON, "EQabc"), trip(Found.Kind.PLACE, "950", "1"),
            trip(Found.Kind.PHONE, "+44;ext"), trip(Found.Kind.POST, "a/b", "1"), trip(Found.Kind.COIN, "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNb", "Bitcoin")), List<String?>(7) { null })
        same("broken links", listOf("https://github.com/Neizvestnyi22/Ngram#card=%%%", "https://github.com/Neizvestnyi22/Ngram#card=e30").map { Carried.of(it) }, listOf(null, null))
        same("letters that turn a line round", trip(Found.Kind.CODE, "AB\u202ECD"), "CODE ABCD|||true")

        val answer = """Here: [{"kind":"EVENT","first":"2030-12-31T19:30","second":"Джаз"},{"kind":"LINK","first":"javascript:x"},{"kind":"PHONE","first":"+38 (044) 123-45-67"},{"kind":"HACK","first":"x"},{"kind":"TEXT","first":"Привет"}]"""
        same("an answer of the AI", Asked.parse(answer).map { "${it.kind} ${it.first}|${it.second}" }, listOf("EVENT ${at(2030, 12, 31, 19, 30)}|Джаз", "PHONE +380441234567|", "TEXT Привет|"))
        same("an answer that is not one", listOf("", "sorry", "[{]").map { Asked.parse(it).size }, listOf(0, 0, 0))
        val message = org.telegram.messenger.MessageObject(0, TLRPC.TL_message().apply {
            message = "x"
            peer_id = TLRPC.TL_peerUser().apply { user_id = 1 }
            from_id = peer_id
        }, false, false)
        same("an ordinary message carries nothing", Carried.mark(message), null)
    }
}
