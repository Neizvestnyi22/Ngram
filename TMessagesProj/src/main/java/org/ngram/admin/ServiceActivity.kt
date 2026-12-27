/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.admin.Service.Kind
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** What Ngram writes about itself in the private channel, how often and which of it makes a sound. */
class ServiceActivity : BasePreferencesActivity() {
    private val kinds get() = Kind.entries.filter { it.shown(currentAccount) }

    override fun getTitle(): String = getString(R.string.NgramService)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val on = Service.on(currentAccount)
        items.add(UItem.asCheck(ON, getString(R.string.NgramService)).setChecked(on))
        if (on) items.add(UItem.asButton(OPEN, R.drawable.msg_channel, getString(R.string.NgramServiceOpen)))
        items.add(UItem.asShadow(getString(R.string.NgramServiceInfo)))
        if (!on) return

        items.add(UItem.asHeader(getString(R.string.NgramServiceWhat)))
        for (kind in kinds) items.add(UItem.asCheck(KIND + kind.ordinal, kind.mark + "  " + getString(kind.title)).setChecked(Service.wants(kind)))
        items.add(UItem.asShadow(getString(R.string.NgramServiceWhatInfo)))

        items.add(UItem.asHeader(getString(R.string.NgramServiceSound)))
        // the summary is changed in place and has nothing to ring about
        for (kind in kinds) if (kind != Kind.STATUS && Service.wants(kind)) {
            items.add(UItem.asCheck(RING + kind.ordinal, kind.mark + "  " + getString(kind.title)).setChecked(Service.rings(kind)))
        }
        items.add(UItem.asShadow(getString(R.string.NgramServiceSoundInfo)))

        if (Service.wants(Kind.REPORT)) {
            items.add(UItem.asHeader(getString(R.string.NgramServiceEvery)))
            slider(items, EVERY) { Service.every = it }
            items.add(UItem.asShadow(null))
        }
        items.add(UItem.asHeader(getString(R.string.NgramServiceKeep)))
        slider(items, KEEP) { Service.keepDays = it }
        items.add(UItem.asShadow(getString(R.string.NgramServiceKeepInfo)))

        items.add(UItem.asButton(STATUS_NOW, R.drawable.msg_retry, getString(R.string.NgramServiceStatusNow)))
        items.add(UItem.asButton(REPORT_NOW, R.drawable.msg_stats, getString(R.string.NgramServiceReportNow)))
        items.add(UItem.asButton(BACKUP_NOW, R.drawable.msg_saved, getString(R.string.NgramServiceBackupNow)))
        items.add(UItem.asButton(RESTORE, R.drawable.msg_reset, getString(R.string.NgramServiceRestore)))
        items.add(UItem.asShadow(getString(R.string.NgramServiceBackupInfo)))
    }

    private fun slider(items: ArrayList<UItem>, days: IntArray, choose: (Int) -> Unit) {
        val now = if (days === EVERY) Service.every else Service.keepDays
        val words = days.map { if (it == 0) getString(R.string.NgramServiceNever) else it.toString() }.toTypedArray()
        items.add(UItem.asSlideView(words, maxOf(0, days.indexOf(now))) { choose(days[it]) })
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            ON -> toggle()
            OPEN -> presentFragment(ChatActivity.of(-Service.channel(currentAccount)))
            STATUS_NOW -> now(Kind.STATUS)
            REPORT_NOW -> now(Kind.REPORT)
            BACKUP_NOW -> now(Kind.BACKUP)
            RESTORE -> showDialog(
                AlertDialog.Builder(parentActivity).setTitle(getString(R.string.NgramServiceRestore)).setMessage(getString(R.string.NgramServiceRestoreSure))
                    .setPositiveButton(getString(R.string.NgramServiceRestore)) { _, _ -> Rounds.restore(currentAccount) { told(it, R.string.NgramServiceNoCopy) } }
                    .setNegativeButton(getString(R.string.Cancel), null).create()
            )
            in KIND until KIND + Kind.entries.size -> Kind.entries[item.id - KIND].let { Service.want(it, !Service.wants(it)) }
            in RING until RING + Kind.entries.size -> Kind.entries[item.id - RING].let { Service.ring(it, !Service.rings(it)) }
        }
        listView.adapter.update(true)
    }

    private fun toggle() {
        if (Service.on(currentAccount)) return Service.stop(currentAccount)
        showDialog(
            AlertDialog.Builder(parentActivity).setTitle(getString(R.string.NgramService)).setMessage(getString(R.string.NgramServiceSure))
                .setPositiveButton(getString(R.string.Create)) { _, _ ->
                    Service.start(currentAccount) {
                        listView?.adapter?.update(true)
                        if (!it) told(false)
                    }
                }.setNegativeButton(getString(R.string.Cancel), null).create()
        )
    }

    private fun now(kind: Kind) = Rounds.now(currentAccount, kind) { told(it) }

    private fun told(fine: Boolean, wrong: Int = R.string.UnknownError) {
        if (parentActivity == null) return
        val factory = BulletinFactory.of(this)
        if (fine) factory.createSimpleBulletin(R.raw.done, getString(R.string.NgramAdminDone)).show() else factory.createErrorBulletin(getString(wrong)).show()
    }

    private companion object {
        val EVERY = intArrayOf(0, 1, 3, 7, 30)
        val KEEP = intArrayOf(0, 7, 30, 90, 365)
        const val ON = 1
        const val OPEN = 2
        const val STATUS_NOW = 3
        const val REPORT_NOW = 4
        const val BACKUP_NOW = 5
        const val RESTORE = 6
        const val KIND = 100
        const val RING = 200
    }
}
