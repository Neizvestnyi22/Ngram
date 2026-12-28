/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.os.Bundle
import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ChatObject
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserObject
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** How many chats the account has, by kind; a tap on a kind opens the list of them. */
class ChatCountActivity private constructor(private var all: List<AllChats.One>?, private val kind: Kind?) : BasePreferencesActivity() {
    constructor() : this(null, null)

    private var secret: List<Long> = emptyList()

    private enum class Kind(val title: Int, val icon: Int, val fits: (AllChats.One) -> Boolean) {
        PEOPLE(R.string.NotificationsPrivateChats, R.drawable.msg_openprofile, { it.user != null && !it.user.bot && !it.user.deleted && !UserObject.isUserSelf(it.user) }),
        BOTS(R.string.FilterBots, R.drawable.msg_bots, { it.user?.bot == true }),
        GROUPS(R.string.NotificationsGroups, R.drawable.msg_groups, { it.chat != null && !ChatObject.isChannelAndNotMegaGroup(it.chat) }),
        CHANNELS(R.string.NotificationsChannels, R.drawable.msg_channel, { ChatObject.isChannelAndNotMegaGroup(it.chat) }),
        DELETED(R.string.NgramChatsDeleted, R.drawable.msg_delete, { it.user?.deleted == true }),
        OWN(R.string.NgramChatsOwn, R.drawable.msg_admins, { it.chat?.creator == true }),
        ADMIN(R.string.NgramChatsAdmin, R.drawable.msg_admins, { it.chat != null && !it.chat.creator && it.chat.admin_rights != null }),
        UNREAD(R.string.NgramChatsUnread, R.drawable.msg_markunread, { it.unread }),
        ARCHIVE(R.string.ArchivedChats, R.drawable.msg_archive, { it.archived }),
    }

    override fun getTitle(): String = getString(kind?.title ?: R.string.FtChatCount)

    override fun onResume() {
        super.onResume()
        if (all == null) AndroidUtilities.runOnUIThread({ if (all == null) read() }, 300)
    }

    private fun read() {
        var found: List<AllChats.One>? = null
        ServerWork.start(this, getString(R.string.FtChatCount), {
            found?.let {
                all = it
                secret = AllChats.secret(currentAccount)
            }
            listView?.adapter?.update(true)
        }) {
            found = AllChats.read(this)
            null
        }
    }

    private fun number(count: Int) = LocaleController.formatNumber(count.toLong(), ' ')

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val all = all ?: return run { items.add(UItem.asButton(AGAIN, R.drawable.msg_retry, getString(R.string.NgramChatsCount)).accent()) }
        if (kind != null) {
            all.filter(kind.fits).forEach { items.add(UItem.asFilterChat(true, it.id).apply { id = CHAT }) }
            return
        }
        items.add(UItem.asHeader(getString(R.string.FtChatCount)))
        items.add(UItem.asButton(0, getString(R.string.NgramChatsAll), number(all.size + secret.size)))
        items.add(UItem.asShadow(null))
        fun rows(kinds: List<Kind>) = kinds.forEach { items.add(UItem.asButton(KIND + it.ordinal, it.icon, getString(it.title), number(all.count(it.fits)))) }
        rows(listOf(Kind.PEOPLE, Kind.BOTS, Kind.GROUPS, Kind.CHANNELS, Kind.DELETED))
        if (secret.isNotEmpty()) items.add(UItem.asButton(0, R.drawable.msg_secret, getString(R.string.NgramChatsSecret), number(secret.size)))
        items.add(UItem.asShadow(getString(R.string.NgramChatsInfo)))
        rows(listOf(Kind.OWN, Kind.ADMIN, Kind.UNREAD, Kind.ARCHIVE))
        items.add(UItem.asShadow(null))
        items.add(UItem.asButton(AGAIN, R.drawable.msg_retry, getString(R.string.NgramChatsAgain)).accent())
        items.add(UItem.asShadow(null))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when {
            item.id == AGAIN -> read()
            item.id == CHAT -> presentFragment(ChatActivity(Bundle().apply {
                if (DialogObject.isUserDialog(item.dialogId)) putLong("user_id", item.dialogId) else putLong("chat_id", -item.dialogId)
            }))
            item.id >= KIND -> Kind.entries.getOrNull(item.id - KIND)?.let { kind -> if (all.orEmpty().any(kind.fits)) presentFragment(ChatCountActivity(all, kind)) }
        }
    }

    private companion object {
        const val AGAIN = 1
        const val CHAT = 2
        const val KIND = 10
    }
}
