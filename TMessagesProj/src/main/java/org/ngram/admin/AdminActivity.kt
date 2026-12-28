/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.graphics.drawable.Drawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.exteragram.messenger.api.dto.BadgeDTO
import com.exteragram.messenger.components.supporter.SupporterBadgeEditSheet
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.json.JSONObject
import org.ngram.admin.Board.objects
import org.ngram.admin.Board.strings
import org.ngram.clips.ClipsTopic
import org.ngram.features.Feature
import org.ngram.features.FeatureGroup
import org.ngram.guard.Reports
import org.ngram.look.Club
import org.ngram.look.Field
import org.ngram.look.fields
import org.ngram.look.menu
import org.ngram.look.sure
import org.ngram.look.Edits
import org.ngram.look.PersonActivity
import org.ngram.look.Perk
import org.ngram.look.PickSheet
import org.ngram.sync.TokenSheet
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.BuildConfig
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.browser.Browser
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AnimatedEmojiDrawable
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Cells.TextSettingsCell
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.ChatActivity
import org.telegram.ui.DialogsActivity
import org.telegram.ui.ProfileActivity

/** Badges, notices and the rest of what every copy of Ngram gets to see. Opened from the debug menu. */
class AdminActivity(private val part: Part = Part.MAIN, private var draft: Board.Notice? = null) : BasePreferencesActivity() {

    enum class Part(val title: Int, val icon: Int) {
        MAIN(R.string.NgramAdmin, 0),
        BADGES(R.string.NgramAdminBadges, R.drawable.msg_premium_badge),
        PEOPLE(R.string.NgramGive, R.drawable.menu_premium_effects),
        GUARD(R.string.NgramGuardPart, R.drawable.msg_report),
        CLUB(R.string.NgramClub, R.drawable.msg_groups),
        KINDS(R.string.NgramAdminKinds, R.drawable.msg_emoji_stickers),
        NOTICES(R.string.NgramAdminNotices, R.drawable.msg_channel),
        SWITCHES(R.string.NgramAdminOff, R.drawable.msg_cancel),
        UPDATE(R.string.NgramAdminUpdate, R.drawable.msg_download),
        LINKS(R.string.NgramAdminLinks, R.drawable.msg_link2),
        USERS(R.string.NgramUsers, R.drawable.msg_openprofile),
        OFFERS(R.string.NgramRequests, R.drawable.msg_requests),
        HELPERS(R.string.NgramAdminHelpers, R.drawable.msg_admins),
        CHANNELS(R.string.NgramAdminChannels, R.drawable.msg_groups),
        NUMBERS(R.string.NgramAdminNumbers, R.drawable.msg_stats),
        JOURNAL(R.string.NgramAdminJournal, R.drawable.msg_log),
        DATA(R.string.NgramAdminData, R.drawable.msg_saved),
        HEALTH(R.string.NgramHealth, R.drawable.msg_report),
        NOTICE(R.string.NgramAdminNoticeNew, 0),
    }

    private var alive = true
    private var board: Board.Content? = null
    private var channels: List<JSONObject>? = null
    private var numbers: Admin.Numbers? = null
    private var off: MutableMap<Feature, Board.Off>? = null
    private var looking = ""
    private var reports: List<List<Reports.Report>>? = null

    override fun getTitle(): String = getString(part.title)

    override fun onFragmentCreate(): Boolean {
        load()
        return super.onFragmentCreate()
    }

    override fun onFragmentDestroy() {
        super.onFragmentDestroy()
        alive = false
    }

    override fun onResume() {
        super.onResume()
        // something may have been changed on the next screen
        if (board != null && part != Part.SWITCHES && part != Part.NOTICE) {
            Board.text()?.let { board = Board.parse(it) }
            if (part == Part.GUARD) loadReports()
            refresh()
        }
    }

    private fun refresh() {
        if (alive) listView?.adapter?.update(true)
    }

    private val onGithub get() = part == Part.CHANNELS
    private var clubNumbers: Club.Numbers? = null

    private fun load() {
        if (if (onGithub) !Admin.signedIn else !Admin.ready) return
        when (part) {
            Part.CHANNELS -> return Admin.load(Admin.CHANNELS) { all ->
                channels = all?.optJSONArray("channels").objects().takeIf { all != null }
                if (all == null) failed(Admin.Result.NO_NETWORK) else refresh()
            }
            Part.NUMBERS -> {
                Club.numbers(currentAccount) { found ->
                    clubNumbers = found
                    if (found != null) Stats.put(Stats.What.MEMBERS, found.members)
                    refresh()
                }
                if (Admin.signedIn) Admin.numbers { found ->
                    numbers = found
                    if (found == null) return@numbers failed(Admin.Result.NO_NETWORK)
                    Stats.put(Stats.What.STARS, found.stars)
                    Stats.put(Stats.What.DOWNLOADS, found.downloads.sumOf { it.second })
                    refresh()
                }
            }
            Part.NOTICE -> return
            Part.GUARD -> loadReports()
            else -> {}
        }
        // what is on the phone is shown at once, and the answer of the server after it
        Board.text()?.let { take(Board.parse(it)) }
        if (part == Part.MAIN || board == null) Admin.load(Board.FILE) { all ->
            if (all == null) return@load failed(Admin.Result.NO_NETWORK)
            take(Board.parse(all.toString()))
            refresh()
        }
    }

    private fun take(new: Board.Content) {
        board = new
        if (part == Part.SWITCHES) off = new.off.values.mapNotNull { one -> Feature.entries.find { it.name == one.feature }?.let { it to one } }.toMap(HashMap())
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        if (onGithub && !Admin.signedIn) return github(items)
        if (!Admin.ready) {
            vaults(items)
            return github(items)
        }
        when (part) {
            Part.MAIN -> main(items)
            Part.BADGES -> badges(items)
            Part.PEOPLE -> people(items)
            Part.CLUB -> club(items)
            Part.USERS, Part.OFFERS -> {}
            Part.GUARD -> guard(items)
            Part.KINDS -> kinds(items)
            Part.NOTICES -> notices(items)
            Part.NOTICE -> editor(items)
            Part.SWITCHES -> switches(items)
            Part.UPDATE -> update(items)
            Part.LINKS -> links(items)
            Part.HELPERS -> helpers(items)
            Part.CHANNELS -> channels(items)
            Part.NUMBERS -> numbers(items)
            Part.JOURNAL -> journal(items)
            Part.DATA -> data(items)
            Part.HEALTH -> health(items)
        }
    }

    private fun vaults(items: ArrayList<UItem>) {
        items.add(UItem.asButton(SETUP, R.drawable.msg_channel_create, getString(R.string.NgramSetupAll)).accent())
        items.add(UItem.asShadow(getString(R.string.NgramSetupInfo)))
        val known = messagesController.getChat(BuildConfig.NGRAM_ADMIN_CHANNEL)
        if (known != null) items.add(UItem.asButton(CONNECT_KNOWN, R.drawable.msg_channel, formatString(R.string.NgramVaultConnectKnown, known.title)).accent())
        items.add(UItem.asButton(CONNECT, R.drawable.msg_channel, getString(R.string.NgramVaultConnect)))
        items.add(UItem.asButton(CREATE_PRIVATE, R.drawable.msg_channel_create, getString(R.string.NgramVaultCreatePrivate)))
        items.add(UItem.asShadow(getString(R.string.NgramVaultInfoPrivate)))
        items.add(UItem.asButton(CREATE, R.drawable.msg_channel_create, getString(R.string.NgramVaultCreate)))
        items.add(UItem.asShadow(getString(R.string.NgramVaultInfo)))
    }

    private fun github(items: ArrayList<UItem>) {
        items.add(UItem.asButton(SIGN_IN, R.drawable.msg_permissions, getString(R.string.NgramAdminToken)))
        items.add(UItem.asShadow(getString(R.string.NgramAdminTokenInfo)))
    }

    /** What cannot wait, first of all. */
    private fun attention(items: ArrayList<UItem>) {
        val board = board ?: return
        val now = now()
        val badges = board.badges.values.flatten()
        val rows = listOf(
            Triple(Part.OFFERS, R.string.NgramRequests, Requests.count),
            Triple(Part.BADGES, R.string.NgramAdminEnding, badges.count { it.until in now..now + 3 * 86_400L }),
            Triple(Part.BADGES, R.string.NgramAdminEnded, badges.count { it.until in 1..now }),
            Triple(Part.NOTICES, R.string.NgramAdminNoticesEnding, board.notices.count { it.until in now..now + 86_400L }),
            Triple(Part.SWITCHES, R.string.NgramAdminOffNow, board.off.size),
        ).filter { it.third > 0 }
        if (rows.isEmpty()) return
        items.add(UItem.asHeader(getString(R.string.NgramAdminAttention)))
        for ((part, title, count) in rows) items.add(UItem.asButton(OPEN + part.ordinal, R.drawable.msg_report, getString(title), count.toString()))
        items.add(UItem.asShadow(null))
    }

    private fun people(items: ArrayList<UItem>) {
        items.add(UItem.asButton(ADD, R.drawable.msg_add, getString(R.string.NgramGive)).accent())
        items.add(UItem.asShadow(getString(R.string.NgramGiveInfo)))
        val all = board?.people.orEmpty()
        all.entries.sortedBy { named(it.key) }.forEachIndexed { i, (dialog, person) ->
            items.add(UItem.asButton(ONE + i, R.drawable.msg_openprofile, named(dialog), (person.look.values.size + person.look.medals.size + person.open.size).toString()).also { it.object2 = dialog })
        }
        if (all.isNotEmpty()) items.add(UItem.asShadow(null))
    }

    // reports and warnings

    private fun loadReports() {
        if (Reports.reads) Reports.load(currentAccount) { all ->
            // those about whom more people write come first; one person counts once
            reports = all?.groupBy { it.dialog }?.values?.sortedByDescending { some -> some.distinctBy { it.from }.size }
            refresh()
        }
    }

