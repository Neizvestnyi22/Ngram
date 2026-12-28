/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.look.fields
import org.ngram.look.Field
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MediaDataController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.messenger.UserObject
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_stars
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.Components.StickersAlert
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.ProfileActivity

/** Who has given the most, by the gifts that a profile shows to everyone. */
class DonorsActivity(private val dialog: Long) : BasePreferencesActivity() {
    private class Giver(val id: Long, var gifts: Int, var stars: Long)

    private var givers: List<Giver>? = null
    private var kinds: List<Pair<String, Int>> = emptyList()
    private var hidden = Giver(0, 0, 0)
    private var whole = 0

    override fun getTitle(): String = getString(R.string.FtDonors)

    override fun onTransitionAnimationEnd(isOpen: Boolean, backward: Boolean) {
        super.onTransitionAnimationEnd(isOpen, backward)
        if (isOpen && !backward && givers == null) load()
    }

    private fun load() = ServerWork.start(this, getTitle(), { listView?.adapter?.update(true) }) {
        val people = HashMap<Long, Giver>()
        val count = HashMap<String, Int>()
        val nobody = Giver(0, 0, 0)
        var next = ""
        var all = 0
        for (page in 0 until 60) {
            val got = ask { TL_stars.getSavedStarGifts().apply { peer = messagesController.getInputPeer(dialog); offset = next; limit = 100 } } as? TL_stars.TL_payments_savedStarGifts ?: break
            AndroidUtilities.runOnUIThread { messagesController.putUsers(got.users, false); messagesController.putChats(got.chats, false) }
            for (one in got.gifts) {
                all++
                val from = one.from_id?.let(MessageObject::getPeerId) ?: 0L
                val giver = if (from == 0L) nobody else people.getOrPut(from) { Giver(from, 0, 0) }
                giver.gifts++
                giver.stars += one.gift?.stars ?: 0
                val name = one.gift?.title?.takeIf { it.isNotBlank() } ?: "⭐ ${one.gift?.stars ?: 0}"
                count[name] = (count[name] ?: 0) + 1
            }
            say("$all / ${got.count}")
            next = got.next_offset.orEmpty()
            if (next.isEmpty()) break
            rest(300)
        }
        AndroidUtilities.runOnUIThread {
            whole = all
            hidden = nobody
            kinds = count.toList().sortedByDescending { it.second }.take(15)
            givers = people.values.sortedWith(compareByDescending<Giver> { it.stars }.thenByDescending { it.gifts })
        }
        null
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val all = givers ?: return run { items.add(UItem.asShadow(getString(R.string.Loading))) }
        items.add(UItem.asHeader(formatString(R.string.NgramDonorsAll, whole, all.size)))
        all.take(100).forEachIndexed { i, one -> items.add(UItem.asFilterChat(true, one.id).apply { id = GIVER + i; subtext = "${i + 1}.  " + formatString(R.string.NgramDonorsLine, one.gifts, one.stars.toInt()) }) }
        if (hidden.gifts > 0) items.add(UItem.asButton(0, R.drawable.msg_openprofile, getString(R.string.NgramDonorsHidden), formatString(R.string.NgramDonorsLine, hidden.gifts, hidden.stars.toInt())))
        items.add(UItem.asShadow(getString(R.string.NgramDonorsInfo)))
        if (kinds.isNotEmpty()) {
            items.add(UItem.asHeader(getString(R.string.NgramDonorsKinds)))
            kinds.forEach { (name, many) -> items.add(UItem.asButton(0, name, "$many")) }
            items.add(UItem.asShadow(null))
        }
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        givers?.getOrNull(item.id - GIVER)?.let { presentFragment(ProfileActivity.of(it.id)) }
    }

    companion object {
        private const val GIVER = 100

        fun on() = Features.on(Feature.DONORS)
    }
}

/** Two profiles side by side: only what both show to everyone, counted by rules anyone can check, and no judgement of people. */
object Duel {
    fun on() = Features.on(Feature.DUEL)

    private class Side(val name: String, val facts: List<Long>)

