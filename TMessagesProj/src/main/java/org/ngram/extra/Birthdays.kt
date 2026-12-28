/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.json.JSONException
import org.json.JSONObject
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.Field
import org.ngram.look.fields
import org.ngram.look.menu
import org.telegram.messenger.BirthdayController
import org.telegram.messenger.ContactsController
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatPluralString
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.SendMessagesHelper
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.AlertsCreator
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.Gifts.GiftSheet
import org.telegram.ui.UsersSelectActivity
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Whose birthday comes next, with a gift or a greeting planned from the same place. Dates stay on the phone. */
object Birthdays {
    /** [year] 0: not told. */
    class Day(val user: Long, val day: Int, val month: Int, val year: Int) {
        /** 29 February is kept on 1 March in a common year. */
        fun next(today: LocalDate): LocalDate {
            fun on(year: Int) = if (day == 29 && month == 2 && !java.time.Year.isLeap(year.toLong())) LocalDate.of(year, 3, 1) else LocalDate.of(year, month, day)
            return on(today.year).let { if (it.isBefore(today)) on(today.year + 1) else it }
        }
    }

    @JvmStatic
    fun on() = Features.on(Feature.BIRTHDAYS)

    private fun key(account: Int) = "birthdays_" + UserConfig.getInstance(account).getClientUserId()