    private fun guard(items: ArrayList<UItem>) {
        items.add(UItem.asHeader(getString(R.string.NgramGuardReports)))
        if (Vault.place(board?.club) == null) items.add(UItem.asButton(OPEN + Part.CLUB.ordinal, R.drawable.msg_groups_create, getString(R.string.NgramClubCreate)).accent())
        else if (!Reports.reads) items.add(UItem.asButton(GUARD_BEGIN, R.drawable.msg_permissions, getString(R.string.NgramGuardBegin)).accent())
        else reports?.forEachIndexed { i, some -> items.add(UItem.asButton(REPORT + i, R.drawable.msg_report, some[0].title, some.distinctBy { it.from }.size.toString())) }
        items.add(UItem.asShadow(getString(if (Reports.reads && reports?.isEmpty() == true) R.string.NgramGuardNoReports else R.string.NgramGuardReportsInfo)))
        items.add(UItem.asHeader(getString(R.string.NgramGuardMarks)))
        items.add(UItem.asButton(ADD, R.drawable.msg_add, getString(R.string.NgramGuardAdd)).accent())
        board?.marks.orEmpty().entries.sortedByDescending { it.value.at }.forEachIndexed { i, (dialog, mark) ->
            items.add(UItem.asButton(ONE + i, if (mark.block) R.drawable.msg_block else R.drawable.msg_report, named(dialog), getString(mark.kind.title) + if (mark.until in 1..now()) " · " + getString(R.string.NgramAdminOver) else "").also { it.object2 = dialog })
        }
        items.add(UItem.asShadow(getString(R.string.NgramGuardGiveInfo)))
    }

    private fun report(all: List<Reports.Report>) {
        val first = all[0]
        val text = all.take(8).joinToString("\n\n") { one -> getString(one.kind.title) + " · " + one.name + " · " + day(one.date.toLong()) + if (one.words.isEmpty()) "" else "\n" + one.words }
        val close = { Reports.close(currentAccount, all); reports = reports?.minusElement(all); refresh() }
        showDialog(
            AlertDialog.Builder(parentActivity ?: return).setTitle(first.title + (first.username?.let { " @$it" } ?: "")).setMessage(text)
                .setPositiveButton(getString(R.string.NgramGuardDecide)) { _, _ ->
                    // the name and the number were written by a stranger: a warning must not go to somebody else
                    val wait = wait()
                    Reports.find(currentAccount, first) { right ->
                        wait.dismiss()
                        if (!alive) return@find
                        if (right) presentFragment(PersonActivity(listOf(first.dialog), all)) else wrong(getString(R.string.NgramGuardWrongName))
                    }
                }
                .setNegativeButton(getString(R.string.NgramGuardClose)) { _, _ -> close() }.setNeutralButton(getString(R.string.Cancel), null).create()
        )
    }

    /** The open group, the open channel, and what everybody may have. */
    private fun club(items: ArrayList<UItem>) {
        val club = Vault.place(board?.club)
        items.add(UItem.asHeader(getString(R.string.NgramClub)))
        if (club == null) {
            items.add(UItem.asButton(CLUB_CREATE, R.drawable.msg_groups_create, getString(R.string.NgramClubCreate)).accent())
            items.add(UItem.asButton(CLUB_ATTACH, R.drawable.msg_groups, getString(R.string.NgramClubAttach)))
        } else {
            items.add(UItem.asButton(CLUB_OPEN, R.drawable.msg_groups, getString(R.string.NgramServiceOpen), "@" + club.name))
            items.add(UItem.asButton(CLUB_OFF, R.drawable.msg_leave, getString(R.string.NgramClubOff)).red())
        }
        items.add(UItem.asShadow(getString(R.string.NgramClubAdminInfo)))
        val news = Vault.place(board?.news)
        items.add(UItem.asHeader(getString(R.string.NgramNews)))
        items.add(UItem.asButton(NEWS_ATTACH, R.drawable.msg_channel, getString(R.string.NgramNewsAttach), news?.let { "@" + it.name }.orEmpty()))
        if (news != null) {
            items.add(UItem.asButton(NEWS_POST, R.drawable.msg_edit, getString(R.string.NgramNewsPost)).accent())
            for (kind in News.Kind.entries) items.add(UItem.asCheck(NEWS_KIND + kind.ordinal, getString(kind.title)).setChecked(News.on(kind)))
            items.add(UItem.asButton(NEWS_OFF, R.drawable.msg_leave, getString(R.string.NgramNewsOff)).red())
        }
        items.add(UItem.asShadow(getString(R.string.NgramNewsInfo)))
        items.add(UItem.asHeader(getString(R.string.NgramOrders)))
        items.add(UItem.asCheck(ORDERS, getString(R.string.NgramOrdersOn)).setChecked(Orders.on))
        items.add(UItem.asShadow(getString(R.string.NgramOrdersInfo)))
        items.add(UItem.asButton(MAKERS, R.drawable.menu_unlock, getString(R.string.NgramMakers)).accent())
        items.add(UItem.asShadow(getString(R.string.NgramMakersInfo)))
        items.add(UItem.asButton(TRUST, R.drawable.msg_customize, getString(R.string.NgramTrust)))
        items.add(UItem.asShadow(getString(R.string.NgramTrustInfo)))
        items.add(UItem.asHeader(getString(R.string.NgramGiveFree)))
        for (perk in Perk.entries) if (!perk.given && !perk.inner) items.add(UItem.asCheck(FREE + perk.ordinal, getString(perk.title)).setChecked(Board.isFree(perk, board)))
        items.add(UItem.asShadow(getString(R.string.NgramGiveFreeInfo)))
        items.add(UItem.asHeader(getString(R.string.NgramGiveOnly)))
        items.add(UItem.asButton(ONLY_ADD, R.drawable.msg_add, getString(R.string.NgramGiveOnlyAdd)).accent())
        for (name in board?.only.orEmpty()) Feature.entries.find { it.name == name }?.let { items.add(UItem.asButton(ONLY + it.ordinal, R.drawable.menu_unlock, getString(it.title))) }
        items.add(UItem.asShadow(getString(R.string.NgramGiveOnlyInfo)))
    }

    private fun clubClick(id: Int) {
        val only = board?.only.orEmpty().mapNotNull { name -> Feature.entries.find { it.name == name } }
        fun attach(key: String, channel: Boolean) = pick(channel) { dialog ->
            val chat = messagesController.getChat(-dialog)
            val name = chat?.let { org.telegram.messenger.ChatObject.getPublicUsername(it) }
            if (chat == null || name.isNullOrEmpty()) wrong(getString(R.string.NgramClubNeedsName))
            else if (!channel && !chat.megagroup) wrong(getString(R.string.NgramClubNeedsName))
            else run({ Admin.setPlace(key, Vault.Place(name, chat.id), it) }) { again() }
        }
        when (id) {
            MAKERS -> presentFragment(org.ngram.look.MakersActivity())
            TRUST -> presentFragment(org.ngram.look.TrustActivity())
            CLUB_CREATE -> fields(getString(R.string.NgramClubCreate), getString(R.string.NgramClubAdminInfo), listOf(Field("ngram_club", 32))) { (entered) ->
                val name = entered.removePrefix("https://").removePrefix("t.me/").removePrefix("@")
                if (!name.matches(Vault.NAME)) return@fields wrong(getString(R.string.NgramVaultName5))
                val wait = wait()
                Admin.createClub(currentAccount, name) { result, why ->
                    wait.dismiss()
                    again()
                    if (alive) if (why != null) wrong(if ("USERNAME" in why) getString(R.string.NgramVaultTaken) else why) else told(result)
                }
            }
            CLUB_ATTACH -> attach("club", false)
            CLUB_OPEN -> Vault.place(board?.club)?.let { messagesController.openByUserName(it.name, this, 1) }
            CLUB_OFF -> sure(getString(R.string.NgramClubOff), getString(R.string.NgramClubOffSure), getString(R.string.NgramClubOff)) { run({ Admin.setPlace("club", null, it) }) { again() } }
            NEWS_ATTACH -> attach("news", true)
            NEWS_OFF -> run({ Admin.setPlace("news", null, it) }) { again() }
            NEWS_POST -> fields(getString(R.string.NgramNewsPost), getString(R.string.NgramNewsPostInfo), listOf(Field(getString(R.string.NgramAdminNoticeTitle), 100), Field(getString(R.string.NgramAdminNoticeText), 3000, needed = false, lines = 8))) { (title, text) ->
                run({ News.post(currentAccount, title, text, it) }) {}
            }
            ORDERS -> {
                Orders.on = !Orders.on
                refresh()
            }
            ONLY_ADD -> PickSheet(parentActivity ?: return, resourceProvider, getString(R.string.NgramGiveOnly), (Feature.entries - only.toSet()).map { PickSheet.Choice(getString(it.title), it) { context.getDrawable(R.drawable.menu_unlock)!!.mutate().apply { setTint(Theme.getColor(Theme.key_dialogTextBlue2)) } } }, true) { chosen ->
                run({ Admin.setOnly(only + chosen.map { it.value as Feature }, it) }) { again() }
            }.show()
            in NEWS_KIND until NEWS_KIND + 20 -> {
                News.set(News.Kind.entries[id - NEWS_KIND])
                refresh()
            }
            in FREE until ONLY -> {
                val perk = Perk.entries[id - FREE]
                val free = Perk.entries.filter { !it.given && Board.isFree(it, board) }.toSet()
                run({ Admin.setFree(if (perk in free) free - perk else free + perk, it) }) { again() }
            }
            in ONLY until ONLY + 500 -> {
                val feature = Feature.entries[id - ONLY]
                sure(getString(feature.title), getString(R.string.NgramGiveOnlyRemove), getString(R.string.Delete)) { run({ Admin.setOnly(only - feature, it) }) { again() } }
            }
        }
    }

