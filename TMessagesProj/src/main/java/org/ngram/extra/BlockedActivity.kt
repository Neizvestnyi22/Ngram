/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.look.Field
import org.ngram.look.fields
import org.ngram.look.sure
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.tgnet.TLRPC
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.ProfileActivity

/** The whole block list at once: found by name, sorted by kind, and unblocked many at a time. */
class BlockedActivity : BasePreferencesActivity() {
    private enum class Kind(val title: Int) {
        ALL(R.string.NgramBlockedAll), PEOPLE(R.string.NgramBlockedPeople), BOTS(R.string.NgramBlockedBots), CHATS(R.string.NgramBlockedChats), DELETED(R.string.NgramBlockedDeleted)
    }

    private class One(val dialog: Long, val date: Int, val kind: Kind, val name: String, val username: String)

    private var all: List<One>? = null
    private var kind = Kind.ALL
    private var words = ""
    private var rows: List<One> = emptyList()
    private val chosen = LinkedHashSet<Long>()

    override fun getTitle(): String = getString(R.string.FtBlocked)

    override fun onResume() {
        super.onResume()
        if (all == null) AndroidUtilities.runOnUIThread({ read() }, 300)
    }

    private fun read() = ServerWork.start(this, getString(R.string.FtBlocked)) {
        val found = ArrayList<One>()
        while (true) {
            val page = ask { TLRPC.TL_contacts_getBlocked().apply { offset = found.size; limit = 100 } } as TLRPC.contacts_Blocked
            val users = page.users.associateBy { it.id }
            val chats = page.chats.associateBy { it.id }
            AndroidUtilities.runOnUIThread {
                messagesController.putUsers(page.users, false)
                messagesController.putChats(page.chats, false)
            }
            for (blocked in page.blocked) {
                val dialog = MessageObject.getPeerId(blocked.peer_id)
                val user = users[dialog]
                val chat = chats[-dialog]
                val of = when {
                    user == null -> Kind.CHATS
                    user.deleted -> Kind.DELETED
                    user.bot -> Kind.BOTS
                    else -> Kind.PEOPLE
                }
                val name = when {
                    user != null && user.deleted -> getString(R.string.HiddenName)
                    user != null || chat != null -> DialogObject.getName(user ?: chat)
                    else -> dialog.toString()
                }
                found.add(One(dialog, blocked.date, of, name, DialogObject.getPublicUsername(user ?: chat).orEmpty()))
            }
            say(formatString(R.string.NgramBlockedRead, found.size))
            if (page.blocked.size < 100) break
        }
        AndroidUtilities.runOnUIThread {
            all = found
            listView?.adapter?.update(true)
        }
        null
    }

    private fun fits(one: One) = (kind == Kind.ALL || one.kind == kind) &&
        (words.isEmpty() || one.name.contains(words, true) || one.username.contains(words.removePrefix("@"), true) || one.dialog.toString() == words)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val all = all ?: return run { items.add(UItem.asButton(AGAIN, R.drawable.msg_retry, getString(R.string.Retry)).accent()) }
        items.add(UItem.asButton(SEARCH, R.drawable.msg_search, getString(R.string.Search), words))
        items.add(UItem.asShadow(null))
        items.add(UItem.asHeader(getString(R.string.NgramBlockedShow)))
        for (one in Kind.entries) items.add(UItem.asRadio(KIND + one.ordinal, getString(one.title), all.count { one == Kind.ALL || it.kind == one }.toString()).setChecked(one == kind))
        items.add(UItem.asShadow(getString(R.string.NgramBlockedInfo)))
        rows = all.filter(::fits)
        if (rows.isEmpty()) return
        val here = rows.count { it.dialog in chosen }
        items.add(UItem.asButton(EVERY, R.drawable.msg_select, getString(if (here == rows.size) R.string.NgramBlockedNone else R.string.NgramBlockedEvery)))
        if (chosen.isNotEmpty()) items.add(UItem.asButton(UNBLOCK, R.drawable.msg_user_remove, formatString(R.string.NgramBlockedUnblock, chosen.size)).accent())
        items.add(UItem.asShadow(null))
        rows.forEachIndexed { i, one ->
            items.add(uCheck(ONE + i, one.name, one.dialog in chosen, listOf(if (one.username.isEmpty()) "" else "@" + one.username, GiftDates.date(one.date)).filter { it.isNotEmpty() }.joinToString(" · "), searchable = false))
        }
        items.add(UItem.asShadow(null))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when {
            item.id == AGAIN -> read()
            item.id == SEARCH -> fields(getString(R.string.Search), null, listOf(Field(getString(R.string.Search), 60, needed = false)), start = listOf(words)) { (text) -> words = text; listView?.adapter?.update(true) }
            item.id == EVERY -> {
                val here = rows.map { it.dialog }
                if (chosen.containsAll(here)) chosen.removeAll(here.toSet()) else chosen.addAll(here)
                listView?.adapter?.update(true)
            }
            item.id == UNBLOCK -> sure(getString(R.string.FtBlocked), formatString(R.string.NgramBlockedSure, chosen.size), getString(R.string.Unblock)) { unblock(chosen.toList()) }
            item.id >= ONE -> {
                val one = rows.getOrNull(item.id - ONE) ?: return
                if (!chosen.remove(one.dialog)) chosen.add(one.dialog)
                listView?.adapter?.update(true)
            }
            item.id >= KIND -> {
                kind = Kind.entries.getOrNull(item.id - KIND) ?: return
                listView?.adapter?.update(true)
            }
        }
    }

    override fun onLongClick(item: UItem, view: View, position: Int, x: Float, y: Float): Boolean {
        val one = rows.getOrNull(item.id - ONE) ?: return false
        presentFragment(ProfileActivity.of(one.dialog))
        return true
    }

    private fun unblock(dialogs: List<Long>) = ServerWork.start(this, getString(R.string.FtBlocked)) {
        var done = 0
        try {
            for (dialog in dialogs) {
                val peer = messagesController.getInputPeer(dialog)
                try {
                    ask { TLRPC.TL_contacts_unblock().apply { id = peer } }
                    AndroidUtilities.runOnUIThread { chosen.remove(dialog); all = all?.filter { it.dialog != dialog } }
                    done++
                } catch (e: org.ngram.admin.Vault.Refused) {
                    org.telegram.messenger.FileLog.e(e)
                }
                say(formatString(R.string.NgramTracesRemoving, done, dialogs.size))
                rest(300)
            }
        } finally {
            AndroidUtilities.runOnUIThread {
                messagesController.getBlockedPeers(true)
                listView?.adapter?.update(true)
            }
        }
        formatString(R.string.NgramBlockedDone, done, dialogs.size)
    }

    private companion object {
        const val AGAIN = 9999
        const val SEARCH = 1
        const val EVERY = 2
        const val UNBLOCK = 3
        const val KIND = 10
        const val ONE = 1000
    }
}
