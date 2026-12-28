/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import org.telegram.messenger.R

/** The same thing offered by some [people]: a channel for everybody, or what a channel or a video is really about. */
internal class Offer(
    val kind: Kind, val name: String, val post: Int, val people: Int, val votes: List<Pair<ClipsTopic, Int>>, val languages: List<String>, val date: Int,
    /** The numbers of the messages it was in. */
    val letters: Set<Int> = emptySet(), val voices: List<Voice> = emptyList(),
) {
    /** Who has offered it, when, and which topics this very person has named. */
    class Voice(val from: Long, val name: String, val date: Int, val topics: List<ClipsTopic>)

    enum class Kind(val sign: Char, val title: Int) {
        CHANNEL('+', R.string.NgramOfferChannel), TOPICS('=', R.string.NgramOfferTopics), VIDEO('~', R.string.NgramOfferVideo), BAD('-', R.string.NgramOfferBad)
    }

    val key get() = key(kind, name, post)

    /** What at least half of them name, the main one first. */
    val topics: List<ClipsTopic> get() = votes.filter { it.second * 2 >= people }.map { it.first }.ifEmpty { votes.take(1).map { it.first } }.take(Picks.MOST_TOPICS)

    /** Two people who do not know of each other say the same: that needs no third. */
    val agreed get() = if (kind == Kind.BAD) people >= 4 else people >= 2 && votes.isNotEmpty() && votes[0].second * 3 >= people * 2

    /** What one person has sent in the message [id]. */
    class Letter(val id: Int, val from: Long, val date: Int, val lines: List<String>, val name: String = "")

    private class Said(val kind: Kind, val name: String, val post: Int, val topics: List<ClipsTopic>, val language: String?, val from: Long, val date: Int, val letter: Int, val who: String)

    companion object {
        fun key(kind: Kind, name: String, post: Int) = kind.sign + name.lowercase() + if (kind == Kind.VIDEO) "/$post" else ""

        fun line(kind: Kind, name: String, post: Int, topics: List<ClipsTopic>, language: String? = null): String =
            (listOf(kind.sign.toString(), if (kind == Kind.VIDEO) "$name/$post" else name) + topics.take(Picks.MOST_TOPICS).map { it.name } + listOfNotNull(language)).joinToString(" ")

        private fun read(line: String, letter: Letter): Said? {
            val words = line.split(' ')
            val kind = Kind.entries.firstOrNull { it.sign == line.firstOrNull() } ?: return null
            val place = words.getOrNull(1) ?: return null
            val topics = words.drop(2).mapNotNull(ClipsTopic::named).distinct().take(Picks.MOST_TOPICS)
            val post = place.substringAfter('/', "").toIntOrNull() ?: 0
            if (kind != Kind.BAD && topics.isEmpty() || (kind == Kind.VIDEO) != (post > 0)) return null
            return Said(kind, place.substringBefore('/'), post, topics, words.drop(2).firstOrNull { it.length in 2..3 && it.all(Char::isLowerCase) }, letter.from, letter.date, letter.id, letter.name)
        }

        /** What waits for an answer. A person counts once for each thing, with what they have said last. */
        fun gather(letters: List<Letter>, settled: Map<String, Int>): List<Offer> =
            letters.sortedByDescending { it.date }.flatMap { letter -> letter.lines.mapNotNull { read(it, letter) } }
                .groupBy { key(it.kind, it.name, it.post) }.mapNotNull { (key, all) ->
                    val now = all.filter { it.date > (settled[key] ?: 0) }.distinctBy { it.from }
                    if (now.isEmpty()) return@mapNotNull null
                    val votes = now.flatMap { one -> one.topics.mapIndexed { i, topic -> topic to 1f + 1f / (i + 2) } }.groupBy({ it.first }, { it.second })
                    Offer(
                        now[0].kind, now[0].name, now[0].post, now.size, votes.entries.sortedByDescending { it.value.sum() }.map { it.key to it.value.size },
                        now.mapNotNull { it.language }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(2).map { it.key }, now[0].date, all.mapTo(HashSet()) { it.letter }, now.map { Voice(it.from, it.who, it.date, it.topics) },
                    )
                }.sortedWith(compareByDescending<Offer> { it.people }.thenByDescending { it.date })

        /** The messages in which everything has been answered. */
        fun over(letters: List<Letter>, settled: Map<String, Int>): List<Int> =
            letters.filter { letter -> letter.lines.mapNotNull { read(it, letter) }.all { letter.date <= (settled[key(it.kind, it.name, it.post)] ?: 0) } }.map { it.id }
    }
}
