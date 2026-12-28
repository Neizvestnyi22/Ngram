/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.guard

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.SharedConfig
import org.telegram.tgnet.tl.TL_account
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.Cells.TextDetailCell
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.PasscodeActivity
import org.telegram.ui.SessionsActivity
import org.telegram.ui.TwoStepVerificationActivity

/** Who is signed in to the account, what is odd about it, and what protects the account. */
class SessionWatchActivity : BasePreferencesActivity() {
    private var sessions: List<SessionWatch.Session>? = null
    private var password: Boolean? = null
    private var looking = false

    override fun getTitle(): String = getString(R.string.FtSessions)

    override fun onResume() {
        super.onResume()
        AndroidUtilities.runOnUIThread({ look() }, 300)
    }

    private fun look() {
        if (looking) return
        looking = true
        SessionWatch.look(currentAccount) {
            looking = false
            if (it != null) sessions = it
            listView?.adapter?.update(true)
        }
        connectionsManager.sendRequest(TL_account.getPassword()) { answer, _ ->
            AndroidUtilities.runOnUIThread {
                (answer as? TL_account.Password)?.let { password = it.has_password }
                listView?.adapter?.update(true)
            }
        }
    }

    private fun date(seconds: Int) = LocaleController.formatDateTime(seconds.toLong(), true)

    private fun about(one: SessionWatch.Session) = (one.signs.map { "⚠️ ${getString(it.text)}" } + listOf(one.place, date(one.raw.date_active)).filter { it.isNotEmpty() }.joinToString(" · ")).joinToString("\n")

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val all = sessions
        val odd = all?.count { it.signs.isNotEmpty() } ?: 0
        items.add(UItem.asHeader(if (all == null) getString(R.string.Loading) else if (odd == 0) getString(R.string.NgramSessionClear) else formatString(R.string.NgramSessionLook, odd)))
        all?.sortedByDescending { it.signs.size }?.forEach { items.add(TextDetailCell.Factory.of(SESSION + all.indexOf(it), it.name, about(it))) }
        items.add(uButton(LOOK, getString(R.string.NgramSessionCheck), R.drawable.msg_retry, searchable = false))
        items.add(uButton(TELEGRAM, getString(R.string.SessionsTitle), R.drawable.msg_settings, searchable = false))
        items.add(UItem.asShadow(getString(R.string.NgramSessionLimits)))

        items.add(UItem.asHeader(getString(R.string.NgramSessionProtect)))
        fun state(on: Boolean?) = if (on == null) "" else getString(if (on) R.string.PasswordOn else R.string.PasswordOff)
        items.add(uButton(PASSWORD, getString(R.string.TwoStepVerification), R.drawable.msg_permissions, value = state(password), searchable = false))
        items.add(uButton(PASSCODE, getString(R.string.Passcode), R.drawable.msg_secret, value = state(SharedConfig.passcodeHash.isNotEmpty()), searchable = false))
        items.add(uCheck(NOTICES, getString(R.string.NgramSessionNotices), SessionWatch.notices))
        items.add(uCheck(LOCK, getString(R.string.NgramSessionLock), SessionWatch.lock))
        items.add(UItem.asShadow(getString(R.string.NgramSessionLockInfo)))

        val log = SessionWatch.journal(currentAccount)
        if (log.isEmpty()) return
        items.add(UItem.asHeader(getString(R.string.NgramSessionLog)))
        log.forEachIndexed { i, one ->
            items.add(TextDetailCell.Factory.of(EVENT + i, getString(one.sign.text), listOf(one.name, one.place, date((one.time / 1000).toInt())).filter { it.isNotEmpty() }.joinToString(" · ")))
        }
        items.add(UItem.asShadow(null))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            LOOK -> look()
            TELEGRAM -> presentFragment(SessionsActivity(SessionsActivity.TYPE_DEVICES))
            PASSWORD -> presentFragment(TwoStepVerificationActivity(currentAccount))
            PASSCODE -> presentFragment(PasscodeActivity.determineOpenFragment())
            NOTICES -> toggleBooleanSettingAndRefresh(item) { SessionWatch.notices = it }
            LOCK -> if (SessionWatch.lock) toggleBooleanSettingAndRefresh(item) { SessionWatch.lock = it } else {
                AlertDialog.Builder(context, resourceProvider).setTitle(getString(R.string.NgramSessionLock)).setMessage(getString(R.string.NgramSessionLockInfo))
                    .setPositiveButton(getString(R.string.Enable)) { _, _ -> toggleBooleanSettingAndRefresh(item) { SessionWatch.lock = it } }
                    .setNegativeButton(getString(R.string.Cancel), null).create().let(::showDialog)
            }
            in SESSION until EVENT -> sessions?.getOrNull(item.id - SESSION)?.let { one ->
                val text = listOf(one.name, one.raw.platform + " " + one.raw.system_version, one.place, one.raw.ip.orEmpty(), date(one.raw.date_created) + " → " + date(one.raw.date_active)).filter { it.isNotBlank() }.joinToString("\n")
                SessionWatch.ask(context ?: return, currentAccount, one, (one.signs.map { "⚠️ ${getString(it.text)}" } + text).joinToString("\n")) { look() }?.let(::showDialog)
            }
        }
    }

    private companion object {
        const val LOOK = 1
        const val TELEGRAM = 2
        const val PASSWORD = 3
        const val PASSCODE = 4
        const val NOTICES = 5
        const val LOCK = 6
        const val SESSION = 100
        const val EVENT = 10000
    }
}
