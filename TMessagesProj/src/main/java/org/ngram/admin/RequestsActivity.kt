/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.json.JSONObject
import org.ngram.clips.Advices
import org.ngram.clips.Catalogue
import org.ngram.clips.ChannelTopics
import org.ngram.clips.ClipsTopic
import org.ngram.clips.Decisions
import org.ngram.clips.Offer
import org.ngram.clips.Offers
import org.ngram.clips.TopicSheet
import org.ngram.guard.Reports
import org.ngram.look.Perk
import org.ngram.look.PersonActivity
import org.ngram.look.Wish
import org.ngram.look.menu
import org.ngram.look.sure
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.DialogObject
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.browser.Browser
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.AvatarDrawable
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.ProfileActivity

/**
 * All that people send to the author: channels and topics for the clips, reports, what they ask for, ideas. Each is a card that
 * says who has sent what about what, and is accepted or refused in one press. With [decided] it shows what was accepted before.
 */
class RequestsActivity(private val decided: Boolean = false) : BasePreferencesActivity() {
    private var all: List<Request>? = null
    private var failed = false
    private var busy = false
    private var tab: Request.Kind? = null
    private var most = PAGE
    private var known: Map<String, List<ClipsTopic>> = emptyMap()
    private var tabs: RequestTabs? = null
    private val cells = HashMap<String, RequestCell>()

    /** What the names in the offers lead to; null is there too when they lead nowhere. */
    private val chats = HashMap<String, TLRPC.Chat?>()
    private val posts = HashMap<String, MessageObject?>()
    private val asked = ArrayDeque<Request>()
    private var asking = false
    private var rows: List<() -> Unit> = emptyList()

    override fun getTitle(): String = getString(if (decided) R.string.NgramRequestsDecided else R.string.NgramRequests)

    override fun onResume() {
        super.onResume()
        // something may have been decided on the next screen
        load()
    }

    private fun refresh() {
        if (fragmentView != null) listView?.adapter?.update(true)
    }

    private fun load() {
        if (decided) return refresh()
        Requests.load(currentAccount) { found ->
            failed = found == null
            all = found ?: all.orEmpty()
            known = Catalogue.all().associate { it.key to it.topics }
            refresh()
        }
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        if (decided) return decisions(items)
        val all = all
        if (all == null) {
            items.add(UItem.asShadow(getString(R.string.Loading)))
            return
        }
        if (all.isNotEmpty()) {
            val context = context ?: return
            val view = tabs ?: RequestTabs(context, resourceProvider) { tab = it; most = PAGE; refresh() }.also { tabs = it }
            view.set(all, tab)
            items.add(UItem.asCustom(TABS, view))
            items.add(UItem.asShadow(null))
        }
        val some = all.filter { tab == null || it.kind == tab }
        for (one in some.take(most)) {
            items.add(UItem.asCustom(one.key.hashCode() or Int.MIN_VALUE, card(one)))
            items.add(UItem.asShadow(null))
        }
        if (some.size > most) items.add(UItem.asButton(MORE, R.drawable.arrow_more, getString(R.string.ShowMore), (some.size - most).toString()).accent())
        if (some.isEmpty()) items.add(UItem.asShadow(getString(if (failed) R.string.NgramSyncNoNetwork else if (Reports.reads) R.string.NgramOffersNone else R.string.NgramOffersNoKey)))
        if (offers(some).size > 1 && (tab == Request.Kind.CHANNEL || tab == Request.Kind.TOPIC)) {
            items.add(UItem.asButton(ALL, R.drawable.msg_select, getString(R.string.NgramOffersAll)).accent())
            items.add(UItem.asButton(NONE, R.drawable.msg_delete, getString(R.string.NgramOffersRefuseAll)).red())
            items.add(UItem.asShadow(null))
        }
        items.add(UItem.asCheck(AUTO, getString(R.string.NgramOffersAuto)).setChecked(Catalogue.decisions.auto))
        items.add(UItem.asShadow(getString(R.string.NgramOffersAutoInfo)))
        items.add(UItem.asButton(DECIDED, R.drawable.msg_log, getString(R.string.NgramRequestsDecided)))
        val muted = Requests.muted.size
        if (muted > 0) items.add(UItem.asButton(MUTED, R.drawable.msg_block2, getString(R.string.NgramRequestsMuted), muted.toString()))
        items.add(UItem.asShadow(getString(R.string.NgramRequestsInfo)))
    }

