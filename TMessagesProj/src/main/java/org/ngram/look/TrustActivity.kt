package org.ngram.look

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.admin.Admin
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.ProfileActivity

/** For the author of Ngram: who asks to dress up a channel or a bot. It is confirmed once, later changes go by themselves. */
class TrustActivity : BasePreferencesActivity() {
    private var all: List<Club.Entry>? = null

    override fun getTitle(): String = getString(R.string.NgramTrustTitle)

    override fun onFragmentCreate(): Boolean {
        load()
        return super.onFragmentCreate()
    }

    private fun load() = Club.unproven(currentAccount) { found ->
        all = found.orEmpty()
        if (fragmentView != null) listView?.adapter?.update(true)
    }

    private fun name(dialog: Long) = messagesController.getUserOrChat(dialog)?.let { DialogObject.getName(it) } ?: dialog.toString()

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val all = all ?: return
        all.forEachIndexed { i, one -> items.add(UItem.asButton(ONE + i, R.drawable.msg_customize, name(one.text.toLong()), one.name)) }
        items.add(UItem.asShadow(getString(if (all.isEmpty()) R.string.NgramTrustEmpty else R.string.NgramTrustInfo)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        val one = all?.getOrNull(item.id - ONE) ?: return
        val dialog = one.text.toLong()
        menu(name(dialog), listOf(
            Triple(R.string.NgramTrustYes, R.drawable.msg_select) {
                Admin.trust(dialog, one.from, name(dialog)) {
                    if (it == Admin.Result.DONE || it == Admin.Result.HALF) load()
                    else BulletinFactory.of(this).createErrorBulletin(getString(R.string.NgramClubRefused)).show()
                }
            },
            Triple(R.string.NgramTrustWho, R.drawable.msg_openprofile) { presentFragment(ProfileActivity.of(one.from)); Unit },
            Triple(R.string.Delete, R.drawable.msg_delete) {
                Club.remove(currentAccount, listOf(one.id))
                all = all.orEmpty() - one
                if (fragmentView != null) listView?.adapter?.update(true)
            },
        ))
    }

    private companion object {
        const val ONE = 100
    }
}
