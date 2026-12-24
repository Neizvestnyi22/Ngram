/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import org.telegram.messenger.R

/** Ready positions of the sliders. */
enum class ClipsMode(
    val title: Int, val info: Int,
    val taste: Int, val fresh: Int, val popular: Int, val variety: Int, val explore: Int,
) {
    BALANCED(R.string.NgramClipsModeBalanced, R.string.NgramClipsModeBalancedInfo, 7, 5, 6, 7, 3),
    FRESH(R.string.NgramClipsModeFresh, R.string.NgramClipsModeFreshInfo, 3, 10, 2, 6, 2),
    POPULAR(R.string.NgramClipsModePopular, R.string.NgramClipsModePopularInfo, 3, 2, 10, 7, 2),
    MINE(R.string.NgramClipsModeMine, R.string.NgramClipsModeMineInfo, 10, 4, 3, 5, 1),
    DISCOVER(R.string.NgramClipsModeDiscover, R.string.NgramClipsModeDiscoverInfo, 2, 4, 5, 9, 10);

    companion object {
        /** Null: the user has moved the sliders themselves. */
        val current get() = with(ClipsConfig) { entries.firstOrNull { it.taste == taste && it.fresh == fresh && it.popular == popular && it.variety == variety && it.explore == explore } }
    }
}
