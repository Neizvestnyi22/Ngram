/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.LocaleController
import org.telegram.messenger.MessageObject

/** How many reactions a message has in all: Telegram shows only each kind apart. */
object ReactionsTotal {
    @JvmStatic
    fun mark(message: MessageObject?): String? {
        val kinds = message?.messageOwner?.reactions?.results ?: return null
        // with one kind the number is there already
        if (kinds.size < 2 || !Features.on(Feature.REACTIONS_TOTAL)) return null
        return "Σ " + LocaleController.formatShortNumber(kinds.sumOf { it.count }, null)
    }
}
