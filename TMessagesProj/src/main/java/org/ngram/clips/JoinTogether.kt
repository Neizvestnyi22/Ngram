/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import org.ngram.guard.Reports
import org.ngram.look.Club
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment

/** Says all that will be sent and to whom, and only after a yes turns it on. From then on it goes by itself. */
internal fun BaseFragment.joinTogether(done: () -> Unit = {}) {
    val activity = parentActivity ?: return
    ClipsConfig.togetherAsked = true
    showDialog(
        AlertDialog.Builder(activity, resourceProvider).setTitle(getString(R.string.NgramClipsTogether)).setMessage(AndroidUtilities.replaceTags(getString(R.string.NgramClipsTogetherSure)))
            .setPositiveButton(getString(R.string.NgramClipsTogetherYes)) { _, _ ->
                ClipsConfig.together = true
                if (!Offers.direct(currentAccount) && !Club.joined(currentAccount)) Club.enter(currentAccount)
                done()
            }
            .setNegativeButton(getString(R.string.NgramClipsTogetherNo), null).create()
    )
}

/** Once, and only after the user has seen what the clips are. */
internal fun BaseFragment.offerTogether() {
    if (ClipsConfig.together || ClipsConfig.togetherAsked || ClipsConfig.incognito || !Reports.there || Watched.of(currentAccount).all.size < 25) return
    joinTogether()
}
