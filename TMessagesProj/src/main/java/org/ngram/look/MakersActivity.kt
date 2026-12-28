/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.os.Bundle
import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.admin.Admin
import org.ngram.admin.Board
import org.ngram.admin.TermSheet
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.DialogsActivity
import org.telegram.ui.ProfileActivity

/** For the author of Ngram: who may dress up their profile by themselves. Nobody else may, whatever their app says. */
class MakersActivity : BasePreferencesActivity() {
    private val now get() = System.currentTimeMillis() / 1000
    private var all: List<Pair<Long, Long>> = emptyList()

    override fun getTitle(): String = getString(R.string.NgramMakers)

    override fun onResume() {
        super.onResume()
        listView?.adapter?.update(true)
    }

    private fun name(dialog: Long) = messagesController.getUserOrChat(dialog)?.let { DialogObject.getName(it) } ?: dialog.toString()

    private fun until(at: Long) = when {
        at == 0L -> getString(R.string.NgramAdminForever)
        at < now -> getString(R.string.NgramAdminOver)
        else -> formatString(R.string.NgramAdminUntil, TermSheet.moment(at))
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val people = Board.text()?.let { Looks.attempt { Board.parse(it) } }?.people.orEmpty()
        all = people.mapNotNull { (dialog, one) -> one.look.values[Perk.MAKER]?.let { dialog to it.until } }.sortedBy { name(it.first).lowercase() }
        items.add(UItem.asButton(ADD, R.drawable.msg_contact_add, getString(R.string.NgramMakersAdd)).accent())
        items.add(UItem.asShadow(getString(R.string.NgramMakersInfo)))
        if (all.isEmpty()) return
        all.forEachIndexed { i, (dialog, until) -> items.add(UItem.asButton(ONE + i, if (dialog > 0) R.drawable.msg_openprofile else R.drawable.msg_channel, name(dialog), until(until))) }
        items.add(UItem.asShadow(null))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id == ADD) return pick()
        val (dialog, until) = all.getOrNull(item.id - ONE) ?: return
        menu(name(dialog), listOf(
            Triple(R.string.NgramGiveTerm, R.drawable.msg_calendar2) { term(dialog, until) },
            Triple(R.string.OpenProfile, R.drawable.msg_openprofile) { presentFragment(ProfileActivity.of(dialog)); Unit },
            Triple(R.string.NgramMakersTake, R.drawable.msg_block) {
                sure(getString(R.string.NgramMakersTake), formatString(R.string.NgramMakersTakeSure, name(dialog)), getString(R.string.NgramMakersTake)) { change(dialog) { it.remove(Perk.MAKER.key) } }
            },
        ))
    }

    private fun pick() {
        val list = DialogsActivity(Bundle().apply {
            putBoolean("onlySelect", true)
            putBoolean("checkCanWrite", false)
            putInt("dialogsType", DialogsActivity.DIALOGS_TYPE_DEFAULT)
        })
        list.setDelegate { fragment, chats, _, _, _, _, _, _ ->
            val dialog = chats.firstOrNull()?.dialogId
            fragment.finishFragment()
            if (dialog != null && !DialogObject.isEncryptedDialog(dialog)) AndroidUtilities.runOnUIThread({ if (parentActivity != null) term(dialog, 0) }, 450)
            true
        }
        presentFragment(list)
    }

    private fun term(dialog: Long, old: Long) {
        TermSheet(parentActivity ?: return, resourceProvider, name(dialog), getString(R.string.NgramAdminForever), (old - now).coerceAtLeast(0), { now }) { seconds ->
            change(dialog) { it.put(Perk.MAKER.key, if (seconds == 0L) "1" else org.json.JSONObject().put("v", "1").put("until", now + seconds)) }
        }.show()
    }

    private fun change(dialog: Long, edit: (org.json.JSONObject) -> Unit) {
        val wait = AlertDialog(parentActivity ?: return, AlertDialog.ALERT_TYPE_SPINNER).apply { setCanCancel(false); showDelayed(300) }
        Admin.give(listOf(dialog), Admin.Act.PERSON, getString(R.string.NgramLookMaker) + "\n" + name(dialog) + " " + dialog, { result ->
            wait.dismiss()
            if (parentActivity == null) return@give
            listView?.adapter?.update(true)
            val factory = BulletinFactory.of(this)
            when (result) {
                Admin.Result.DONE -> factory.createSimpleBulletin(R.raw.done, getString(R.string.NgramAdminDone)).show()
                Admin.Result.HALF -> factory.createErrorBulletin(getString(R.string.NgramVaultUnseen)).show()
                Admin.Result.NO_NETWORK -> factory.createErrorBulletin(getString(R.string.NgramSyncNoNetwork)).show()
                Admin.Result.NO_RIGHT -> factory.createErrorBulletin(getString(R.string.NgramAdminNoRight)).show()
                Admin.Result.FAILED -> factory.createErrorBulletin(getString(R.string.NgramSyncFailed)).show()
            }
        }, edit)
    }

    private companion object {
        const val ADD = 1
        const val ONE = 100
    }
}
