/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONObject
import org.ngram.admin.TermSheet
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.DialogObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.MessagesStorage
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.messenger.Utilities
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_stars
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AlertsCreator
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.LaunchActivity
import org.telegram.ui.Stars.StarsController

/**
 * A gift bought at a chosen time. The user agrees to the gift and to its price beforehand; at the time Ngram looks again whether
 * the gift is still there and costs no more, and pays only then. Whatever does not fit stops the purchase and is told.
 *
 * It never pays twice: that a payment is on its way is written down before it leaves, and one whose end is unknown is not repeated.
 */
object GiftLater {
    enum class State(val text: Int, val stopped: Boolean = true) {
        WAITS(0, false),
        PAYING(R.string.NgramGiftPaying, false),
        GONE(R.string.NgramGiftGone),
        DEARER(R.string.NgramGiftDearer),
        POOR(R.string.NgramGiftPoor),
        LATE(R.string.NgramGiftLate),
        UNSURE(R.string.NgramGiftUnsure),
        REFUSED(R.string.NgramGiftRefused),
    }

    /** [price] is what the user has agreed to, in stars, with the upgrade and the message. [now] is what is asked after a rise. */
    class Gift(val id: Long, val name: String, val price: Long, val hidden: Boolean, val upgrade: Boolean) {
        var state = State.WAITS
        var now = 0L
        var why = ""
        var told = true
        var few = false

        fun save(): JSONObject = JSONObject().put("i", id).put("n", name).put("p", price).put("h", hidden).put("u", upgrade)
            .put("s", state.name).put("w", now).put("y", why).put("t", told).put("f", few)

        companion object {
            fun read(from: JSONObject) = Gift(from.getLong("i"), from.getString("n"), from.getLong("p"), from.optBoolean("h"), from.optBoolean("u")).apply {
                state = State.valueOf(from.getString("s"))
                now = from.optLong("w")
                why = from.optString("y")
                told = from.optBoolean("t", true)
                few = from.optBoolean("f")
                // Ngram was closed while the payment was on its way
                if (state == State.PAYING) stop(State.UNSURE)
            }
        }

        fun stop(state: State, why: String = "") {
            this.state = state
            this.why = why
            told = false
        }
    }

    private const val CHANNEL = "ngram_gifts"
    private const val DAY = 86400L
    private const val LOOK = 6 * 3600L
    private val busy = HashSet<Later.Job>()
    private val looked = HashMap<Int, Long>()

    private fun seconds() = System.currentTimeMillis() / 1000

    fun words(job: Later.Job): String {
        val gift = job.gift ?: return ""
        return when (gift.state) {
            State.WAITS -> TermSheet.moment(job.at)
            State.DEARER -> formatString(R.string.NgramGiftDearer, gift.now, gift.price)
            State.REFUSED -> listOf(getString(R.string.NgramGiftRefused), gift.why).filter { it.isNotEmpty() }.joinToString(": ")
            else -> getString(gift.state.text)
        }
    }

    // ---- planning ----

    @JvmStatic
    fun may(gift: TL_stars.StarGift?) = gift is TL_stars.TL_starGift && Features.on(Feature.GIFT_LATER) && !gift.auction && !gone(gift)

    private fun gone(gift: TL_stars.StarGift) = gift.sold_out || gift.limited && gift.availability_remains <= 0

    @JvmStatic
    fun ask(context: Context, account: Int, gift: TL_stars.StarGift, dialog: Long, hidden: Boolean, upgrade: Boolean, message: TLRPC.TL_textWithEntities?, resources: Theme.ResourcesProvider?, done: Runnable) {
        val text = message?.text.orEmpty()
        val price = gift.stars + (if (upgrade) gift.upgrade_stars else 0) + (if (text.isEmpty()) 0 else MessagesController.getInstance(account).getSendPaidMessagesStars(dialog))
        val name = gift.title?.takeIf { it.isNotBlank() } ?: MessageObject.findAnimatedEmojiEmoticon(gift.sticker, "🎁")
        AlertsCreator.createScheduleDatePickerDialog(context, getString(R.string.NgramGiftWhen), 0L, -1L, true, { _, at, _ ->
            val balance = StarsController.getInstance(account).run { if (balanceAvailable()) balance.amount else -1 }
            val lines = listOfNotNull(
                formatString(R.string.NgramGiftAgree, name, DialogObject.getName(account, dialog), TermSheet.moment(at.toLong()), price),
                formatString(R.string.NgramGiftAgreeLimited, gift.availability_remains).takeIf { gift.limited },
                formatString(R.string.NgramGiftAgreePoor, balance).takeIf { balance in 0 until price },
                getString(R.string.NgramGiftAgreeOn),
            )
            AlertDialog.Builder(context, resources).setTitle(getString(R.string.FtGiftLater)).setMessage(lines.joinToString("\n\n"))
                .setNegativeButton(getString(R.string.Cancel), null)
                .setPositiveButton(getString(R.string.NgramGiftPlan)) { _, _ ->
                    Later.add(Later.Job(Later.Kind.GIFT, UserConfig.getInstance(account).getClientUserId(), dialog, emptyList(), at.toLong(), text, Later.style(message?.entities), Gift(gift.id, name, price, hidden, upgrade)))
                    done.run()
                    AndroidUtilities.runOnUIThread({ say(formatString(R.string.NgramGiftPlanned, TermSheet.moment(at.toLong()))) }, 300)
                }.show()
        }, null)?.show()
    }

