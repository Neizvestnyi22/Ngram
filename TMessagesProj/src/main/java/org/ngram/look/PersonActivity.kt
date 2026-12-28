/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.view.View
import com.exteragram.messenger.api.dto.BadgeDTO
import com.exteragram.messenger.components.supporter.SupporterBadgeEditSheet
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.json.JSONArray
import org.json.JSONObject
import org.ngram.admin.Admin
import org.ngram.admin.Board
import org.ngram.admin.Board.objects
import org.ngram.admin.ReadyBadge
import org.ngram.admin.TermSheet
import org.ngram.features.Feature
import org.ngram.guard.Guard
import org.ngram.guard.Reports
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.Components.AnimatedEmojiDrawable
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** Everything that can be given to one person, channel or group, or to several at once. Opened with the button in a profile. */
class PersonActivity(private val dialogs: List<Long>, private var reports: List<Reports.Report> = emptyList()) : BasePreferencesActivity() {
    constructor(dialog: Long) : this(listOf(dialog))

    private val dialog = dialogs[0]
    private val one get() = dialogs.size == 1
    private val board get() = Board.text()?.let { Looks.attempt { Board.parse(it) } }
    private val now get() = System.currentTimeMillis() / 1000

    override fun getTitle(): String = if (one) named(dialog) else formatString(R.string.NgramAdminMany, dialogs.size)

    private fun named(dialog: Long) = messagesController.getUserOrChat(dialog)?.let { DialogObject.getName(it) } ?: dialog.toString()

    private fun until(at: Long) = if (at == 0L) getString(R.string.NgramAdminForever) else if (at < now) getString(R.string.NgramAdminOver) else formatString(R.string.NgramAdminUntil, TermSheet.moment(at))

    private fun icon(emoji: Long) = ReadyBadge.of(emoji)?.drawable() ?: AnimatedEmojiDrawable.make(currentAccount, AnimatedEmojiDrawable.CACHE_TYPE_MESSAGES, emoji)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        if (!Admin.ready) {
            items.add(UItem.asButton(PANEL, R.drawable.msg_settings, getString(R.string.NgramAdmin)).accent())
            items.add(UItem.asShadow(getString(R.string.NgramGiveNoVault)))
            return
        }
        val board = if (one) board else null
        val person = board?.people?.get(dialog)
        items.add(UItem.asButton(BADGE, R.drawable.msg_premium_badge, getString(R.string.NgramGiveBadge)).accent())
        items.add(UItem.asButton(MEDAL, R.drawable.msg_stories_stealth2, getString(R.string.NgramGiveMedal)).accent())
        items.add(UItem.asButton(SET, R.drawable.msg_gift_premium, getString(R.string.NgramGiveSet)).accent())
        val maker = person?.look?.values?.get(Perk.MAKER)
        items.add(UItem.asButton(PERK + Perk.MAKER.ordinal, R.drawable.menu_unlock, getString(R.string.NgramLookMaker), maker?.let { until(it.until) }.orEmpty()).accent())
        items.add(UItem.asShadow(getString(R.string.NgramGiveInfo)))