    fun all(account: Int): List<Day> = try {
        JSONObject(ExtraConfig.text(key(account), "{}")).let { all ->
            all.keys().asSequence().mapNotNull { id -> all.getString(id).split('.').map { it.toInt() }.let { (d, m, y) -> valid(id.toLong(), d, m, y) } }.toList()
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun valid(user: Long, day: Int, month: Int, year: Int): Day? = try {
        LocalDate.of(if (year > 0) year else 2024, month, day)
        Day(user, day, month, year)
    } catch (e: java.time.DateTimeException) {
        null
    }

    fun keep(account: Int, all: List<Day>) = ExtraConfig.put(key(account), JSONObject().apply { for (one in all) put(one.user.toString(), "${one.day}.${one.month}.${one.year}") }.toString())

    fun put(account: Int, fresh: List<Day>) = if (fresh.isEmpty()) Unit else keep(account, all(account).filter { old -> fresh.none { it.user == old.user } } + fresh)

    fun from(user: Long, birthday: org.telegram.tgnet.tl.TL_account.TL_birthday?) = birthday?.let { valid(user, it.day, it.month, it.year) }

    /** Those Telegram has just told about by itself. */
    fun near(account: Int) {
        val state = BirthdayController.getInstance(account).state ?: return
        val today = LocalDate.now()
        val known = all(account).map { it.user }.toSet()
        fun add(users: List<TLRPC.User>, at: LocalDate) = users.filter { it.id !in known }.map { Day(it.id, at.dayOfMonth, at.monthValue, 0) }
        put(account, add(state.yesterday, today.minusDays(1)) + add(state.today, today) + add(state.tomorrow, today.plusDays(1)))
    }
}

class BirthdaysActivity : BasePreferencesActivity() {
    private var rows: List<Pair<Birthdays.Day, LocalDate>> = emptyList()

    override fun getTitle(): String = getString(R.string.FtBirthdays)

    override fun onFragmentCreate(): Boolean {
        Birthdays.near(currentAccount)
        return super.onFragmentCreate()
    }

    private fun renew() = listView?.adapter?.update(true)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val today = LocalDate.now()
        rows = Birthdays.all(currentAccount).map { it to it.next(today) }.sortedBy { it.second }
        items.add(UItem.asButton(COLLECT, R.drawable.msg_contacts, getString(R.string.NgramBirthdaysCollect)).accent())
        items.add(UItem.asButton(ADD, R.drawable.msg_add, getString(R.string.NgramBirthdaysAdd)).accent())
        items.add(UItem.asShadow(getString(R.string.NgramBirthdaysInfo)))
        var month = 0
        rows.forEachIndexed { i, (one, at) ->
            if (at.monthValue != month) {
                if (month != 0) items.add(UItem.asShadow(null))
                month = at.monthValue
                items.add(UItem.asHeader(java.text.DateFormatSymbols(java.util.Locale.getDefault()).months[month - 1].replaceFirstChar { it.uppercase() }))
            }
            val left = ChronoUnit.DAYS.between(today, at).toInt()
            val age = if (one.year > 0) formatPluralString("Years", at.year - one.year) else ""
            val soon = if (left == 0) getString(R.string.NgramBirthdayToday) else formatString(R.string.NgramBirthdayIn, formatPluralString("Days", left))
            items.add(UItem.asFilterChat(true, one.user).apply { id = ONE + i; subtext = listOf(LocaleController.formatDateChat(second(at, 12)), age, soon).filter { it.isNotEmpty() }.joinToString(" · ") })
        }
        if (rows.isNotEmpty()) items.add(UItem.asShadow(null))
    }

    private fun second(at: LocalDate, hour: Int) = at.atTime(hour, 0).atZone(ZoneId.systemDefault()).toEpochSecond()

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            COLLECT -> collect()
            ADD -> presentFragment(UsersSelectActivity(true, ArrayList(), 0).apply {
                setDelegate { ids, _ -> ids.firstOrNull { it > 0 }?.let { user -> org.telegram.messenger.AndroidUtilities.runOnUIThread({ this@BirthdaysActivity.date(user) }, 350) } }
            })
            else -> rows.getOrNull(item.id - ONE)?.let { (one, at) -> open(one, at) }
        }
    }

    private fun date(user: Long) = fields(DialogObject.getName(currentAccount, user), getString(R.string.NgramBirthdayDate), listOf(Field("31.12.2000", 10))) { (text) ->
        val parts = text.split('.', '/', '-', ' ').mapNotNull { it.toIntOrNull() }
        val day = if (parts.size < 2) null else Birthdays.valid(user, parts[0], parts[1], parts.getOrElse(2) { 0 })
        if (day == null) BulletinFactory.of(this).createErrorBulletin(getString(R.string.NgramBirthdayWrong)).show() else Birthdays.put(currentAccount, listOf(day))
        renew()
    }

    private fun open(one: Birthdays.Day, at: LocalDate) = menu(DialogObject.getName(currentAccount, one.user), listOfNotNull(
        Triple(R.string.NgramBirthdayGift, R.drawable.msg_gift_premium) { GiftSheet(context, currentAccount, one.user, null, null).show() }.takeIf { Features.on(Feature.GIFTS) },
        Triple(R.string.NgramBirthdayGreet, R.drawable.msg_calendar2) { greet(one, at) },
        Triple(R.string.NgramBirthdayRemind, R.drawable.msg_mute_period) { send(UserConfig.getInstance(currentAccount).getClientUserId(), formatString(R.string.NgramBirthdayTomorrow, DialogObject.getName(currentAccount, one.user)), second(at.minusDays(1), 10)) },
        Triple(R.string.NgramLaterChat, R.drawable.msg_msgbubble3) { presentFragment(ChatActivity.of(one.user)); Unit },
        Triple(R.string.Edit, R.drawable.msg_edit) { date(one.user) },
        Triple(R.string.Delete, R.drawable.msg_delete) { Birthdays.keep(currentAccount, Birthdays.all(currentAccount).filter { it.user != one.user }); renew(); Unit },
    ))

    private fun greet(one: Birthdays.Day, at: LocalDate) = fields(getString(R.string.NgramBirthdayGreet), null, listOf(Field(getString(R.string.NgramBirthdayText), 1000, lines = 5)), start = listOf(getString(R.string.NgramBirthdayWish))) { (text) ->
        AlertsCreator.createScheduleDatePickerDialog(context, one.user, second(at, 10).coerceAtLeast(System.currentTimeMillis() / 1000 + 120), { _, time, _ -> send(one.user, text, time.toLong()) }, null)?.show()
    }

    /** A message put off in Telegram itself: it leaves also when the phone is off. */
    private fun send(dialog: Long, text: String, at: Long) {
        if (at <= System.currentTimeMillis() / 1000 + 10) {
            BulletinFactory.of(this).createErrorBulletin(getString(R.string.NgramBirthdayPast)).show()
            return
        }
        SendMessagesHelper.getInstance(currentAccount).sendMessage(SendMessagesHelper.SendMessageParams.of(text, dialog, null, null, null, true, null, null, null, true, at.toInt(), 0, null, false))
        BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, formatString(R.string.NgramBirthdayPlanned, LocaleController.formatDateChat(at))).show()
    }

    /** Asks for the profiles one by one and slowly, as Telegram wishes. */
    private fun collect() {
        val people = ArrayList(ContactsController.getInstance(currentAccount).contacts).map { it.user_id }.filter { it != UserConfig.getInstance(currentAccount).getClientUserId() }
        ServerWork.start(this, getString(R.string.NgramBirthdaysCollect), ::renew) {
            val controller = MessagesController.getInstance(account)
            val found = ArrayList<Birthdays.Day>()
            try {
                people.forEachIndexed { i, user ->
                    say("${i + 1} / ${people.size}")
                    val known = controller.getUserFull(user)
                    val full = known ?: controller.getUser(user)?.let { one ->
                        val answer = runCatching { ask { TLRPC.TL_users_getFullUser().apply { id = controller.getInputUser(one) } } }.onFailure { if (it is ServerWork.Stopped || it is ServerWork.TooLong) throw it }.getOrNull()
                        rest(400)
                        (answer as? TLRPC.TL_users_userFull)?.full_user
                    }
                    Birthdays.from(user, full?.birthday)?.let(found::add)
                }
            } finally {
                // what has been found stays also when the work was stopped
                org.telegram.messenger.AndroidUtilities.runOnUIThread { Birthdays.put(account, found); renew() }
            }
            formatString(R.string.NgramBirthdaysFound, found.size, people.size)
        }
    }

    private companion object {
        const val COLLECT = 1
        const val ADD = 2
        const val ONE = 100
    }
}
