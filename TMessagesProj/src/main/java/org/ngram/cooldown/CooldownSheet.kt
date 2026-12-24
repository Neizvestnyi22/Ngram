/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.cooldown

import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.TextSettingsCell
import org.telegram.ui.Components.AlertsCreator
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Stories.recorder.ButtonWithCounterView
import java.util.Calendar
import java.util.Date

/** Locks a chat for tonight, or shows how long the lock stays. */
class CooldownSheet(private val fragment: BaseFragment, private val dialog: Long) : BottomSheet(fragment.context, false, fragment.resourceProvider) {

    private var from = 22 * 60
    private var until = 6 * 60

    init {
        val name = DialogObject.getShortName(currentAccount, dialog)
        val lock = Cooldown.of(currentAccount, dialog)
        val column = LinearLayout(context)
        column.orientation = LinearLayout.VERTICAL
        column.setPadding(0, dp(20f), 0, dp(8f))
        val duck = TextView(context)
        duck.text = "🦆"
        duck.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 56f)
        duck.gravity = Gravity.CENTER
        column.addView(duck, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
        column.addView(title(getString(R.string.NgramCooldownTitle)), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24f, 8f, 24f, 0f))
        val info = if (lock == null) formatString(R.string.NgramCooldownInfo, name)
        else formatString(R.string.NgramCooldownOnInfo, Cooldown.time(lock.from), Cooldown.time(lock.until))
        column.addView(text(info), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24f, 8f, 24f, 12f))

        val button = ButtonWithCounterView(context, resourcesProvider)
        if (lock == null) {
            column.addView(row(R.string.NgramCooldownFrom, { from }) { from = it }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
            column.addView(row(R.string.NgramCooldownUntil, { until }) { until = it }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
            button.setText(getString(R.string.NgramCooldownLock), false)
            button.setOnClickListener {
                val made = Cooldown.set(currentAccount, dialog, from, until)
                dismiss()
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check, formatString(R.string.NgramCooldownOn, name, Cooldown.time(made.from), Cooldown.time(made.until))).show()
            }
        } else {
            button.setText(if (lock.canBeRemoved) getString(R.string.NgramCooldownOff) else formatString(R.string.NgramCooldownOffAt, Cooldown.time(lock.removableAt)), false)
            button.isEnabled = lock.canBeRemoved
            button.setOnClickListener {
                if (!lock.canBeRemoved) return@setOnClickListener
                Cooldown.remove(currentAccount, dialog)
                dismiss()
            }
        }
        column.addView(button, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16f, 12f, 16f, 8f))
        setCustomView(column)
    }

    private fun title(value: String) = TextView(context).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f)
        typeface = org.telegram.messenger.AndroidUtilities.bold()
        gravity = Gravity.CENTER
        setTextColor(getThemedColor(Theme.key_dialogTextBlack))
    }

    private fun text(value: String) = TextView(context).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        gravity = Gravity.CENTER
        setTextColor(getThemedColor(Theme.key_dialogTextGray3))
    }

    private fun row(name: Int, value: () -> Int, set: (Int) -> Unit): TextSettingsCell {
        val cell = TextSettingsCell(context, resourcesProvider)
        cell.background = Theme.getSelectorDrawable(false)
        cell.setTextAndValue(getString(name), clock(value()), true)
        cell.setOnClickListener {
            AlertsCreator.createTimePickerDialog(context, getString(name), value(), 0, 24 * 60 - 1) {
                set(it)
                cell.setTextAndValue(getString(name), clock(it), true)
            }?.show()
        }
        return cell
    }

    private fun clock(minutes: Int): String {
        val calendar = Calendar.getInstance()
        calendar.set(Calendar.HOUR_OF_DAY, minutes / 60)
        calendar.set(Calendar.MINUTE, minutes % 60)
        return LocaleController.getInstance().formatterDay.format(Date(calendar.timeInMillis))
    }
}
