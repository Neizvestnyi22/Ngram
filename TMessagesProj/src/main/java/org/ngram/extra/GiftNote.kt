/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.SendMessagesHelper
import org.telegram.messenger.UserObject
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.AlertsCreator
import org.telegram.ui.Components.BulletinFactory

/** A note to oneself that Telegram delivers on the chosen day, even if the phone is off until then. Nothing is bought by itself. */
object GiftNote {
    fun on(chat: ChatActivity) = Features.on(Feature.GIFT_NOTE) && chat.currentUser?.let { !it.bot && !it.self } == true

    fun ask(chat: ChatActivity) {
        val user = chat.currentUser ?: return
        val me = chat.userConfig.getClientUserId()
        AlertsCreator.createScheduleDatePickerDialog(chat.parentActivity ?: return, me, { _, date, _ ->
            val name = UserObject.getUserName(user) + (UserObject.getPublicUsername(user)?.let { " (@$it)" } ?: "")
            chat.sendMessagesHelper.sendMessage(SendMessagesHelper.SendMessageParams.of("🎁 " + formatString(R.string.NgramGiftNoteText, name), me, null, null, null, true, null, null, null, true, date, 0, null, false))
            BulletinFactory.of(chat).createSimpleBulletin(R.raw.contact_check, getString(R.string.NgramGiftNoteDone)).show()
        }, chat.resourceProvider).show()
    }
}
