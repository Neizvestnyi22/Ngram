/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import org.telegram.messenger.R

/** The character of the feed: how much the taste, the news, the popular and the unknown weigh in it, from 0 to 10. */
enum class ClipsMode(
    val title: Int, val info: Int,
    val taste: Int, val fresh: Int, val popular: Int, val variety: Int, val explore: Int,
) {
    BALANCED(R.string.NgramClipsModeBalanced, R.string.NgramClipsModeBalancedInfo, 8, 5, 6, 7, 3),
    FRESH(R.string.NgramClipsModeFresh, R.string.NgramClipsModeFreshInfo, 3, 10, 2, 6, 2),
    POPULAR(R.string.NgramClipsModePopular, R.string.NgramClipsModePopularInfo, 3, 2, 10, 7, 2),
    MINE(R.string.NgramClipsModeMine, R.string.NgramClipsModeMineInfo, 10, 4, 3, 5, 1),
    DISCOVER(R.string.NgramClipsModeDiscover, R.string.NgramClipsModeDiscoverInfo, 2, 4, 5, 9, 10);

    companion object {
        val current get() = ClipsConfig.mode

        fun closest(old: (name: String, usual: Int) -> Int): ClipsMode {
            val was = with(BALANCED) { intArrayOf(old("taste", taste), old("fresh", fresh), old("popular", popular), old("variety", variety), old("explore", explore)) }
            return entries.minBy { kotlin.math.abs(it.taste - was[0]) + kotlin.math.abs(it.fresh - was[1]) + kotlin.math.abs(it.popular - was[2]) + kotlin.math.abs(it.variety - was[3]) + kotlin.math.abs(it.explore - was[4]) }
        }
    }
}
