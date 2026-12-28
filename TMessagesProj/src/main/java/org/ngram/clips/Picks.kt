/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import kotlin.math.tanh

/**
 * Which channels of the open list to look into first. The list tells what the same people recommend together, the phone knows
 * what this user likes: the two are put together here, so that nobody else learns anything about the user.
 */
object Picks {

    /** @param likes how much the user likes the channels they have met, by their names in small letters; below zero is dislike. */
    fun worth(channel: Catalogue.Channel, likes: Map<String, Float>, topic: (ClipsTopic) -> Float): Float {
        var close = 0f
        for ((name, near) in channel.near) close += near * tanh((likes[name] ?: continue) / 3)
        // a channel that is half about what the user likes is worth half as much as one that is all about it, and never less than nothing for the rest
        val about = channel.topics.maxOf { tanh(topic(it) / 2) } * .4f + channel.topics.sumOf { (channel.share(it) * tanh(topic(it) / 2)).toDouble() }.toFloat() * .6f
        val own = tanh((likes[channel.key] ?: 0f) / 3)
        return 2f * tanh(1.5f * close) + about + (channel.score - .5f) * 1.6f + own + .5f * channel.hot
    }

    /** The best first. [chance] from 0 to 1 lets the others have their turn: the more, the less the order means. */
    fun order(channels: List<Catalogue.Channel>, likes: Map<String, Float>, topic: (ClipsTopic) -> Float, chance: Float, random: java.util.Random): List<Catalogue.Channel> =
        channels.map { it to worth(it, likes, topic) + (.4f + 1.6f * chance) * random.nextFloat() }.sortedByDescending { it.second }.map { it.first }

    /** What an Issue on GitHub says: one line for a channel, see recommend.py in the branch with the list. */
    fun letter(all: List<Advices.Advice>): String =
        all.take(MOST).joinToString("\n") { one -> (if (one.good) listOf("+", one.name) + one.topics.take(MOST_TOPICS).map { it.name } + listOfNotNull(one.language) else listOf("-", one.name)).joinToString(" ") }

    /** The same, a line for each, for the open group: there is room for more of them. */
    fun lines(all: List<Advices.Advice>): List<String> = all.take(MOST_ALL).map { letter(listOf(it)) }

    val NAME = Regex("[A-Za-z][A-Za-z0-9_]{3,31}")

    /** The signs are those of [Offer.Kind]; for a video the number of the post goes after the name. */
    private val LINE = Regex("([+=-] [A-Za-z][A-Za-z0-9_]{3,31}|~ [A-Za-z][A-Za-z0-9_]{3,31}/\\d{1,10})( [A-Za-z_-]{2,20}){0,8}")

    /** What people have written may be anything: only lines of the right kind go further. */
    fun clean(text: String): List<String> = text.lines().map { it.trim() }.filter(LINE::matches).take(MOST_ALL)

    const val MOST_ALL = 200
    const val MOST_TOPICS = 5

    /** The address with the words has to fit into what a browser takes. */
    const val MOST = 60
}