    fun start(screen: BaseFragment, first: Long, second: Long) {
        var text = ""
        var title = ""
        ServerWork.start(screen, getString(R.string.FtDuel), {
            if (text.isNotEmpty()) AlertDialog.Builder(screen.parentActivity ?: return@start, screen.resourceProvider).setTitle(title).setMessage(AndroidUtilities.replaceTags(text)).setPositiveButton(getString(R.string.OK), null).show()
        }) {
            val messagesController = org.telegram.messenger.MessagesController.getInstance(account)
            fun side(id: Long): Side {
                val user = messagesController.getUser(id) ?: throw IllegalStateException("No user")
                val full = (ask { TLRPC.TL_users_getFullUser().apply { this.id = messagesController.getInputUser(user) } } as TLRPC.TL_users_userFull).full_user
                val photos = (runCatching { ask { TLRPC.TL_photos_getUserPhotos().apply { user_id = messagesController.getInputUser(user); limit = 1 } } }.getOrNull() as? TLRPC.photos_Photos)
                return Side(UserObject.getUserName(user), listOf(
                    full.stargifts_count.toLong(), full.stars_rating?.level?.toLong() ?: 0, (photos as? TLRPC.TL_photos_photosSlice)?.count?.toLong() ?: photos?.photos?.size?.toLong() ?: 0,
                    full.about.orEmpty().length.toLong(), if (user.premium) 1 else 0, if (UserObject.getPublicUsername(user) != null) 1 else 0, if (full.birthday != null) 1 else 0, if (full.personal_channel_id != 0L) 1 else 0,
                    // a smaller number belongs to an older account
                    -id,
                ))
            }
            val one = side(first)
            val two = side(second)
            var a = 0
            var b = 0
            val lines = NAMES.mapIndexed { i, name ->
                val x = one.facts[i]
                val y = two.facts[i]
                if (x > y) a++ else if (y > x) b++
                fun word(value: Long) = when { i == NAMES.lastIndex -> if ((value > (if (value == x) y else x))) "✓" else "–"; i >= 4 -> if (value == 1L) "✓" else "–"; else -> "$value" }
                getString(name) + ":  " + (if (x > y) "**${word(x)}**" else word(x)) + "  :  " + (if (y > x) "**${word(y)}**" else word(y))
            }
            title = "${one.name}  $a : $b  ${two.name}"
            text = lines.joinToString("\n") + "\n\n" + (if (a == b) getString(R.string.NgramDuelEven) else formatString(R.string.NgramDuelWon, if (a > b) one.name else two.name))
            null
        }
    }

    private val NAMES = intArrayOf(R.string.NgramDuelGifts, R.string.NgramDuelLevel, R.string.NgramDuelPhotos, R.string.NgramDuelAbout, R.string.NgramDuelPremium, R.string.NgramDuelName, R.string.NgramDuelBirthday, R.string.NgramDuelChannel, R.string.NgramDuelOlder)
}

/** An own pack from the stickers of another one: it can be changed and put in order like any pack of yours. */
object PackCopy {
    @JvmStatic
    fun on(set: TLRPC.TL_messages_stickerSet?) = set?.set != null && !set.set.creator && set.documents.isNotEmpty() && Features.on(Feature.PACK_COPY)

    @JvmStatic
    fun ask(screen: BaseFragment, set: TLRPC.TL_messages_stickerSet) {
        screen.fields(getString(R.string.NgramPackCopy), formatString(R.string.NgramPackInfo, set.documents.size), listOf(Field(getString(R.string.NgramPackName), 64, needed = true)), start = listOf(set.set.title.orEmpty().take(64))) { (name) -> make(screen, set, name.trim()) }
    }

    private fun make(screen: BaseFragment, set: TLRPC.TL_messages_stickerSet, name: String) {
        var made: TLRPC.TL_messages_stickerSet? = null
        ServerWork.start(screen, getString(R.string.NgramPackCopy), {
            made?.let { new ->
                MediaDataController.getInstance(screen.currentAccount).toggleStickerSet(null, new, 2, null, false, false)
                StickersAlert(screen.parentActivity ?: return@start, screen, null, new, null, null, false).show()
            }
        }, R.string.NgramPackWrong) {
            val words = HashMap<Long, String>()
            set.packs.forEach { pack -> pack.documents.forEach { id -> words[id] = (words[id].orEmpty() + pack.emoticon).take(20) } }
            val short = (ask { TLRPC.TL_stickers_suggestShortName().apply { title = name } } as? TLRPC.TL_stickers_suggestedShortName)?.short_name ?: throw IllegalStateException("No name")
            made = ask {
                TLRPC.TL_stickers_createStickerSet().apply {
                    user_id = TLRPC.TL_inputUserSelf()
                    title = name
                    short_name = short
                    masks = set.set.masks
                    emojis = set.set.emojis
                    set.documents.take(if (emojis) 200 else 120).forEach { document ->
                        stickers.add(TLRPC.TL_inputStickerSetItem().apply {
                            this.document = TLRPC.TL_inputDocument().apply { id = document.id; access_hash = document.access_hash; file_reference = document.file_reference ?: ByteArray(0) }
                            emoji = words[document.id] ?: MessageObject.findAnimatedEmojiEmoticon(document) ?: "🙂"
                        })
                    }
                }
            } as? TLRPC.TL_messages_stickerSet
            null
        }
    }
}