    // ---- the time has come ----

    /** Called with every look at the postponed: starts what is due, warns of what has changed. */
    fun due(account: Int, job: Later.Job, now: Long) {
        val gift = job.gift ?: return
        if (gift.state.stopped && !gift.told) tell(account, job)
        if (gift.state != State.WAITS) return
        if (job.at <= now) give(account, job, false)
        else if (now - (looked[account] ?: 0) > 3600) {
            looked[account] = now
            look(account)
        }
    }

    /** The next moment something has to be done for the gifts, also when Ngram is closed. */
    fun next(jobs: List<Later.Job>, now: Long): Long? = jobs.filter { it.gift?.state == State.WAITS }.minOfOrNull { it.at }?.let { minOf(maxOf(it, now + 60), now + LOOK) } ?: (now + LOOK).takeIf { Features.on(Feature.GIFT_WATCH) }

    private fun look(account: Int) = list(account) { all ->
        if (all == null) return@list
        val owner = UserConfig.getInstance(account).getClientUserId()
        for (job in Later.all().toList()) {
            val gift = job.gift ?: continue
            if (job.owner != owner || gift.state != State.WAITS || job in busy) continue
            val found = all.firstOrNull { it.id == gift.id }
            if (found == null || gone(found)) stop(account, job, State.GONE)
            else if (found.limited && !gift.few && found.availability_remains * 20L <= found.availability_total) {
                gift.few = true
                Later.save()
                notice(account, job, formatString(R.string.NgramGiftFew, gift.name, found.availability_remains))
            }
        }
    }

    private fun list(account: Int, done: (List<TL_stars.StarGift>?) -> Unit) {
        ConnectionsManager.getInstance(account).sendRequest(TL_stars.getStarGifts()) { answer, _ ->
            AndroidUtilities.runOnUIThread { done((answer as? TL_stars.TL_starGifts)?.gifts) }
        }
    }

    /** [byHand]: the user has just pressed the button, so being late does not matter. */
    fun give(account: Int, job: Later.Job, byHand: Boolean) {
        val gift = job.gift ?: return
        if (gift.state == State.PAYING || gift.state == State.UNSURE || !busy.add(job)) return
        if (!byHand && seconds() - job.at > DAY) return stop(account, job, State.LATE)
        MessagesStorage.getInstance(account).storageQueue.postRunnable {
            val controller = MessagesController.getInstance(account)
            val storage = MessagesStorage.getInstance(account)
            val user = if (job.dialog > 0) controller.getUser(job.dialog) ?: storage.getUserSync(job.dialog) else null
            val chat = if (job.dialog < 0) controller.getChat(-job.dialog) ?: storage.getChatSync(-job.dialog) else null
            AndroidUtilities.runOnUIThread {
                user?.let { controller.putUser(it, true) }
                chat?.let { controller.putChat(it, true) }
                if (user == null && chat == null) stop(account, job, State.REFUSED) else check(account, job)
            }
        }
    }

    private fun check(account: Int, job: Later.Job) = list(account) { all ->
        val gift = job.gift!!
        val found = all?.firstOrNull { it.id == gift.id }
        when {
            all == null -> again(job)
            found == null || gone(found) -> stop(account, job, State.GONE)
            found.limited_per_user && found.per_user_remains <= 0 -> stop(account, job, State.REFUSED, getString(R.string.NgramGiftEnough))
            else -> form(account, job)
        }
    }

