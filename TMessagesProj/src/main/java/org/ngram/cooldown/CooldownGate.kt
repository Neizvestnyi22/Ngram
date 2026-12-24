/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.cooldown

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Stories.recorder.ButtonWithCounterView

/** Stands between a message and a locked chat: the message goes out after a won round. */
class CooldownGate(
    context: Context,
    resourcesProvider: Theme.ResourcesProvider?,
    account: Int,
    private val dialog: Long,
    private val send: Runnable
) : BottomSheet(context, false, resourcesProvider) {

    private val title = TextView(context)
    private val info = TextView(context)
    private val game = DuckGame(context, ::finished)
    private val main = ButtonWithCounterView(context, resourcesProvider)
    private val cancel = ButtonWithCounterView(context, false, resourcesProvider)
    private val tick = object : Runnable {
        override fun run() {
            if (!showPause()) return
            AndroidUtilities.runOnUIThread(this, 1000)
        }
    }

    init {
        currentAccount = account
        val column = LinearLayout(context)
        column.orientation = LinearLayout.VERTICAL
        column.setPadding(0, dp(20f), 0, dp(8f))
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f)
        title.typeface = AndroidUtilities.bold()
        title.gravity = Gravity.CENTER
        title.setTextColor(getThemedColor(Theme.key_dialogTextBlack))
        column.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24f, 0f, 24f, 0f))
        info.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        info.gravity = Gravity.CENTER
        info.setTextColor(getThemedColor(Theme.key_dialogTextGray3))
        column.addView(info, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24f, 8f, 24f, 14f))
        column.addView(game, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 260, 16f, 0f, 16f, 0f))
        column.addView(main, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16f, 14f, 16f, 0f))
        column.addView(cancel, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16f, 6f, 16f, 8f))
        cancel.setText(getString(R.string.NgramCooldownCancel), false)
        cancel.setOnClickListener { dismiss() }
        setCustomView(column)
        setCanDismissWithSwipe(false)

        title.text = formatString(R.string.NgramCooldownStop, Cooldown.time(System.currentTimeMillis()))
        info.text = getString(R.string.NgramCooldownGame)
        main.setText(getString(R.string.NgramCooldownStart), false)
        main.setOnClickListener {
            main.isEnabled = false
            game.start()
        }
        if (Cooldown.pausedUntil(currentAccount, dialog) > 0) tick.run()
    }

    private fun showPause(): Boolean {
        val left = Cooldown.pausedUntil(currentAccount, dialog) - System.currentTimeMillis()
        if (left <= 0) {
            info.text = getString(R.string.NgramCooldownGame)
            main.isEnabled = true
            main.setText(getString(R.string.NgramCooldownStart), false)
            return false
        }
        main.isEnabled = false
        main.setText(formatString(R.string.NgramCooldownAgain, AndroidUtilities.formatShortDuration((left / 1000).toInt())), false)
        return true
    }

    private fun finished(caught: Int) {
        if (caught >= DuckGame.TO_WIN) {
            title.text = getString(R.string.NgramCooldownWon)
            info.text = getString(R.string.NgramCooldownWonInfo)
            main.isEnabled = true
            main.setText(getString(R.string.NgramCooldownSend), true)
            main.setOnClickListener {
                dismiss()
                send.run()
            }
        } else {
            Cooldown.lost(currentAccount, dialog)
            title.text = getString(R.string.NgramCooldownLost)
            info.text = formatString(R.string.NgramCooldownLostInfo, caught, DuckGame.ROUNDS)
            tick.run()
        }
    }

    override fun dismissInternal() {
        AndroidUtilities.cancelRunOnUIThread(tick)
        game.stop()
        super.dismissInternal()
    }
}
