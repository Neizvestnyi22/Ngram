/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.feed

import org.ngram.extra.ExtraConfig
import org.ngram.ui.Pick
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.ui.ActionBar.BaseFragment

/** Where a channel goes when it is joined: among the chats or only to News. The other place is offered right after. */
object JoinWhere {

    const val ASK = 0
    const val CHATS = 1
    const val NEWS = 2

    val titles = intArrayOf(R.string.NgramJoinAsk, R.string.NgramJoinChats, R.string.NgramJoinNews)

    var first: Int
        @JvmStatic get() = ExtraConfig.int("join_where", ASK).coerceIn(ASK, NEWS)
        set(value) = ExtraConfig.put("join_where", value)

    /** [done] gets true for News. */
    @JvmStatic
    fun choose(fragment: BaseFragment, done: Utilities.Callback<Boolean>) {
        if (first != ASK) return done.run(first == NEWS)
        Pick.one(
            fragment.parentActivity, fragment.resourceProvider, getString(R.string.NgramJoinWhere),
            listOf(getString(R.string.NgramJoinChats), getString(R.string.NgramJoinNews)), -1,
            listOf(getString(R.string.NgramJoinChatsInfo), getString(R.string.NgramJoinNewsInfo)), formatString(R.string.NgramJoinRemember, getString(R.string.NgramNewsTune)),
        ) { done.run(it == 1) }?.let(fragment::showDialog)
    }
}
