/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.admin.TermSheet
import org.ngram.look.menu
import org.ngram.look.sure
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.Gifts.GiftSheet

/** Everything that waits for its hour, with the chat it belongs to. */
class LaterActivity : BasePreferencesActivity() {
    private var rows: List<Later.Job> = emptyList()

    override fun getTitle(): String = getString(R.string.NgramLater)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val owner = UserConfig.getInstance(currentAccount).getClientUserId()
        rows = Later.all().filter { it.owner == owner }.sortedBy { it.at }
        for (kind in Later.Kind.entries) {
            val same = rows.withIndex().filter { it.value.kind == kind }
            if (same.isEmpty()) continue
            items.add(UItem.asHeader(getString(kind.title)))
            for ((i, job) in same) items.add(UItem.asFilterChat(true, job.dialog).apply {
                id = JOB + i
                subtext = listOf(if (job.gift != null) "${job.gift.name} ${GiftLater.words(job)}" else if (job.at == 0L) "" else TermSheet.moment(job.at), job.text.replace('\n', ' ')).filter { it.isNotEmpty() }.joinToString(" · ")
            })
            items.add(UItem.asShadow(null))
        }
        items.add(UItem.asShadow(getString(if (rows.isEmpty()) R.string.NgramLaterEmpty else R.string.NgramLaterInfo)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        val job = rows.getOrNull(item.id - JOB) ?: return
        if (job.gift != null) return gift(job, job.gift)
        menu(getString(job.kind.title), listOf(
            Triple(R.string.NgramLaterNow, R.drawable.msg_send) { Later.carryOut(currentAccount, job); listView.adapter.update(true) },
            Triple(R.string.NgramLaterChat, R.drawable.msg_msgbubble3) { presentFragment(ChatActivity.of(job.dialog)); Unit },
            Triple(R.string.NgramLaterCancel, R.drawable.msg_cancel) { Later.drop(job); listView.adapter.update(true) },
        ))
    }

    private fun gift(job: Later.Job, gift: GiftLater.Gift) {
        val state = gift.state
        val price = if (state == GiftLater.State.DEARER) gift.now else gift.price
        val name = DialogObject.getName(currentAccount, job.dialog)
        val choices = listOfNotNull(
            Triple(if (state == GiftLater.State.DEARER) R.string.NgramGiftTake else R.string.NgramGiftNow, R.drawable.msg_gift_premium) {
                sure(getString(R.string.FtGiftLater), formatString(R.string.NgramGiftSure, gift.name, name, price), getString(R.string.NgramGiftNow)) {
                    // a new agreement replaces the old one, with the price that has just been shown
                    val fresh = Later.Job(job.kind, job.owner, job.dialog, job.messages, System.currentTimeMillis() / 1000, job.text, job.style, GiftLater.Gift(gift.id, gift.name, price, gift.hidden, gift.upgrade))
                    Later.replace(job, fresh)
                    GiftLater.give(currentAccount, fresh, true)
                }
            }.takeIf { state != GiftLater.State.GONE && state != GiftLater.State.UNSURE && state != GiftLater.State.PAYING },
            Triple(R.string.NgramGiftOther, R.drawable.msg_gift_premium) { GiftSheet(context, currentAccount, job.dialog, null, null).show() }.takeIf { state == GiftLater.State.GONE || state == GiftLater.State.DEARER },
            Triple(R.string.NgramLaterChat, R.drawable.msg_msgbubble3) { presentFragment(ChatActivity.of(job.dialog)); Unit },
            Triple(R.string.NgramLaterCancel, R.drawable.msg_delete) { Later.drop(job) }.takeIf { state != GiftLater.State.PAYING },
        )
        menu("${gift.name} $name", choices)
    }

    override fun onResume() {
        super.onResume()
        Later.shown = { AndroidUtilities.runOnUIThread { listView?.adapter?.update(true) } }
    }

    override fun onPause() {
        Later.shown = null
        super.onPause()
    }

    private companion object {
        const val JOB = 100
    }
}
