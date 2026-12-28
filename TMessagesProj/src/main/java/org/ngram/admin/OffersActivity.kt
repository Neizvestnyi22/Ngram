/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.clips.Advices
import org.ngram.clips.Catalogue
import org.ngram.clips.ChannelTopics
import org.ngram.clips.ClipsTopic
import org.ngram.clips.Decisions
import org.ngram.clips.Offer
import org.ngram.clips.Offers
import org.ngram.clips.TopicSheet
import org.ngram.guard.Reports
import org.ngram.look.menu
import org.ngram.look.sure
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.browser.Browser
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** What people offer for the clips: each is accepted, put right or refused here, and everybody gets the answer. */
class OffersActivity : BasePreferencesActivity() {
    private var offers: List<Offer>? = null
    private var failed = false
    private var busy = false
    private var accepted: List<Decisions.One> = emptyList()

    override fun getTitle(): String = getString(R.string.NgramOffers)

    override fun onFragmentCreate(): Boolean {
        load()
        return super.onFragmentCreate()
    }

    private fun load() = Offers.load(currentAccount) { found ->
        failed = found == null
        offers = found.orEmpty()
        listView?.adapter?.update(true)
    }

    private fun words(topics: List<ClipsTopic>) = topics.joinToString { getString(it.title) }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val decisions = Catalogue.decisions
        items.add(UItem.asCheck(AUTO, getString(R.string.NgramOffersAuto)).setChecked(decisions.auto))
        items.add(UItem.asShadow(getString(R.string.NgramOffersAutoInfo)))
        val all = offers
        if (all.isNullOrEmpty()) {
            items.add(UItem.asShadow(getString(if (all == null) R.string.Loading else if (failed) R.string.NgramSyncNoNetwork else if (Reports.reads) R.string.NgramOffersNone else R.string.NgramOffersNoKey)))
        } else {
            items.add(UItem.asHeader(getString(R.string.NgramOffersWaiting) + " · " + all.size))
            all.take(MOST).forEachIndexed { i, one ->
                val name = "@" + one.name + if (one.post > 0) "/" + one.post else ""
                items.add(UItem.asButton(OFFER + i, icon(one), name + " — " + if (one.kind == Offer.Kind.BAD) getString(one.kind.title) else words(one.topics), one.people.toString()))
            }
            items.add(UItem.asShadow(getString(R.string.NgramOffersInfo)))
            items.add(UItem.asButton(ALL, R.drawable.msg_select, getString(R.string.NgramOffersAll)).accent())
            items.add(UItem.asButton(NONE, R.drawable.msg_delete, getString(R.string.NgramOffersRefuseAll)).red())
            items.add(UItem.asShadow(null))
        }
        accepted = decisions.channels.values.filter { it.listed }.sortedBy { it.name.lowercase() }
        if (accepted.isNotEmpty()) {
            items.add(UItem.asHeader(getString(R.string.NgramOffersDecided) + " · " + accepted.size))
            accepted.take(MOST).forEachIndexed { i, one -> items.add(UItem.asButton(ACCEPTED + i, R.drawable.msg_channel, "@" + one.name, words(one.topics))) }
            items.add(UItem.asShadow(null))
        }
    }

    private fun icon(one: Offer) = when (one.kind) {
        Offer.Kind.CHANNEL -> R.drawable.msg_channel
        Offer.Kind.TOPICS -> R.drawable.msg_edit
        Offer.Kind.VIDEO -> R.drawable.msg_video
        Offer.Kind.BAD -> R.drawable.msg_block2
    }

    private fun told(result: Admin.Result) {
        busy = false
        if (fragmentView == null) return
        if (result == Admin.Result.DONE) BulletinFactory.of(this).createSimpleBulletin(R.raw.done, getString(R.string.NgramOffersDone)).show()
        else BulletinFactory.of(this).createErrorBulletin(getString(if (result == Admin.Result.NO_NETWORK) R.string.NgramSyncNoNetwork else if (result == Admin.Result.NO_RIGHT) R.string.NgramAdminNoRight else R.string.NgramSyncFailed)).show()
        listView?.adapter?.update(true)
    }

    private fun decide(answers: List<Decisions.Answer>, over: List<Offer>) {
        if (busy || answers.isEmpty()) return
        busy = true
        Admin.decide(answers) { result ->
            if (result == Admin.Result.DONE) offers = offers.orEmpty() - over.toSet()
            told(result)
        }
    }

    /** The topics are proposed by what the channel really posts. */
    private fun choose(name: String, start: List<ClipsTopic>, video: Boolean, done: (List<ClipsTopic>) -> Unit) {
        val sheet = TopicSheet(parentActivity ?: return, resourceProvider, "@$name", start, null) { topics, _ -> done(topics) }
        if (start.isEmpty() && !video) Offers.find(currentAccount, name) { chat ->
            if (chat != null && Advices.can(chat)) ChannelTopics.find(currentAccount, chat) { found -> sheet.propose(found) }
        }
        sheet.show()
    }

    private fun ask(one: Offer) = menu("@" + one.name + " · " + getString(one.kind.title) + " · " + formatString(R.string.NgramOfferPeople, one.people), buildList {
        add(Triple(R.string.NgramOfferOpen, R.drawable.msg_openin) { open(one.name, one.post) })
        add(Triple(R.string.NgramOfferAccept, R.drawable.msg_select) { decide(listOf(Offers.answer(one, one.topics)), listOf(one)) })
        if (one.kind != Offer.Kind.BAD) add(Triple(R.string.NgramOfferChange, R.drawable.msg_edit) { choose(one.name, one.topics, one.post > 0) { decide(listOf(Offers.answer(one, it)), listOf(one)) } })
        add(Triple(R.string.NgramOfferRefuse, R.drawable.msg_cancel) { decide(listOf(Offers.answer(one, null)), listOf(one)) })
    })

    private fun open(name: String, post: Int) = Browser.openUrl(parentActivity, "https://t.me/$name" + if (post > 0) "/$post" else "")

    private fun ask(one: Decisions.One) = menu("@" + one.name, listOf(
        Triple(R.string.NgramOfferOpen, R.drawable.msg_openin) { open(one.name, 0) },
        Triple(R.string.NgramOfferChange, R.drawable.msg_edit) { choose(one.name, one.topics, false) { decide(listOf(Decisions.Answer(Offer.Kind.CHANNEL, one.name, 0, it, one.languages.toList())), emptyList()) } },
        Triple(R.string.NgramOfferRemove, R.drawable.msg_delete) {
            if (!busy) {
                busy = true
                Admin.drop(one.name, ::told)
            }
        },
    ))

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        val all = offers.orEmpty()
        when (item.id) {
            AUTO -> if (!busy) {
                busy = true
                Admin.setAuto(!Catalogue.decisions.auto, ::told)
            }
            ALL -> sure(getString(R.string.NgramOffersAll), formatString(R.string.NgramOffersAllSure, all.size), getString(R.string.NgramOfferAccept)) { decide(all.map { Offers.answer(it, it.topics) }, all) }
            NONE -> sure(getString(R.string.NgramOffersRefuseAll), formatString(R.string.NgramOffersAllSure, all.size), getString(R.string.NgramOfferRefuse)) { decide(all.map { Offers.answer(it, null) }, all) }
            in OFFER until OFFER + MOST -> all.getOrNull(item.id - OFFER)?.let(::ask)
            in ACCEPTED until ACCEPTED + MOST -> accepted.getOrNull(item.id - ACCEPTED)?.let(::ask)
        }
    }

    private companion object {
        const val AUTO = 1
        const val ALL = 2
        const val NONE = 3
        const val MOST = 500
        const val OFFER = 1000
        const val ACCEPTED = 2000
    }
}
