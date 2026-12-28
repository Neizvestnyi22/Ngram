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
import org.ngram.admin.TermSheet
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.NotificationsController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_keyboard
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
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

    /** Joins without being asked each time; off until the user wants it. */
    var auto: Boolean
        get() = ExtraConfig.flag("sponsors_auto", false)
        set(value) = ExtraConfig.put("sponsors_auto", value)

    var press: Boolean
        get() = ExtraConfig.flag("sponsors_press", true)
        set(value) = ExtraConfig.put("sponsors_press", value)

    var quiet: Boolean
        get() = ExtraConfig.flag("sponsors_quiet", true)
        set(value) = ExtraConfig.put("sponsors_quiet", value)


    /** After so many seconds the channels are left, 0 is never. */
    var stay: Int
        get() = ExtraConfig.int("sponsors_stay", 86400)
        set(value) = ExtraConfig.put("sponsors_stay", value)

    private val CHECK = Regex("(?iu)провер|перевір|праверы|check|verif|vérif|überpr|prüf|sprawd|kontrol|готово|подписал|підписав|joined|done|subscribed|продолж|continue|✅|☑|🔄|检查|確認|확인|تحقق|تحقّق")
    private val ASKS = Regex("(?iu)подпи[шс]|підпи[шс]|падпі[шс]|вступ|subscri|\\bjoin|suscri|abonn|abonnier|iscriv|inscrev|subskry|订阅|加入|登録|구독|اشترك")
    private const val ONCE = 12

    private fun check(message: MessageObject): TL_keyboard.KeyboardInlineButton? = (message.messageOwner.reply_markup as? TLRPC.TL_replyInlineMarkup)?.rows.orEmpty()
        .flatMap { it.buttons }.firstOrNull { (it.type as? TL_keyboard.TL_inlineButtonTypeCallback)?.requires_password == false && CHECK.containsMatchIn(it.text.orEmpty()) }

    /** Links to channels alone are not a demand: there must be words about it or a button to check it. */
    fun asks(words: String, checked: Boolean) = checked || ASKS.containsMatchIn(words)

    private val seen = HashMap<Long, Long>()

    /** The open chat with a bot got a message or a message in it changed. */
    @JvmStatic
    fun came(chat: ChatActivity, dialog: Long, messages: List<MessageObject>?) {
        if (dialog <= 0 || dialog != chat.dialogId || messages.isNullOrEmpty() || !auto) return
        val message = messages.lastOrNull { !it.isOut && on(it) } ?: return
        val button = check(message)
        if (!asks(message.messageOwner.message.orEmpty(), button != null)) return
        // a bot that is never content must not make a circle out of it
        val now = System.currentTimeMillis()
        if (now - (seen[dialog] ?: 0) < 60_000) return
        seen[dialog] = now
        with(ServerWork) {
            chat.quietly {
                val done = join(this, ways(message).take(ONCE), quiet)
                AndroidUtilities.runOnUIThread {
                    if (done.fresh == 0 || chat.parentActivity == null) return@runOnUIThread
                    if (press && button != null && done.all == done.well) chat.sendMessagesHelper.sendCallback(true, message, button, chat)
                    BulletinFactory.of(chat).createSimpleBulletin(R.raw.chats_infotip, told(done)).show()
                }
            }
        }
    }

    class Done(val all: Int, val well: Int, val fresh: Int)

    fun told(done: Done): String = formatString(R.string.NgramSponsorsDone, done.well, done.all) +
        if (stay > 0 && done.fresh > 0) "\n" + formatString(R.string.NgramLaterLeaves, org.ngram.admin.TermSheet.moment(System.currentTimeMillis() / 1000 + stay)) else ""

    /** Joins them one after another. Those where the user has already been are never left later. */
    fun join(work: ServerWork, all: List<Way>, quiet: Boolean): Done = work.run {
        val controller = MessagesController.getInstance(account)
        var well = 0
        var fresh = 0
        for ((i, way) in all.withIndex()) {
            say("${i + 1} / ${all.size}: ${way.words}")
            try {
                val answer = if (way.hash.isNotEmpty()) ask { TLRPC.TL_messages_importChatInvite().apply { hash = way.hash } } else {
                    val found = ask { TLRPC.TL_contacts_resolveUsername().apply { username = way.name } } as? TLRPC.TL_contacts_resolvedPeer
                    val channel = found?.chats?.firstOrNull()
                    if (channel == null) { well++; continue }
                    AndroidUtilities.runOnUIThread { controller.putChats(found.chats, false) }
                    if (!ChatObject.isNotInChat(channel)) { well++; continue }
                    ask { TLRPC.TL_channels_joinChannel().apply { this.channel = MessagesController.getInputChannel(channel) } }
                }
                val updates = answer as? TLRPC.Updates ?: (answer as? TLRPC.TL_chatInviteJoinResultOk)?.updates
                if (updates != null) {
                    controller.processUpdates(updates, false)
                    updates.chats.firstOrNull()?.let { came ->
                        fresh++
                        val dialog = -came.id
                        keep(account, joined(account) + dialog)
                        AndroidUtilities.runOnUIThread({
                            if (quiet) {
                                NotificationsController.getInstance(account).muteUntil(dialog, 0, Int.MAX_VALUE)
                                controller.addDialogToFolder(arrayListOf(dialog), 1, 0, null, 0)
                            }
                            if (stay > 0) Later.add(Later.Job(Later.Kind.SPONSOR, UserConfig.getInstance(account).getClientUserId(), dialog, emptyList(), System.currentTimeMillis() / 1000 + stay))
                        }, 800)
                    }
                }
                well++
            } catch (e: org.ngram.admin.Vault.Refused) {
                // one closed door does not stop the rest; whoever is there already is told so in this way too
                if (e.message?.contains("ALREADY_PARTICIPANT") == true) well++ else org.telegram.messenger.FileLog.e(e)
            }
            if (i < all.lastIndex) rest(2500)
        }
        Done(all.size, well, fresh)
    }

    fun keep(account: Int, all: List<Long>) = ExtraConfig.put(key(account), JSONArray(all.distinct()).toString())
}

