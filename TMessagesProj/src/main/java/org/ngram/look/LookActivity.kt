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
import org.ngram.admin.Admin
import org.ngram.features.Features
import org.ngram.features.Feature
import org.ngram.admin.AdminActivity
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ImageLoader
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.ProfileActivity

/**
 * Everything a person can choose about how their profile and name look to those who use Ngram.
 * [place] is a channel, a group or a bot that the user runs; without it the look is one's own.
 */
/** With [at] the list opens on that row. */
class LookActivity(private val place: Long = 0, private val at: Perk? = null) : BasePreferencesActivity() {
    private var arrived = at == null
    private val me get() = if (place != 0L) place else userConfig.clientUserId
    private var cell: LookCell? = null
    private var preview: LookPreview? = null
    private var sets: LookSets? = null

    override fun onFragmentCreate(): Boolean {
        if (place != 0L) {
            Looks.begin(place, userConfig.clientUserId)
            Looks.renew()
        }
        Club.load(currentAccount, me) { refresh() }
        return super.onFragmentCreate()
    }

    override fun onResume() {
        super.onResume()
        refresh()
        if (!arrived) AndroidUtilities.runOnUIThread(::arrive, 350)
    }

    override fun getTitle(): String = if (place == 0L) getString(R.string.NgramLook) else messagesController.getUserOrChat(place)?.let { org.telegram.messenger.DialogObject.getName(it) }.orEmpty()

    private fun refresh() {
        if (fragmentView != null) listView?.adapter?.update(true)
        cell?.set(me)
        preview?.set(me)
    }

    private fun arrive() {
        if (arrived || fragmentView == null) return
        arrived = true
        scrollToItem(PERK + (at ?: return).ordinal)
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val look = Looks.mine(me)
        val shown = preview ?: LookPreview(context, resourceProvider).also { preview = it }
        shown.set(me)
        items.add(UItem.asCustom(shown))
        items.add(UItem.asShadow(null))
        if (may(Perk.FRAME) || may(Perk.SCENE) || may(Perk.BACKDROP)) {
            val sets = sets ?: LookSets(context, resourceProvider, ::wear).also { sets = it }
            sets.set(me, look)
            items.add(UItem.asHeader(getString(R.string.NgramSets)))
            items.add(UItem.asCustom(sets))
            items.add(UItem.asShadow(getString(R.string.NgramSetsInfo)))
        }
        if (LookCell.wanted(me)) {
            val cell = cell ?: LookCell(context, resourceProvider).also { cell = it }
            cell.set(me)
            items.add(UItem.asCustom(cell))
            items.add(UItem.asShadow(null))
        }
        items.add(UItem.asButton(SEE, R.drawable.msg_openprofile, getString(R.string.NgramLookSee)))
        if (Club.there) {
            if (Looks.changed(me) && !Looks.public(me)) items.add(UItem.asButton(SHOW, R.drawable.msg_channel, getString(R.string.NgramLookShow)).accent())
            if (Looks.public(me)) items.add(UItem.asButton(HIDE, R.drawable.msg_cancel, getString(R.string.NgramLookHide)).red())
            items.add(UItem.asShadow(getString(if (Looks.public(me)) R.string.NgramLookSynced else R.string.NgramLookInfo)))
        } else items.add(UItem.asShadow(getString(R.string.NgramLookNoClub)))
        if (place == 0L) {
            items.add(UItem.asButton(PLACES, R.drawable.msg_channel, getString(R.string.NgramLookPlaces)))
            items.add(UItem.asButton(OTHERS, R.drawable.msg_customize, getString(R.string.NgramSee)))
            items.add(UItem.asCheck(SONGS, getString(R.string.FtListening)).setChecked(Features.on(Feature.LISTENING)))
            items.add(UItem.asShadow(getString(R.string.FtListeningInfo)))
        }
        if (place == 0L && Admin.mine(currentAccount)) {
            items.add(UItem.asButton(RULES, R.drawable.msg_permissions, getString(R.string.NgramLookRules)).accent())
            items.add(UItem.asShadow(getString(R.string.NgramLookRulesInfo)))
        }
        var locked = false
        for ((title, perks) in GROUPS) {
            val fit = perks.filter { it.fits(place != 0L) }
            val open = fit.filter(::may)
            if (open.size < fit.size) locked = true
            if (open.isEmpty()) continue
            items.add(UItem.asHeader(getString(title)))
            for (perk in open) items.add(UItem.asButton(PERK + perk.ordinal, perk.icon, getString(perk.title), Edits.words(perk, look[perk]).take(30)))
            items.add(UItem.asShadow(null))
        }
        if (locked) {
            if (Wish.there(currentAccount)) items.add(UItem.asButton(WISH, R.drawable.menu_unlock, getString(R.string.NgramWish)).accent())
            items.add(UItem.asButton(AUTHOR, R.drawable.msg_message, getString(R.string.NgramLookWrite)))
            items.add(UItem.asShadow(getString(R.string.NgramLookLocked)))
        }
    }

