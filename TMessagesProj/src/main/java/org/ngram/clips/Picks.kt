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
        val about = channel.topics.maxOf { tanh(topic(it) / 2) }
        val own = tanh((likes[channel.key] ?: 0f) / 3)
        return 2f * tanh(1.5f * close) + about + (channel.score - .5f) * 1.6f + own
    }

    /** The best first. [chance] from 0 to 1 lets the others have their turn: the more, the less the order means. */
    fun order(channels: List<Catalogue.Channel>, likes: Map<String, Float>, topic: (ClipsTopic) -> Float, chance: Float, random: java.util.Random): List<Catalogue.Channel> =
        channels.map { it to worth(it, likes, topic) + (.4f + 1.6f * chance) * random.nextFloat() }.sortedByDescending { it.second }.map { it.first }

    /** What an Issue on GitHub says: one line for a channel, see recommend.py in the branch with the list. */
    fun letter(liked: List<Triple<String, List<ClipsTopic>, String?>>): String =
        liked.take(MOST).joinToString("\n") { (name, topics, language) -> (listOf("+", name) + topics.take(3).map { it.name } + listOfNotNull(language)).joinToString(" ") }

    /** The address with the words has to fit into what a browser takes. */
    const val MOST = 60
}
