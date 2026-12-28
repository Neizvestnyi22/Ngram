/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.debug

import android.graphics.RectF
import android.util.Log
import org.ngram.sync.Checked
import org.ngram.unwrap.Found
import org.ngram.unwrap.Line
import org.ngram.unwrap.Reading

/** Started on a test phone with "--ez check true"; writes to the log. */
object Checks {
    private const val TAG = "ngram.check"
    private var bad = 0

    fun same(name: String, got: Any?, want: Any?) {
        if (got != want) bad++
        Log.i(TAG, (if (got == want) "ok   " else "FAIL ") + name + if (got == want) "" else ": got $got, want $want")
    }

    private fun read(vararg lines: String, code: String? = null): Found? {
        val high = .8f / maxOf(1, lines.size)
        return Reading.find(lines.mapIndexed { i, text -> Line(text, RectF(.1f, .1f + i * high, .9f, .1f + i * high + high * .7f)) }, code, null)
    }

    private fun Found?.short() = this?.let { "${it.kind} ${it.first}|${it.second}|${it.third}" }

    @JvmStatic
    fun run() {
        bad = 0
        // the burn address of TON is all zeros: known to everybody
        val burn = "EQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAM9c"
        same("ton", read("Send to", burn).short(), "TON $burn||")
        same("ton in two lines", read("Address", burn.take(24), burn.drop(24)).short(), "TON $burn||")
        same("ton with a wrong letter", read("Send to", burn.replaceRange(20, 21, "B")).short(), null)
        same("ton in a code", read(code = "ton://transfer/$burn?amount=1").short(), "TON $burn|0.000000001|")
        same("ton with an amount", read(code = "ton://transfer/$burn?amount=3000000000&text=pizza").short(), "TON $burn|3|")
        same("wifi code", read(code = "WIFI:T:WPA;S:Cafe\\;Bar;P:pass\\:word1;H:false;;").short(), "WIFI Cafe;Bar|pass:word1|WPA")
        same("open wifi code", read(code = "WIFI:S:Free;;").short(), "WIFI Free||")
        same("wifi text", read("Welcome", "Wi-Fi: Hotel Guest", "Password: sunny-day-42").short(), "WIFI Hotel Guest|sunny-day-42|WPA")
        same("wifi in two lines", read("Network name:", "Hotel", "Password:", "sunnyday42").short(), "WIFI Hotel|sunnyday42|WPA")
        same("wifi without colons", read("wifi.", "NETWORK", "UPC8710919QR71", "-", "PASSWORD", "pw3bcCafhhh78U").short(), "WIFI UPC8710919QR71|pw3bcCafhhh78U|WPA")
        same("phone with a name", Reading.find(listOf(Line("Little Nero's Pizza", RectF(.1f, .4f, .9f, .48f)), Line("+44 20 7946 0958", RectF(.2f, .5f, .8f, .55f))), null, null).short(), "PHONE +442079460958|Little Nero's Pizza|")
        same("a link in a code", read(code = "https://example.com/menu?table=4").short(), "LINK https://example.com/menu?table=4||")
        org.ngram.unwrap.FindChecks.run()
        same("not a link", listOf("javascript:alert(1)", "http://user@evil.com", "file:///etc/hosts").map { read(code = it).short() }, listOf(null, null, null))
        same("how much is asked for", listOf("I'll order. It's ${"$"}12, send 3 TON each here", "0,5 ton", "tonight at 5", null).map { org.ngram.unwrap.Reading.amount(it) }, listOf("3", "0.5", "", ""))
        same("password of a site", read("Login", "Password: sunnyday42").short(), null)
        same("phone", read("Call us", "+44 20 7946 0958").short(), "PHONE +442079460958||")
        same("a price is not a phone", read("Total 1 234 567 890").short(), null)
        same("post", read("https://t.me/durov/123").short(), "POST durov|123|")
        same("private post", read("t.me/c/12345/6").short(), null)
        same("place", read("CAFE LUNA", "221B Baker Street, London").short(), "PLACE 221B Baker Street, London||")
        same("point", read("48.85837, 2.29448").short(), "PLACE 48.85837,2.29448||")
        same("german street", read("Hauptstraße 12").short(), "PLACE Hauptstraße 12||")
        same("plain talk", read("I will be there in 5 minutes", "ok, see you").short(), null)
        Checked.run()
        org.ngram.admin.BoardChecks.run()
        org.ngram.clips.ClipsChecks.run()
        org.ngram.clips.OffersChecks.run()
        org.ngram.guard.GuardChecks.run()
        org.ngram.extra.ExtraChecks.run()
        NewChecks.run()
        PictureChecks.run()
        Log.i(TAG, if (bad == 0) "all good" else "$bad failed")
    }
}
