package org.ngram.look

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.telegram.messenger.ChatObject
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserObject
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** Channels, groups and bots that the user runs: each of them can have a look too. */
class LookPlacesActivity : BasePreferencesActivity() {
    private var all: List<Long> = emptyList()

    override fun getTitle(): String = getString(R.string.NgramLookPlaces)

    override fun onFragmentCreate(): Boolean {
        all = messagesController.allDialogs.map { it.id }.distinct().filter { may(currentAccount, it) }
        return super.onFragmentCreate()
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        for ((title, some) in listOf(
            R.string.NgramLookPlaceChannels to all.filter { it < 0 && ChatObject.isChannelAndNotMegaGroup(-it, currentAccount) },
            R.string.NgramLookPlaceGroups to all.filter { it < 0 && !ChatObject.isChannelAndNotMegaGroup(-it, currentAccount) },
            R.string.NgramLookPlaceBots to all.filter { it > 0 },
        )) if (some.isNotEmpty()) {
            items.add(UItem.asHeader(getString(title)))
            for (one in some) items.add(UItem.asFilterChat(true, one).apply { id = ONE + all.indexOf(one); subtext = getString(if (Looks.of(one) == null) R.string.NgramLookBare else R.string.NgramLookOn) })
            items.add(UItem.asShadow(null))
        }
        items.add(UItem.asShadow(getString(if (all.isEmpty()) R.string.NgramLookPlacesNone else R.string.NgramLookPlacesInfo)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        all.getOrNull(item.id - ONE)?.let { presentFragment(LookActivity(it)) }
    }

    override fun onResume() {
        super.onResume()
        if (fragmentView != null) listView?.adapter?.update(true)
    }

    companion object {
        private const val ONE = 100

        /** Only who may change the name and the photo of it. */
        @JvmStatic
        fun may(account: Int, dialog: Long): Boolean {
            val controller = org.telegram.messenger.MessagesController.getInstance(account)
            if (dialog > 0) return controller.getUser(dialog)?.let { UserObject.isBot(it) && it.bot_can_edit } == true
            val chat = controller.getChat(-dialog) ?: return false
            return !ChatObject.isNotInChat(chat) && (chat.creator || chat.admin_rights?.change_info == true)
        }
    }
}
