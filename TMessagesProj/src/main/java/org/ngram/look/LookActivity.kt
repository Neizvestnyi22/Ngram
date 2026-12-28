/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.admin.Vault
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ImageLoader
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.ProfileActivity

/** Everything a person can choose about how their profile and name look to those who use Ngram. */
class LookActivity : BasePreferencesActivity() {
    private val me get() = userConfig.clientUserId
    private var cell: LookCell? = null

    override fun getTitle(): String = getString(R.string.NgramLook)

    private fun refresh() {
        listView?.adapter?.update(true)
        cell?.set(me)
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val look = Looks.mine(me)
        if (LookCell.wanted(me)) {
            val cell = cell ?: LookCell(context, resourceProvider).also { cell = it }
            cell.set(me)
            items.add(UItem.asCustom(cell))
            items.add(UItem.asShadow(null))
        }
        items.add(UItem.asButton(SEE, R.drawable.msg_openprofile, getString(R.string.NgramLookSee)))
        if (Club.there) {
            if (Looks.changed(me)) items.add(UItem.asButton(SHOW, R.drawable.msg_channel, getString(R.string.NgramLookShow)).accent())
            if (Looks.public(me)) items.add(UItem.asButton(HIDE, R.drawable.msg_cancel, getString(R.string.NgramLookHide)).red())
            items.add(UItem.asShadow(getString(R.string.NgramLookInfo)))
        } else items.add(UItem.asShadow(getString(R.string.NgramLookNoClub)))
        for ((title, perks) in GROUPS) {
            items.add(UItem.asHeader(getString(title)))
            for (perk in perks) {
                val may = Looks.may(me, perk)
                items.add(UItem.asButton(PERK + perk.ordinal, perk.icon, getString(perk.title), if (may) Edits.words(perk, look[perk]).take(30) else "\uD83D\uDD12"))
            }
            items.add(UItem.asShadow(if (perks.all { Looks.may(me, it) }) null else getString(R.string.NgramLookLocked)))
        }
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            SEE -> presentFragment(ProfileActivity.of(me))
            SHOW -> agreed { publish() }
            HIDE -> sure(getString(R.string.NgramLookHide), getString(R.string.NgramLookHideSure), getString(R.string.NgramLookHide)) {
                Looks.photo(me).delete()
                Looks.save(me, Look(emptyMap()))
                publish()
            }
            else -> Perk.entries.getOrNull(item.id - PERK)?.let(::edit)
        }
    }

    private fun publish() {
        val wait = org.telegram.ui.ActionBar.AlertDialog(parentActivity, org.telegram.ui.ActionBar.AlertDialog.ALERT_TYPE_SPINNER).apply { showDelayed(300) }
        Club.publish(currentAccount) {
            wait.dismiss()
            refresh()
            told(it)
        }
    }

    private fun edit(perk: Perk) {
        if (!Looks.may(me, perk)) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.chats_infotip, getString(R.string.NgramLookLocked)).show()
            return
        }
        val now = Looks.mine(me)[perk]
        if (perk == Perk.PHOTO) {
            if (now != null) return menu(getString(perk.title), listOf(
                Triple(R.string.NgramLookPhotoOther, R.drawable.msg_photos) { pickPhoto() },
                Triple(R.string.Delete, R.drawable.msg_delete) {
                    Looks.photo(me).delete()
                    put(perk, null)
                },
            ))
            return pickPhoto()
        }
        Edits.ask(this, perk, now) { put(perk, it) }
    }

    private fun put(perk: Perk, value: String?) {
        Looks.choose(me, perk, value)
        refresh()
        val effect = Effect.of(value)
        if (perk == Perk.EFFECT || perk == Perk.CHAT) effect?.play(listView?.parent as? android.view.ViewGroup)
    }

    private fun pickPhoto() = try {
        startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), PHOTO)
    } catch (e: android.content.ActivityNotFoundException) {
        org.telegram.messenger.FileLog.e(e)
    }

    /** Made smaller at once: it is looked at behind a name, not for itself. No place or camera stays in the new file. */
    override fun onActivityResultFragment(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data
        if (requestCode != PHOTO || resultCode != Activity.RESULT_OK || uri == null) return
        Vault.queue.postRunnable {
            val saved = Looks.attempt {
                ImageLoader.loadBitmap(null, uri, 1280f, 1280f, true)?.let { bitmap ->
                    Looks.photo(me).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                }
            } == true
            AndroidUtilities.runOnUIThread {
                if (saved) put(Perk.PHOTO, "1") else BulletinFactory.of(this).createErrorBulletin(getString(R.string.NgramLookPhotoWrong)).show()
            }
        }
    }

    private companion object {
        const val SEE = 1
        const val SHOW = 2
        const val HIDE = 3
        const val PERK = 100
        const val PHOTO = 4207

        val GROUPS = listOf(
            R.string.NgramLookBackground to listOf(Perk.PHOTO, Perk.BACKDROP, Perk.PATTERN),
            R.string.NgramLookName to listOf(Perk.NAME, Perk.SIGN, Perk.TITLE, Perk.FRAME, Perk.TURNING, Perk.DECOR),
            R.string.NgramLookWords to listOf(Perk.STATUS, Perk.QUOTE, Perk.LINKS, Perk.TAGS, Perk.ASK, Perk.DAY, Perk.ZONE, Perk.GREETING, Perk.GUESTS),
            R.string.NgramLookMoves to listOf(Perk.EFFECT, Perk.CHAT, Perk.ROW, Perk.CARD),
        )
    }
}
