/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.debug

import org.json.JSONObject
import org.ngram.admin.Board
import org.ngram.admin.Setup
import org.ngram.debug.Checks.same
import org.ngram.extra.Birthdays
import org.ngram.extra.GiftLater
import org.ngram.extra.OpenMusic
import org.ngram.extra.QuickTexts
import org.ngram.extra.QuietHours
import org.ngram.extra.ServerWork
import org.ngram.extra.Sponsors
import org.ngram.features.Topic
import org.ngram.look.Art
import org.ngram.look.Club
import org.ngram.look.Edits
import org.ngram.look.Frame
import org.ngram.look.Listening
import org.ngram.look.Look
import org.ngram.look.LookSet
import org.ngram.look.Looks
import org.ngram.look.Palette
import org.ngram.look.Pattern
import org.ngram.look.Perk
import org.ngram.look.Wall
import org.ngram.watch.Beat
import org.ngram.watch.Clock
import org.ngram.watch.Pace
import java.time.LocalDate

/** What came with 4.4. */
internal object NewChecks {
    fun run() {
        rights()
        looks()
        wall()
        setup()
        listening()
        requests()
        extras()
    }

    private fun rights() {
        val now = 1000L
        fun may(perk: Perk, free: String = "", admin: Boolean = false, given: String = "{}") =
            Looks.may(perk, Board.isFree(perk, Board.parse("""{"free":[$free]}""")), admin, Look.parse(given), now)
        fun paragraph(length: Int) = org.telegram.tgnet.tl.TL_iv.pageBlockParagraph().apply { text = org.telegram.ui.iv.RichTextStyle.fromSpannable("a".repeat(length)) }
        fun parts(vararg lengths: Int) = org.ngram.extra.ArticleParts.split(lengths.map(::paragraph), org.ngram.extra.ArticleParts.Room(100, 3, 5, 16, 20))
            ?.map { part -> part.map { org.telegram.ui.iv.RichTextStyle.plainOf(it.text).length } }
        same("a long article goes in parts", parts(60, 60, 10, 250), listOf(listOf(60), listOf(60, 10), listOf(100), listOf(100), listOf(50)))
        same("no more than three blocks", parts(1, 1, 1, 1), listOf(listOf(1, 1, 1), listOf(1)))
        val list = org.telegram.tgnet.tl.TL_iv.pageBlockOrderedList().apply {
            repeat(5) { n -> items.add(org.telegram.tgnet.tl.TL_iv.TL_pageListOrderedItemText().apply { text = org.telegram.ui.iv.RichTextStyle.fromSpannable("a$n") }) }
        }
        same("a list goes on counting", org.ngram.extra.ArticleParts.split(listOf(list), org.ngram.extra.ArticleParts.Room(100, 3, 5, 16, 20))
            ?.map { part -> (part.single() as org.telegram.tgnet.tl.TL_iv.pageBlockOrderedList).let { it.start to it.items.size } }, listOf(1 to 2, 3 to 2, 5 to 1))
        same("a text ends with a sentence", org.ngram.extra.ArticleParts.ends("One two. Three four", 12), listOf(0 to 9, 9 to 19))
        fun afford(code: Int, text: String) = com.exteragram.messenger.ai.network.backend.RestBackend.getAffordableTokens(code, text)
        same("how long an answer there is money for", afford(402, "This request requires more credits, or fewer max_tokens. You requested up to 4096 tokens, but can only afford 1312."), 1312)
        same("no money at all", afford(402, "Insufficient credits"), 0)
        same("nobody may at first", Perk.entries.filter { may(it) }, emptyList<Perk>())
        same("the author may all but medals of trust", Perk.entries.filter { !may(it, admin = true) }.all { it.given }, true)
        same("a person who was allowed", may(Perk.SCENE, given = """{"maker":"1"}"""), true)
        same("not what is only given", may(Perk.CHECKED, given = """{"maker":"1"}"""), false)
        same("until its end", may(Perk.SCENE, given = """{"maker":{"v":"1","until":1001}}"""), true)
        same("not after it", may(Perk.SCENE, given = """{"maker":{"v":"1","until":999}}"""), false)
        same("only one thing", listOf(Perk.FRAME, Perk.NAME).map { may(it, given = """{"frame":"*"}""") }, listOf(true, false))
        same("open to everybody", listOf(Perk.FRAME, Perk.NAME).map { may(it, free = "\"frame\"") }, listOf(true, false))
        same("the owner of a wall rules it", listOf(Perk.HIDDEN, Perk.SHUT, Perk.PIN).all { may(it, given = """{"guests":"1"}""") }, true)
        same("trust", Board.parse("""{"trust":{"-5":7,"x":1}}""").trust, mapOf(-5L to 7L))
    }