    // a card

    private fun card(one: Request): RequestCell {
        val cell = cells.getOrPut(one.key) { RequestCell(context, resourceProvider) }
        fill(cell, one)
        return cell
    }

    private fun names(one: Request) = one.people.take(3).joinToString { it.name.ifEmpty { it.id.toString() } } +
        if (one.people.size > 3) " " + formatString(R.string.NgramRequestAndMore, one.people.size - 3) else ""

    private fun fill(cell: RequestCell, one: Request) {
        val facts = ArrayList<Pair<String, String>>()
        fun fact(label: Int, value: String?) { if (!value.isNullOrBlank()) facts.add(getString(label) to value) }
        val offer = one.offer
        var what = getString(one.kind.title)
        var name = names(one)
        var yes = R.string.NgramOfferAccept
        when {
            offer != null -> {
                what = getString(offer.kind.title)
                val place = "@" + offer.name + if (offer.post > 0) "/" + offer.post else ""
                name = chats[offer.name]?.title?.let { "$it · $place" } ?: place
                fact(R.string.NgramRequestFrom, names(one).ifEmpty { formatString(R.string.NgramRequestGithub, offer.people) })
                posts[offer.key]?.let { fact(R.string.NgramRequestText, it.messageOwner.message.orEmpty().replace('\n', ' ').take(160)) }
                if (offer.key in posts && posts[offer.key] == null) fact(R.string.NgramRequestText, getString(R.string.NgramRequestGone))
                val now = Catalogue.decisions.videos["${offer.name.lowercase()}/${offer.post}"] ?: known[offer.name.lowercase()]
                fact(R.string.NgramRequestNow, if (now.isNullOrEmpty()) getString(R.string.NgramRequestNotThere) else Offers.words(now))
                if (offer.kind == Offer.Kind.BAD) {
                    fact(R.string.NgramRequestWants, getString(R.string.NgramOfferBad))
                    yes = R.string.NgramRequestExclude
                } else fact(R.string.NgramRequestWants, if (offer.people > 1) offer.votes.take(5).joinToString { (topic, votes) -> getString(topic.title) + " ($votes)" } else Offers.words(offer.topics))
            }
            one.reports.isNotEmpty() -> {
                val first = one.reports[0]
                what = getString(R.string.NgramRequestReport)
                name = first.title + first.username?.let { " · @$it" }.orEmpty()
                fact(R.string.NgramRequestReporters, names(one))
                fact(R.string.NgramRequestReason, one.reports.map { getString(it.kind.title) }.groupingBy { it }.eachCount().entries.joinToString { (kind, count) -> if (count > 1) "$kind ($count)" else kind })
                fact(R.string.NgramRequestWords, one.people.filter { it.words.isNotEmpty() }.take(3).joinToString("\n") { it.name + ": " + it.words.take(200) })
                yes = R.string.NgramGuardDecide
            }
            one.wish != null -> {
                what = getString(R.string.NgramRequestWish)
                fact(R.string.NgramRequestAsks, getString(one.wish.kind.title) + one.wish.badge?.let { " «" + it.words + "»" }.orEmpty())
                fact(R.string.NgramRequestWhy, one.wish.words)
            }
            one.note != null -> {
                fact(R.string.NgramRequestWords, one.note.text)
                if (one.note.votes > 0) fact(R.string.NgramRequestVotes, one.note.votes.toString())
            }
        }
        cell.set(what, LocaleController.stringForMessageListDate(one.date.toLong()).takeIf { one.date > 0 }.orEmpty(), name, facts, getString(yes), getString(R.string.NgramOfferRefuse))
        picture(cell, one)
        cell.answers({ look(one) }, { accept(one) }, { refuse(one) }, { others(one) })
    }

