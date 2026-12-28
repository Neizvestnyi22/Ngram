/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.ngram.features.Feature
import org.ngram.features.Features

/** How many messages may be chosen at once. Telegram takes a hundred in one request; what is chosen beyond that goes in several. */
object Many {
    const val ONE_REQUEST = 100

    /** [plain] is false where Telegram itself counts to a hundred: reports, scheduled messages, stories. */
    @JvmStatic
    fun most(plain: Boolean) = if (plain && Features.on(Feature.MANY)) Int.MAX_VALUE else ONE_REQUEST
}
