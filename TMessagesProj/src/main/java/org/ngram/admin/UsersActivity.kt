/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.look.Club
import org.ngram.look.Field
import org.ngram.look.Looks
import org.ngram.look.PersonActivity
import org.ngram.look.fields
import org.ngram.look.menu
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.tgnet.TLRPC
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** Everybody the author has to do with: who has something of Ngram, who is warned, and who is in the open group. */
class UsersActivity : BasePreferencesActivity() {
    private enum class Show(val title: Int) {
        ALL(R.string.NgramUsersAll), MEMBERS(R.string.NgramUsersMembers), BADGES(R.string.NgramAdminBadges), FUNCTIONS(R.string.NgramGive), LOOKS(R.string.NgramUsersLooks),
        WARNED(R.string.NgramGuardMarks), HELPERS(R.string.NgramAdminHelpers), CHATS(R.string.NgramUsersChats),
    }

    private var show = Show.ALL
    private var words = ""
    private var members: List<TLRPC.User> = emptyList()
    private var total = 0
    private var asking = 0
    private var more = false
    private var choosing = false
    private val chosen = LinkedHashSet<Long>()
    private var board: Board.Content? = null
    private var rows: List<Long> = emptyList()

    override fun getTitle(): String = getString(R.string.NgramUsers)

    override fun onFragmentCreate(): Boolean {
        ask(true)
        return super.onFragmentCreate()
    }

    override fun onResume() {
        super.onResume()
        board = Looks.attempt { Board.text()?.let(Board::parse) }
        listView?.adapter?.update(true)
    }

    /** The people of the group, a page at a time; the words are looked for by Telegram. */
    private fun ask(again: Boolean) {
        val number = ++asking
        if (again) members = emptyList()
        Club.members(currentAccount, words, members.size) { found ->
            if (number != asking || found == null) return@members
            total = found.total
            val before = members.size
            members = (members + found.people).distinctBy { it.id }
            more = members.size > before && members.size < total
            listView?.adapter?.update(true)
        }
    }

    private fun name(dialog: Long) = messagesController.getUserOrChat(dialog)?.let { DialogObject.getName(it) } ?: dialog.toString()

    private fun fits(dialog: Long): Boolean {
        if (words.isEmpty()) return true
        val known = messagesController.getUserOrChat(dialog)
        val asked = words.removePrefix("@")
        return dialog.toString() == asked || name(dialog).contains(asked, true) || known != null && DialogObject.getPublicUsername(known)?.contains(asked, true) == true
    }

    private fun people(): List<Long> {
        val board = board
        val badges = board?.badges?.keys.orEmpty()
        val given = board?.people?.keys.orEmpty()
        val warned = board?.marks?.keys.orEmpty()
        val helpers = board?.helpers.orEmpty()
        val here = members.map { it.id }
        val all = when (show) {
            Show.ALL -> badges + given + warned + helpers + here
            Show.MEMBERS -> here
            Show.BADGES -> badges
            Show.FUNCTIONS -> given
            Show.LOOKS -> Looks.everybody()
            Show.WARNED -> warned
            Show.HELPERS -> helpers
            Show.CHATS -> (badges + given + warned).filter { it < 0 }
        }.distinct()
        // Telegram has already looked through its own
        val found = here.toSet()
        return all.filter { it in found || fits(it) }.map { it to name(it).lowercase() }.sortedBy { it.second }.map { it.first }
    }

    private fun about(dialog: Long): String {
        val badges = board?.badges?.get(dialog)?.size ?: 0
        val person = board?.people?.get(dialog)
        val given = person?.let { it.look.values.size + it.look.medals.size + it.open.size } ?: 0
        return listOfNotNull(
            board?.marks?.get(dialog)?.let { if (it.block) "⛔" else "⚠" }, "★".takeIf { dialog in board?.helpers.orEmpty() },
            "\uD83C\uDFC5 $badges".takeIf { badges > 0 }, "\uD83C\uDF81 $given".takeIf { given > 0 },
        ).joinToString("  ")
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asButton(SEARCH, R.drawable.msg_search, getString(R.string.Search), words))
        items.add(UItem.asButton(FILTER, R.drawable.msg_customize, getString(R.string.NgramUsersShow), getString(show.title)))
        if (choosing) {
            items.add(UItem.asButton(GIVE, R.drawable.menu_premium_effects, formatString(R.string.NgramUsersGive, chosen.size)).accent())
            items.add(UItem.asButton(CHOOSE, R.drawable.msg_cancel, getString(R.string.Cancel)))
        } else items.add(UItem.asButton(CHOOSE, R.drawable.msg_select, getString(R.string.NgramUsersChoose)))
        rows = people()
        items.add(UItem.asShadow(getString(if (Club.place == null) R.string.NgramUsersNoClub else R.string.NgramUsersInfo)))
        items.add(UItem.asHeader(getString(show.title) + ": " + if (show == Show.MEMBERS && words.isEmpty()) maxOf(total, rows.size) else rows.size))
        rows.forEachIndexed { i, dialog ->
            if (choosing) items.add(UItem.asCheck(ONE + i, name(dialog)).setChecked(dialog in chosen))
            else items.add(UItem.asButton(ONE + i, if (dialog < 0) R.drawable.msg_channel else R.drawable.msg_openprofile, name(dialog), about(dialog)))
        }
        if (more && (show == Show.MEMBERS || show == Show.ALL)) items.add(UItem.asButton(MORE, R.drawable.msg_go_down, getString(R.string.NgramUsersMore)).accent())
        items.add(UItem.asShadow(null))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            SEARCH -> fields(getString(R.string.Search), getString(R.string.NgramUsersSearchInfo), listOf(Field(getString(R.string.Search), 60, needed = false)), start = listOf(words)) { (text) ->
                words = text
                ask(true)
                listView?.adapter?.update(true)
            }
            FILTER -> org.ngram.ui.Pick.one(context, resourceProvider, getString(R.string.NgramUsersShow), Show.entries.map { getString(it.title) }, show.ordinal) { show = Show.entries[it]; listView?.adapter?.update(true) }?.show()
            CHOOSE -> {
                choosing = !choosing
                chosen.clear()
                listView?.adapter?.update(true)
            }
            GIVE -> if (chosen.isEmpty()) BulletinFactory.of(this).createErrorBulletin(getString(R.string.NgramUsersChoose)).show() else {
                val some = chosen.toList()
                choosing = false
                chosen.clear()
                presentFragment(PersonActivity(some))
            }
            MORE -> ask(false)
            else -> {
                val dialog = rows.getOrNull(item.id - ONE) ?: return
                if (!choosing) return run { presentFragment(PersonActivity(dialog)) }
                if (!chosen.remove(dialog)) chosen.add(dialog)
                listView?.adapter?.update(true)
            }
        }
    }

    private companion object {
        const val SEARCH = 1
        const val FILTER = 2
        const val CHOOSE = 3
        const val GIVE = 4
        const val MORE = 5
        const val ONE = 1000
    }
}