    private fun picture(cell: RequestCell, one: Request) {
        val offer = one.offer
        val post = offer?.let { posts[it.key] }
        val size = post?.photoThumbs?.let { FileLoader.getClosestPhotoSizeWithSize(it, 320) }
        cell.picture.setRoundRadius(dp(if (size == null) 24f else 10f))
        if (size != null) return cell.picture.setImage(ImageLocation.getForObject(size, post.photoThumbsObject), "96_96", AvatarDrawable(), post)
        val about = if (offer != null) chats[offer.name] else messagesController.getUserOrChat(if (one.reports.isEmpty()) one.people.firstOrNull()?.id ?: 0 else one.reports[0].dialog)
        val avatar = AvatarDrawable()
        if (about != null) {
            avatar.setInfo(currentAccount, about)
            cell.picture.setForUserOrChat(about, avatar)
        } else {
            avatar.setInfo((one.reports.firstOrNull()?.dialog ?: offer?.name?.hashCode()?.toLong() ?: one.people.firstOrNull()?.id ?: 0), offer?.name ?: one.reports.firstOrNull()?.title ?: one.people.firstOrNull()?.name, null)
            cell.picture.setImageDrawable(avatar)
        }
        if (offer != null && (offer.name !in chats || offer.post > 0 && offer.key !in posts) && one !in asked) {
            asked.add(one)
            ask()
        }
    }

    /** One after another: Telegram does not like it when many names are asked for at once. */
    private fun ask() {
        if (asking) return
        val one = asked.removeFirstOrNull() ?: return
        val offer = one.offer ?: return ask()
        asking = true
        fun end() {
            asking = false
            if (fragmentView == null) return
            cells[one.key]?.let { fill(it, one) }
            AndroidUtilities.runOnUIThread(::ask, 300)
        }
        fun post(chat: TLRPC.Chat?) {
            chats[offer.name] = chat
            if (offer.post == 0) return end()
            if (chat == null) {
                posts[offer.key] = null
                return end()
            }
            Vault.queue.postRunnable {
                val found = try {
                    val all = Vault.ask(currentAccount, TLRPC.TL_channels_getMessages().apply { channel = MessagesController.getInputChannel(chat); id.add(offer.post) }) as? TLRPC.messages_Messages
                    all?.messages?.firstOrNull { it.id == offer.post && it !is TLRPC.TL_messageEmpty }?.let { it.dialog_id = -chat.id; MessageObject(currentAccount, it, false, false) }
                } catch (e: Exception) {
                    FileLog.e(e)
                    null
                }
                AndroidUtilities.runOnUIThread { posts[offer.key] = found; end() }
            }
        }
        if (offer.name in chats) post(chats[offer.name]) else Offers.find(currentAccount, offer.name, ::post)
    }

    // the answers

    private fun offers(some: List<Request>) = some.filter { it.offer != null }

    private fun gone(some: List<Request>) {
        all = all.orEmpty() - some.toSet()
        for (one in some) cells.remove(one.key)
        Requests.over(all.orEmpty().size)
    }

    private fun told(result: Admin.Result) {
        busy = false
        if (fragmentView == null) return
        val factory = BulletinFactory.of(this)
        when (result) {
            Admin.Result.DONE -> factory.createSimpleBulletin(R.raw.done, getString(R.string.NgramOffersDone)).show()
            Admin.Result.HALF -> factory.createErrorBulletin(getString(R.string.NgramVaultUnseen)).show()
            Admin.Result.NO_NETWORK -> factory.createErrorBulletin(getString(R.string.NgramSyncNoNetwork)).show()
            Admin.Result.NO_RIGHT -> factory.createErrorBulletin(getString(R.string.NgramAdminNoRight)).show()
            Admin.Result.FAILED -> factory.createErrorBulletin(getString(R.string.NgramSyncFailed)).show()
        }
        refresh()
    }