        if (reports.isNotEmpty()) {
            items.add(UItem.asHeader(getString(R.string.NgramGuardConfirm)))
            items.add(UItem.asButton(WARN, R.drawable.msg_report, getString(R.string.NgramGuardGiveWarning)).accent())
            items.add(UItem.asButton(BLOCK, R.drawable.msg_block, getString(R.string.NgramGuardGiveBlock)).red())
            items.add(UItem.asShadow(getString(R.string.NgramGuardConfirmInfo)))
        }
        val badges = board?.badges?.get(dialog).orEmpty()
        if (badges.isNotEmpty()) {
            items.add(UItem.asHeader(getString(R.string.NgramAdminBadges)))
            badges.forEachIndexed { i, badge -> items.add(UItem.asButton(BADGES + i, icon(badge.emoji), (badge.name ?: getString(R.string.NgramBadgeNoText)) + " · " + until(badge.until)).also { it.object2 = badge }) }
            items.add(UItem.asShadow(if (badges.size > 1) getString(R.string.NgramGiveFirstInfo) else null))
        }
        val medals = person?.look?.medals.orEmpty()
        if (medals.isNotEmpty()) {
            items.add(UItem.asHeader(getString(R.string.NgramGiveMedals)))
            medals.forEachIndexed { i, medal -> items.add(UItem.asButton(MEDALS + i, medal.drawable() ?: icon(medal.sign), medal.name + " · " + until(medal.until)).also { it.object2 = medal }) }
            items.add(UItem.asShadow(null))
        }
        if (reports.isEmpty() && dialogs.none(Guard::isSafe)) {
            items.add(UItem.asHeader(getString(R.string.NgramGuardMenu)))
            val mark = board?.marks?.get(dialog)
            if (mark != null) {
                items.add(UItem.asButton(MARK, R.drawable.msg_report, mark.title + ": " + getString(mark.kind.title), until(mark.until)).red())
                items.add(UItem.asButton(MARK_TAKE, R.drawable.msg_cancel, getString(R.string.NgramGuardTake)))
            } else {
                items.add(UItem.asButton(WARN, R.drawable.msg_report, getString(R.string.NgramGuardGiveWarning)))
                items.add(UItem.asButton(BLOCK, R.drawable.msg_block, getString(R.string.NgramGuardGiveBlock)).red())
            }
            items.add(UItem.asShadow(getString(R.string.NgramGuardGiveInfo)))
        }
        items.add(UItem.asHeader(getString(R.string.NgramGiveLook)))
        for (perk in Perk.entries) if (!perk.inner) {
            val value = person?.look?.values?.get(perk)
            items.add(UItem.asButton(PERK + perk.ordinal, perk.icon, getString(perk.title), if (value == null) "" else Edits.words(perk, value.text).take(24) + if (value.until > 0) " ⏳" else ""))
        }
        items.add(UItem.asShadow(getString(R.string.NgramGiveLookInfo)))
        if (dialog > 0) {
            items.add(UItem.asHeader(getString(R.string.NgramGiveFeatures)))
            items.add(UItem.asButton(OPEN, R.drawable.menu_unlock, getString(R.string.NgramGiveFeature)).accent())
            person?.open?.forEach { (name, until) ->
                val feature = Feature.entries.firstOrNull { it.name == name } ?: return@forEach
                items.add(UItem.asButton(FEATURE + feature.ordinal, R.drawable.msg_customize, getString(feature.title), until(until)))
            }
            items.add(UItem.asShadow(getString(R.string.NgramGiveFeaturesInfo)))
        }
        if (one && dialog > 0 && Club.place != null && !Guard.isSafe(dialog)) {
            items.add(UItem.asHeader(getString(R.string.NgramClub)))
            items.add(UItem.asButton(SHUT, R.drawable.msg_block, getString(R.string.NgramUsersShut)).red())
            items.add(UItem.asButton(LET, R.drawable.msg_openin, getString(R.string.NgramUsersLet)))
            items.add(UItem.asShadow(getString(R.string.NgramUsersShutInfo)))
        }
        if (one) {
            items.add(UItem.asButton(COPY, R.drawable.msg_copy, getString(R.string.NgramAdminCopyId), dialog.toString()))
            if (badges.isNotEmpty() || person != null) items.add(UItem.asButton(ALL, R.drawable.msg_delete, getString(R.string.NgramGiveTakeAll)).red())
            items.add(UItem.asShadow(Admin.memo(dialog).ifEmpty { null }))
        }
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            PANEL -> presentFragment(org.ngram.admin.AdminActivity())
            BADGE -> giveBadges()
            MEDAL -> giveMedal()
            SET -> giveSet()
            OPEN -> openFeatures()
            SHUT -> sure(getString(R.string.NgramUsersShut), named(dialog), getString(R.string.NgramUsersShut)) { shut(true) }
            LET -> shut(false)
            WARN -> warn(false)
            BLOCK -> warn(true)
            MARK -> board?.marks?.get(dialog)?.let { warn(it.block, it) }
            MARK_TAKE -> sure(getString(R.string.NgramGuardTake), named(dialog), getString(R.string.NgramGuardTake)) { run { Admin.mark(dialogs, null, what(""), it) } }
            COPY -> {
                AndroidUtilities.addToClipboard(dialog.toString())
                BulletinFactory.of(this).createCopyBulletin(getString(R.string.TextCopied)).show()
            }
            ALL -> sure(getString(R.string.NgramGiveTakeAll), getString(R.string.NgramGiveTakeAllSure), getString(R.string.NgramGiveTakeAll)) { run { Admin.takeAll(dialog, what(""), it) } }
            in BADGES until BADGES + 100 -> badge(item.object2 as Board.Badge)
            in MEDALS until MEDALS + 100 -> medal(item.object2 as Look.Medal)
            in PERK until PERK + 100 -> perk(Perk.entries[item.id - PERK])
            in FEATURE until FEATURE + 500 -> feature(Feature.entries[item.id - FEATURE])
        }
    }

    /** For the journal: whom and what. */
    private fun what(thing: String) = listOf(thing, dialogs.joinToString("\n") { named(it) + " " + it }).filter(String::isNotEmpty).joinToString("\n")

    private fun term(old: Long, done: (Long) -> Unit) {
        TermSheet(parentActivity ?: return, resourceProvider, getString(R.string.NgramGiveTerm), getString(R.string.NgramAdminForever), (old - now).coerceAtLeast(0), { now }) { seconds -> done(if (seconds == 0L) 0 else now + seconds) }.show()
    }

    private fun run(action: ((Admin.Result) -> Unit) -> Unit) {
        val wait = AlertDialog(parentActivity ?: return, AlertDialog.ALERT_TYPE_SPINNER).apply { setCanCancel(false); showDelayed(300) }
        action { result ->
            wait.dismiss()
            if (parentActivity == null) return@action
            listView?.adapter?.update(true)
            val factory = BulletinFactory.of(this)
            when (result) {
                Admin.Result.DONE -> factory.createSimpleBulletin(R.raw.done, getString(R.string.NgramAdminDone)).show()
                Admin.Result.HALF -> factory.createErrorBulletin(getString(R.string.NgramVaultUnseen)).show()
                Admin.Result.NO_RIGHT -> factory.createErrorBulletin(getString(R.string.NgramAdminNoRight)).show()
                Admin.Result.NO_NETWORK -> factory.createErrorBulletin(getString(R.string.NgramSyncNoNetwork)).show()
                Admin.Result.FAILED -> factory.createErrorBulletin(getString(R.string.NgramSyncFailed)).show()
            }
        }
    }

    private fun give(what: String, act: Admin.Act = Admin.Act.PERSON, edit: (JSONObject) -> Unit) = run { Admin.give(dialogs, act, what(what), it, edit) }

    private fun shut(out: Boolean) = Club.shut(currentAccount, dialog, out) { result ->
        if (parentActivity == null) return@shut
        val factory = BulletinFactory.of(this)
        when (result) {
            Club.Result.DONE, Club.Result.ALREADY -> factory.createSimpleBulletin(R.raw.done, getString(R.string.NgramAdminDone)).show()
            Club.Result.NO_NETWORK -> factory.createErrorBulletin(getString(R.string.NgramSyncNoNetwork)).show()
            else -> factory.createErrorBulletin(getString(R.string.NgramAdminNoRight)).show()
        }
    }

    // warnings

    private fun warn(block: Boolean, old: Guard.Mark? = null) {
        val title = getString(if (block) R.string.NgramGuardGiveBlock else R.string.NgramGuardGiveWarning)
        // what most people have written comes first
        val said = reports.groupingBy { it.kind }.eachCount()
        menu(title, Guard.Kind.reasons.sortedByDescending { said[it] ?: 0 }.map { kind ->
            Triple(kind.title, R.drawable.msg_report) {
                fields(getString(kind.title), getString(R.string.NgramGuardGiveWords), listOf(Field(getString(R.string.NgramGuardReason), Guard.MOST_WORDS, needed = block || kind == Guard.Kind.OTHER, lines = 6)), start = listOf(old?.why)) { (why) ->
                    term(old?.until ?: 0) { until ->
                        val mark = Guard.Mark(block, kind, why.ifEmpty { null }, now, until)
                        sure(title, dialogs.joinToString("\n") { named(it) } + "\n\n" + mark.words + "\n" + until(until) + "\n\n" + getString(R.string.NgramGuardGiveSure), title) {
                            run { done ->
                                Admin.mark(dialogs, mark, what(mark.title + ". " + mark.words)) { result ->
                                    done(result)
                                    if (result == Admin.Result.DONE || result == Admin.Result.HALF) confirmed()
                                }
                            }
                        }
                    }
                }
            }
        })
    }

    /** The reports are decided; those who have sent them can be thanked with a badge. */
    private fun confirmed() {
        val told = reports.ifEmpty { return }
        reports = emptyList()
        Reports.close(currentAccount, told)
        listView?.adapter?.update(true)
        val people = told.filter { it.kind != Guard.Kind.MISTAKE }.map { it.from }.distinct().filter { it != userConfig.clientUserId }
        if (people.isEmpty()) return
        AndroidUtilities.runOnUIThread({
            sure(getString(R.string.NgramGuardThank), formatString(R.string.NgramGuardThankInfo, people.joinToString { named(it) }), getString(R.string.NgramGiveBadge)) {
                PickSheet(parentActivity ?: return@sure, resourceProvider, getString(R.string.NgramGuardThank), THANKS.map { PickSheet.Choice(it.words, it) { it.drawable() } }) { (chosen) ->
                    val badge = chosen.value as ReadyBadge
                    term(0) { until -> run { Admin.giveBadge(people, Board.Badge(badge.number, null, until = until), people.singleOrNull()?.let(Admin::memo).orEmpty(), (listOf(badge.words) + people.map { named(it) + " " + it }).joinToString("\n"), it) } }
                }.show()
            }
        }, 1200)
    }

    // badges

    private fun giveBadges() {
        val kinds = board?.kinds.orEmpty()
        val all = listOf(PickSheet.Choice(getString(R.string.NgramAdminBadgeEmoji), OWN) { context.getDrawable(R.drawable.msg_emoji_stickers)!! }) +
            kinds.map { (key, kind) -> PickSheet.Choice(kind.text ?: getString(R.string.NgramBadgeNoText), Board.Badge(kind.emoji, null, kind = key)) { icon(kind.emoji) } } +
            ReadyBadge.entries.map { PickSheet.Choice(it.words, Board.Badge(it.number, null)) { it.drawable() } }
        PickSheet(parentActivity ?: return, resourceProvider, getString(R.string.NgramGiveBadge), all, true) { chosen ->
            if (chosen.any { it.value == OWN }) {
                val name = getTitle()
                SupporterBadgeEditSheet.show(this, null, name, null as BadgeDTO?) { badge, saved ->
                    saved.run(true)
                    AndroidUtilities.runOnUIThread({ term(0) { give(listOf(Board.Badge(badge.documentId, badge.text, until = it))) } }, 400)
                }
            } else term(0) { until -> give(chosen.map { it.value as Board.Badge }.map { Board.Badge(it.emoji, null, until = until, kind = it.kind) }) }
        }.show()
    }

    /** One after another, since each is a change of its own in the journal. */
    private fun give(badges: List<Board.Badge>) = run { done ->
        fun next(i: Int) {
            val badge = badges[i]
            val name = badge.name ?: board?.kinds?.get(badge.kind)?.text ?: getString(R.string.NgramBadgeNoText)
            Admin.giveBadge(dialogs, badge, if (one) Admin.memo(dialog) else "", what(name + ", " + until(badge.until))) { result ->
                if (i == badges.lastIndex || result != Admin.Result.DONE && result != Admin.Result.HALF) done(result) else next(i + 1)
            }
        }
        next(0)
    }

    private fun badge(badge: Board.Badge) {
        val name = badge.name.orEmpty()
        val kind = board?.kinds?.get(badge.kind)
        fun own(until: Long = badge.until, text: String? = badge.text, about: String? = badge.about, link: String? = badge.link) =
            Board.Badge(badge.emoji, text?.takeIf { it != kind?.text }, about?.takeIf { it != kind?.about }, link?.takeIf { it != kind?.link }, until, badge.kind)
        menu(name, listOf(
            Triple(R.string.NgramAdminBadgeWords, R.drawable.msg_info) {
                fields(name, getString(R.string.NgramAdminBadgeText), listOf(
                    Field(getString(R.string.NgramAdminBadgeTitle), 200, needed = false), Field(getString(R.string.NgramAdminBadgeAbout), 600, needed = false, lines = 5), Field(getString(R.string.NgramAdminBadgeLink), 400, needed = false),
                ), start = listOf(badge.text, badge.about, badge.link)) { (text, about, link) -> give(listOf(own(text = text, about = about, link = Edits.link(link)))) }
            },
            Triple(R.string.NgramAdminBadgeTerm, R.drawable.msg_autodelete) { term(badge.until) { give(listOf(own(until = it))) } },
            Triple(R.string.NgramGiveFirst, R.drawable.msg_go_up) { run { Admin.badgeFirst(dialog, badge, what(name), it) } },
            Triple(R.string.NgramAdminBadgeTake, R.drawable.msg_delete) { run { Admin.takeBadge(dialog, badge, what(name), it) } },
        ))
    }

    // medals

    private fun giveMedal() {
        val activity = parentActivity ?: return
        PickSheet(activity, resourceProvider, getString(R.string.NgramGiveMedal), ReadyBadge.entries.map { sign -> PickSheet.Choice(sign.words, sign) { sign.drawable(Palette.GOLD) } }) { (chosen) ->
            val sign = chosen.value as ReadyBadge
            PickSheet(activity, resourceProvider, getString(R.string.NgramGiveMetal), Edits.metals().map { metal -> PickSheet.Choice(metal.name, metal.value) { sign.drawable(metal.value as Palette) } }) { (metal) ->
                fields(sign.words, getString(R.string.NgramGiveMedalInfo), listOf(Field(sign.words, 80, needed = false), Field(getString(R.string.NgramGiveMedalFor), 300, needed = false, lines = 4))) { (name, about) ->
                    term(0) { until ->
                        val medal = Look.Medal(now.toString(36) + sign.number, sign.number, metal.value as Palette, name.ifEmpty { null }, about.ifEmpty { null }, now, until)
                        give(medal.name) { put(it, listOf(medal), medal.id) }
                    }
                }
            }.show()
        }.show()
    }

    /** The medals of a person with [new] ones and without the one with the number [old]. */
    private fun put(person: JSONObject, new: List<Look.Medal>, old: String) {
        val rest = person.optJSONArray("medals").objects().filter { it.optString("id") != old }
        person.put("medals", JSONArray((new.map { Look.write(it) } + rest).take(Look.MOST_MEDALS)))
    }

    private fun medal(medal: Look.Medal) = menu(medal.name, listOf(
        Triple(R.string.NgramAdminBadgeTerm, R.drawable.msg_autodelete) { term(medal.until) { until -> give(medal.name) { put(it, listOf(Look.Medal(medal.id, medal.sign, medal.metal, medal.text, medal.about, medal.at, until)), medal.id) } } },
        Triple(R.string.NgramAdminBadgeTake, R.drawable.msg_delete) { give(medal.name, Admin.Act.PERSON_TAKE) { put(it, emptyList(), medal.id) } },
    ))

    // functions of the look

    private fun perk(perk: Perk) {
        val value = if (one) board?.people?.get(dialog)?.look?.values?.get(perk) else null
        fun put(text: String) = term(value?.until ?: 0) { until -> give(getString(perk.title) + ": " + Edits.words(perk, text)) { it.put(perk.key, if (until == 0L) text else JSONObject().put("v", text).put("until", until)) } }
        fun take() = give(getString(perk.title), Admin.Act.PERSON_TAKE) { it.remove(perk.key) }
        // the hand of the app comes after the choice: the windows close one after another
        val set = Triple(R.string.NgramGiveValue, R.drawable.msg_edit) { Edits.ask(this, perk, value?.text) { if (it == null) take() else put(it) } }
        val choices = ArrayList<Triple<Int, Int, () -> Unit>>()
        if (!perk.given) choices.add(Triple(R.string.NgramGiveChoice, R.drawable.menu_unlock) { put(Looks.CHOOSE) })
        if (perk != Perk.PHOTO && perk != Perk.GUESTS) choices.add(set)
        if (value != null) {
            choices.add(Triple(R.string.NgramAdminBadgeTerm, R.drawable.msg_autodelete) { put(value.text) })
            choices.add(Triple(R.string.NgramAdminBadgeTake, R.drawable.msg_delete) { take() })
        }
        if (choices.size == 1) choices[0].third() else menu(getString(perk.title), choices)
    }

    // functions of the app

    private fun openFeatures() {
        PickSheet(parentActivity ?: return, resourceProvider, getString(R.string.NgramGiveFeature), Feature.entries.map { feature -> PickSheet.Choice(getString(feature.title), feature) { Sample.tone(Palette.entries[feature.ordinal % Palette.entries.size]) } }, true) { chosen ->
            term(0) { until -> give(chosen.joinToString { it.name }) { person -> chosen.forEach { Admin.open(person, it.value as Feature, until) } } }
        }.show()
    }

    private fun feature(feature: Feature) = menu(getString(feature.title), listOf(
        Triple(R.string.NgramAdminBadgeTerm, R.drawable.msg_autodelete) { term(board?.people?.get(dialog)?.open?.get(feature.name) ?: 0) { until -> give(getString(feature.title)) { Admin.open(it, feature, until) } } },
        Triple(R.string.NgramAdminBadgeTake, R.drawable.msg_delete) { give(getString(feature.title), Admin.Act.PERSON_TAKE) { Admin.open(it, feature, null) } },
    ))

    // several things at once

    private class Ready(val title: Int, val sign: ReadyBadge, val values: Map<Perk, String>)

    private fun giveSet() {
        PickSheet(parentActivity ?: return, resourceProvider, getString(R.string.NgramGiveSet), SETS.map { set -> PickSheet.Choice(getString(set.title), set) { set.sign.drawable(Palette.GOLD) } }) { (chosen) ->
            val set = chosen.value as Ready
            term(0) { until ->
                give(getString(set.title)) { person -> for ((perk, text) in set.values) person.put(perk.key, if (until == 0L) text else JSONObject().put("v", text).put("until", until)) }
            }
        }.show()
    }

    private companion object {
        const val OWN = "own"
        const val BADGE = 1
        const val MEDAL = 2
        const val SET = 3
        const val OPEN = 4
        const val COPY = 5
        const val ALL = 6
        const val PANEL = 7
        val THANKS = listOf(ReadyBadge.DEFENDER, ReadyBadge.SCAM_HUNTER, ReadyBadge.WATCHFUL, ReadyBadge.HONEST, ReadyBadge.SECURITY, ReadyBadge.HELPER, ReadyBadge.KEEPER)
        const val WARN = 8
        const val SHUT = 12
        const val LET = 13
        const val BLOCK = 9
        const val MARK = 10
        const val MARK_TAKE = 11
        const val BADGES = 100
        const val MEDALS = 200
        const val PERK = 300
        const val FEATURE = 400

        val SETS = listOf(
            Ready(R.string.NgramSetAll, ReadyBadge.UNIQUE, mapOf(Perk.MAKER to "1")),
            Ready(R.string.NgramSetGold, ReadyBadge.STAR, mapOf(Perk.FRAME to Art.LAUREL.written, Perk.NAME to "GOLD", Perk.CARD to "GOLD", Perk.EFFECT to "STARS")),
            Ready(R.string.NgramSetNeon, ReadyBadge.FAST, mapOf(Perk.FRAME to Art.TECH.written, Perk.NAME to "NEON", Perk.BACKDROP to "NIGHT", Perk.EFFECT to "SPARKS")),
            Ready(R.string.NgramSetWinter, ReadyBadge.HOLIDAY, mapOf(Perk.FRAME to Art.WINTER.written, Perk.BACKDROP to "ICE", Perk.EFFECT to "SNOW")),
            Ready(R.string.NgramSetLove, ReadyBadge.FAVOURITE, mapOf(Perk.FRAME to Art.ROSES.written, Perk.NAME to "PINK", Perk.EFFECT to "HEARTS")),
            Ready(R.string.NgramSetFire, ReadyBadge.TREND, mapOf(Perk.FRAME to Art.FLAME.written, Perk.NAME to "FIRE", Perk.ROW to "FIRE")),
        )
    }
}
