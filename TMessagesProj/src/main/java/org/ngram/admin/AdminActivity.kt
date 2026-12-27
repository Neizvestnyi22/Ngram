/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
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
import org.telegram.ui.Components.EditTextBoldCursor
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
        KINDS(R.string.NgramAdminKinds, R.drawable.msg_emoji_stickers),
        NOTICES(R.string.NgramAdminNotices, R.drawable.msg_channel),
        SWITCHES(R.string.NgramAdminOff, R.drawable.msg_cancel),
        UPDATE(R.string.NgramAdminUpdate, R.drawable.msg_download),
        LINKS(R.string.NgramAdminLinks, R.drawable.msg_link2),
        HELPERS(R.string.NgramAdminHelpers, R.drawable.msg_admins),
        CHANNELS(R.string.NgramAdminChannels, R.drawable.msg_groups),
        NUMBERS(R.string.NgramAdminNumbers, R.drawable.msg_stats),
        JOURNAL(R.string.NgramAdminJournal, R.drawable.msg_log),
        DATA(R.string.NgramAdminData, R.drawable.msg_saved),
        NOTICE(R.string.NgramAdminNoticeNew, 0),
    }

    private var alive = true
    private var board: Board.Content? = null
    private var channels: List<JSONObject>? = null
    private var numbers: Admin.Numbers? = null
    private var off: MutableMap<Feature, Board.Off>? = null
    private var looking = ""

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
            refresh()
        }
    }

    private fun refresh() {
        if (alive) listView?.adapter?.update(true)
    }

    private val onGithub get() = part == Part.CHANNELS || part == Part.NUMBERS

    private fun load() {
        if (if (onGithub) !Admin.signedIn else !Admin.ready) return
        when (part) {
            Part.CHANNELS -> return Admin.load(Admin.CHANNELS) { all ->
                channels = all?.optJSONArray("channels").objects().takeIf { all != null }
                if (all == null) failed(Admin.Result.NO_NETWORK) else refresh()
            }
            Part.NUMBERS -> return Admin.numbers { found ->
                numbers = found
                if (found == null) failed(Admin.Result.NO_NETWORK) else refresh()
            }
            Part.NOTICE -> return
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
        }
    }

    private fun vaults(items: ArrayList<UItem>) {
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

    private fun main(items: ArrayList<UItem>) {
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
        row(Part.BADGES, board?.badges?.size)
        row(Part.KINDS, board?.kinds?.size)
        row(Part.NOTICES, board?.notices?.count { it.until == 0L || it.until > now })
        row(Part.SWITCHES, board?.off?.size)
        row(Part.UPDATE, board?.update?.version)
        row(Part.LINKS, board?.links?.size)
        row(Part.HELPERS, board?.helpers?.size)
        items.add(UItem.asShadow(getString(R.string.NgramAdminInfo)))
        row(Part.CHANNELS, null)
        row(Part.NUMBERS, null)
        row(Part.JOURNAL, null)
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

    private fun day(at: Long) = LocaleController.getInstance().formatterYear.format(at * 1000)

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
            R.string.NgramAdminBadgesCount, all.keys.count { it > 0 }, all.keys.count { it < 0 }, all.values.count { it.until in now..now + 7 * 86_400L }, all.values.count { it.until in 1..now },
        )))
        val shown = all.entries.filter { (dialog, badge) -> looking.isEmpty() || listOf(dialog.toString(), named(dialog), badge.name, badge.about, Admin.memo(dialog)).any { it?.contains(looking, true) == true } }
        for ((name, group) in shown.groupBy { it.value.name ?: getString(R.string.NgramBadgeNoText) }.entries.sortedByDescending { it.value.size }) {
            items.add(UItem.asHeader("$name · ${group.size}"))
            for ((dialog, badge) in group.sortedBy { named(it.key) }) {
                val more = listOfNotNull(
                    if (badge.until == 0L) null else if (badge.until < now) getString(R.string.NgramAdminOver) else formatString(R.string.NgramAdminUntil, day(badge.until)),
                    Admin.memo(dialog).ifEmpty { null },
                )
                items.add(UItem.asButton(ONE + (dialog.hashCode() and 0xFFFFFF), icon(badge.emoji), (listOf(named(dialog)) + more).joinToString(" · ")).also { it.object2 = dialog })
            }
            items.add(UItem.asShadow(null))
        }
    }

    private fun one(dialog: Long) {
        val badge = board?.badges?.get(dialog) ?: return
        val choices = listOf(
            Triple(R.string.NgramAdminBadgeWords, R.drawable.msg_info) { words(listOf(dialog), badge) },
            Triple(R.string.NgramAdminBadgeOther, R.drawable.msg_edit) { badge(listOf(dialog), badge) },
            Triple(R.string.NgramAdminOpen, R.drawable.msg_openprofile) { profile(dialog) },
            Triple(R.string.NgramAdminCopyId, R.drawable.msg_copy) { copy(dialog.toString()) },
            Triple(R.string.NgramAdminBadgeTake, R.drawable.msg_delete) { run({ Admin.takeBadge(dialog, named(dialog) + " " + dialog, it) }) { again() } },
        )
        menu(named(dialog), choices)
    }

    private fun menu(title: String, choices: List<Triple<Int, Int, () -> Unit>>) {
        showDialog(
            AlertDialog.Builder(parentActivity).setTitle(title)
                .setItems(choices.map { getString(it.first) }.toTypedArray(), choices.map { it.second }.toIntArray()) { _, which -> choices[which].third() }.create()
        )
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
            if (dialog != null && !DialogObject.isEncryptedDialog(dialog)) AndroidUtilities.runOnUIThread({ if (alive) then(dialog) }, 350)
            true
        }
        presentFragment(list)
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
            AndroidUtilities.runOnUIThread({ if (alive) then(badge.documentId, badge.text) }, 250)
        }
    }

    /** The name, the description for the profile, a link, how long, and a remark for the admin; all of them may stay empty. */
    private fun words(dialogs: List<Long>, badge: Board.Badge, kind: Board.Badge? = board?.kinds?.get(badge.kind)) {
        val now = System.currentTimeMillis() / 1000
        // what came from the kind is only a hint, so that it goes on following the kind
        fun own(mine: String?, common: String?) = mine?.takeIf { it != common }
        val days = if (badge.until > now) ((badge.until - now + 86_399) / 86_400).toString() else null
        fields(
            titled(dialogs), getString(R.string.NgramAdminBadgeText),
            listOf(
                Field(kind?.text ?: ReadyBadge.of(badge.emoji)?.words ?: getString(R.string.NgramAdminBadgeTitle), 200, needed = false),
                Field(kind?.about ?: getString(R.string.NgramAdminBadgeAbout), 600, needed = false, lines = 5),
                Field(kind?.link ?: getString(R.string.NgramAdminBadgeLink), 400, needed = false),
                Field(getString(R.string.NgramAdminBadgeDays), 4, needed = false, number = true),
                Field(getString(R.string.NgramAdminBadgeMemo), 200, needed = false),
            ),
            start = listOf(own(badge.text, kind?.text), own(badge.about, kind?.about), own(badge.link, kind?.link), days, dialogs.singleOrNull()?.let(Admin::memo)),
        ) { (text, about, link, term, memo) ->
            if (wrongLink(link)) return@fields
            val until = if (term == days) badge.until else term.toLongOrNull()?.takeIf { it > 0 }?.let { now + it * 86_400 } ?: 0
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
            val count = board?.badges?.values?.count { it.kind == key } ?: 0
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
                UItem.asButton(ONE + (notice.id.hashCode() and 0xFFFFFF), notice.title.ifBlank { notice.text.take(40) }, LocaleController.formatDateTime(notice.time, true)).also { it.`object` = notice }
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
        id: String = this.id, title: String = this.title, text: String = this.text, url: String? = this.url, button: String? = this.button, from: Long = this.from, until: Long = this.until,
        min: String? = this.min, max: String? = this.max, languages: Set<String> = this.languages, loud: Boolean = this.loud,
    ) = Board.Notice(id, at, title, text, url, button, from, until, min, max, languages, loud)

    private fun editor(items: ArrayList<UItem>) {
        val notice = draft ?: Board.Notice("", System.currentTimeMillis() / 1000, "", "", null).also { draft = it }
        items.add(UItem.asButton(TEXT, R.drawable.msg_edit, notice.title.ifBlank { getString(R.string.NgramAdminNoticeWrite) }))
        items.add(UItem.asShadow(notice.text.ifBlank { null }))
        items.add(UItem.asButton(LINK, R.drawable.msg_link2, notice.button ?: getString(R.string.NgramAdminNoticeButton), notice.url?.removePrefix("https://")?.take(24).orEmpty()))
        items.add(UItem.asCheck(LOUD, getString(R.string.NgramAdminNoticeLoud)).setChecked(notice.loud))
        items.add(UItem.asShadow(getString(R.string.NgramAdminNoticeLoudInfo)))
        items.add(UItem.asButton(FROM, R.drawable.msg_calendar2, getString(R.string.NgramAdminNoticeFrom), if (notice.from > 0) LocaleController.formatDateTime(notice.from, true) else getString(R.string.NgramAdminAtOnce)))
        items.add(UItem.asButton(UNTIL, R.drawable.msg_autodelete, getString(R.string.NgramAdminNoticeUntil), if (notice.until > 0) LocaleController.formatDateTime(notice.until, true) else getString(R.string.NgramAdminForever)))
        items.add(UItem.asButton(VERSIONS, R.drawable.msg_settings, getString(R.string.NgramAdminNoticeVersions), if (notice.min == null && notice.max == null) getString(R.string.NgramAdminEverybody) else "${notice.min ?: "…"} – ${notice.max ?: "…"}"))
        items.add(UItem.asButton(LANGUAGES, R.drawable.msg_language, getString(R.string.NgramAdminNoticeLanguages), notice.languages.sorted().joinToString().ifEmpty { getString(R.string.NgramAdminEverybody) }))
        items.add(UItem.asShadow(null))
        items.add(UItem.asButton(PREVIEW, R.drawable.msg_views, getString(R.string.NgramAdminPreview)))
        items.add(UItem.asButton(SAVE, R.drawable.msg_send, getString(R.string.NgramAdminNoticePublish)).accent())
        items.add(UItem.asShadow(getString(R.string.NgramAdminNoticesInfo)))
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
            FROM -> fields(getString(R.string.NgramAdminNoticeFrom), getString(R.string.NgramAdminNoticeFromInfo), listOf(Field("0", 4, needed = false, number = true))) { (hours) ->
                put(notice.copy(from = hours.toLongOrNull()?.takeIf { it > 0 }?.let { now + it * 3600 } ?: 0))
            }
            UNTIL -> fields(getString(R.string.NgramAdminNoticeUntil), getString(R.string.NgramAdminNoticeUntilInfo), listOf(Field("0", 4, needed = false, number = true))) { (days) ->
                put(notice.copy(until = days.toLongOrNull()?.takeIf { it > 0 }?.let { maxOf(now, notice.from) + it * 86_400 } ?: 0))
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
                run({ Admin.publish(notice, it) }) { finishFragment() }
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
        fields(
            getString(R.string.NgramAdminOff), formatString(R.string.NgramAdminOffSure, new.keys.joinToString { getString(it.title) }),
            listOf(Field(getString(R.string.NgramAdminOffWhy), 300, needed = false, lines = 3), Field(getString(R.string.NgramAdminOffUntil), 12, needed = false)),
        ) { (why, until) ->
            for (feature in new.keys) off[feature] = Board.Off(feature.name, why, until)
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
        items.add(UItem.asShadow(getString(R.string.NgramAdminLinksInfo)))
        val all = board?.links.orEmpty()
        all.forEachIndexed { i, link -> items.add(UItem.asButton(ONE + i, link.title, link.url.removePrefix("https://").take(28))) }
        if (all.isNotEmpty()) items.add(UItem.asShadow(null))
    }

    private fun link(at: Int?) {
        val all = board?.links.orEmpty()
        val now = at?.let(all::getOrNull)
        fields(getString(R.string.NgramAdminLinkAdd), null, listOf(Field(getString(R.string.NgramAdminNoticeTitle), 60), Field("https://", 400)), start = listOf(now?.title, now?.url)) { (title, url) ->
            if (wrongLink(url)) return@fields
            val new = Board.Link(title, url)
            run({ Admin.setLinks(if (now == null) all + new else all.map { if (it === now) new else it }, it) }) { again() }
        }
    }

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
        val all = numbers ?: return
        items.add(UItem.asButton(PAGE, getString(R.string.NgramAdminStars), all.stars.toString()))
        items.add(UItem.asButton(PAGE, getString(R.string.NgramAdminForks), all.forks.toString()))
        items.add(UItem.asButton(ISSUES, getString(R.string.NgramAdminIssues), all.issues.toString()))
        items.add(UItem.asButton(HISTORY, getString(R.string.NgramAdminPushed), all.pushed))
        items.add(UItem.asShadow(all.latest.joinToString("\n").ifEmpty { null }))
        items.add(UItem.asHeader(getString(R.string.NgramAdminDownloaded)))
        all.downloads.forEachIndexed { i, (version, count) -> items.add(UItem.asButton(RELEASE + i, "Ngram $version", count.toString())) }
        items.add(UItem.asShadow(formatString(R.string.NgramAdminDownloadsAll, all.downloads.sumOf { it.second })))
    }

    private fun journal(items: ArrayList<UItem>) {
        val all = Admin.journal()
        items.add(UItem.asShadow(getString(if (all.isEmpty()) R.string.NgramAdminJournalEmpty else R.string.NgramAdminJournalInfo)))
        all.forEachIndexed { i, entry ->
            items.add(UItem.asButton(ONE + i, listOf(getString(entry.act.title), entry.what.lineSequence().first()).filter(String::isNotEmpty).joinToString(": "), LocaleController.stringForMessageListDate(entry.at)).also { it.`object` = entry })
        }
        if (all.isNotEmpty()) items.add(UItem.asShadow(null))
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
        sure(getString(R.string.NgramAdminPaste), formatString(R.string.NgramAdminFound, new.badges.size, new.notices.size, new.off.size), getString(R.string.NgramAdminPaste)) { run({ Admin.paste(text, it) }) { again() } }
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
        when (item.id) {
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
                    if (alive) sure(getString(R.string.NgramAdminLook), if (found == null) getString(R.string.NgramAdminLookNothing) else formatString(R.string.NgramAdminFound, found.badges.size, found.notices.size, found.off.size), getString(R.string.OK)) {}
                }
            }
            HISTORY -> Browser.openUrl(context, Admin.HISTORY)
            PAGE -> Browser.openUrl(context, "https://github.com/" + Admin.REPO)
            ISSUES -> Browser.openUrl(context, "https://github.com/" + Admin.REPO + "/issues")
            TEXT, LINK, LOUD, FROM, UNTIL, VERSIONS, LANGUAGES, PREVIEW -> edit(item.id)
            FIND -> fields(getString(R.string.Search), null, listOf(Field(getString(R.string.Search), 60, needed = false)), start = listOf(looking)) { (text) ->
                looking = text
                refresh()
            }
            in RELEASE until RELEASE + 30 -> Browser.openUrl(context, "https://github.com/" + Admin.REPO + "/releases")
            in OPEN until OPEN + 30 -> presentFragment(AdminActivity(Part.entries[item.id - OPEN]))
            ADD -> when (part) {
                Part.BADGES -> pick { badge(listOf(it), board?.badges?.get(it)) }
                Part.KINDS -> newKind("k" + System.currentTimeMillis().toString(36), null)
                Part.NOTICES -> presentFragment(AdminActivity(Part.NOTICE))
                Part.UPDATE -> askToUpdate()
                Part.LINKS -> link(null)
                Part.HELPERS -> pick { helper(it) }
                else -> channel()
            }
            ADD_NAME -> fields(getString(R.string.NgramAdminBadgeName), getString(R.string.NgramAdminBadgeNameInfo), listOf(Field("@username", 2000, lines = 6))) { (names) ->
                find(names) { found -> badge(found, found.singleOrNull()?.let { board?.badges?.get(it) }) }
            }
            REMOVE -> run({ Admin.askToUpdate(null, it) }) { again() }
            SAVE -> if (part == Part.NOTICE) edit(SAVE) else saveSwitches()
            else -> if (item.id >= ONE) one(item)
        }
    }

    private fun one(item: UItem) {
        when (part) {
            Part.BADGES -> one(item.object2 as Long)
            Part.KINDS -> {
                val key = item.object2 as String
                val kind = board?.kinds?.get(key) ?: return
                menu(kind.text.orEmpty(), listOf(
                    Triple(R.string.NgramAdminBadgeWords, R.drawable.msg_info) { kind(key, kind) },
                    Triple(R.string.NgramAdminBadgeOther, R.drawable.msg_edit) { newKind(key, kind) },
                    Triple(R.string.NgramAdminKindDelete, R.drawable.msg_delete) { run({ Admin.deleteKind(key, kind, it) }) { again() } },
                ))
            }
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
                    Triple(R.string.Edit, R.drawable.msg_edit) { link(at) },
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

    private fun sure(title: String, text: String, button: String, yes: () -> Unit) {
        showDialog(
            AlertDialog.Builder(parentActivity).setTitle(title).setMessage(text).setPositiveButton(button) { _, _ -> yes() }
                .setNegativeButton(getString(R.string.Cancel), null).create()
        )
    }

    private class Field(val hint: String, val longest: Int, val needed: Boolean = true, val secret: Boolean = false, val lines: Int = 1, val number: Boolean = false)

    private fun fields(title: String, text: String?, all: List<Field>, link: Pair<String, String>? = null, start: List<String?> = emptyList(), done: (List<String>) -> Unit) {
        val activity = parentActivity ?: return
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val views = all.mapIndexed { i, field ->
            EditTextBoldCursor(activity).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17f)
                setTextColor(Theme.getColor(Theme.key_dialogTextBlack))
                setHintTextColor(Theme.getColor(Theme.key_dialogTextHint))
                hint = field.hint
                background = null
                setLineColors(Theme.getColor(Theme.key_dialogInputField), Theme.getColor(Theme.key_dialogInputFieldActivated), Theme.getColor(Theme.key_text_RedBold))
                inputType = if (field.number) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT or when {
                    field.secret -> InputType.TYPE_TEXT_VARIATION_PASSWORD
                    field.lines > 1 -> InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                    else -> InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                }
                if (field.lines > 1) maxLines = field.lines else maxLines = 1
                filters = arrayOf(InputFilter.LengthFilter(field.longest))
                if (field.secret) imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                setPadding(0, dp(8f), 0, dp(8f))
                start.getOrNull(i)?.let { setText(it) }
            }.also { box.addView(it, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24f, 6f, 24f, 0f)) }
        }
        val builder = AlertDialog.Builder(activity).setTitle(title).setView(ScrollView(activity).apply { addView(box) })
            .setPositiveButton(getString(R.string.OK), null).setNegativeButton(getString(R.string.Cancel), null)
        if (text != null) builder.setMessage(text)
        if (link != null) builder.setNeutralButton(link.first) { _, _ -> Browser.openUrl(activity, link.second) }
        val dialog = builder.create()
        showDialog(dialog)
        if (all.any { it.secret }) dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            val empty = all.indices.firstOrNull { all[it].needed && views[it].text.isNullOrBlank() }
            if (empty != null) {
                AndroidUtilities.shakeView(views[empty])
            } else {
                dialog.dismiss()
                done(views.map { it.text.toString().trim() })
            }
        }
        AndroidUtilities.runOnUIThread({ views[0].requestFocus(); AndroidUtilities.showKeyboard(views[0]) }, 200)
    }

    private companion object {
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
        const val RELEASE = 100
        const val OPEN = 200
        const val ONE = 1000
    }
}