class SponsorsActivity(private val message: MessageObject?) : BasePreferencesActivity() {
    private val ways = message?.let(Sponsors::ways).orEmpty()
    private val chosen = HashSet(ways)

    override fun getTitle(): String = getString(R.string.FtSponsors)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        if (ways.isNotEmpty()) {
            items.add(UItem.asHeader(getString(R.string.NgramSponsorsHere)))
            ways.forEachIndexed { i, way -> items.add(uCheck(WAY + i, way.words.ifEmpty { way.name }, way in chosen, if (way.name.isEmpty()) getString(R.string.NgramSponsorsPrivate) else "@" + way.name, searchable = false)) }
            items.add(uCheck(QUIET, getString(R.string.NgramSponsorsQuiet), Sponsors.quiet, searchable = false))
            if (chosen.isNotEmpty()) items.add(UItem.asButton(JOIN, R.drawable.msg_addcontact, formatString(R.string.NgramSponsorsJoin, chosen.size)).accent())
            items.add(UItem.asShadow(getString(R.string.NgramSponsorsInfo)))
        }
        items.add(UItem.asHeader(getString(R.string.NgramSponsorsSelf)))
        items.add(uCheck(AUTO, getString(R.string.NgramSponsorsAuto), Sponsors.auto))
        if (Sponsors.auto) items.add(uCheck(PRESS, getString(R.string.NgramSponsorsPress), Sponsors.press))
        if (ways.isEmpty()) items.add(uCheck(QUIET, getString(R.string.NgramSponsorsQuiet), Sponsors.quiet))
        items.add(UItem.asButton(STAY, R.drawable.msg_leave, getString(R.string.NgramSponsorsAfter), if (Sponsors.stay == 0) getString(R.string.NgramSponsorsStay) else LocaleController.formatTTLString(Sponsors.stay)))
        items.add(UItem.asShadow(getString(R.string.NgramSponsorsSelfInfo)))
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
            item.id == QUIET -> toggleBooleanSettingAndRefresh(item) { Sponsors.quiet = it }
            item.id == PRESS -> toggleBooleanSettingAndRefresh(item) { Sponsors.press = it }
            item.id == AUTO -> if (Sponsors.auto) auto(false) else sure(getString(R.string.NgramSponsorsAuto), getString(R.string.NgramSponsorsAutoSure), getString(R.string.NgramSponsorsAutoYes)) { auto(true) }
            item.id == STAY -> TermSheet(context, resourceProvider, getString(R.string.NgramSponsorsAfter), getString(R.string.NgramSponsorsStay), Sponsors.stay.toLong(), { System.currentTimeMillis() / 1000 }) {
                Sponsors.stay = it.toInt()
                listView?.adapter?.update(true)
            }.show()
            item.id == JOIN -> join()
            item.id == LEAVE -> sure(getString(R.string.FtSponsors), getString(R.string.NgramSponsorsSure), getString(R.string.NgramSponsorsLeave)) { leave() }
            item.id >= CHAT -> joined().getOrNull(item.id - CHAT)?.let { presentFragment(org.telegram.ui.ProfileActivity.of(it)) }
            item.id >= WAY -> ways.getOrNull(item.id - WAY)?.let { way ->
                if (!chosen.remove(way)) chosen.add(way)
                listView?.adapter?.update(true)
            }
        }
    }

    private fun auto(on: Boolean) {
        Sponsors.auto = on
        listView?.adapter?.update(true)
    }

    private fun join() {
        val all = ways.filter { it in chosen }
        ServerWork.start(this, getString(R.string.FtSponsors), { listView?.adapter?.update(true) }) { Sponsors.told(Sponsors.join(this, all, Sponsors.quiet)) }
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
            AndroidUtilities.runOnUIThread { Later.all().filter { it.kind == Later.Kind.SPONSOR && it.dialog in all }.forEach(Later::drop) }
            getString(R.string.NgramSponsorsLeft)
        }
    }

    private companion object {
        const val QUIET = 1
        const val JOIN = 2
        const val LEAVE = 3
        const val AUTO = 4
        const val PRESS = 5
        const val STAY = 6
        const val WAY = 10
        const val CHAT = 1000
    }
}
