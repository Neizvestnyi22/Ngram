/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.Components.AlertsCreator
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.UsersSelectActivity
import java.util.Calendar
import java.util.Locale

/** Hours in which notifications come without a sound, except from those who may always be heard. */
object QuietHours {
    var on: Boolean
        get() = ExtraConfig.flag("quiet", false)
        set(value) = ExtraConfig.put("quiet", value)
    var from: Int
        get() = ExtraConfig.int("quiet_from", 23 * 60)
        set(value) = ExtraConfig.put("quiet_from", value)
    var until: Int
        get() = ExtraConfig.int("quiet_until", 7 * 60)
        set(value) = ExtraConfig.put("quiet_until", value)

    /** Days of the week with quiet hours, a bit for each, Monday first. The night belongs to the day it began in. */
    var days: Int
        get() = ExtraConfig.int("quiet_days", 127)
        set(value) = ExtraConfig.put("quiet_days", value)

    private fun key(account: Int) = "quiet_loud_" + UserConfig.getInstance(account).getClientUserId()
    fun loud(account: Int): List<Long> = ExtraConfig.text(key(account)).split(',').mapNotNull { it.toLongOrNull() }
    fun loud(account: Int, all: List<Long>) = ExtraConfig.put(key(account), all.distinct().joinToString(","))

    /** [day] 0 is Monday, [minute] counts from midnight. */
    fun within(from: Int, until: Int, days: Int, day: Int, minute: Int): Boolean {
        fun has(one: Int) = days shr ((one + 7) % 7) and 1 == 1
        return when {
            from == until -> false
            from < until -> has(day) && minute in from until until
            else -> has(day) && minute >= from || has(day - 1) && minute < until
        }
    }

    @JvmStatic
    fun quiet(account: Int, dialog: Long): Boolean {
        if (!on || !Features.on(Feature.QUIET_HOURS)) return false
        val now = Calendar.getInstance()
        val day = (now.get(Calendar.DAY_OF_WEEK) + 5) % 7
        return within(from, until, days, day, now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)) && dialog !in loud(account)
    }

    fun clock(minute: Int): String = String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60)
}

class QuietHoursActivity : BasePreferencesActivity() {
    override fun getTitle(): String = getString(R.string.FtQuietHours)

    private fun renew() = listView?.adapter?.update(true)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(uCheck(ON, getString(R.string.FtQuietHours), QuietHours.on, searchable = false))
        items.add(UItem.asShadow(getString(R.string.NgramQuietInfo)))
        if (!QuietHours.on) return
        items.add(UItem.asButton(FROM, R.drawable.msg_mute, getString(R.string.NgramQuietFrom), QuietHours.clock(QuietHours.from)))
        items.add(UItem.asButton(UNTIL, R.drawable.msg_unmute, getString(R.string.NgramQuietUntil), QuietHours.clock(QuietHours.until)))
        items.add(UItem.asShadow(null))
        items.add(UItem.asHeader(getString(R.string.NgramQuietDays)))
        val names = java.text.DateFormatSymbols(Locale.getDefault()).weekdays
        for (day in 0 until 7) items.add(uCheck(DAY + day, names[(day + 1) % 7 + 1].replaceFirstChar { it.uppercase() }, QuietHours.days shr day and 1 == 1, searchable = false))
        items.add(UItem.asShadow(null))
        items.add(UItem.asHeader(getString(R.string.NgramQuietLoud)))
        items.add(UItem.asButton(PEOPLE, R.drawable.msg_contact_add, getString(R.string.NgramQuietLoudAdd)).accent())
        for (dialog in QuietHours.loud(currentAccount)) items.add(UItem.asFilterChat(true, dialog).apply { id = PEOPLE })
        items.add(UItem.asShadow(getString(R.string.NgramQuietLoudInfo)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            ON -> toggleBooleanSettingAndRefresh(item) { QuietHours.on = it }
            FROM -> AlertsCreator.createTimePickerDialog(context, getString(R.string.NgramQuietFrom), QuietHours.from, 0, 24 * 60 - 1) { QuietHours.from = it; renew() }.show()
            UNTIL -> AlertsCreator.createTimePickerDialog(context, getString(R.string.NgramQuietUntil), QuietHours.until, 0, 24 * 60 - 1) { QuietHours.until = it; renew() }.show()
            PEOPLE -> presentFragment(UsersSelectActivity(true, ArrayList(QuietHours.loud(currentAccount)), 0).apply {
                setDelegate { ids, _ -> QuietHours.loud(this@QuietHoursActivity.currentAccount, ids); this@QuietHoursActivity.renew() }
            })
            in DAY until DAY + 7 -> toggleBooleanSettingAndRefresh(item) { yes -> (1 shl (item.id - DAY)).let { bit -> QuietHours.days = if (yes) QuietHours.days or bit else QuietHours.days and bit.inv() } }
        }
    }

    private companion object {
        const val ON = 1
        const val FROM = 2
        const val UNTIL = 3
        const val PEOPLE = 4
        const val DAY = 10
    }
}
