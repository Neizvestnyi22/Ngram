/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.look.menu
import org.ngram.look.sure
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController.formatPluralString
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.NotificationsController
import org.telegram.messenger.R
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** Old chats in one list: chosen by age and kind, then archived, silenced, read or left all together. */
class TidyActivity : BasePreferencesActivity() {
    private var age = 1
    private val kinds = Tidy.Kind.entries.toMutableSet()
    private var rows: List<Tidy.Quiet> = emptyList()
    private val chosen = LinkedHashSet<Long>()

    override fun getTitle(): String = getString(R.string.FtTidy)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asHeader(getString(R.string.NgramTidyQuiet)))
        items.add(UItem.asSlideView(Tidy.MONTHS.map { if (it >= 12) formatPluralString("Years", it / 12) else formatPluralString("Months", it) }.toTypedArray(), age) {
            age = it
            chosen.clear()
            AndroidUtilities.runOnUIThread { listView?.adapter?.update(true) }
        })
        items.add(UItem.asShadow(null))
        for (kind in Tidy.Kind.entries) items.add(uCheck(KIND + kind.ordinal, getString(kind.title), kind in kinds, searchable = false))
        items.add(UItem.asShadow(null))
        items.add(UItem.asButton(AUTO, R.drawable.msg_archive, getString(R.string.NgramTidyAuto), if (Tidy.archiveAfter == 0) getString(R.string.NgramStatusOff) else formatString(R.string.NgramTracesDays, Tidy.archiveAfter)))
        items.add(UItem.asShadow(getString(R.string.NgramTidyAutoInfo)))

        rows = Tidy.find(currentAccount, Tidy.MONTHS[age] * 30 * 86400, kinds)
        chosen.retainAll(rows.mapTo(HashSet()) { it.dialog })
        if (rows.isEmpty()) {
            items.add(UItem.asShadow(getString(R.string.NgramTidyNothing)))
            return
        }
        items.add(UItem.asHeader(formatString(R.string.NgramTidyFound, rows.size)))
        items.add(UItem.asButton(EVERY, R.drawable.msg_select, getString(if (chosen.size == rows.size) R.string.NgramBlockedNone else R.string.NgramBlockedEvery)))
        if (chosen.isNotEmpty()) items.add(UItem.asButton(DO, R.drawable.msg_customize, getString(R.string.NgramTidyDo), chosen.size.toString()).accent())
        rows.forEachIndexed { i, one ->
            items.add(UItem.asFilterChat(true, one.dialog).apply {
                viewType = UniversalAdapter.VIEW_TYPE_FILTER_CHAT_CHECK
                id = CHAT + i
                checked = one.dialog in chosen
                subtext = listOf(Tidy.age(one.date), if (one.unread > 0) formatString(R.string.NgramTidyUnread, one.unread) else "").filter { it.isNotEmpty() }.joinToString(" · ")
            })
        }
        items.add(UItem.asShadow(getString(R.string.NgramTidyInfo)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when {
            item.id == AUTO -> {
                val days = intArrayOf(0, 7, 14, 30, 60, 90, 180)
                val names = days.map { if (it == 0) getString(R.string.NgramStatusOff) else formatString(R.string.NgramTracesDays, it) }
                org.ngram.ui.Pick.one(context, resourceProvider, getString(R.string.NgramTidyAuto), names, days.indexOf(Tidy.archiveAfter)) { i ->
                    Tidy.archiveAfter = days[i]
                    listView?.adapter?.update(true)
                }?.show()
            }
            item.id == EVERY -> if (chosen.size == rows.size) chosen.clear() else chosen.addAll(rows.map { it.dialog })
            item.id == DO -> act()
            item.id >= CHAT -> rows.getOrNull(item.id - CHAT)?.let { if (!chosen.remove(it.dialog)) chosen.add(it.dialog) }
            item.id >= KIND -> Tidy.Kind.entries.getOrNull(item.id - KIND)?.let { if (!kinds.remove(it)) kinds.add(it) }
        }
        listView?.adapter?.update(true)
    }

    override fun onLongClick(item: UItem, view: View, position: Int, x: Float, y: Float): Boolean {
        val one = rows.getOrNull(item.id - CHAT) ?: return false
        menu(getString(R.string.FtTidy), listOf(
            Triple(R.string.NgramLaterChat, R.drawable.msg_msgbubble3) { presentFragment(ChatActivity.of(one.dialog)); Unit },
            Triple(R.string.NgramTidySpare, R.drawable.msg_fave) { Tidy.spare(currentAccount, one.dialog, true); listView.adapter.update(true) },
        ))
        return true
    }

    private fun act() {
        val all = rows.filter { it.dialog in chosen }
        menu(formatString(R.string.NgramTidyChosen, all.size), listOf(
            Triple(R.string.Archive, R.drawable.msg_archive) {
                messagesController.addDialogToFolder(ArrayList(all.map { it.dialog }), 1, -1, null, 0)
                done()
            },
            Triple(R.string.MarkAsRead, R.drawable.msg_markread) {
                for (one in all) messagesController.dialogs_dict.get(one.dialog)?.let { messagesController.markDialogAsRead(it.id, it.top_message, it.top_message, it.last_message_date, false, 0, 0, true, 0) }
                done()
            },
            Triple(R.string.ChatsMute, R.drawable.msg_mute) {
                for (one in all) notificationsController.setDialogNotificationsSettings(one.dialog, 0, NotificationsController.SETTING_MUTE_FOREVER)
                done()
            },
            Triple(R.string.NgramTidyLeave, R.drawable.msg_leave) {
                AndroidUtilities.runOnUIThread { sure(getString(R.string.NgramTidyLeave), formatString(R.string.NgramTidyLeaveSure, all.size), getString(R.string.NgramTidyLeave)) { leave(all) } }
            },
        ))
    }

    private fun done() {
        chosen.clear()
        listView?.adapter?.update(true)
    }

    /** One after another with a pause: many at once is what Telegram takes for a robot. */
    private fun leave(all: List<Tidy.Quiet>) = ServerWork.start(this, getString(R.string.NgramTidyLeave)) {
        all.forEachIndexed { i, one ->
            say(formatString(R.string.NgramTracesRemoving, i, all.size))
            AndroidUtilities.runOnUIThread {
                if (one.dialog < 0) messagesController.deleteParticipantFromChat(-one.dialog, userConfig.currentUser) else messagesController.deleteDialog(one.dialog, 0, false)
                chosen.remove(one.dialog)
            }
            rest(700)
        }
        AndroidUtilities.runOnUIThread({ listView?.adapter?.update(true) }, 500)
        formatString(R.string.NgramTracesDone, all.size)
    }

    private companion object {
        const val AUTO = 1
        const val EVERY = 2
        const val DO = 3
        const val KIND = 10
        const val CHAT = 1000
    }
}