    private fun main(items: ArrayList<UItem>) {
        if (query.isNotEmpty()) return search(items)
        val place = Admin.place
        if (place?.open == false && !Admin.signedIn) {
            items.add(UItem.asButton(SIGN_IN, R.drawable.msg_permissions, getString(R.string.NgramAdminToken)).accent())
            items.add(UItem.asShadow(getString(R.string.NgramVaultNeedsGithub)))
        } else if (Admin.behind) {
            items.add(UItem.asButton(AGAIN, R.drawable.msg_retry, getString(R.string.NgramVaultAgain)).accent())
            items.add(UItem.asShadow(getString(R.string.NgramVaultUnseen)))
        }
        val now = System.currentTimeMillis() / 1000
        fun row(part: Part, value: Any?) {
            items.add(UItem.asButton(OPEN + part.ordinal, part.icon, getString(part.title), value?.toString().orEmpty()))
        }
        attention(items)
        items.add(UItem.asButton(SETUP, R.drawable.msg_link2, getString(R.string.NgramSetup)))
        items.add(UItem.asShadow(getString(R.string.NgramSetupShort)))
        items.add(UItem.asHeader(getString(R.string.NgramAdminForPeople)))
        row(Part.OFFERS, Requests.count)
        row(Part.BADGES, board?.badges?.size)
        row(Part.PEOPLE, board?.people?.size)
        row(Part.KINDS, board?.kinds?.size)
        row(Part.USERS, null)
        row(Part.GUARD, board?.marks?.size)
        items.add(UItem.asShadow(null))
        items.add(UItem.asHeader(getString(R.string.NgramAdminForAll)))
        row(Part.NOTICES, board?.notices?.count { it.until == 0L || it.until > now })
        row(Part.UPDATE, board?.update?.version)
        row(Part.SWITCHES, board?.off?.size)
        row(Part.LINKS, board?.links?.size)
        row(Part.CLUB, null)
        items.add(UItem.asShadow(getString(R.string.NgramAdminInfo)))
        items.add(UItem.asHeader(getString(R.string.NgramAdminForClips)))
        row(Part.CHANNELS, null)
        items.add(UItem.asShadow(null))
        items.add(UItem.asHeader(getString(R.string.NgramAdminForPanel)))
        row(Part.NUMBERS, null)
        row(Part.HEALTH, null)
        row(Part.JOURNAL, null)
        row(Part.HELPERS, board?.helpers?.size)
        row(Part.DATA, null)
        items.add(UItem.asShadow(null))
        if (Admin.signedIn) {
            items.add(UItem.asButton(HISTORY, R.drawable.msg_openin, getString(R.string.NgramAdminHistory)))
            items.add(UItem.asButton(SIGN_OUT, R.drawable.msg_leave, formatString(R.string.NgramSyncSignOut, Admin.name)).red())
            items.add(UItem.asShadow(null))
        } else if (place?.open != false) github(items)
    }

    // badges

    private fun named(dialog: Long): String {
        val known = messagesController.getUserOrChat(dialog)
        return if (known == null) dialog.toString() else DialogObject.getName(known)
    }

    private fun day(at: Long) = TermSheet.moment(at)

    private fun icon(emoji: Long): Drawable = ReadyBadge.of(emoji)?.drawable() ?: AnimatedEmojiDrawable.make(currentAccount, AnimatedEmojiDrawable.CACHE_TYPE_MESSAGES, emoji)

    private fun badges(items: ArrayList<UItem>) {
        items.add(UItem.asButton(ADD, R.drawable.msg_add, getString(R.string.NgramAdminBadgeGive)).accent())
        items.add(UItem.asButton(ADD_NAME, R.drawable.msg_mention, getString(R.string.NgramAdminBadgeName)).accent())
        items.add(UItem.asShadow(getString(R.string.NgramAdminBadgesInfo)))
        val all = board?.badges.orEmpty()
        if (all.isEmpty()) return
        items.add(UItem.asButton(FIND, R.drawable.msg_search, getString(R.string.Search), looking))
        val now = System.currentTimeMillis() / 1000
        items.add(UItem.asShadow(formatString(
            R.string.NgramAdminBadgesCount, all.keys.count { it > 0 }, all.keys.count { it < 0 }, all.values.flatten().count { it.until in now..now + 7 * 86_400L }, all.values.flatten().count { it.until in 1..now },
        )))
        if (all.values.flatten().any { it.until in now..now + 7 * 86_400L }) items.add(UItem.asButton(LONGER, R.drawable.msg_autodelete, getString(R.string.NgramAdminLonger)))
        val shown = all.flatMap { (dialog, list) -> list.map { dialog to it } }.filter { (dialog, badge) ->
            looking.isEmpty() || listOf(dialog.toString(), named(dialog), badge.name, badge.about, Admin.memo(dialog)).any { it?.contains(looking, true) == true }
        }
        var row = 0
        for ((name, group) in shown.groupBy { it.second.name ?: getString(R.string.NgramBadgeNoText) }.entries.sortedByDescending { it.value.size }) {
            items.add(UItem.asHeader("$name · ${group.size}"))
            for ((dialog, badge) in group.sortedBy { named(it.first) }) {
                val more = listOfNotNull(
                    if (badge.until == 0L) null else if (badge.until < now) getString(R.string.NgramAdminOver) else formatString(R.string.NgramAdminUntil, day(badge.until)),
                    Admin.memo(dialog).ifEmpty { null },
                )
                items.add(UItem.asButton(ONE + row++, icon(badge.emoji), (listOf(named(dialog)) + more).joinToString(" · ")).also { it.object2 = dialog })
            }
            items.add(UItem.asShadow(null))
        }
    }

    private fun profile(dialog: Long) {
        if (messagesController.getUserOrChat(dialog) == null) return wrong(getString(R.string.NgramAdminUnknown))
        presentFragment(ProfileActivity.of(dialog))
    }

    private fun copy(text: String?) {
        AndroidUtilities.addToClipboard(text)
        BulletinFactory.of(this).createCopyBulletin(getString(R.string.TextCopied)).show()
    }

    private fun pick(channelsOnly: Boolean = false, then: (Long) -> Unit) {
        val list = DialogsActivity(Bundle().apply {
            putBoolean("onlySelect", true)
            putBoolean("checkCanWrite", false)
            putInt("dialogsType", if (channelsOnly) DialogsActivity.DIALOGS_TYPE_CHANNELS_ONLY else DialogsActivity.DIALOGS_TYPE_DEFAULT)
        })
        list.setDelegate { fragment, chats, _, _, _, _, _, _ ->
            val dialog = chats.firstOrNull()?.dialogId
            fragment.finishFragment()
            if (dialog != null && !DialogObject.isEncryptedDialog(dialog)) settled { then(dialog) }
            true
        }
        presentFragment(list)
    }

    /** Telegram drops a window that comes while the screens still move, and on a slow phone they move for long. */
    private fun settled(action: () -> Unit) {
        val layout = parentLayout
        when {
            !alive || layout == null -> Unit
            layout.checkTransitionAnimation() || layout.isTransitionAnimationInProgress || layout.isSwipeInProgress ->
                AndroidUtilities.runOnUIThread({ settled(action) }, 50)
            else -> action()
        }
    }

    /** Names, links and numbers in any order; asked for one after another. */
    private fun find(entered: String, then: (List<Long>) -> Unit) {
        val names = entered.split(Regex("[\\s,;]+")).map { it.removePrefix("https://").removePrefix("t.me/").removePrefix("@") }.filter(String::isNotEmpty).distinct().take(50)
        val found = LinkedHashSet<Long>()
        val lost = ArrayList<String>()
        val wait = wait()
        fun next(i: Int) {
            if (i == names.size) {
                wait.dismiss()
                if (!alive) return
                if (lost.isNotEmpty()) wrong(formatString(R.string.NgramAdminNotFound, lost.joinToString()))
                if (found.isNotEmpty()) then(found.toList())
                return
            }
            names[i].toLongOrNull()?.let {
                found.add(it)
                return next(i + 1)
            }
            messagesController.userNameResolver.resolve(names[i]) { id ->
                // the answer for a name that nobody has is a very large number
                if (id == null || id == 0L || id == Long.MAX_VALUE) lost.add(names[i]) else found.add(id)
                next(i + 1)
            }
        }
        next(0)
    }

    private fun titled(dialogs: List<Long>) = if (dialogs.size == 1) named(dialogs[0]) else formatString(R.string.NgramAdminMany, dialogs.size)

    /** One of the badges that come with the app, one of the admin's own kinds, or any emoji of Telegram. */
    private fun badge(dialogs: List<Long>, now: Board.Badge?) = choose(titled(dialogs), true) { emoji, key, kind ->
        when {
            emoji == 0L -> emoji(titled(dialogs), now?.takeIf { ReadyBadge.of(it.emoji) == null }) { number, text -> words(dialogs, Board.Badge(number, text, now?.about, now?.link, now?.until ?: 0)) }
            // the words of a kind come from the kind until there are others
            key != null -> words(dialogs, Board.Badge(emoji, null, null, null, now?.until ?: 0, key), kind)
            else -> words(dialogs, Board.Badge(emoji, null, now?.about, now?.link, now?.until ?: 0))
        }
    }