    private fun may(perk: Perk) = Looks.may(me, userConfig.clientUserId, perk)

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            SEE -> presentFragment(ProfileActivity.of(me))
            RULES -> presentFragment(AdminActivity(AdminActivity.Part.CLUB))
            PLACES -> presentFragment(LookPlacesActivity())
            OTHERS -> presentFragment(SeeActivity())
            WISH -> Wish.open(this)
            AUTHOR -> org.telegram.messenger.browser.Browser.openUrl(context, org.ngram.admin.Links.AUTHOR)
            SONGS -> if (Features.on(Feature.LISTENING)) songs(false) else agreed { Club.enter(currentAccount); songs(true) }
            SHOW -> agreed { publish() }
            HIDE -> sure(getString(R.string.NgramLookHide), getString(R.string.NgramLookHideSure), getString(R.string.NgramLookHide)) {
                Looks.photo(me).delete()
                Looks.save(me, Look(emptyMap()))
                publish()
            }
            else -> Perk.entries.getOrNull(item.id - PERK)?.let(::edit)
        }
    }

    private fun songs(on: Boolean) {
        Features.setChosen(Feature.LISTENING, on)
        // the group is entered first, the song follows
        org.telegram.messenger.AndroidUtilities.runOnUIThread({ Listening.switched() }, if (on) 3000 else 0)
        refresh()
    }

    private fun publish() {
        val wait = org.telegram.ui.ActionBar.AlertDialog(parentActivity, org.telegram.ui.ActionBar.AlertDialog.ALERT_TYPE_SPINNER).apply { showDelayed(300) }
        Club.publish(currentAccount, me) {
            wait.dismiss()
            refresh()
            told(it)
        }
    }

    /** A whole look at once; what the user had comes back with one touch. */
    private fun wear(set: LookSet) {
        val before = Looks.mine(me)
        val after = set.over(before)
        // only what this person may change
        Looks.save(me, Look((before.values.keys + after.values.keys).mapNotNull { perk ->
            (if (perk in LookSet.CHANGED && may(perk)) after.values[perk] else before.values[perk])?.let { perk to it }
        }.toMap()))
        refresh()
        BulletinFactory.of(this).createUndoBulletin(getString(set.art.title), {
            Looks.save(me, before)
            refresh()
        }, null).show()
    }

    private fun edit(perk: Perk) {
        if (!may(perk)) {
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
        Edits.ask(this, perk, now, { pickPhoto(RING) }) { put(perk, it) }
    }

    private fun put(perk: Perk, value: String?) {
        Looks.choose(me, perk, value)
        refresh()
        // whoever came for this one thing should not have to look for the button that shows it to the others
        if (perk == at && value != null && Club.there && !Looks.public(me)) agreed { publish() }
        val effect = Effect.of(value)
        if (perk == Perk.EFFECT || perk == Perk.CHAT) effect?.play(listView?.parent as? android.view.ViewGroup)
    }

    private fun pickPhoto(code: Int = PHOTO) = try {
        startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), code)
    } catch (e: android.content.ActivityNotFoundException) {
        org.telegram.messenger.FileLog.e(e)
    }

    /** Made smaller at once: it is looked at behind a name, not for itself. No place or camera stays in the new file. */
    override fun onActivityResultFragment(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data
        if (resultCode != Activity.RESULT_OK || uri == null) return
        if (requestCode == RING) {
            OwnFrame.take(uri) { name ->
                if (name != null) put(Perk.FRAME, "P.$name") else BulletinFactory.of(this).createErrorBulletin(getString(R.string.NgramLookPhotoWrong)).show()
            }
            return
        }
        if (requestCode != PHOTO) return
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
        const val PLACES = 10
        const val SONGS = 11
        const val RULES = 9
        const val SHOW = 2
        const val HIDE = 3
        const val PERK = 100
        const val PHOTO = 4207
        const val RING = 4212
        const val OTHERS = 12
        const val WISH = 4213
        const val AUTHOR = 13

        val GROUPS = listOf(
            R.string.NgramLookBackground to listOf(Perk.PHOTO, Perk.BLUR, Perk.DIM, Perk.BACKDROP, Perk.SECOND, Perk.POUR, Perk.PATTERN, Perk.SIZE, Perk.LAY, Perk.SHOW),
            R.string.NgramLookLive to listOf(Perk.SCENE, Perk.TINT, Perk.PACE, Perk.FLOW, Perk.MOVE, Perk.SHINE, Perk.JUMP, Perk.TURNING, Perk.BREATH, Perk.ORBIT, Perk.SPARK, Perk.SWAY),
            R.string.NgramLookNamePhoto to listOf(Perk.NAME, Perk.FONT, Perk.SIGN, Perk.TITLE, Perk.FRAME, Perk.DECOR),
            R.string.NgramLookWords to listOf(Perk.STATUS, Perk.QUOTE, Perk.LINKS, Perk.TAGS, Perk.DAY, Perk.ZONE, Perk.GREETING, Perk.TYPES),
            R.string.NgramWall to listOf(Perk.GUESTS, Perk.ASK),
            R.string.NgramLookFacts to LookSheet.FACTS + LookSheet.LINKS,
            R.string.NgramLookMoves to listOf(Perk.EFFECT, Perk.CHAT, Perk.ROW, Perk.CARD),
        )
    }
}
