/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import org.json.JSONObject
import org.ngram.look.Club

/** Checks of the offers and of what is counted together; for the debug builds, see org.ngram.debug.Checks. */
object OffersChecks {
    private fun same(name: String, got: Any?, right: Any?) = check(got == right) { "$name: $got instead of $right" }

    private fun letter(id: Int, from: Long, vararg lines: String) = Offer.Letter(id, from, id * 10, Picks.clean(lines.joinToString("\n")))

    fun run() {
        same("clean lines", Picks.clean("+ rockets SPACE ru\n~ rockets/12 HUMOR\n~ rockets HUMOR\n= rockets/3 TECH\n+ a TECH\n+ evil\"} TECH\n- bad_one\nhello"), listOf("+ rockets SPACE ru", "~ rockets/12 HUMOR", "- bad_one"))

        val letters = listOf(
            letter(1, 7, "+ Rockets SPACE TECH en", "~ rockets/12 HUMOR"), letter(2, 7, "+ rockets HUMOR"), letter(3, 8, "+ rockets HUMOR FOOD", "= cakes_1 FOOD"),
            letter(4, 9, "- bad_one"), letter(5, 10, "- bad_one"), letter(6, 11, "- bad_one"),
        )
        val offers = Offer.gather(letters, emptyMap()).associateBy { it.key }
        same("offers", offers.keys, setOf("+rockets", "~rockets/12", "=cakes_1", "-bad_one"))
        same("one person is one voice", offers["+rockets"]?.people, 2)
        same("the last word counts", offers["+rockets"]?.topics?.first(), ClipsTopic.HUMOR)
        same("two agree", offers["+rockets"]?.agreed, true)
        same("one is not enough", offers["=cakes_1"]?.agreed, false)
        same("three do not exclude", offers["-bad_one"]?.agreed, false)
        same("a line and back", Offer.gather(listOf(letter(1, 1, Offer.line(Offer.Kind.VIDEO, "rockets", 5, listOf(ClipsTopic.SPACE)))), emptyMap()).single().key, "~rockets/5")

        val file = JSONObject()
        Decisions.write(file, listOf(
            Decisions.Answer(Offer.Kind.CHANNEL, "Rockets", 0, listOf(ClipsTopic.HUMOR), listOf("en")), Decisions.Answer(Offer.Kind.VIDEO, "Rockets", 12, listOf(ClipsTopic.SPACE)),
            Decisions.Answer(Offer.Kind.TOPICS, "listed1", 0, listOf(ClipsTopic.FOOD)), Decisions.Answer(Offer.Kind.BAD, "bad_one", 0, emptyList()), Decisions.Answer(Offer.Kind.CHANNEL, "refused", 0, null),
        ), 1000)
        val read = Decisions.parse(file.toString())
        same("nothing by itself unless it was allowed", read.auto, false)
        same("accepted", read.channels["rockets"]?.topics, listOf(ClipsTopic.HUMOR))
        same("a video", read.videos["rockets/12"], listOf(ClipsTopic.SPACE))
        same("excluded", read.blocked, setOf("bad_one"))
        same("a refusal is not in the list", "refused" in read.channels, false)
        val list = read.over(listOf(Catalogue.Channel("listed1", listOf(ClipsTopic.TECH), setOf("ru")), Catalogue.Channel("bad_one", listOf(ClipsTopic.TECH), emptySet())))
        same("the list with the decisions", list.map { it.name to it.topics.first() }.toSet(), setOf("listed1" to ClipsTopic.FOOD, "Rockets" to ClipsTopic.HUMOR))
        same("answered", Offer.gather(letters, read.settled).map { it.key }, listOf("=cakes_1"))
        same("letters that may go", Offer.over(letters, read.settled).toSet(), setOf(1, 2, 4, 5, 6))
        Decisions.drop(file, "ROCKETS")
        same("removed", "rockets" in Decisions.parse(file.toString()).channels, false)
        Decisions.drop(file, "Bad_one")
        Decisions.drop(file, "Rockets/12")
        same("taken back", Decisions.parse(file.toString()).let { it.blocked.size + it.videos.size }, 0)
        same("who has offered it", offers["+rockets"]?.voices?.map { it.from }?.toSet(), setOf(7L, 8L))
        same("broken files", Decisions.parse("""{"channels":{"x":5,"abcd":{"name":"other","topics":"FOOD"}},"videos":[],"blocked":{},"settled":3}""").channels.size, 0)

        same("portions", Club.portions(List(100) { "+ channel_$it SPACE" }, 200).let { parts -> parts.all { it.length <= 200 } && parts.flatMap { it.lines() }.size == 100 }, true)

        // what people like together
        val day = 20_000
        fun person(text: String) = Together.add(null, text, day * 86_400)
        val people = listOf(person("Space_a 4 0\nspace_b 5 1\nSpace_a/7\nlonely1 9 0"), person("space_a 3 0\nspace_b 4 0\nspace_a/7"), person("space_a 6 1\nspace_b 3 0\nspace_a/7\nspace_a/8"), person("bad_one 0 5"), person("bad_one 0 4\nnonsense\n+ x"), person("bad_one 1 6"))
        val made = Together.publish(people, day)
        val ratings = Ratings.parse(made.toString())
        same("known to several only", ratings.channels.keys, setOf("space_a", "space_b", "bad_one"))
        same("liked and left", ratings.channels.getValue("space_a").score > .6f && ratings.channels.getValue("bad_one").score < .3f, true)
        same("liked together", ratings.channels.getValue("space_a").near.keys, setOf("space_b"))
        same("the best posts", ratings.posts, listOf("space_a" to 7))
        same("two are too few", Together.publish(people.take(2), day).toString(), """{"v":1,"people":0,"channels":{},"posts":[]}""")
        val old = Together.add(people[0], "space_c 2 0", (day + 45) * 86_400)
        same("the old counts half", Math.round(old.channels.getValue("space_a")[0] * 10), 20)
        same("old posts go", old.posts.isEmpty(), true)
        same("advice counts", Together.lines("", "+ rockets SPACE\n- bad_one\n~ rockets/3 FOOD"), "rockets 3 0\nbad_one 0 3")
        same("nobody is named", Together.alias(8_142_635L).contains("8142635"), false)
        same("the same for the same", Together.alias(5), Together.alias(5))
        same("a rating moves the list", ratings.channels.getValue("bad_one").over(.8f) < .8f, true)
    }
}