    private fun invoice(account: Int, job: Later.Job) = TLRPC.TL_inputInvoiceStarGift().apply {
        val gift = job.gift!!
        hide_name = gift.hidden
        include_upgrade = gift.upgrade
        gift_id = gift.id
        peer = MessagesController.getInstance(account).getInputPeer(job.dialog)
        if (job.text.isNotEmpty()) {
            flags = flags or 2
            message = TLRPC.TL_textWithEntities().apply { text = job.text; entities = Later.style(job.style) ?: ArrayList() }
        }
    }

    private fun form(account: Int, job: Later.Job) {
        val gift = job.gift!!
        val what = invoice(account, job)
        ConnectionsManager.getInstance(account).sendRequest(TLRPC.TL_payments_getPaymentForm().apply { invoice = what }) { answer, error ->
            AndroidUtilities.runOnUIThread {
                val form = answer as? TLRPC.TL_payments_paymentFormStarGift
                val price = form?.invoice?.prices?.sumOf { it.amount } ?: 0
                when {
                    form == null -> if (passing(error)) again(job) else refused(account, job, error)
                    price > gift.price -> { gift.now = price; stop(account, job, State.DEARER) }
                    // it was taken off the list while the answers were on their way
                    job !in Later.all() -> busy.remove(job)
                    else -> pay(account, job, form.form_id, what)
                }
            }
        }
    }

    private fun pay(account: Int, job: Later.Job, id: Long, what: TLRPC.InputInvoice) {
        val gift = job.gift!!
        gift.state = State.PAYING
        if (!Later.saveNow()) return stop(account, job, State.REFUSED)
        ConnectionsManager.getInstance(account).sendRequest(TL_stars.TL_payments_sendStarsForm().apply { form_id = id; invoice = what }) { answer, error ->
            if (answer is TLRPC.TL_payments_paymentResult) MessagesController.getInstance(account).run { Utilities.stageQueue.postRunnable { processUpdates(answer.updates, false) } }
            AndroidUtilities.runOnUIThread {
                when {
                    answer is TLRPC.TL_payments_paymentResult -> {
                        busy.remove(job)
                        Later.drop(job)
                        StarsController.getInstance(account).run { invalidateStarGifts(); invalidateProfileGifts(job.dialog); invalidateTransactions(true); invalidateBalance() }
                        notice(account, job, formatString(R.string.NgramGiftGiven, gift.name, DialogObject.getName(account, job.dialog), gift.price))
                    }
                    // no clear answer: the stars may be gone, so it is not tried again
                    passing(error) -> stop(account, job, State.UNSURE)
                    else -> refused(account, job, error)
                }
            }
        }
    }

    private fun passing(error: TLRPC.TL_error?) = error == null || error.code < 0 || error.code >= 500 || error.code == 420

    private fun refused(account: Int, job: Later.Job, error: TLRPC.TL_error?) = when (error?.text) {
        "BALANCE_TOO_LOW" -> stop(account, job, State.POOR)
        "STARGIFT_USAGE_LIMITED" -> stop(account, job, State.GONE)
        "STARGIFT_USER_USAGE_LIMITED" -> stop(account, job, State.REFUSED, getString(R.string.NgramGiftEnough))
        else -> stop(account, job, State.REFUSED, error?.text.orEmpty())
    }

    /** No connection: nothing is paid yet, so it is tried once more in a while. */
    private fun again(job: Later.Job) {
        busy.remove(job)
        AndroidUtilities.runOnUIThread({ Later.start() }, 120_000)
    }

    private fun stop(account: Int, job: Later.Job, state: State, why: String = "") {
        busy.remove(job)
        if (job !in Later.all()) return
        job.gift!!.stop(state, why)
        Later.save()
        tell(account, job)
    }

    // ---- telling ----

    private fun say(text: String) = BulletinFactory.global()?.createSimpleBulletin(R.raw.chats_infotip, text, getString(R.string.NgramLaterOpen)) { LaunchActivity.getSafeLastFragment()?.presentFragment(LaterActivity()) }?.show()

    private fun tell(account: Int, job: Later.Job) {
        val gift = job.gift!!
        val shown = notice(account, job, formatString(R.string.NgramGiftStopped, gift.name, DialogObject.getName(account, job.dialog)) + "\n" + words(job))
        if (shown) {
            gift.told = true
            Later.save()
        }
    }

    /** In Ngram itself when it is open, otherwise as a notice of the phone. False when nobody could have seen it. */
    private fun notice(account: Int, job: Later.Job, text: String) = notice(account, (job.dialog xor job.at).toInt(), getString(R.string.FtGiftLater), text, OPEN)

