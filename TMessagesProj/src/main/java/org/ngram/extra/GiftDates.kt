/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.content.Context
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.SendMessagesHelper
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.Components.BulletinFactory
import java.util.Date

/** The exact minute from which a gift can be sold or passed on, and a reminder for it. */
object GiftDates {
    @JvmStatic
    fun on() = Features.on(Feature.GIFT_DATES)

    @JvmStatic
    fun line(at: Int): String = formatString(R.string.NgramGiftFrom, date(at))

    fun date(at: Int): String {
        val time = Date(at * 1000L)
        val locale = LocaleController.getInstance()
        return locale.formatterYear.format(time) + ", " + locale.formatterDay.format(time)
    }

    /** The reminder is a delayed message to oneself: it comes on every device, also when Ngram is closed. */
    @JvmStatic
    fun addReminder(builder: AlertDialog.Builder, account: Int, at: Int, resell: Boolean, gift: String?, link: String?) {
        if (!on() || at <= 0) return
        builder.setNeutralButton(getString(R.string.NgramGiftRemind)) { dialog, _ ->
            val what = formatString(if (resell) R.string.NgramGiftCanSell else R.string.NgramGiftCanPass, gift ?: getString(R.string.NgramGiftOne)) + (link?.let { "\n$it" } ?: "")
            SendMessagesHelper.getInstance(account).sendMessage(
                SendMessagesHelper.SendMessageParams.of(what, UserConfig.getInstance(account).getClientUserId(), null, null, null, true, null, null, null, true, at, 0, null, false)
            )
            dialog.dismiss()
            BulletinFactory.global().createSimpleBulletin(R.raw.contact_check, getString(R.string.NgramGiftReminded)).show()
        }
    }
}