    private fun choose(title: String, withKinds: Boolean, then: (Long, String?, Board.Badge?) -> Unit) {
        val activity = parentActivity ?: return
        var dialogView: AlertDialog? = null
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        fun row(icon: Drawable, words: String, action: () -> Unit) {
            val view = TextView(activity).apply {
                text = words
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
                setTextColor(Theme.getColor(Theme.key_dialogTextBlack))
                gravity = Gravity.CENTER_VERTICAL or (if (LocaleController.isRTL) Gravity.RIGHT else Gravity.LEFT)
                icon.setBounds(0, 0, dp(28f), dp(28f))
                if (LocaleController.isRTL) setCompoundDrawables(null, null, icon, null) else setCompoundDrawables(icon, null, null, null)
                compoundDrawablePadding = dp(16f)
                setPadding(dp(22f), 0, dp(22f), 0)
                background = Theme.getSelectorDrawable(false)
                setOnClickListener {
                    dialogView?.dismiss()
                    action()
                }
                if (icon is AnimatedEmojiDrawable) {
                    addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) = icon.addView(v)
                        override fun onViewDetachedFromWindow(v: View) = icon.removeView(v)
                    })
                }
            }
            box.addView(view, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48))
        }
        val star = activity.getDrawable(R.drawable.msg_emoji_stickers)!!.mutate().apply { setTint(Theme.getColor(Theme.key_dialogTextBlue2)) }
        row(star, getString(R.string.NgramAdminBadgeEmoji)) { then(0, null, null) }
        if (withKinds) for ((key, kind) in board?.kinds.orEmpty()) row(icon(kind.emoji), kind.text ?: getString(R.string.NgramBadgeNoText)) { then(kind.emoji, key, kind) }
        for (ready in ReadyBadge.entries) row(ready.drawable(), ready.words) { then(ready.number, null, null) }
        dialogView = AlertDialog.Builder(activity).setTitle(title).setView(ScrollView(activity).apply { addView(box) }).setNegativeButton(getString(R.string.Cancel), null).create()
        showDialog(dialogView)
    }

    private fun emoji(name: String, now: Board.Badge?, then: (Long, String?) -> Unit) {
        val shown = now?.let { BadgeDTO(it.emoji, it.text) }
        SupporterBadgeEditSheet.show(this, null, name, shown) { badge, saved ->
            saved.run(true)
            AndroidUtilities.runOnUIThread({ settled { then(badge.documentId, badge.text) } }, 250)
        }
    }

    /** The name, the description for the profile, a link, how long, and a remark for the admin; all of them may stay empty. */
    private fun words(dialogs: List<Long>, badge: Board.Badge, kind: Board.Badge? = board?.kinds?.get(badge.kind)) {
        val now = System.currentTimeMillis() / 1000
        // what came from the kind is only a hint, so that it goes on following the kind
        fun own(mine: String?, common: String?) = mine?.takeIf { it != common }
        val term = TermRow(R.string.NgramAdminBadgeTerm, badge.until)
        fields(
            titled(dialogs), getString(R.string.NgramAdminBadgeText),
            listOf(
                Field(kind?.text ?: ReadyBadge.of(badge.emoji)?.words ?: getString(R.string.NgramAdminBadgeTitle), 200, needed = false),
                Field(kind?.about ?: getString(R.string.NgramAdminBadgeAbout), 600, needed = false, lines = 5),
                Field(kind?.link ?: getString(R.string.NgramAdminBadgeLink), 400, needed = false),
                Field(getString(R.string.NgramAdminBadgeMemo), 200, needed = false),
            ),
            start = listOf(own(badge.text, kind?.text), own(badge.about, kind?.about), own(badge.link, kind?.link), dialogs.singleOrNull()?.let(Admin::memo)),
            top = term.view,
        ) { (text, about, link, memo) ->
            if (wrongLink(link)) return@fields
            val until = term.end()
            val given = Board.Badge(badge.emoji, text, about, link, until, badge.kind)
            val name = text.ifEmpty { kind?.text ?: ReadyBadge.of(badge.emoji)?.words ?: getString(R.string.NgramBadgeNoText) }
            val what = name + ":\n" + dialogs.joinToString("\n") { named(it) + " " + it } + if (until > 0) "\n" + formatString(R.string.NgramAdminUntil, day(until)) else ""
            run({ Admin.giveBadge(dialogs, given, memo, what, it) }) { again() }
        }
    }

    private fun wrongLink(link: String): Boolean {
        if (link.isEmpty() || link.startsWith("https://")) return false
        wrong(getString(R.string.NgramAdminNoticeLink))
        return true
    }

    // kinds of badges

    private fun kinds(items: ArrayList<UItem>) {
        items.add(UItem.asButton(ADD, R.drawable.msg_add, getString(R.string.NgramAdminKindNew)).accent())
        items.add(UItem.asShadow(getString(R.string.NgramAdminKindsInfo)))
        val all = board?.kinds?.entries?.toList().orEmpty()
        if (all.isEmpty()) return
        all.forEachIndexed { i, (key, kind) ->
            val count = board?.badges?.values?.count { all -> all.any { it.kind == key } } ?: 0
            items.add(UItem.asButton(ONE + i, icon(kind.emoji), (kind.text ?: getString(R.string.NgramBadgeNoText)) + " · " + count).also { it.object2 = key })
        }
        items.add(UItem.asShadow(null))
    }

    private fun kind(key: String, badge: Board.Badge) = fields(
        getString(R.string.NgramAdminKind), null,
        listOf(
            Field(getString(R.string.NgramAdminBadgeTitle), 200), Field(getString(R.string.NgramAdminBadgeAbout), 600, needed = false, lines = 5),
            Field(getString(R.string.NgramAdminBadgeLink), 400, needed = false),
        ),
        start = listOf(badge.text, badge.about, badge.link),
    ) { (text, about, link) -> if (!wrongLink(link)) run({ Admin.saveKind(key, Board.Badge(badge.emoji, text, about, link), it) }) { again() } }

    private fun newKind(key: String, now: Board.Badge?) = choose(getString(R.string.NgramAdminKind), false) { emoji, _, _ ->
        if (emoji == 0L) emoji(getString(R.string.NgramAdminKind), now) { number, text -> kind(key, Board.Badge(number, text ?: now?.text, now?.about, now?.link)) }
        else kind(key, Board.Badge(emoji, now?.text ?: ReadyBadge.of(emoji)?.words, now?.about, now?.link))
    }

    // notices

    private fun notices(items: ArrayList<UItem>) {
        items.add(UItem.asButton(ADD, R.drawable.msg_add, getString(R.string.NgramAdminNoticeNew)).accent())
        items.add(UItem.asShadow(getString(R.string.NgramAdminNoticesInfo)))
        val now = System.currentTimeMillis() / 1000
        val groups = board?.notices.orEmpty().groupBy { if (it.until in 1..now) R.string.NgramAdminOver else if (it.time > now) R.string.NgramAdminWaiting else R.string.NgramAdminShown }
        for (title in listOf(R.string.NgramAdminWaiting, R.string.NgramAdminShown, R.string.NgramAdminOver)) {
            val list = groups[title] ?: continue
            items.add(UItem.asHeader(getString(title)))
            for (notice in list) items.add(
                UItem.asButton(ONE + (notice.id.hashCode() and 0xFFFFFF), notice.title.ifBlank { notice.text.take(40) }, day(notice.time)).also { it.`object` = notice }
            )
            items.add(UItem.asShadow(null))
        }
    }

    private fun one(notice: Board.Notice) = menu(
        notice.title.ifBlank { notice.text.take(60) },
        listOf(
            Triple(R.string.NgramAdminPreview, R.drawable.msg_views) { Board.show(notice) },
            Triple(R.string.Edit, R.drawable.msg_edit) { presentFragment(AdminActivity(Part.NOTICE, notice)) },
            Triple(R.string.NgramAdminNoticeAgain, R.drawable.msg_retry) { presentFragment(AdminActivity(Part.NOTICE, notice.copy(id = "", from = 0, until = 0))) },
            Triple(R.string.NgramAdminNoticeDelete, R.drawable.msg_delete) {
                sure(notice.title.ifBlank { getString(R.string.NgramNotice) }, getString(R.string.NgramAdminNoticeGone), getString(R.string.Delete)) { run({ Admin.withdraw(notice, it) }) { again() } }
            },
        ),
    )

    private fun Board.Notice.copy(
        id: String = this.id, at: Long = this.at, title: String = this.title, text: String = this.text, url: String? = this.url, button: String? = this.button, from: Long = this.from, until: Long = this.until,
        min: String? = this.min, max: String? = this.max, languages: Set<String> = this.languages, loud: Boolean = this.loud, share: Int = this.share,
    ) = Board.Notice(id, at, title, text, url, button, from, until, min, max, languages, loud, share)

    private fun editor(items: ArrayList<UItem>) {
        val notice = draft ?: Board.Notice("", System.currentTimeMillis() / 1000, "", "", null).also { draft = it }
        items.add(UItem.asButton(TEXT, R.drawable.msg_edit, notice.title.ifBlank { getString(R.string.NgramAdminNoticeWrite) }))
        items.add(UItem.asShadow(notice.text.ifBlank { null }))
        items.add(UItem.asButton(LINK, R.drawable.msg_link2, notice.button ?: getString(R.string.NgramAdminNoticeButton), notice.url?.removePrefix("https://")?.take(24).orEmpty()))
        items.add(UItem.asCheck(LOUD, getString(R.string.NgramAdminNoticeLoud)).setChecked(notice.loud))
        items.add(UItem.asShadow(getString(R.string.NgramAdminNoticeLoudInfo)))
        items.add(UItem.asButton(FROM, R.drawable.msg_calendar2, getString(R.string.NgramAdminNoticeFrom), starts(notice)))
        items.add(UItem.asButton(UNTIL, R.drawable.msg_autodelete, getString(R.string.NgramAdminNoticeUntil), ends(notice)))
        items.add(UItem.asButton(VERSIONS, R.drawable.msg_settings, getString(R.string.NgramAdminNoticeVersions), if (notice.min == null && notice.max == null) getString(R.string.NgramAdminEverybody) else "${notice.min ?: "…"} – ${notice.max ?: "…"}"))
        items.add(UItem.asButton(LANGUAGES, R.drawable.msg_language, getString(R.string.NgramAdminNoticeLanguages), notice.languages.sorted().joinToString().ifEmpty { getString(R.string.NgramAdminEverybody) }))
        items.add(UItem.asButton(SHARE, R.drawable.msg_groups, getString(R.string.NgramAdminNoticeShare), if (notice.share >= 100) getString(R.string.NgramAdminEverybody) else "${notice.share}%"))
        items.add(UItem.asShadow(getString(R.string.NgramAdminNoticeShareInfo)))
        items.add(UItem.asButton(PREVIEW, R.drawable.msg_views, getString(R.string.NgramAdminPreview)))
        items.add(UItem.asButton(SAVE, R.drawable.msg_send, getString(R.string.NgramAdminNoticePublish)).accent())
        items.add(UItem.asShadow(getString(R.string.NgramAdminNoticesInfo)))
    }

    // what was chosen for the notice is counted from the moment it is published
    private var wait: Long? = null
    private var last: Long? = null

    private fun now() = System.currentTimeMillis() / 1000

    private fun timed(notice: Board.Notice): Board.Notice {
        val from = wait?.let { if (it == 0L) 0 else now() + it } ?: notice.from
        val until = last?.let { if (it == 0L) 0 else maxOf(now(), from) + it } ?: notice.until
        return notice.copy(at = if (notice.id.isEmpty()) now() else notice.at, from = from, until = until)
    }

    private fun starts(notice: Board.Notice) = wait?.takeIf { it > 0 }?.let(TermSheet::after)
        ?: if (wait == null && notice.from > 0) day(notice.from) else getString(R.string.NgramAdminAtOnce)

    private fun ends(notice: Board.Notice) = last?.takeIf { it > 0 }?.let(TermSheet::after)
        ?: if (last == null && notice.until > 0) day(notice.until) else getString(R.string.NgramAdminForever)

    /** Shown by itself: as a window of the screen it would close the one it was opened from. */
    private fun term(title: Int, nothing: Int, seconds: Long, from: () -> Long = ::now, done: (Long) -> Unit) {
        val activity = parentActivity ?: return
        TermSheet(activity, resourceProvider, getString(title), getString(nothing), seconds.coerceAtLeast(0), from) { if (alive) done(it) }.show()
    }

    /** The line of an entry window that says how long; [until] is how it was before. */
    private inner class TermRow(private val title: Int, private val until: Long) {
        private var chosen: Long? = null
        private val cell: TextSettingsCell = TextSettingsCell(parentActivity).apply {
            background = Theme.getSelectorDrawable(false)
            setOnClickListener { view ->
                view.rootView.findFocus()?.let(AndroidUtilities::hideKeyboard)
                term(title, R.string.NgramAdminForever, chosen ?: (until - now())) {
                    chosen = it
                    say()
                }
            }
        }
        val view: View get() = cell.also { say() }

        /** The moment it ends, 0 is never. */
        fun end() = chosen?.let { if (it == 0L) 0 else now() + it } ?: until.takeIf { it > now() } ?: 0

        private fun say() = cell.setTextAndValue(
            getString(title), chosen?.takeIf { it > 0 }?.let(TermSheet::span) ?: if (chosen == null && until > now()) day(until) else getString(R.string.NgramAdminForever), false,
        )
    }

    private fun edit(id: Int) {
        val notice = draft ?: return
        fun put(new: Board.Notice) {
            draft = new
            refresh()
        }
        val now = System.currentTimeMillis() / 1000
        when (id) {
            TEXT -> fields(
                getString(R.string.NgramAdminNotice), null, listOf(Field(getString(R.string.NgramAdminNoticeTitle), 100), Field(getString(R.string.NgramAdminNoticeText), 1500, lines = 8)),
                start = listOf(notice.title, notice.text),
            ) { (title, text) -> put(notice.copy(title = title, text = text)) }
            LINK -> fields(
                getString(R.string.NgramAdminNoticeButton), null, listOf(Field("https://", 400, needed = false), Field(getString(R.string.Open), 30, needed = false)), start = listOf(notice.url, notice.button),
            ) { (url, button) -> if (!wrongLink(url)) put(notice.copy(url = url.ifEmpty { null }, button = button.ifEmpty { null })) }
            LOUD -> put(notice.copy(loud = !notice.loud))
            SHARE -> SHARES.let { all -> org.ngram.ui.Pick.one(context, resourceProvider, getString(R.string.NgramAdminNoticeShare), all.map { if (it == 100) getString(R.string.NgramAdminEverybody) else "$it%" }, all.indexOf(notice.share)) { put(notice.copy(share = all[it])) }?.show() }
            FROM -> term(R.string.NgramAdminNoticeFrom, R.string.NgramAdminAtOnce, wait ?: (notice.from - now)) {
                wait = it
                refresh()
            }
            UNTIL -> term(R.string.NgramAdminNoticeUntil, R.string.NgramAdminForever, last ?: (notice.until - maxOf(now, notice.from)), { maxOf(now(), timed(notice).from) }) {
                last = it
                refresh()
            }
            VERSIONS -> fields(
                getString(R.string.NgramAdminNoticeVersions), getString(R.string.NgramAdminNoticeVersionsInfo), listOf(Field(BuildConfig.NGRAM_VERSION, 12, needed = false), Field(BuildConfig.NGRAM_VERSION, 12, needed = false)),
                start = listOf(notice.min, notice.max),
            ) { (min, max) -> put(notice.copy(min = min.ifEmpty { null }, max = max.ifEmpty { null })) }
            LANGUAGES -> fields(getString(R.string.NgramAdminNoticeLanguages), getString(R.string.NgramAdminNoticeLanguagesInfo), listOf(Field("ru uk en", 80, needed = false)), start = listOf(notice.languages.joinToString(" "))) { (all) ->
                put(notice.copy(languages = all.lowercase().split(Regex("[^a-z]+")).filter { it.length in 2..3 }.toSet()))
            }
            PREVIEW -> if (notice.title.isEmpty()) edit(TEXT) else Board.show(notice)
            SAVE -> if (notice.title.isEmpty()) edit(TEXT) else sure(notice.title, notice.text + "\n\n" + getString(R.string.NgramAdminNoticeSure), getString(R.string.NgramAdminNoticePublish)) {
                run({ Admin.publish(timed(notice), it) }) { finishFragment() }
            }
        }
    }

    // functions, versions, links, helpers

    private fun switches(items: ArrayList<UItem>) {
        val off = off ?: return
        if (off.keys != board!!.off.keys.mapNotNullTo(HashSet()) { name -> Feature.entries.find { it.name == name } }) {
            items.add(UItem.asButton(SAVE, R.drawable.msg_saved, getString(R.string.NgramAdminOffSave)).accent())
        }
        items.add(UItem.asShadow(getString(R.string.NgramAdminOffInfo)))
        for (group in FeatureGroup.entries) {
            val all = Feature.entries.filter { it.group == group }
            if (all.isEmpty()) continue
            items.add(UItem.asHeader(getString(group.title)))
            for (feature in all) items.add(UItem.asCheck(ONE + feature.ordinal, getString(feature.title)).setChecked(feature !in off))
            items.add(UItem.asShadow(null))
        }
    }

    private fun saveSwitches() {
        val off = off ?: return
        val new = off.filterKeys { it.name !in board!!.off }
        if (new.isEmpty()) {
            return sure(getString(R.string.NgramAdminOff), getString(R.string.NgramAdminOffNone), getString(R.string.NgramAdminOffSave)) { run({ Admin.switchOff(off.values, it) }) { again() } }
        }
        val term = TermRow(R.string.NgramAdminOffTerm, 0)
        fields(
            getString(R.string.NgramAdminOff), formatString(R.string.NgramAdminOffSure, new.keys.joinToString { getString(it.title) }),
            listOf(Field(getString(R.string.NgramAdminOffWhy), 300, needed = false, lines = 3), Field(getString(R.string.NgramAdminOffUntil), 12, needed = false)),
            top = term.view,
        ) { (why, until) ->
            for (feature in new.keys) off[feature] = Board.Off(feature.name, why, until, term.end())
            run({ Admin.switchOff(off.values, it) }) { again() }
        }
    }

    private fun update(items: ArrayList<UItem>) {
        val update = board?.update
        items.add(UItem.asButton(ADD, R.drawable.msg_edit, getString(R.string.NgramAdminUpdateAsk), update?.version.orEmpty()).accent())
        if (update != null) items.add(UItem.asButton(REMOVE, R.drawable.msg_cancel, getString(R.string.NgramAdminUpdateStop)).red())
        items.add(UItem.asShadow(getString(R.string.NgramAdminUpdateInfo)))
    }

    private fun askToUpdate() = fields(
        getString(R.string.NgramAdminUpdateAsk), getString(R.string.NgramAdminUpdateInfo),
        listOf(Field(BuildConfig.NGRAM_VERSION, 12), Field(getString(R.string.NgramUpdateNeeded), 500, needed = false, lines = 4)), start = listOf(board?.update?.version, board?.update?.text),
    ) { (version, text) ->
        if (!version.matches(Regex("\\d+(\\.\\d+)*"))) return@fields wrong(getString(R.string.NgramAdminOffUntil))
        run({ Admin.askToUpdate(Board.Update(version, text), it) }) { again() }
    }

    private fun links(items: ArrayList<UItem>) {
        items.add(UItem.asButton(ADD, R.drawable.msg_add, getString(R.string.NgramAdminLinkAdd)).accent())
        items.add(UItem.asButton(READY, R.drawable.msg_link2, getString(R.string.NgramAdminLinkReady)))
        val all = board?.links.orEmpty()
        if (all.isNotEmpty()) items.add(UItem.asButton(CHECK, R.drawable.msg_retry, getString(R.string.NgramAdminLinkCheck)))
        items.add(UItem.asShadow(getString(R.string.NgramAdminLinksInfo)))
        all.forEachIndexed { i, link -> items.add(UItem.asButton(ONE + i, Links.icon(link.url), (Links.state(link.url) ?: "") + link.title, link.url.removePrefix("https://").take(28))) }
        if (all.isNotEmpty()) items.add(UItem.asShadow(null))
    }

    private fun link(at: Int?, ready: Board.Link? = null) {
        val all = board?.links.orEmpty()
        val now = at?.let(all::getOrNull)
        val start = now ?: ready
        fields(
            getString(R.string.NgramAdminLinkAdd), getString(R.string.NgramAdminLinkAsk),
            listOf(Field(getString(R.string.NgramAdminNoticeTitle), 60), Field("@name, t.me/name, site.com", 400), Field(getString(R.string.NgramAdminLinkAbout), 160, needed = false, lines = 3)),
            start = listOf(start?.title, start?.url, start?.about),
        ) { (title, entered, about) ->
            val url = Edits.link(entered) ?: return@fields wrong(getString(R.string.NgramAdminLinkWrong))
            if (all.any { it !== now && Links.same(it.url, url) }) return@fields wrong(getString(R.string.NgramAdminLinkTwice))
            if (now == null && all.size >= Board.MOST_LINKS) return@fields wrong(formatString(R.string.NgramAdminLinkMany, Board.MOST_LINKS))
            val new = Board.Link(title, url, about.ifEmpty { null })
            run({ Admin.setLinks(if (now == null) all + new else all.map { if (it === now) new else it }, it) }) { again() }
        }
    }

    private fun readyLinks() = menu(getString(R.string.NgramAdminLinkReady), Links.READY.map { (title, icon, start) -> Triple(title, icon) { link(null, Board.Link(getString(title), start)) } })

    private fun checkLinks() {
        val wait = wait()
        Links.check(board?.links.orEmpty().map { it.url }) { bad ->
            wait.dismiss()
            if (!alive) return@check
            refresh()
            if (bad == 0) BulletinFactory.of(this).createSimpleBulletin(R.raw.done, getString(R.string.NgramAdminLinkGood)).show() else wrong(formatString(R.string.NgramAdminLinkBad, bad))
        }
    }

    /** Badges that end in a week stay for 30 days more. */
    private fun longer() = sure(getString(R.string.NgramAdminLonger), getString(R.string.NgramAdminLongerSure), getString(R.string.NgramAdminLonger)) { run({ Admin.longer(30, it) }) { again() } }

    private fun helpers(items: ArrayList<UItem>) {
        items.add(UItem.asButton(ADD, R.drawable.msg_add, getString(R.string.NgramAdminHelperAdd)).accent())
        items.add(UItem.asShadow(getString(R.string.NgramAdminHelpersInfo)))
        val all = board?.helpers.orEmpty()
        all.forEachIndexed { i, id -> items.add(UItem.asButton(ONE + i, named(id), id.toString()).also { it.object2 = id }) }
        if (all.isNotEmpty()) items.add(UItem.asShadow(null))
    }

    // the channels of the feed

    private fun channels(items: ArrayList<UItem>) {
        items.add(UItem.asButton(ADD, R.drawable.msg_add, getString(R.string.NgramAdminChannelAdd)).accent())
        items.add(UItem.asShadow(getString(R.string.NgramAdminChannelsInfo)))
        val list = channels.orEmpty()
        if (list.isEmpty()) return
        list.forEachIndexed { i, channel ->
            val topics = channel.optJSONArray("topics").strings().mapNotNull { name -> ClipsTopic.entries.find { it.name == name } }.joinToString { getString(it.title) }
            items.add(UItem.asButton(ONE + i, "@" + channel.optString("name"), topics).also { it.`object` = channel.optString("name") })
        }
        items.add(UItem.asShadow(null))
    }

    private fun channel() = fields(getString(R.string.NgramAdminChannelAdd), getString(R.string.NgramAdminChannelAddInfo), listOf(Field("@channel", 40), Field(getString(R.string.NgramAdminChannelLanguage), 3, needed = false))) { (entered, language) ->
        val name = entered.trim().removePrefix("https://").removePrefix("t.me/").removePrefix("@")
        if (!name.matches(Regex("[A-Za-z][A-Za-z0-9_]{3,31}"))) return@fields wrong(getString(R.string.NoUsernameFound))
        val topics = ClipsTopic.entries.sortedBy { getString(it.title) }
        val marked = BooleanArray(topics.size)
        val box = LinearLayout(parentActivity).apply { orientation = LinearLayout.VERTICAL }
        topics.forEachIndexed { i, topic ->
            val cell = org.telegram.ui.Cells.CheckBoxCell(parentActivity, 1, resourceProvider)
            cell.setText(getString(topic.title), "", false, i + 1 < topics.size)
            cell.background = Theme.getSelectorDrawable(false)
            cell.setPadding(dp(8f), 0, dp(8f), 0)
            cell.setOnClickListener {
                marked[i] = !marked[i]
                cell.setChecked(marked[i], true)
            }
            box.addView(cell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48))
        }
        showDialog(
            AlertDialog.Builder(parentActivity).setTitle("@$name").setView(ScrollView(parentActivity).apply { addView(box) })
                .setPositiveButton(getString(R.string.Add)) { _, _ ->
                    val picked = topics.filterIndexed { i, _ -> marked[i] }.map { it.name }
                    if (picked.isEmpty()) wrong(getString(R.string.NgramAdminChannelTopic))
                    else run({ Admin.addChannel(name, picked, language.trim().lowercase().takeIf { it.matches(Regex("[a-z]{2,3}")) }, it) }) { load() }
                }.setNegativeButton(getString(R.string.Cancel), null).create()
        )
    }

    // numbers, the journal, the data

    private fun numbers(items: ArrayList<UItem>) {
        val board = board
        fun line(name: CharSequence, value: Any) = items.add(UItem.asButton(NOTHING, name, value.toString()))
        fun grown(what: Stats.What) {
            val days = Stats.days(what)
            for ((title, count) in listOf(R.string.NgramStatsDay to 1, R.string.NgramStatsWeek to 7, R.string.NgramStatsMonth to 30)) Stats.growth(days, count)?.let { line(getString(title), if (it > 0) "+$it" else it.toString()) }
        }
        fun drawn(what: Stats.What) {
            val last = Stats.daily(Stats.days(what), 30)
            if (last.any { it > 0 }) items.add(UItem.asCustom(DAYS + what.ordinal, DaysView(context, last, resourceProvider)))
        }
        clubNumbers?.let { club ->
            items.add(UItem.asHeader(getString(R.string.NgramStatsPeople)))
            line(getString(R.string.NgramUsersMembers), club.members)
            grown(Stats.What.MEMBERS)
            drawn(Stats.What.MEMBERS)
            for ((tag, title) in listOf(Club.Tag.LOOK to R.string.NgramUsersLooks, Club.Tag.THANKS to R.string.NgramStatsThanks, Club.Tag.GUEST to R.string.NgramStatsGuests, Club.Tag.IDEA to R.string.NgramStatsIdeas, Club.Tag.REPORT to R.string.NgramStatsProblems, Club.Tag.SEALED to R.string.NgramGuardReports)) line(getString(title), club.letters[tag] ?: 0)
            items.add(UItem.asShadow(getString(R.string.NgramStatsInfo)))
        }
        if (board != null) {
            items.add(UItem.asHeader(getString(R.string.NgramStatsGiven)))
            val badges = board.badges.values.flatten().filter { it.until == 0L || it.until > now() }
            line(getString(R.string.NgramStatsPeopleWith), board.badges.keys.union(board.people.keys).size)
            line(getString(R.string.NgramAdminBadges), badges.size)
            line(getString(R.string.NgramGiveMedals), board.people.values.sumOf { it.look.medals.size })
            line(getString(R.string.NgramGiveFeatures), board.people.values.sumOf { it.open.size })
            items.add(UItem.asShadow(badges.groupingBy { it.name ?: getString(R.string.NgramBadgeNoText) }.eachCount().entries.sortedByDescending { it.value }.take(8).joinToString("\n") { "${it.key}: ${it.value}" }.ifEmpty { null }))
            val marks = board.marks.values.filter { it.until == 0L || it.until > now() }
            if (marks.isNotEmpty()) {
                items.add(UItem.asHeader(getString(R.string.NgramGuardMarks)))
                for ((kind, some) in marks.groupBy { it.kind }.entries.sortedByDescending { it.value.size }) line(getString(kind.title), some.size)
                items.add(UItem.asShadow(null))
            }
        }
        if (!Admin.signedIn) return github(items)
        val all = numbers ?: return
        items.add(UItem.asHeader("GitHub"))
        items.add(UItem.asButton(PAGE, getString(R.string.NgramAdminStars), all.stars.toString()))
        items.add(UItem.asButton(PAGE, getString(R.string.NgramAdminForks), all.forks.toString()))
        items.add(UItem.asButton(ISSUES, getString(R.string.NgramAdminIssues), all.issues.toString()))
        items.add(UItem.asButton(HISTORY, getString(R.string.NgramAdminPushed), all.pushed))
        items.add(UItem.asShadow(all.latest.joinToString("\n").ifEmpty { null }))
        items.add(UItem.asHeader(getString(R.string.NgramAdminDownloaded)))
        grown(Stats.What.DOWNLOADS)
        drawn(Stats.What.DOWNLOADS)
        all.downloads.forEachIndexed { i, (version, count) -> items.add(UItem.asButton(RELEASE + i, "Ngram $version", count.toString())) }
        items.add(UItem.asShadow(formatString(R.string.NgramAdminDownloadsAll, all.downloads.sumOf { it.second })))
    }

    private fun journal(items: ArrayList<UItem>) {
        val all = Admin.journal().filter { looking.isEmpty() || it.what.contains(looking, true) || getString(it.act.title).contains(looking, true) }
        items.add(UItem.asButton(FIND, R.drawable.msg_search, getString(R.string.Search), looking))
        items.add(UItem.asShadow(getString(if (all.isEmpty()) R.string.NgramAdminJournalEmpty else R.string.NgramAdminJournalInfo)))
        all.forEachIndexed { i, entry ->
            items.add(UItem.asButton(ONE + i, listOf(getString(entry.act.title), entry.what.lineSequence().first()).filter(String::isNotEmpty).joinToString(": "), LocaleController.stringForMessageListDate(entry.at)).also { it.`object` = entry })
        }
        if (all.isNotEmpty()) items.add(UItem.asShadow(null))
    }

    private var health: MutableMap<Health.What, Health.Answer>? = null

    private fun checkHealth() {
        health = LinkedHashMap()
        refresh()
        Health.check(board ?: return) { what, answer ->
            health?.put(what, answer)
            refresh()
        }
    }

    private fun health(items: ArrayList<UItem>) {
        if (board == null) return
        if (health == null) AndroidUtilities.runOnUIThread { if (alive && health == null) checkHealth() }
        for (what in Health.What.entries) {
            val answer = health?.get(what)
            val row = UItem.asButton(FOUND_HEALTH, what.icon, getString(what.title), if (answer == null) "…" else if (answer.good == true) "✓" else if (answer.good == false) "✕" else "–")
            items.add(if (answer?.good == false) row.red() else row)
            if (answer != null && answer.good != true) items.add(UItem.asShadow(answer.words))
        }
        items.add(UItem.asShadow(getString(R.string.NgramHealthInfo)))
    }

    /** What has been done and how things grew, as a table for any program. */
    private fun export() {
        fun cell(text: Any?) = "\"" + text.toString().replace("\"", "\"\"").replace('\n', ' ') + "\""
        val text = StringBuilder("\uFEFF")
        Admin.journal().forEach { text.append(listOf(day(it.at), getString(it.act.title), it.what).joinToString(";", transform = ::cell)).append("\r\n") }
        for (what in Stats.What.entries) for ((day, value) in Stats.days(what).toSortedMap()) text.append(listOf(java.time.LocalDate.ofEpochDay(day), what.key, value).joinToString(";", transform = ::cell)).append("\r\n")
        val file = java.io.File(AndroidUtilities.getCacheDir(), "ngram-admin-${java.time.LocalDate.now()}.csv")
        file.writeText(text.toString())
        org.ngram.ui.Cards.share(this, file, "text/csv")
    }

    // the search over the whole panel

    private var query = ""

    override fun createView(context: android.content.Context): View = super.createView(context).also {
        if (part == Part.MAIN) actionBar.createMenu().addItem(SEARCH_ID, R.drawable.outline_header_search).setIsSearchField(true)
            .setActionBarMenuItemSearchListener(object : org.telegram.ui.ActionBar.ActionBarMenuItem.ActionBarMenuItemSearchListener() {
                override fun onSearchCollapse() = look("")
                override fun onTextChanged(editText: android.widget.EditText) = look(editText.text.toString().trim())
            }).setSearchFieldHint(getString(R.string.Search))
    }

    private fun look(words: String) {
        if (query == words) return
        query = words
        refresh()
        listView.scrollToPosition(0)
    }

    private var foundRows = emptyList<() -> Unit>()

    /** Parts, people, notices, links and the journal in one list. */
    private fun search(items: ArrayList<UItem>) {
        val acts = ArrayList<() -> Unit>()
        fun has(vararg texts: String?) = texts.any { it?.contains(query, true) == true }
        fun add(icon: Int, text: String, value: String = "", act: () -> Unit) {
            items.add(UItem.asButton(FOUND + acts.size, icon, text, value))
            acts.add(act)
        }
        for (one in Part.entries) if (one != Part.MAIN && one != Part.NOTICE && has(getString(one.title))) add(one.icon, getString(one.title)) { open(one) }
        val board = board
        if (board != null) {
            for (dialog in (board.badges.keys + board.people.keys + board.marks.keys + board.helpers).distinct()) {
                if (acts.size >= 60) break
                val badges = board.badges[dialog].orEmpty()
                if (has(dialog.toString(), named(dialog), Admin.memo(dialog)) || badges.any { has(it.name, it.about) }) add(R.drawable.msg_openprofile, named(dialog), badges.firstOrNull()?.name.orEmpty().take(20)) { presentFragment(PersonActivity(dialog)) }
            }
            for (one in board.notices) if (has(one.title, one.text)) add(R.drawable.msg_channel, one.title.ifBlank { one.text.take(40) }, day(one.time)) { one(one) }
            for (one in board.links) if (has(one.title, one.url)) add(R.drawable.msg_link2, one.title) { open(Part.LINKS) }
        }
        for (one in Admin.journal()) if (acts.size < 90 && has(one.what)) add(R.drawable.msg_log, one.what.replace('\n', ' ').take(60), day(one.at)) { open(Part.JOURNAL) }
        items.add(UItem.asShadow(if (acts.isEmpty()) getString(R.string.NoResult) else null))
        foundRows = acts
    }

    private fun open(one: Part) = when (one) {
        Part.USERS -> presentFragment(UsersActivity())
        Part.OFFERS -> presentFragment(RequestsActivity())
        else -> presentFragment(AdminActivity(one))
    }

    private fun data(items: ArrayList<UItem>) {
        val place = Admin.place
        if (place == null) vaults(items) else {
            items.add(UItem.asButton(VAULT, R.drawable.msg_channel, getString(R.string.NgramServiceOpen), if (place.open) "@" + place.name else getString(R.string.NgramVaultPrivate)))
            if (place.open) items.add(UItem.asButton(ADDRESS, R.drawable.msg_copy, getString(R.string.NgramVaultAddress)))
            items.add(UItem.asShadow(if (place.open && place.toString() != BuildConfig.NGRAM_BOARD_CHANNEL) getString(R.string.NgramVaultAddressInfo) else null))
        }
        items.add(UItem.asButton(LOOK, R.drawable.msg_views, getString(R.string.NgramAdminLook)))
        items.add(UItem.asButton(CLEAN, R.drawable.msg_clear, getString(R.string.NgramAdminClean)))
        items.add(UItem.asShadow(getString(R.string.NgramAdminLookInfo)))
        items.add(UItem.asButton(COPY, R.drawable.msg_copy, getString(R.string.NgramAdminCopy)))
        items.add(UItem.asButton(PASTE, R.drawable.msg_reset, getString(R.string.NgramAdminPaste)))
        items.add(UItem.asShadow(getString(R.string.NgramAdminCopyInfo)))
        items.add(UItem.asButton(EXPORT, R.drawable.msg_shareout, getString(R.string.NgramAdminExport)))
        items.add(UItem.asShadow(getString(R.string.NgramAdminExportInfo)))
        if (Board.own != null) {
            items.add(UItem.asButton(DISCONNECT, R.drawable.msg_leave, getString(R.string.NgramVaultDisconnect)).red())
            items.add(UItem.asShadow(getString(R.string.NgramVaultDisconnectInfo)))
        }
    }

    private fun paste() {
        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val text = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        val new = try {
            Board.parse(text)
        } catch (_: org.json.JSONException) {
            return wrong(getString(R.string.NgramAdminPasteWrong))
        }
        sure(getString(R.string.NgramAdminPaste), formatString(R.string.NgramAdminFound, new.badges.values.sumOf { it.size }, new.notices.size, new.off.size), getString(R.string.NgramAdminPaste)) { run({ Admin.paste(text, it) }) { again() } }
    }

    private fun connected(result: Admin.Result, why: String?) {
        if (result == Admin.Result.DONE) load()
        if (!alive) return
        refresh()
        if (why != null) BulletinFactory.of(this).createErrorBulletin(if ("USERNAME" in why) getString(R.string.NgramVaultTaken) else why).show() else told(result)
    }

    private fun connect(channel: Long) {
        val chat = messagesController.getChat(channel) ?: return
        val wait = wait()
        Admin.connect(currentAccount, chat) {
            wait.dismiss()
            connected(it, null)
        }
    }

    private fun create(name: String?) {
        val wait = wait()
        Admin.createChannel(currentAccount, name) { result, why ->
            wait.dismiss()
            connected(result, why)
        }
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (part == Part.CLUB) return clubClick(item.id)
        when (item.id) {
            SETUP -> presentFragment(SetupActivity())
            SIGN_IN -> TokenSheet(this, getString(R.string.NgramAdminToken), TokenSheet.Kind.PANEL, { token, answer ->
                Admin.signIn(token) { result ->
                    answer(
                        when (result) {
                            Admin.Result.DONE, Admin.Result.HALF -> null
                            Admin.Result.NO_RIGHT -> getString(R.string.NgramTokenNoRight)
                            Admin.Result.NO_NETWORK -> getString(R.string.NgramSyncNoNetwork)
                            Admin.Result.FAILED -> getString(R.string.NgramSyncFailed)
                        }
                    )
                    if (result == Admin.Result.DONE) signedIn(result)
                }
            }) {
                fields(getString(R.string.NgramAdminToken), getString(R.string.NgramAdminTokenAsk), listOf(Field("", 300, secret = true))) { (token) ->
                    run({ Admin.signIn(token, it) }) { load() }
                }
            }.show()
            SIGN_OUT -> {
                Admin.signOut()
                refresh()
            }
            CREATE -> fields(getString(R.string.NgramVaultCreate), getString(R.string.NgramVaultCreateInfo), listOf(Field("ngram_board", 32))) { (entered) ->
                val name = entered.removePrefix("https://").removePrefix("t.me/").removePrefix("@")
                if (name.matches(Vault.NAME)) create(name) else wrong(getString(R.string.NgramVaultName5))
            }
            CREATE_PRIVATE -> sure(getString(R.string.NgramVaultCreatePrivate), getString(R.string.NgramVaultInfoPrivate), getString(R.string.Create)) { create(null) }
            CONNECT -> pick(true) { connect(-it) }
            CONNECT_KNOWN -> connect(BuildConfig.NGRAM_ADMIN_CHANNEL)
            AGAIN -> run({ Admin.publishAgain(it) }) {}
            VAULT -> Admin.place?.let { presentFragment(ChatActivity.of(-it.id)) }
            ADDRESS -> copy(Admin.place.toString())
            COPY -> copy(Board.text())
            PASTE -> paste()
            CLEAN -> run({ Admin.clean(it) }) { again() }
            DISCONNECT -> sure(getString(R.string.NgramVaultDisconnect), getString(R.string.NgramVaultDisconnectInfo), getString(R.string.NgramVaultDisconnect)) {
                Admin.disconnect()
                finishFragment()
            }
            LOOK -> {
                val wait = wait()
                Admin.look { found ->
                    wait.dismiss()
                    if (alive) sure(getString(R.string.NgramAdminLook), if (found == null) getString(R.string.NgramAdminLookNothing) else formatString(R.string.NgramAdminFound, found.badges.values.sumOf { it.size }, found.notices.size, found.off.size), getString(R.string.OK)) {}
                }
            }
            HISTORY -> Browser.openUrl(context, Admin.HISTORY)
            PAGE -> Browser.openUrl(context, "https://github.com/" + Admin.REPO)
            ISSUES -> Browser.openUrl(context, "https://github.com/" + Admin.REPO + "/issues")
            TEXT, LINK, LOUD, FROM, UNTIL, VERSIONS, LANGUAGES, SHARE, PREVIEW -> edit(item.id)
            EXPORT -> export()
            FOUND_HEALTH -> checkHealth()
            FIND -> fields(getString(R.string.Search), null, listOf(Field(getString(R.string.Search), 60, needed = false)), start = listOf(looking)) { (text) ->
                looking = text
                refresh()
            }
            in RELEASE until RELEASE + 30 -> Browser.openUrl(context, "https://github.com/" + Admin.REPO + "/releases")
            GUARD_BEGIN -> run({ Reports.begin(it) }) { again(); loadReports() }
            in FOUND until FOUND + 100 -> foundRows.getOrNull(item.id - FOUND)?.invoke()
            in OPEN until OPEN + 30 -> open(Part.entries[item.id - OPEN])
            ADD -> when (part) {
                Part.BADGES -> pick { badge(listOf(it), null) }
                Part.KINDS -> newKind("k" + System.currentTimeMillis().toString(36), null)
                Part.NOTICES -> presentFragment(AdminActivity(Part.NOTICE))
                Part.UPDATE -> askToUpdate()
                Part.LINKS -> link(null)
                Part.HELPERS -> pick { helper(it) }
                Part.PEOPLE, Part.GUARD -> pick { presentFragment(PersonActivity(it)) }
                else -> channel()
            }
            ADD_NAME -> fields(getString(R.string.NgramAdminBadgeName), getString(R.string.NgramAdminBadgeNameInfo), listOf(Field("@username", 2000, lines = 6))) { (names) ->
                find(names) { found -> menu(titled(found), listOf(
                    Triple(R.string.NgramAdminBadgeGive, R.drawable.msg_premium_badge) { badge(found, null) },
                    Triple(R.string.NgramGive, R.drawable.menu_premium_effects) { presentFragment(PersonActivity(found)) },
                )) }
            }
            READY -> readyLinks()
            CHECK -> checkLinks()
            LONGER -> longer()
            REMOVE -> run({ Admin.askToUpdate(null, it) }) { again() }
            SAVE -> if (part == Part.NOTICE) edit(SAVE) else saveSwitches()
            else -> if (item.id >= ONE) one(item)
        }
    }

    private fun one(item: UItem) {
        when (part) {
            Part.BADGES -> presentFragment(PersonActivity(item.object2 as Long))
            Part.KINDS -> {
                val key = item.object2 as String
                val kind = board?.kinds?.get(key) ?: return
                menu(kind.text.orEmpty(), listOf(
                    Triple(R.string.NgramAdminBadgeWords, R.drawable.msg_info) { kind(key, kind) },
                    Triple(R.string.NgramAdminBadgeOther, R.drawable.msg_edit) { newKind(key, kind) },
                    Triple(R.string.NgramAdminKindDelete, R.drawable.msg_delete) { run({ Admin.deleteKind(key, kind, it) }) { again() } },
                ))
            }
            Part.PEOPLE -> presentFragment(PersonActivity(item.object2 as Long))
            Part.GUARD -> if (item.id >= REPORT) report(reports?.getOrNull(item.id - REPORT) ?: return) else presentFragment(PersonActivity(item.object2 as Long))
            Part.NOTICES -> one(item.`object` as Board.Notice)
            Part.SWITCHES -> {
                val feature = Feature.entries[item.id - ONE]
                off?.let { if (it.remove(feature) == null) it[feature] = board?.off?.get(feature.name) ?: Board.Off(feature.name, null, null) }
                refresh()
            }
            Part.LINKS -> {
                val all = board?.links.orEmpty()
                val at = item.id - ONE
                val link = all.getOrNull(at) ?: return
                menu(link.title, listOf(
                    Triple(R.string.Open, R.drawable.msg_openin) { Browser.openUrl(context, link.url) },
                    Triple(R.string.Copy, R.drawable.msg_copy) { copy(link.url) },
                    Triple(R.string.Edit, R.drawable.msg_edit) { link(at) },
                    Triple(R.string.NgramAdminLinkUp, R.drawable.msg_go_up) { move(at, -1) },
                    Triple(R.string.NgramAdminLinkDown, R.drawable.msg_go_down) { move(at, 1) },
                    Triple(R.string.Delete, R.drawable.msg_delete) { run({ Admin.setLinks(all - link, it) }) { again() } },
                ))
            }
            Part.HELPERS -> {
                val id = item.object2 as Long
                sure(named(id), getString(R.string.NgramAdminHelperRemove), getString(R.string.Delete)) { run({ Admin.setHelpers(board?.helpers.orEmpty() - id, "− " + named(id) + " " + id, it) }) { again() } }
            }
            Part.CHANNELS -> {
                val name = item.`object` as String
                sure("@$name", getString(R.string.NgramAdminChannelRemove), getString(R.string.Delete)) { run({ Admin.removeChannel(name, it) }) { load() } }
            }
            Part.JOURNAL -> {
                val entry = item.`object` as Admin.Entry
                sure(getString(entry.act.title), entry.what + "\n\n" + getString(R.string.NgramAdminUndoSure), getString(R.string.NgramAdminUndo)) { run({ Admin.undo(entry, it) }) { again() } }
            }
            else -> {}
        }
    }

    private fun move(at: Int, by: Int) {
        val all = board?.links.orEmpty().toMutableList()
        if (at + by !in all.indices) return
        all.add(at + by, all.removeAt(at))
        run({ Admin.setLinks(all, it) }) { again() }
    }

    private fun helper(id: Long) {
        if (id <= 0) return wrong(getString(R.string.NgramAdminHelpersInfo))
        sure(named(id), getString(R.string.NgramAdminHelpersInfo), getString(R.string.Add)) { run({ Admin.setHelpers(board?.helpers.orEmpty() + id, "+ " + named(id) + " " + id, it) }) { again() } }
    }

    /** What has been written is on the phone already. */
    private fun again() {
        Board.text()?.let { take(Board.parse(it)) }
        refresh()
    }

    // dialogs

    private fun wait() = AlertDialog(parentActivity, AlertDialog.ALERT_TYPE_SPINNER).apply { setCanCancel(false); showDelayed(300) }

    private fun run(action: ((Admin.Result) -> Unit) -> Unit, then: () -> Unit) {
        val wait = wait()
        action { result ->
            wait.dismiss()
            if (result == Admin.Result.DONE || result == Admin.Result.HALF) then()
            if (alive) {
                refresh()
                told(result)
            }
        }
    }

    private fun wrong(text: String) {
        BulletinFactory.of(this).createErrorBulletin(text).show()
    }

    private fun signedIn(result: Admin.Result) {
        load()
        if (alive) {
            refresh()
            told(result)
        }
    }

    private fun failed(result: Admin.Result) {
        if (alive && context != null) told(result)
    }

    private fun told(result: Admin.Result) {
        val factory = BulletinFactory.of(this)
        when (result) {
            Admin.Result.DONE -> factory.createSimpleBulletin(R.raw.done, getString(R.string.NgramAdminDone)).show()
            Admin.Result.HALF -> factory.createErrorBulletin(getString(R.string.NgramVaultUnseen)).show()
            Admin.Result.NO_RIGHT -> factory.createErrorBulletin(getString(R.string.NgramAdminNoRight)).show()
            Admin.Result.NO_NETWORK -> factory.createErrorBulletin(getString(R.string.NgramSyncNoNetwork)).show()
            Admin.Result.FAILED -> factory.createErrorBulletin(getString(R.string.NgramSyncFailed)).show()
        }
    }

    private companion object {
        const val READY = 60
        const val CHECK = 61
        const val LONGER = 62
        const val CLUB_CREATE = 63
        const val CLUB_ATTACH = 64
        const val CLUB_OPEN = 65
        const val CLUB_OFF = 66
        const val SETUP = 1997
        const val NEWS_ATTACH = 67
        const val NEWS_OFF = 68
        const val NEWS_POST = 69
        const val ORDERS = 70
        const val ONLY_ADD = 71
        const val GUARD_BEGIN = 72
        const val TRUST = 74
        const val MAKERS = 75
        const val REPORT = 5000
        const val NOTHING = 73
        const val DAYS = 80
        const val NEWS_KIND = 2000
        const val FREE = 2100
        const val ONLY = 2200
        const val SIGN_IN = 1
        const val SIGN_OUT = 2
        const val HISTORY = 3
        const val PAGE = 4
        const val ISSUES = 5
        const val ADD = 6
        const val ADD_NAME = 7
        const val SAVE = 8
        const val CREATE = 9
        const val CREATE_PRIVATE = 10
        const val CONNECT = 11
        const val CONNECT_KNOWN = 12
        const val VAULT = 13
        const val ADDRESS = 14
        const val AGAIN = 15
        const val COPY = 16
        const val PASTE = 17
        const val CLEAN = 18
        const val DISCONNECT = 19
        const val LOOK = 20
        const val FIND = 21
        const val REMOVE = 22
        const val TEXT = 23
        const val LINK = 24
        const val LOUD = 25
        const val FROM = 26
        const val UNTIL = 27
        const val VERSIONS = 28
        const val LANGUAGES = 29
        const val PREVIEW = 30
        const val SHARE = 41
        const val EXPORT = 42
        const val FOUND_HEALTH = 43
        const val SEARCH_ID = 44
        val SHARES = listOf(5, 10, 25, 50, 75, 100)
        const val RELEASE = 100
        const val OPEN = 200
        const val FOUND = 300
        const val ONE = 1000
    }
}
