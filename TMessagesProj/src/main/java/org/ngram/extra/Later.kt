/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.json.JSONArray
import org.json.JSONObject
import org.ngram.admin.TermSheet
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ChatObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MediaDataController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.SendMessagesHelper
import org.telegram.messenger.UserConfig
import org.telegram.messenger.support.LongSparseIntArray
import org.telegram.tgnet.SerializedData
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.Components.BulletinFactory
import java.util.ArrayList

/**
 * What the user has put off: to leave a chat, to delete a message, to send a text once the other person has read the last one.
 * Kept on the phone and done while Ngram runs; what fell due meanwhile is done at the next start.
 */
object Later : NotificationCenter.NotificationCenterDelegate {
    enum class Kind(val title: Int, val icon: Int, val feature: Feature) {
        LEAVE(R.string.NgramLaterLeave, R.drawable.msg_leave, Feature.LEAVE_LATER),
        DELETE(R.string.NgramLaterDelete, R.drawable.msg_delete_auto, Feature.DELETE_LATER),
        READ(R.string.NgramLaterRead, R.drawable.msg_markread, Feature.SEND_WHEN_READ),
        SPONSOR(R.string.NgramSponsorsLeave1, R.drawable.msg_channel, Feature.SPONSORS),
        GIFT(R.string.FtGiftLater, R.drawable.msg_gift_premium, Feature.GIFT_LATER),
    }

    /** [owner] is the user id of the account, for the number of an account changes hands. [at] is in seconds, 0 when a reading is waited for. */
    class Job(val kind: Kind, val owner: Long, val dialog: Long, val messages: List<Int>, val at: Long, val text: String = "", val style: String = "", val gift: GiftLater.Gift? = null)

    private var kept: ArrayList<Job>? = null
    private val listening = HashSet<Int>()

    fun all(): List<Job> = load()