    private fun decide(some: List<Pair<Request, List<ClipsTopic>?>>) {
        if (busy || some.isEmpty()) return
        busy = true
        Admin.decide(some.mapNotNull { (one, topics) -> one.offer?.let { Offers.answer(it, topics) } }) { result ->
            if (result == Admin.Result.DONE) gone(some.map { it.first })
            told(result)
        }
    }

    private fun accept(one: Request) {
        when {
            one.offer != null -> decide(listOf(one to one.offer.topics))
            one.reports.isNotEmpty() -> judge(one)
            one.wish != null -> give(one, one.wish)
            one.note != null -> close(one, false)
        }
    }

    private fun refuse(one: Request) {
        when {
            one.offer != null -> decide(listOf(one to null))
            // it is a message that everybody sees
            one.note != null -> sure(getString(R.string.NgramOfferRefuse), getString(R.string.NgramRequestNoteSure), getString(R.string.Delete)) { close(one, true) }
            else -> close(one, true)
        }
    }

    private fun close(one: Request, remove: Boolean) {
        Reports.over(currentAccount, one.reports.map { it.id } + listOfNotNull(one.wish?.id, one.note?.id), remove)
        gone(listOf(one))
        BulletinFactory.of(this).createSimpleBulletin(R.raw.done, getString(R.string.NgramRequestDone)).show()
        refresh()
    }

    /** The name and the number were written by a stranger: a warning must not go to somebody else. */
    private fun judge(one: Request) {
        val wait = wait()
        Reports.find(currentAccount, one.reports[0]) { right ->
            wait?.dismiss()
            if (fragmentView == null) return@find
            if (right) presentFragment(PersonActivity(listOf(one.reports[0].dialog), one.reports))
            else BulletinFactory.of(this).createErrorBulletin(getString(R.string.NgramGuardWrongName)).show()
        }
    }

    private fun wait() = parentActivity?.let { AlertDialog(it, AlertDialog.ALERT_TYPE_SPINNER).apply { setCanCancel(false); showDelayed(300) } }

    private fun give(one: Request, wish: Wish.Letter) {
        if (wish.kind == Wish.Kind.OTHER) return close(one, true)
        val name = names(one)
        TermSheet(parentActivity ?: return, resourceProvider, name + " · " + getString(wish.kind.title), getString(R.string.NgramAdminForever), 0, { now }) { seconds ->
            if (busy) return@TermSheet
            busy = true
            val until = if (seconds == 0L) 0 else now + seconds
            val wait = wait()
            val end = { result: Admin.Result ->
                wait?.dismiss()
                // it is there already even when not all have seen it
                if (result == Admin.Result.DONE || result == Admin.Result.HALF) {
                    Reports.over(currentAccount, listOf(wish.id), true)
                    gone(listOf(one))
                }
                told(result)
            }
            val people = listOf(wish.from)
            if (wish.badge != null) Admin.giveBadge(people, Board.Badge(wish.badge.number, null, until = until), Admin.memo(wish.from), wish.badge.words + "\n" + name + " " + wish.from, end)
            else {
                val perk = if (wish.kind == Wish.Kind.CHECKED) Perk.CHECKED else Perk.MAKER
                Admin.give(people, Admin.Act.PERSON, getString(perk.title) + "\n" + name + " " + wish.from, end) { it.put(perk.key, if (until == 0L) "1" else JSONObject().put("v", "1").put("until", until)) }
            }
        }.show()
    }

    // what else can be done

    private fun open(name: String, post: Int) = Browser.openUrl(parentActivity, "https://t.me/$name" + if (post > 0) "/$post" else "")

