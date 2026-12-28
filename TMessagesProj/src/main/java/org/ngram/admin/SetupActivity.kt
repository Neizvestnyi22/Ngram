/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.admin.Setup.Level
import org.ngram.look.Field
import org.ngram.look.fields
import org.ngram.look.menu
import org.ngram.look.sure
import org.ngram.sync.TokenSheet
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.browser.Browser
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** Which channels, groups and services are connected, and one button that makes the rest. */
class SetupActivity : BasePreferencesActivity() {
    private var states: List<Setup.State>? = null
    private var busy = false

    override fun getTitle(): String = getString(R.string.NgramSetup)

    override fun onFragmentCreate(): Boolean {
        check()
        return super.onFragmentCreate()
    }

    private fun refresh() {
        if (fragmentView != null) listView?.adapter?.update(true)
    }

    private fun check() {
        states = null
        refresh()
        Setup.look(currentAccount) {
            states = it
            refresh()
        }
    }

    private val steps get() = states.orEmpty().mapNotNull { it.step }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val all = states
        val steps = steps
        if (all == null) items.add(UItem.asButton(NOTHING, R.drawable.msg_retry, getString(R.string.NgramSetupChecking)))
        else {
            if (steps.isNotEmpty()) items.add(UItem.asButton(MAKE, R.drawable.msg_channel_create, getString(R.string.NgramSetupAll), steps.size.toString()).accent())
            else if (all.all { it.level == Level.GOOD }) items.add(UItem.asButton(NOTHING, R.drawable.msg_text_check, getString(R.string.NgramSetupFine)).accent())
            items.add(UItem.asButton(AGAIN, R.drawable.msg_retry, getString(R.string.NgramSetupAgain)))
        }
        items.add(UItem.asShadow(getString(R.string.NgramSetupInfo)))
        for (what in Setup.What.entries) {
            val state = all?.find { it.what == what }
            val sign = when (state?.level) {
                null -> "…"
                Level.GOOD -> "✓"
                Level.MISSING -> "–"
                Level.WRONG -> "✕"
                Level.UNKNOWN -> "?"
            }
            val row = UItem.asButton(ROW + what.ordinal, what.icon, getString(what.title), sign)
            items.add(if (state?.level == Level.WRONG) row.red() else row)
            items.add(UItem.asShadow(listOfNotNull(state?.words, state?.chat?.let(Setup::title), getString(what.about)).joinToString("\n")))
        }
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            AGAIN -> check()
            MAKE -> make()
            in ROW until ROW + Setup.What.entries.size -> row(Setup.What.entries[item.id - ROW])
        }
    }

    private fun row(what: Setup.What) {
        val state = states?.find { it.what == what } ?: return
        if (what == Setup.What.GITHUB) {
            if (state.level != Level.GOOD) return if (Admin.behind && Admin.signedIn && state.level == Level.WRONG) again() else signIn()
            return menu(getString(what.title), listOf(
                Triple(R.string.NgramServiceOpen, R.drawable.msg_openin) { Browser.openUrl(parentActivity, "https://github.com/" + Admin.REPO); Unit },
                Triple(R.string.NgramAdminToken, R.drawable.msg_permissions, ::signIn),
            ))
        }
        val chat = state.chat ?: state.step?.chat
        if (chat != null && messagesController.getChat(chat.id) != null) presentFragment(ChatActivity.of(-chat.id))
        else if (state.step != null) make()
    }

    private fun again() {
        val wait = wait()
        Admin.publishAgain {
            wait.dismiss()
            check()
        }
    }

    private fun wait() = AlertDialog(parentActivity, AlertDialog.ALERT_TYPE_SPINNER).apply { setCanCancel(false); showDelayed(300) }

    /** Nothing is made before the user has seen what it will be. */
    private fun make() {
        val steps = steps
        if (busy || steps.isEmpty()) return
        val github = states?.find { it.what == Setup.What.GITHUB }?.level
        val words = steps.joinToString("\n", transform = Setup::describe) + if (github == Level.MISSING) "\n\n" + getString(R.string.NgramSetupGithubNone) else ""
        sure(getString(R.string.NgramSetupAll), words, getString(R.string.Continue)) {
            if (busy) return@sure
            busy = true
            val wait = wait()
            Setup.make(currentAccount, steps) { failed ->
                busy = false
                wait.dismiss()
                if (parentActivity == null) return@make
                if (failed.isEmpty()) BulletinFactory.of(this).createSimpleBulletin(R.raw.done, getString(R.string.NgramAdminDone)).show()
                else showDialog(
                    AlertDialog.Builder(parentActivity).setTitle(formatString(R.string.NgramSetupPart, steps.size - failed.size, steps.size))
                        .setMessage(failed.joinToString("\n\n") { (step, why) -> Setup.describe(step) + "\n" + why }).setPositiveButton(getString(R.string.OK), null).create()
                )
                check()
            }
        }
    }

    private fun signIn() {
        TokenSheet(this, getString(R.string.NgramAdminToken), TokenSheet.Kind.PANEL, { token, answer ->
            Admin.signIn(token) { result ->
                answer(
                    when (result) {
                        Admin.Result.DONE, Admin.Result.HALF -> null
                        Admin.Result.NO_RIGHT -> getString(R.string.NgramTokenNoRight)
                        Admin.Result.NO_NETWORK -> getString(R.string.NgramSyncNoNetwork)
                        Admin.Result.FAILED -> getString(R.string.NgramSyncFailed)
                    }
                )
                // what has been connected before the key came is copied now
                if (result == Admin.Result.DONE) if (Admin.behind) Admin.publishAgain { check() } else check()
            }
        }) {
            fields(getString(R.string.NgramAdminToken), getString(R.string.NgramAdminTokenAsk), listOf(Field("", 300, secret = true))) { (token) -> Admin.signIn(token) { check() } }
        }.show()
    }

    private companion object {
        const val NOTHING = 1
        const val MAKE = 2
        const val AGAIN = 3
        const val ROW = 10
    }
}
