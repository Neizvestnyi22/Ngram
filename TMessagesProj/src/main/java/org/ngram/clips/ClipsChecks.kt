/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import org.ngram.debug.Checks.same
import java.util.Random

/** Checks of what comes from the open list and of the order that is made of it. */
internal object ClipsChecks {

    fun run() {
        val feed = Catalogue.parseFeed(
            """{"v":1,"people":9,"channels":[
            {"name":"Rockets","topics":["SCIENCE"],"languages":["en"],"score":0.9,"since":20800,"near":{"planets":0.8,"x":5,"bad":"no"}},
            {"name":"rockets","topics":["SCIENCE"]},
            {"name":"planets","topics":["SCIENCE","NONSENSE"],"score":7},
            {"name":"cakes_daily","topics":["FOOD"],"near":{"bread":0.7}},
            {"name":"no","topics":["FOOD"]}, {"name":"no_topic1","topics":[]}, 5, {"name":"javascript:alert","topics":["FOOD"]}]}""",
        )
        same("only correct channels", feed.map { it.name }, listOf("Rockets", "planets", "cakes_daily"))
        same("near ones", feed[0].near, mapOf("planets" to .8f, "x" to 1f))
        same("a score out of its limits", feed[1].score, 1f)
        same("an unknown topic", feed[1].topics, listOf(ClipsTopic.SCIENCE))

        val none = { _: ClipsTopic -> 0f }
        // the user likes bread: the cakes come before what everybody praises
        val likes = mapOf("bread" to 4f)
        same("by the taste", Picks.order(feed, likes, none, 0f, Random(1)).first().name, "cakes_daily")
        same("without a taste", Picks.order(feed, emptyMap(), none, 0f, Random(1)).last().name, "cakes_daily")
        same("not what is disliked", Picks.order(feed, mapOf("planets" to -5f), none, 0f, Random(1)).first().name == "Rockets", false)
        same("by the topic", Picks.order(feed, emptyMap(), { if (it == ClipsTopic.FOOD) 3f else 0f }, 0f, Random(1)).first().name, "cakes_daily")
        same("chance", (1L..40L).map { Picks.order(feed, emptyMap(), none, 1f, Random(it)).first().name }.toSet().size, 3)

        val talk = ChannelTopics.read("Rocket News", "Space and rockets", List(6) { "The rocket launch to the Moon orbit and a new telescope for galaxies" } + List(3) { "Learn programming: python code and a new compiler release" })
        same("a channel about space", talk.topics.firstOrNull()?.first, ClipsTopic.SPACE)
        same("several topics", talk.topics.map { it.first }.contains(ClipsTopic.CODE), true)
        same("its language", talk.language, "en")
        same("nothing to tell", ChannelTopics.read("abc", "", emptyList()).topics.size, 0)
        Advices.put(Advices.Advice("check_one", "One", listOf(ClipsTopic.SPACE, ClipsTopic.OTHER), "en"))
        same("kept", Advices.find("CHECK_ONE")?.topics, listOf(ClipsTopic.SPACE, ClipsTopic.OTHER))
        Advices.remove("check_one")
        same("removed", Advices.find("check_one"), null)
        same("a letter", Picks.letter(listOf(Advices.Advice("Rockets", "", listOf(ClipsTopic.SPACE, ClipsTopic.TECH), "en"), Advices.Advice("bread", "", listOf(ClipsTopic.OTHER), null), Advices.Advice("bad_one", "", emptyList(), "en", false))), "+ Rockets SPACE TECH en\n+ bread OTHER\n- bad_one")
        same("filters", Catalogue.packs.isNotEmpty() && Catalogue.packs.all { it.title.isNotEmpty() && it.words.isNotEmpty() }, true)
        same("collections", Catalogue.collections.all { it.title.isNotEmpty() && it.channels.isNotEmpty() }, true)
        same("weights", ClipsConfig.weights().all { it in 0f..1f }, true)
    }
}