    private fun load(): ArrayList<Job> = kept ?: ArrayList<Job>().also { list ->
        kept = list
        try {
            val saved = JSONArray(ExtraConfig.text("later", "[]"))
            for (i in 0 until saved.length()) saved.getJSONObject(i).run {
                val ids = getJSONArray("m")
                list.add(Job(Kind.valueOf(getString("k")), getLong("o"), getLong("d"), List(ids.length()) { ids.getInt(it) }, getLong("t"), optString("x"), optString("s"), optJSONObject("g")?.let(GiftLater.Gift::read)))
            }
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }

    private fun written(): String {
        val list = JSONArray()
        for (job in load()) list.put(JSONObject().put("k", job.kind.name).put("o", job.owner).put("d", job.dialog).put("m", JSONArray(job.messages)).put("t", job.at).put("x", job.text).put("s", job.style))
        return list.toString()
    }

    /** The open list of the postponed, to draw itself anew. */
    var shown: (() -> Unit)? = null

    fun save() {
        ExtraConfig.put("later", written())
        shown?.invoke()
    }

    /** For what must be on the disk before the next step. */
    fun saveNow() = ExtraConfig.putNow("later", written())

    fun replace(old: Job, new: Job) {
        load().remove(old)
        load().add(new)
        save()
    }

    fun drop(job: Job) {
        if (load().remove(job)) save()
    }

    fun add(job: Job) {
        load().add(job)
        save()
        start()
    }

    private fun account(owner: Long) = (0 until UserConfig.MAX_ACCOUNT_COUNT).firstOrNull { UserConfig.getInstance(it).run { isClientActivated && getClientUserId() == owner } }

    private val tick = Runnable { start() }

    /** Does what is due and sets the clock for the next one. Called whenever Ngram comes to the front. */
    @JvmStatic
    fun start() {
        val now = System.currentTimeMillis() / 1000
        AndroidUtilities.cancelRunOnUIThread(tick)
        GiftLater.watch(now)
        for (job in load().toList()) {
            val account = account(job.owner) ?: continue
            if (!Features.on(job.kind.feature)) continue
            if (job.kind == Kind.GIFT) GiftLater.due(account, job, now)
            else if (job.kind == Kind.READ) {
                if (listening.add(account)) NotificationCenter.getInstance(account).addObserver(this, NotificationCenter.messagesRead)
                if (read(account, job)) carryOut(account, job)
            } else if (job.at <= now) carryOut(account, job)
        }
        val mine = load().filter { account(it.owner) != null && Features.on(it.kind.feature) }
        val next = listOfNotNull(mine.filter { it.gift == null && it.at > now }.minOfOrNull { it.at }, GiftLater.next(mine, now)).minOrNull()
        LaterAlarm.set(next)
        if (next == null) return
        AndroidUtilities.runOnUIThread(tick, ((next - now) * 1000 + 300).coerceAtMost(3_600_000))
    }

    private fun read(account: Int, job: Job) = (MessagesController.getInstance(account).dialogs_read_outbox_max[job.dialog] ?: 0) >= (job.messages.firstOrNull() ?: 0)

    override fun didReceivedNotification(id: Int, account: Int, vararg args: Any?) {
        val seen = args.getOrNull(1) as? LongSparseIntArray ?: return
        val owner = UserConfig.getInstance(account).getClientUserId()
        for (job in load().toList()) if (job.kind == Kind.READ && job.owner == owner && seen.get(job.dialog, 0) >= (job.messages.firstOrNull() ?: 0) && Features.on(job.kind.feature)) carryOut(account, job)
    }

    fun carryOut(account: Int, job: Job) {
        if (job.kind == Kind.GIFT) return GiftLater.give(account, job, true)
        drop(job)
        val controller = MessagesController.getInstance(account)
        when (job.kind) {
            Kind.LEAVE, Kind.SPONSOR -> {
                if (job.kind == Kind.SPONSOR) Sponsors.keep(account, Sponsors.joined(account) - job.dialog)
                val chat = controller.getChat(-job.dialog)
                if (chat == null || !ChatObject.isNotInChat(chat)) controller.deleteParticipantFromChat(-job.dialog, UserConfig.getInstance(account).currentUser)
            }
            Kind.DELETE -> controller.deleteMessages(ArrayList(job.messages), null, null, job.dialog, 0, true, 0)
            Kind.READ -> SendMessagesHelper.getInstance(account).sendMessage(
                SendMessagesHelper.SendMessageParams.of(job.text, job.dialog, null, null, null, true, style(job.style), null, null, true, 0, 0, null, false)
            )
            Kind.GIFT -> {}
        }
    }

    // ---- leaving ----

    fun mayLeave(chat: TLRPC.Chat?) = chat != null && Features.on(Feature.LEAVE_LATER) && !chat.creator && !ChatObject.isNotInChat(chat) && !ChatObject.isMonoForum(chat)

    fun leaving(account: Int, dialog: Long): Job? = UserConfig.getInstance(account).getClientUserId().let { owner -> load().firstOrNull { it.kind == Kind.LEAVE && it.owner == owner && it.dialog == dialog } }

    fun askLeave(fragment: BaseFragment, dialog: Long) {
        val old = leaving(fragment.currentAccount, dialog)
        val now = System.currentTimeMillis() / 1000
        TermSheet(fragment.parentActivity ?: return, fragment.resourceProvider, getString(R.string.NgramLaterLeave), getString(R.string.NgramLaterNever), ((old?.at ?: (now + 86400)) - now).coerceAtLeast(60), { System.currentTimeMillis() / 1000 }) { seconds ->
            old?.let(::drop)
            if (seconds > 0) {
                val at = System.currentTimeMillis() / 1000 + seconds
                add(Job(Kind.LEAVE, UserConfig.getInstance(fragment.currentAccount).getClientUserId(), dialog, emptyList(), at))
                told(fragment, R.raw.chats_infotip, formatString(R.string.NgramLaterLeaves, TermSheet.moment(at)))
            }
        }.show()
    }

    // ---- deleting ----

    @JvmStatic
    fun mayDelete(message: MessageObject?, chat: TLRPC.Chat?) = message != null && message.id > 0 && !message.scheduled && Features.on(Feature.DELETE_LATER) && message.isOutOwner && message.canDeleteMessage(false, chat)

    @JvmStatic
    fun askDelete(fragment: BaseFragment, message: MessageObject, group: MessageObject.GroupedMessages?) {
        val ids = group?.messages?.map { it.id } ?: listOf(message.id)
        val owner = UserConfig.getInstance(fragment.currentAccount).getClientUserId()
        val old = load().firstOrNull { it.kind == Kind.DELETE && it.owner == owner && it.dialog == message.dialogId && message.id in it.messages }
        val now = System.currentTimeMillis() / 1000
        TermSheet(fragment.parentActivity ?: return, fragment.resourceProvider, getString(R.string.NgramLaterDelete), getString(R.string.NgramLaterNever), old?.let { (it.at - now).coerceAtLeast(0) } ?: 3600, { System.currentTimeMillis() / 1000 }) { seconds ->
            old?.let(::drop)
            if (seconds > 0) {
                val at = System.currentTimeMillis() / 1000 + seconds
                add(Job(Kind.DELETE, owner, message.dialogId, ids, at, message.messageText?.toString().orEmpty().take(80)))
                told(fragment, R.raw.ic_delete, formatString(R.string.NgramLaterDeletes, TermSheet.moment(at)))
            }
        }.show()
    }

    // ---- sending when read ----

    /** Only where there is something of ours that is still unread: otherwise there is nothing to wait for. */
    @JvmStatic
    fun maySend(account: Int, dialog: Long): Boolean = Features.on(Feature.SEND_WHEN_READ) && unread(account, dialog) != 0

    private fun unread(account: Int, dialog: Long): Int {
        val controller = MessagesController.getInstance(account)
        val user = controller.getUser(dialog) ?: return 0
        if (user.self || user.bot || controller.getSendPaidMessagesStars(dialog) > 0) return 0
        val last = controller.dialogMessage.get(dialog)?.firstOrNull { it.isOut && it.id > 0 } ?: return 0
        return if (last.id > (controller.dialogs_read_outbox_max[dialog] ?: 0)) last.id else 0
    }

    @JvmStatic
    fun send(fragment: BaseFragment, dialog: Long, text: CharSequence): Boolean {
        val last = unread(fragment.currentAccount, dialog)
        val words = arrayOf<CharSequence>(text)
        val entities = MediaDataController.getInstance(fragment.currentAccount).getEntities(words, true)
        val plain = words[0].toString().trim()
        if (last == 0 || plain.isEmpty()) return false
        add(Job(Kind.READ, UserConfig.getInstance(fragment.currentAccount).getClientUserId(), dialog, listOf(last), 0, words[0].toString(), style(entities)))
        told(fragment, R.raw.chats_infotip, getString(R.string.NgramLaterReads))
        return true
    }

    fun style(entities: ArrayList<TLRPC.MessageEntity>?): String {
        if (entities.isNullOrEmpty()) return ""
        val out = SerializedData()
        out.writeInt32(entities.size)
        for (entity in entities) entity.serializeToStream(out)
        return org.telegram.messenger.Utilities.bytesToHex(out.toByteArray())
    }

    fun style(saved: String): ArrayList<TLRPC.MessageEntity>? {
        if (saved.isEmpty()) return null
        val from = SerializedData(org.telegram.messenger.Utilities.hexToBytes(saved))
        return ArrayList((0 until from.readInt32(false)).mapNotNull { TLRPC.MessageEntity.TLdeserialize(from, from.readInt32(false), false) })
    }

    private fun told(fragment: BaseFragment, picture: Int, text: String) = BulletinFactory.of(fragment)
        .createSimpleBulletin(picture, text, getString(R.string.NgramLaterOpen)) { fragment.presentFragment(LaterActivity()) }.show()
}
