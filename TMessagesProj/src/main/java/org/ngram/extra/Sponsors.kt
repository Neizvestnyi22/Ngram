/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.json.JSONArray
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.sure
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ChatObject
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.NotificationsController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_keyboard
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** A bot lets one in only after joining its channels. They are joined together, stand quietly in the archive and are left with one button. */
object Sponsors {
    private val LINK = Regex("(?i)(?:https?://)?(?:t\\.me|telegram\\.me)/(?:(\\+|joinchat/)([\\w-]{8,})|([a-z]\\w{3,31})(?:[/?].*)?$)|tg://(?:resolve\\?domain=([a-z]\\w{3,31})|join\\?invite=([\\w-]{8,}))")

    class Way(val name: String, val hash: String, val words: String)

    fun way(url: String, words: String): Way? {
        val m = LINK.find(url) ?: return null
        val hash = m.groupValues[2] + m.groupValues[5]
        return Way(m.groupValues[3] + m.groupValues[4], hash, words).takeIf { hash.isNotEmpty() || it.name.lowercase() !in listOf("share", "iv", "addstickers", "addemoji", "proxy", "socks") }
    }

    /** The channels that the buttons of a bot lead to. */
    fun ways(message: MessageObject): List<Way> = (message.messageOwner.reply_markup as? TLRPC.TL_replyInlineMarkup)?.rows.orEmpty().flatMap { it.buttons }
        .mapNotNull { button -> (button.type as? TL_keyboard.TL_inlineButtonTypeUrl)?.let { way(it.url.orEmpty(), button.text.orEmpty()) } }.distinctBy { it.name.lowercase() + it.hash }

    @JvmStatic
    fun on(message: MessageObject?): Boolean {
        if (message == null || message.id <= 0 || message.dialogId <= 0 || !Features.on(Feature.SPONSORS)) return false
        return MessagesController.getInstance(message.currentAccount).getUser(message.dialogId)?.bot == true && ways(message).isNotEmpty()
    }

    private fun key(account: Int) = "sponsors_" + UserConfig.getInstance(account).getClientUserId()

    fun joined(account: Int): List<Long> = try {
        JSONArray(ExtraConfig.text(key(account), "[]")).let { list -> List(list.length()) { list.getLong(it) } }
    } catch (e: org.json.JSONException) {
        emptyList()
    }

    fun keep(account: Int, all: List<Long>) = ExtraConfig.put(key(account), JSONArray(all.distinct()).toString())
}

class SponsorsActivity(private val message: MessageObject?) : BasePreferencesActivity() {
    private val ways = message?.let(Sponsors::ways).orEmpty()
    private val chosen = HashSet(ways)
    private var quiet = true

    override fun getTitle(): String = getString(R.string.FtSponsors)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        if (ways.isNotEmpty()) {
            items.add(UItem.asHeader(getString(R.string.NgramSponsorsHere)))
            ways.forEachIndexed { i, way -> items.add(uCheck(WAY + i, way.words.ifEmpty { way.name }, way in chosen, if (way.name.isEmpty()) getString(R.string.NgramSponsorsPrivate) else "@" + way.name, searchable = false)) }
            items.add(uCheck(QUIET, getString(R.string.NgramSponsorsQuiet), quiet, searchable = false))
            if (chosen.isNotEmpty()) items.add(UItem.asButton(JOIN, R.drawable.msg_addcontact, formatString(R.string.NgramSponsorsJoin, chosen.size)).accent())
            items.add(UItem.asShadow(getString(R.string.NgramSponsorsInfo)))
        }
        val joined = joined()
        if (joined.isNotEmpty()) {
            items.add(UItem.asHeader(getString(R.string.NgramSponsorsJoined)))
            joined.forEachIndexed { i, id -> items.add(UItem.asFilterChat(true, id).apply { this.id = CHAT + i }) }
            items.add(UItem.asButton(LEAVE, R.drawable.msg_leave, getString(R.string.NgramSponsorsLeave)).red())
        }
        items.add(UItem.asShadow(if (ways.isEmpty() && joined.isEmpty()) getString(R.string.NgramSponsorsNone) else null))
    }

    private fun joined() = Sponsors.joined(currentAccount).filter { id -> messagesController.getChat(-id)?.let { !ChatObject.isNotInChat(it) } == true }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when {
            item.id == QUIET -> toggleBooleanSettingAndRefresh(item) { quiet = it }
            item.id == JOIN -> join()
            item.id == LEAVE -> sure(getString(R.string.FtSponsors), getString(R.string.NgramSponsorsSure), getString(R.string.NgramSponsorsLeave)) { leave() }
            item.id >= CHAT -> joined().getOrNull(item.id - CHAT)?.let { presentFragment(org.telegram.ui.ProfileActivity.of(it)) }
            item.id >= WAY -> ways.getOrNull(item.id - WAY)?.let { way ->
                if (!chosen.remove(way)) chosen.add(way)
                listView?.adapter?.update(true)
            }
        }
    }

    private fun join() {
        val all = ways.filter { it in chosen }
        ServerWork.start(this, getString(R.string.FtSponsors), { listView?.adapter?.update(true) }) {
            var done = 0
            for ((i, way) in all.withIndex()) {
                say("${i + 1} / ${all.size}: ${way.words}")
                try {
                    val answer = if (way.hash.isNotEmpty()) ask { TLRPC.TL_messages_importChatInvite().apply { hash = way.hash } } else {
                        val found = ask { TLRPC.TL_contacts_resolveUsername().apply { username = way.name } } as? TLRPC.TL_contacts_resolvedPeer
                        val channel = found?.chats?.firstOrNull() ?: continue
                        AndroidUtilities.runOnUIThread { messagesController.putChats(found.chats, false) }
                        if (!ChatObject.isNotInChat(channel)) { done++; continue }
                        Sponsors.keep(account, Sponsors.joined(account) - (-channel.id))
                        ask { TLRPC.TL_channels_joinChannel().apply { this.channel = MessagesController.getInputChannel(channel) } }
                    }
                    val updates = answer as? TLRPC.Updates ?: (answer as? TLRPC.TL_chatInviteJoinResultOk)?.updates
                    if (updates != null) {
                        messagesController.processUpdates(updates, false)
                        updates.chats.firstOrNull()?.let { came ->
                            Sponsors.keep(account, Sponsors.joined(account) + -came.id)
                            if (quiet) AndroidUtilities.runOnUIThread({
                                NotificationsController.getInstance(account).muteUntil(-came.id, 0, Int.MAX_VALUE)
                                messagesController.addDialogToFolder(arrayListOf(-came.id), 1, 0, null, 0)
                            }, 800)
                        }
                    }
                    done++
                } catch (e: org.ngram.admin.Vault.Refused) {
                    // one closed door does not stop the rest
                    org.telegram.messenger.FileLog.e(e)
                }
                rest(2500)
            }
            formatString(R.string.NgramSponsorsDone, done, all.size)
        }
    }

    private fun leave() {
        val all = joined()
        ServerWork.start(this, getString(R.string.FtSponsors), { listView?.adapter?.update(true) }) {
            for ((i, id) in all.withIndex()) {
                say("${i + 1} / ${all.size}")
                AndroidUtilities.runOnUIThread { messagesController.deleteParticipantFromChat(-id, messagesController.getUser(userConfig.getClientUserId()), null, false, false) }
                rest(1200)
            }
            Sponsors.keep(account, emptyList())
            getString(R.string.NgramSponsorsLeft)
        }
    }

    private companion object {
        const val QUIET = 1
        const val JOIN = 2
        const val LEAVE = 3
        const val WAY = 10
        const val CHAT = 1000
    }
}
