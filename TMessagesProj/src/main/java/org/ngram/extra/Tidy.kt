/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.ChatObject
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.formatPluralString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.messenger.UserObject
import org.telegram.tgnet.TLRPC

/** Chats where nothing has happened for long: found by date, put into the archive by themselves if the user wants it. */
object Tidy {
    enum class Kind(val title: Int) {
        PEOPLE(R.string.NgramBlockedPeople), GROUPS(R.string.NgramTidyGroups), CHANNELS(R.string.NgramTidyChannels), BOTS(R.string.NgramBlockedBots), DELETED(R.string.NgramBlockedDeleted)
    }

    val MONTHS = intArrayOf(1, 3, 6, 12, 24)

    class Quiet(val dialog: Long, val date: Int, val unread: Int, val kind: Kind)

    private fun key(name: String, account: Int) = name + UserConfig.getInstance(account).getClientUserId()

    fun spared(account: Int): Set<Long> = ExtraConfig.text(key("tidy_spared_", account)).split(' ').mapNotNullTo(LinkedHashSet()) { it.toLongOrNull() }
    fun spare(account: Int, dialog: Long, on: Boolean) = ExtraConfig.put(key("tidy_spared_", account), (if (on) spared(account) + dialog else spared(account) - dialog).joinToString(" ").ifEmpty { null })

    /** Days without messages after which a chat goes to the archive; 0: never. */
    var archiveAfter: Int
        get() = ExtraConfig.int("tidy_archive", 0)
        set(value) = ExtraConfig.put("tidy_archive", value)

    /** Own, pinned and service chats, and those where the user has duties, are never proposed. */
    fun find(account: Int, olderThan: Int, kinds: Set<Kind>): List<Quiet> {
        val controller = MessagesController.getInstance(account)
        val before = System.currentTimeMillis() / 1000 - olderThan
        val spared = spared(account)
        return controller.allDialogs.toList().mapNotNull { dialog ->
            if (dialog is TLRPC.TL_dialogFolder || dialog.pinned || dialog.id in spared || DialogObject.isEncryptedDialog(dialog.id)) return@mapNotNull null
            val kind = kind(controller, dialog.id) ?: return@mapNotNull null
            if (kind !in kinds || (kind != Kind.DELETED && (dialog.last_message_date == 0 || dialog.last_message_date > before))) return@mapNotNull null
            Quiet(dialog.id, dialog.last_message_date, dialog.unread_count, kind)
        }.sortedBy { it.date }
    }

    private fun kind(controller: MessagesController, dialog: Long): Kind? {
        if (dialog > 0) {
            val user = controller.getUser(dialog) ?: return null
            return when {
                user.self || UserObject.isService(user.id) || UserObject.isReplyUser(user) -> null
                user.deleted -> Kind.DELETED
                user.bot -> Kind.BOTS
                else -> Kind.PEOPLE
            }
        }
        val chat = controller.getChat(-dialog) ?: return null
        if (chat.creator || ChatObject.hasAdminRights(chat)) return null
        return if (ChatObject.isChannelAndNotMegaGroup(chat)) Kind.CHANNELS else Kind.GROUPS
    }

    fun age(date: Int): String {
        if (date == 0) return ""
        val days = ((System.currentTimeMillis() / 1000 - date) / 86400).toInt().coerceAtLeast(0)
        return when {
            days >= 365 -> formatPluralString("Years", days / 365)
            days >= 30 -> formatPluralString("Months", days / 30)
            else -> formatPluralString("Days", days)
        }
    }

    /** Four times a day at most, and few at a time: the list must not jump under the finger. */
    fun archive() {
        val days = archiveAfter
        val now = System.currentTimeMillis()
        if (days <= 0 || !Features.on(Feature.TIDY) || now - ExtraConfig.preferences.getLong("tidy_last", 0) < 6 * 3_600_000L) return
        ExtraConfig.put("tidy_last", now)
        for (account in 0 until UserConfig.MAX_ACCOUNT_COUNT) {
            if (!UserConfig.getInstance(account).isClientActivated) continue
            val controller = MessagesController.getInstance(account)
            val old = find(account, days * 86400, Kind.entries.toSet() - Kind.DELETED).filter { it.unread == 0 && controller.dialogs_dict.get(it.dialog)?.folder_id == 0 }.take(30)
            if (old.isNotEmpty()) controller.addDialogToFolder(ArrayList(old.map { it.dialog }), 1, -1, null, 0)
        }
    }
}
