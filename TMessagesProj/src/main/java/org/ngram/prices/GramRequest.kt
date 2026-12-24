/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.prices

import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.messenger.SendMessagesHelper
import org.telegram.tgnet.TLRPC
import org.telegram.ui.Components.AlertsCreator
import java.math.BigDecimal

/** Asks the other person for GRAM: a message with the wallet link that already holds the sum. Nothing is paid here. */
object GramRequest {

    @JvmStatic
    fun send(account: Int, dialog: Long, address: String, nanos: Long) {
        val sum = BigDecimal.valueOf(nanos, 9).stripTrailingZeros().toPlainString()
        val title = formatString(R.string.NgramGramAsk, sum)
        val action = getString(R.string.NgramGramPay)
        val entities = ArrayList<TLRPC.MessageEntity>()
        entities.add(TLRPC.TL_messageEntityBold().apply {
            offset = 0
            length = title.length
        })
        entities.add(TLRPC.TL_messageEntityTextUrl().apply {
            offset = title.length + 1
            length = action.length
            url = "https://t.me/sendgrams?to=$address&amount=$sum"
        })
        AlertsCreator.ensurePaidMessageConfirmation(account, dialog, 1) { stars ->
            val params = SendMessagesHelper.SendMessageParams.of(title + "\n" + action, dialog, null as MessageObject?, null, null, false, entities, null, null, true, 0, 0, null, false)
            params.payStars = stars
            SendMessagesHelper.getInstance(account).sendMessage(params)
        }
    }
}
