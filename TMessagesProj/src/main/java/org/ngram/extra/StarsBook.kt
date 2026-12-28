/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.R
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_stars
import java.util.Calendar
import kotlin.math.abs

/** What the user's own Stars went to: all of it by kind, month and person, and the part that is still to come into the rating. */
object StarsBook {
    /** Telegram counts a payment into the rating after this time. */
    const val HOLD = 21 * 86_400

    enum class Kind(val title: Int) {
        GIFTS(R.string.NgramStarsGifts), RESALE(R.string.NgramStarsResale), REACTIONS(R.string.NgramStarsReactions), MESSAGES(R.string.NgramStarsMessages),
        SUBSCRIPTIONS(R.string.NgramStarsSubscriptions), MEDIA(R.string.NgramStarsMedia), BOTS(R.string.NgramStarsBots), OTHER(R.string.NgramStarsOther),
    }

    class Entry(val date: Int, val stars: Double, val kind: Kind, val peer: Long)

    class Coming(val date: Int, val points: Double)

    @JvmStatic
    fun on() = Features.on(Feature.STARS_BOOK)

    private fun kind(one: TL_stars.StarsTransaction) = when {
        one.stargift_resale -> Kind.RESALE
        one.stargift != null || one.gift || one.premium_gift || one.stargift_upgrade || one.stargift_prepaid_upgrade || one.stargift_auction_bid -> Kind.GIFTS
        one.reaction || one.phonegroup_message -> Kind.REACTIONS
        one.paid_message -> Kind.MESSAGES
        one.subscription || one.subscription_period > 0 -> Kind.SUBSCRIPTIONS
        one.extended_media.isNotEmpty() -> Kind.MEDIA
        one.bot_payload != null || one.title != null -> Kind.BOTS
        else -> Kind.OTHER
    }

    fun entry(one: TL_stars.StarsTransaction): Entry? {
        if (one.pending || one.failed || one.refund) return null
        val stars = abs(one.amount.amount + one.amount.nanos / 1e9)
        if (stars == 0.0) return null
        val peer = when (val to = one.peer?.peer) {
            is TLRPC.TL_peerUser -> to.user_id
            is TLRPC.TL_peerChannel -> -to.channel_id
            is TLRPC.TL_peerChat -> -to.chat_id
            else -> 0L
        }
        return Entry(one.date, stars, kind(one), peer)
    }

    /** A gift gives a point for every star, all the rest a fifth of it. */
    fun points(entry: Entry) = if (entry.kind == Kind.GIFTS) entry.stars else entry.stars * 0.2

    fun coming(entries: List<Entry>, now: Int): List<Coming> = entries.filter { it.date + HOLD > now }.groupBy { day(it.date + HOLD) }
        .map { (_, same) -> Coming(same.minOf { it.date } + HOLD, same.sumOf(::points)) }.sortedBy { it.date }

    fun day(date: Int): Int = Calendar.getInstance().run { timeInMillis = date * 1000L; get(Calendar.YEAR) * 1000 + get(Calendar.DAY_OF_YEAR) }

    fun month(date: Int): Int = Calendar.getInstance().run { timeInMillis = date * 1000L; get(Calendar.YEAR) * 12 + get(Calendar.MONTH) }

    /** Everything spent since [since], newest first; the server gives it a page at a time. */
    fun read(work: ServerWork, since: Int): List<Entry> {
        val found = ArrayList<Entry>()
        var from = ""
        while (true) {
            val page = work.ask {
                TL_stars.TL_payments_getStarsTransactions().apply { outbound = true; peer = TLRPC.TL_inputPeerSelf(); offset = from; limit = 100 }
            } as TL_stars.StarsStatus
            org.telegram.messenger.AndroidUtilities.runOnUIThread {
                val controller = org.telegram.messenger.MessagesController.getInstance(work.account)
                controller.putUsers(page.users, false)
                controller.putChats(page.chats, false)
            }
            page.history.filter { it.date >= since }.mapNotNullTo(found, ::entry)
            work.say(formatString(R.string.NgramStarsRead, found.size))
            val next = page.next_offset
            if (next.isNullOrEmpty() || next == from || page.history.isEmpty() || page.history.last().date < since) return found
            from = next
            work.rest(150)
        }
    }
}