    private fun notice(account: Int, tag: Int, title: String, text: String, action: String): Boolean {
        if (!ApplicationLoader.mainInterfacePaused && LaunchActivity.getSafeLastFragment() != null) {
            if (action == OPEN) say(text) else BulletinFactory.global()?.createSimpleBulletin(R.raw.gift, text, getString(R.string.Open)) { shop(account) }?.show()
            return true
        }
        val context = ApplicationLoader.applicationContext
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        return try {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.FtGiftLater), NotificationManager.IMPORTANCE_HIGH))
            val open = Intent(context, LaunchActivity::class.java).setAction(action).putExtra("currentAccount", account)
            manager.notify(
                CHANNEL, tag,
                NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.notification).setContentTitle(title)
                    .setContentText(text.replace('\n', ' ')).setStyle(NotificationCompat.BigTextStyle().bigText(text))
                    .setPriority(NotificationCompat.PRIORITY_HIGH).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setAutoCancel(true)
                    .setContentIntent(PendingIntent.getActivity(context, tag, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build()
            )
            true
        } catch (e: Exception) {
            FileLog.e(e)
            false
        }
    }

    private const val OPEN = "org.ngram.LATER"
    private const val SHOP = "org.ngram.GIFTS"

    private fun shop(account: Int) {
        val screen = LaunchActivity.getSafeLastFragment() ?: return
        org.telegram.ui.Gifts.GiftSheet(screen.context ?: return, account, UserConfig.getInstance(account).getClientUserId(), null, null).show()
    }

    // ---- new gifts ----

    /** Four times a day at most: which limited gifts were not there the last time. The first look only remembers. */
    fun watch(now: Long) {
        if (!Features.on(Feature.GIFT_WATCH) || now - ExtraConfig.long("gifts_seen_at", 0) < LOOK - 600) return
        val account = UserConfig.selectedAccount
        if (!UserConfig.getInstance(account).isClientActivated) return
        ExtraConfig.put("gifts_seen_at", now)
        list(account) { all ->
            val there = all?.filter { it.limited && !gone(it) } ?: return@list
            val before = ExtraConfig.text("gifts_seen").split(',').mapNotNull { it.toLongOrNull() }.toSet()
            ExtraConfig.put("gifts_seen", (before + there.map { it.id }).joinToString(","))
            val fresh = fresh(before, there.map { it.id }).toSet()
            if (fresh.isEmpty()) return@list
            val names = there.filter { it.id in fresh }.take(6).joinToString("  ") { "${MessageObject.findAnimatedEmojiEmoticon(it.sticker, "🎁")} ${it.stars}" }
            notice(account, 1, getString(R.string.FtGiftWatch), formatString(R.string.NgramGiftsNew, names), SHOP)
        }
    }

    fun fresh(before: Set<Long>, now: List<Long>) = if (before.isEmpty()) emptyList() else now.filter { it !in before }

    /** The notice was pressed. */
    @JvmStatic
    fun open(intent: Intent?): Boolean {
        if (intent?.action == SHOP) {
            val account = intent.getIntExtra("currentAccount", UserConfig.selectedAccount).takeIf { it in 0 until UserConfig.MAX_ACCOUNT_COUNT } ?: UserConfig.selectedAccount
            intent.action = null
            AndroidUtilities.runOnUIThread({ shop(account) }, 600)
            return true
        }
        if (intent?.action != OPEN) return false
        intent.action = null
        AndroidUtilities.runOnUIThread({ LaunchActivity.getSafeLastFragment()?.presentFragment(LaterActivity()) }, 400)
        return true
    }
}

/** Wakes Ngram for what was put off. The phone may shift the moment by some minutes to save the battery. */
class LaterAlarm : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val wait = goAsync()
        AndroidUtilities.runOnUIThread {
            ApplicationLoader.postInitApplication()
            for (account in 0 until UserConfig.MAX_ACCOUNT_COUNT) if (UserConfig.getInstance(account).isClientActivated) ConnectionsManager.getInstance(account).resumeNetworkMaybe()
            Later.start()
        }
        // the connection needs a moment, and longer than ten seconds is not allowed
        AndroidUtilities.runOnUIThread({ wait.finish() }, 9000)
    }

    companion object {
        fun set(at: Long?) {
            val context = ApplicationLoader.applicationContext
            val intent = PendingIntent.getBroadcast(context, 0, Intent(context, LaterAlarm::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            try {
                if (at == null) manager.cancel(intent) else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at * 1000, intent)
            } catch (e: Exception) {
                FileLog.e(e)
            }
        }
    }
}
