/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.tgnet.tl.TL_stars
import org.telegram.ui.Components.TableView

/** The number of a gift in its card, with a button that copies it. */
object GiftNumber {
    @JvmStatic
    fun rows(table: TableView, gift: TL_stars.StarGift?, copied: Runnable) {
        if (gift == null || gift.id == 0L || !Features.on(Feature.GIFT_ID)) return
        row(table, R.string.NgramGiftId, gift.id, copied)
        if (gift is TL_stars.TL_starGiftUnique && gift.gift_id != 0L && gift.gift_id != gift.id) row(table, R.string.NgramGiftKindId, gift.gift_id, copied)
    }

    private fun row(table: TableView, title: Int, id: Long, copied: Runnable) {
        table.addRowMonospaced(getString(title), id.toString(), 12) {
            org.telegram.messenger.AndroidUtilities.addToClipboard(id.toString())
            copied.run()
        }
    }
}