    private fun looks() {
        same("pattern of plain emoji", Pattern.read("⭐🔥").map { it.text }, listOf("⭐", "🔥"))
        same("pattern comes back", Pattern.read(Pattern.write(listOf(Pattern.Sign("🔥", 123), Pattern.Sign("⭐")))).map { it.text to it.id }, listOf("🔥" to 123L, "⭐" to 0L))
        same("a ready frame", Frame.of("OCEAN.RING") != null, true)
        same("every drawn frame", Art.entries.count { Frame.of(it.written)?.words.isNullOrEmpty() }, 0)
        same("no drawn frame of that name", Frame.of("A.NOBODY"), null)
        same("every ready look", LookSet.ALL.map { it.art }.toSet().size, Art.entries.size)
        same("a ready look has only what there is", LookSet.ALL.filter { set -> set.values.any { (perk, text) -> Edits.words(perk, text).isEmpty() } }.map { it.art.name }, emptyList<String>())
        same("a frame of the old version", Frame.of("GOLD.GLOW") != null, true)
        same("a frame in one's own colours", Frame.of(Frame.write(listOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt()), Frame.Style.WAVE))?.colour(0), 0xFFFF0000.toInt())
        same("not a frame", listOf("OCEAN.NONE", "#GG.RING", "x", "", null, "P.", "P.../a").map { Frame.of(it) }.count { it != null && it.words.isEmpty() }, 0)
        same("own colours", Palette.of("#FF0000-00FF00")?.colors?.toList(), listOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt()))
        same("one colour is enough", Palette.of("#123456")?.colors?.size, 2)
        same("no more than four", Palette.of("#111111-222222-333333-444444-555555")?.colors?.size, 4)
        same("not colours", listOf("#", "#12", "#-12345", "#+12345", "NOPE", null).map { Palette.of(it) }, List(6) { null })
        same("every colour is there once", Palette.entries.map { it.name }.toSet().size, Palette.entries.size)
        same("a look comes back", Look.parse(Look.parse("""{"scene":"SNOW","frame":"ICE.DOTS"}""").write().toString()).values.keys, setOf(Perk.SCENE, Perk.FRAME))
    }

    private fun wall() {
        fun post(id: Int, from: Long, text: String, reply: Int = 0) = Club.Entry(id, from, "", text, 0, reply = reply)
        val all = listOf(post(1, 10, "a"), post(2, 11, "b"), post(3, 12, "c", 1), post(4, 10, "a"), post(5, 13, "d", 2), post(6, 14, "e"), post(7, 15, "f", 1))
        fun shown(hidden: Set<Long> = emptySet(), shut: Set<Long> = emptySet(), pin: Long? = null, away: Long = 0) = Wall.order(all, hidden, shut, pin) { it == away }.map { it.first.id }
        same("a wall", shown(), listOf(6, 2, 5, 1, 3, 7))
        same("a pinned post", shown(pin = 1).first(), 1)
        same("a hidden post goes with its answers", shown(hidden = setOf(1)), listOf(6, 4, 2, 5))
        same("one who may not write", shown(shut = setOf(14)), listOf(2, 5, 1, 3, 7))
        same("one whom the reader has blocked", shown(away = 11), listOf(6, 1, 3, 7))
        same("no hidden signs", Wall.clean(" a\u202Eb\u0000\n\n\n\nc\u200F "), "ab\n\nc")
        same("not too long", Wall.clean("a".repeat(5000)).length, Wall.MOST_WORDS)
        same("pieces come back", org.ngram.look.Pieces.read(org.ngram.look.Pieces.write(listOf(5, 17, 6))), listOf(5, 17, 6))
        same("wrong pieces", listOf("", null, "x_-3_0_4_4", "1_2_3_4_5_6_7_8").map { org.ngram.look.Pieces.read(it).size }, listOf(0, 0, 1, 6))
        same("the wave of a voice", org.ngram.look.Pieces.wave(byteArrayOf(-1, -1, -1, -1, -1), 4).toList(), listOf(1f, 1f, 1f, 1f))
        same("a voice without a wave", org.ngram.look.Pieces.wave(null, 3).toList(), listOf(0f, 0f, 0f))
        same("a wave for a wide screen", org.ngram.look.Pieces.wave(byteArrayOf(-1, 0, 7), 40).size, 40)
        val sticker = org.telegram.tgnet.TLRPC.TL_message().apply { media = org.telegram.tgnet.TLRPC.TL_messageMediaGeo() }
        val board = Board.parse("""{"common":{"pin":"5","hidden":"1,2","frame":"GOLD.RING"}}""").common
        same("the wall of everybody", board, mapOf(Perk.PIN to "5", Perk.HIDDEN to "1,2"))
        same("no place on a wall", org.ngram.look.Pieces.kind(sticker), null)
    }

    private fun setup() {
        fun seen(id: Long = 7, name: String = "", group: Boolean = false, creator: Boolean = true, writes: Boolean = true, muted: Boolean = false) = Setup.Seen(id, "T", name, group, creator, writes, muted)
        fun kept(name: String = "") = org.ngram.admin.Vault.Place(name, 7)
        fun said(state: Setup.State) = listOf(state.level.name, state.step?.act?.name, state.step?.chat?.id)
        val panel = Setup.What.PANEL
        val club = Setup.What.CLUB
        same("no channel yet", said(Setup.judge(panel, null, null, null)), listOf("MISSING", "CREATE", null))
        same("one's own is taken instead of a second", said(Setup.judge(panel, null, null, seen(8))), listOf("MISSING", "ATTACH", 8L))
        same("a right one is left alone", said(Setup.judge(panel, kept(), seen(), seen(8))), listOf("GOOD", null, null))
        same("it was deleted", said(Setup.judge(club, kept("a"), null, null)), listOf("WRONG", "CREATE", null))
        same("it was deleted, but there is another", said(Setup.judge(club, kept("a"), null, seen(9, "b", true))), listOf("WRONG", "ATTACH", 9L))
        same("a channel instead of a group", said(Setup.judge(club, kept("a"), seen(name = "a"), null)), listOf("WRONG", "CREATE", null))
        same("no right to write: nothing is made", said(Setup.judge(club, kept("a"), seen(7, "a", true, false, false), null)), listOf("WRONG", null, null))
        same("a group without a name", said(Setup.judge(club, kept("a"), seen(7, "", true), null)), listOf("WRONG", "NAME", 7L))
        same("a name of somebody else's group", said(Setup.judge(club, kept("a"), seen(7, "", true, false), null)), listOf("WRONG", null, null))
        same("a group with a new name", said(Setup.judge(club, kept("a"), seen(7, "b", true), null)), listOf("WRONG", "ATTACH", 7L))
        same("a group where nobody may write", said(Setup.judge(club, kept("a"), seen(7, "a", true, muted = true), null)), listOf("WRONG", "ALLOW", 7L))
        same("a group as it should be", said(Setup.judge(club, kept("a"), seen(7, "a", true), null)), listOf("GOOD", null, null))
        same("the service channel is switched off", said(Setup.judge(Setup.What.SERVICE, kept(), seen(), null, false)), listOf("MISSING", "ATTACH", 7L))
        same("the service channel is open", said(Setup.judge(Setup.What.SERVICE, kept(), seen(name = "a"), null)), listOf("WRONG", null, null))
        same("what is open", Setup.What.entries.filter { it.open }, listOf(Setup.What.GITHUB, club, Setup.What.NEWS))
        same("wait two minutes", "2" in Setup.plain("FLOOD_WAIT_61"), true)
    }

    private fun listening() {
        val beat = Beat(1, 1000, 5000, 1f, true)
        same("where a song is", listOf(500L, 1000L, 61_000L).map(beat::position), listOf(5000L, 5000L, 65_000L))
        same("twice as fast", Beat(1, 1000, 0, 2f, true).position(2000), 2000L)
        same("a pause stands", Beat(1, 1000, 7000, 1f, false).position(99_000), 7000L)
        same("a beat comes back", Beat.of(beat.list(), 2000)?.list(), beat.list())
        same("a wrong beat", listOf(Beat.of(listOf(1, 2), 0), Beat.of(listOf(1, 0, -5, 100, 1), 0), Beat.of(listOf(1, Long.MAX_VALUE / 2, 0, 100, 1), 0)), listOf(null, null, null))
        same("the newer one", beat.newer(Beat(0, 9000, 0, 1f, true)), true)
        same("half of the way", Clock.sample(0, 1050, 1060, 110).let { it.offset to it.trip }, 1000L to 100L)
        same("time of a server", Clock.millis(2_208_988_801, 1L shl 31), 1500L)
        same("a big step", Pace.step(900, 1f) is Pace.Jump, true)
        same("a small one", (Pace.step(100, 1f) as? Pace.Speed)?.value, .95f)
        val song = Listening.Song("T", "A", 60_000, beat)
        same("a song comes back", Listening.read(song.write(), 2000)?.same(song, 2000), true)
        same("a song is over", listOf(50_000L, 100_000L).map(song::gone), listOf(false, true))
        same("not a song", listOf("{}", "x", """{"t":"","d":5,"b":[1,2,3,100,1]}""").map { Listening.read(it, 0) }, listOf(null, null, null))
    }

    private fun requests() {
        fun entry(id: Int, from: Long) = Club.Entry(id, from, "N\u202E", "", id)
        val wish = org.ngram.look.Wish.read(entry(5, 7), org.ngram.look.Wish.write(org.ngram.look.Wish.Kind.BADGE, org.ngram.admin.ReadyBadge.TESTER, " x\u202Ey "))
        same("a wish comes back", wish?.let { "${it.name} ${it.kind} ${it.badge} ${it.words}" }, "N BADGE TESTER xy")
        same("not a wish", listOf("{}", "x", """{"q":"NOPE"}""", """{"q":"BADGE","b":99999}""").map { org.ngram.look.Wish.read(entry(1, 1), it) }, listOf(null, null, null, null))
        val cards = DemoLooks.requests()
        same("a card for each thing", cards.groupingBy { it.kind }.eachCount().values.sorted(), listOf(1, 1, 2, 2, 2))
        same("two reports about one", cards.first { it.reports.isNotEmpty() }.people.size, 2)
        same("each card is another", cards.map { it.key }.toSet().size, cards.size)
    }

    private fun extras() {
        val page = OpenMusic.read("""{"page":1,"page_count":2,"results":[{"title":"A","creator":null,"url":"https://a.b/1.mp3","license":"by","duration":61000,"filetype":"mp32"},{"title":"B","url":"http://a.b/2.mp3","license":"by"},{"title":"C","url":"https://a.b/3.mp3"}]}""")
        same("open music", page.songs.map { "${it.title} ${it.licence}" } to page.more, listOf("A CC BY") to true)
        same("name of a file", OpenMusic.clean("../a/b:c?.. "), "a b c")
        val gift = GiftLater.Gift(5, "Bear", 15, true, false).apply { state = GiftLater.State.PAYING }
        same("a payment that was cut off is not repeated", GiftLater.Gift.read(gift.save()).state, GiftLater.State.UNSURE)
        same("new gifts", listOf(GiftLater.fresh(emptySet(), listOf(1)), GiftLater.fresh(setOf(1), listOf(1, 2))), listOf(emptyList(), listOf(2L)))
        same("quiet at night", listOf(23 * 60, 6 * 60, 12 * 60).map { QuietHours.within(22 * 60, 7 * 60, 127, 0, it) }, listOf(true, true, false))
        same("quiet since yesterday", QuietHours.within(22 * 60, 7 * 60, 1, 1, 60), true)
        same("quick text", QuickTexts.fill("Hi {name} , it is {time}.", "Ann", "", "10:00"), "Hi Ann, it is 10:00.")
        same("29 February", Birthdays.valid(1, 29, 2, 0)?.next(LocalDate.of(2027, 1, 1)), LocalDate.of(2027, 3, 1))
        same("no such day", Birthdays.valid(1, 31, 2, 2000), null)
        same("a channel of a bot", listOf("https://t.me/abcd", "https://t.me/+AbCdEfGh1", "https://evil.com/t.me", "https://t.me/share").map { Sponsors.way(it, "")?.let { way -> way.name + way.hash } }, listOf("abcd", "AbCdEfGh1", null, null))
        val pace = ServerWork.Pace()
        same("one after another", listOf(pace.turn(0), pace.turn(0)), listOf(0L, 60L))
        pace.refused(3, 0)
        same("waits as long as it was told", pace.turn(0), 3300L)
        same("functions listed twice", Topic.twice(), emptySet<Any>())
        same("every function is found", Topic.entries.flatMap { it.features }.toSet().size, org.ngram.features.Feature.entries.size)
        same("a failed job", org.ngram.admin.Health.failed(JSONObject("""{"workflow_runs":[{"name":"a","status":"completed","conclusion":"success"},{"name":"a","status":"completed","conclusion":"failure"},{"name":"b","status":"completed","conclusion":"failure"}]}""")), listOf("b"))
    }
}