    private fun look(one: Request) {
        val report = one.reports.firstOrNull()
        when {
            one.offer != null -> open(one.offer.name, one.offer.post)
            report != null -> if (report.username != null) open(report.username, 0) else if (messagesController.getUserOrChat(report.dialog) != null) presentFragment(ProfileActivity.of(report.dialog))
            else -> one.people.firstOrNull()?.let { presentFragment(ProfileActivity.of(it.id)) }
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

    private fun others(one: Request) {
        val first = buildList<Triple<Int, Int, () -> Unit>> {
            add(Triple(R.string.NgramOfferOpen, R.drawable.msg_openin) { look(one) })
            one.offer?.let { offer ->
                if (offer.kind != Offer.Kind.BAD) add(Triple(R.string.NgramRequestChange, R.drawable.msg_edit) { choose(offer.name, offer.topics, offer.post > 0) { decide(listOf(one to it)) } })
                if (offer.kind != Offer.Kind.BAD) add(Triple(R.string.NgramOfferBad, R.drawable.msg_block) {
                    sure(getString(R.string.NgramOfferBad), "@" + offer.name, getString(R.string.NgramRequestExclude)) { exclude(one, offer) }
                })
            }
        }
        val people = one.people.take(30)
        menu(names(one).ifEmpty { "@" + one.offer?.name }, first.map { getString(it.first) } + people.map { who ->
            listOf(who.name.ifEmpty { who.id.toString() }, who.words.replace('\n', ' ').take(40).takeIf { one.offer != null }.orEmpty(), LocaleController.stringForMessageListDate(who.date.toLong())).filter { it.isNotEmpty() }.joinToString(" · ")
        }, listOf(first, people.map { who -> Triple(0, R.drawable.msg_openprofile) { person(who) } }))
    }

    private fun exclude(one: Request, offer: Offer) {
        if (busy) return
        busy = true
        Admin.decide(listOf(Offers.answer(offer, null), Decisions.Answer(Offer.Kind.BAD, offer.name, 0, emptyList()))) { result ->
            if (result == Admin.Result.DONE) gone(all.orEmpty().filter { it == one || it.offer?.name.equals(offer.name, true) })
            told(result)
        }
    }

    private fun person(who: Request.Who) = menu(who.name.ifEmpty { who.id.toString() }, listOf(
        Triple(R.string.OpenProfile, R.drawable.msg_openprofile) { presentFragment(ProfileActivity.of(who.id)); Unit },
        Triple(R.string.SendMessage, R.drawable.msg_message) { presentFragment(ChatActivity.of(who.id)); Unit },
        Triple(R.string.NgramRequestMute, R.drawable.msg_block) {
            sure(getString(R.string.NgramRequestMute), formatString(R.string.NgramRequestMuteSure, who.name), getString(R.string.NgramRequestMute)) {
                Requests.muted += who.id
                load()
            }
        },
    ))

    // what was accepted before

    private fun decisions(items: ArrayList<UItem>) {
        val now = Catalogue.decisions
        val acts = ArrayList<() -> Unit>()
        fun part(title: Int, all: List<Pair<UItem, () -> Unit>>) {
            if (all.isEmpty()) return
            items.add(UItem.asHeader(getString(title) + " · " + all.size))
            for ((item, act) in all) {
                items.add(item)
                acts.add(act)
            }
            items.add(UItem.asShadow(null))
        }
        var id = ONE
        fun row(icon: Int, name: String, value: String) = UItem.asButton(id++, icon, name, value)
        part(R.string.NgramOffersDecided, now.channels.values.filter { it.listed }.sortedBy { it.name.lowercase() }.take(MOST).map { one -> row(R.drawable.msg_channel, "@" + one.name, Offers.words(one.topics)) to { channel(one) } })
        part(R.string.NgramRequestsTopics, now.channels.values.filter { !it.listed }.sortedBy { it.name.lowercase() }.take(MOST).map { one -> row(R.drawable.msg_edit, "@" + one.name, Offers.words(one.topics)) to { channel(one) } })
        part(R.string.NgramRequestsVideos, now.videos.entries.take(MOST).map { (key, topics) -> row(R.drawable.msg_video, "@$key", Offers.words(topics)) to { video(key, topics) } })
        part(R.string.NgramRequestsExcluded, now.blocked.sorted().take(MOST).map { name -> row(R.drawable.msg_block2, "@$name", "") to { menu("@$name", listOf(
            Triple(R.string.NgramOfferOpen, R.drawable.msg_openin) { open(name, 0) }, Triple(R.string.NgramRequestReturn, R.drawable.msg_reset) { drop(name) },
        )) } })
        rows = acts
        if (acts.isEmpty()) items.add(UItem.asShadow(getString(R.string.NgramRequestsDecidedNone)))
    }

    private fun answer(answer: Decisions.Answer) {
        if (busy) return
        busy = true
        Admin.decide(listOf(answer), ::told)
    }

    private fun drop(name: String) {
        if (busy) return
        busy = true
        Admin.drop(name, ::told)
    }

    private fun channel(one: Decisions.One) = menu("@" + one.name, listOf(
        Triple(R.string.NgramOfferOpen, R.drawable.msg_openin) { open(one.name, 0) },
        Triple(R.string.NgramOfferChange, R.drawable.msg_edit) { choose(one.name, one.topics, false) { answer(Decisions.Answer(if (one.listed) Offer.Kind.CHANNEL else Offer.Kind.TOPICS, one.name, 0, it, one.languages.toList())) } },
        Triple(if (one.listed) R.string.NgramOfferRemove else R.string.NgramRequestUndo, R.drawable.msg_delete) { drop(one.name) },
    ))

    private fun video(key: String, topics: List<ClipsTopic>) {
        val name = key.substringBefore('/')
        val post = key.substringAfter('/').toIntOrNull() ?: return
        menu("@$key", listOf(
            Triple(R.string.NgramOfferOpen, R.drawable.msg_openin) { open(name, post) },
            Triple(R.string.NgramOfferChange, R.drawable.msg_edit) { choose(name, topics, true) { answer(Decisions.Answer(Offer.Kind.VIDEO, name, post, it)) } },
            Triple(R.string.NgramRequestUndo, R.drawable.msg_delete) { drop(key) },
        ))
    }

    private fun named(dialog: Long) = messagesController.getUserOrChat(dialog)?.let { DialogObject.getName(it) } ?: dialog.toString()

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (decided) {
            rows.getOrNull(item.id - ONE)?.invoke()
            return
        }
        val some = offers(all.orEmpty().filter { it.kind == tab })
        when (item.id) {
            AUTO -> if (!busy) {
                busy = true
                Admin.setAuto(!Catalogue.decisions.auto, ::told)
            }
            MORE -> {
                most += PAGE
                refresh()
            }
            DECIDED -> presentFragment(RequestsActivity(true))
            MUTED -> Requests.muted.toList().let { muted ->
                menu(getString(R.string.NgramRequestsMutedReturn), muted.map(::named), listOf(muted.map { id -> Triple(0, R.drawable.msg_openprofile) { Requests.muted -= id; load() } }))
            }
            ALL -> sure(getString(R.string.NgramOffersAll), formatString(R.string.NgramOffersAllSure, some.size), getString(R.string.NgramOfferAccept)) { decide(some.map { it to it.offer?.topics }) }
            NONE -> sure(getString(R.string.NgramOffersRefuseAll), formatString(R.string.NgramOffersAllSure, some.size), getString(R.string.NgramOfferRefuse)) { decide(some.map { it to null }) }
        }
    }

    private val now get() = System.currentTimeMillis() / 1000

    private companion object {
        const val PAGE = 20
        const val MOST = 500
        const val TABS = 1
        const val AUTO = 2
        const val ALL = 3
        const val NONE = 4
        const val MORE = 5
        const val DECIDED = 6
        const val MUTED = 7
        const val ONE = 1000
    }
}
