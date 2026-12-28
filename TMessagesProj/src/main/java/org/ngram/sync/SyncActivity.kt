/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.sync

import android.os.Build
import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.messenger.browser.Browser
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.EditTextBoldCursor
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.io.IOException

/** Signing in at GitHub, the password of the sync and what to do with the copy. */
class SyncActivity : BasePreferencesActivity() {

    private var code: Hub.Code? = null
    private var alive = true

    override fun getTitle(): String = getString(R.string.NgramSync)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val old = Build.VERSION.SDK_INT < 26
        when {
            !Sync.signedIn -> {
                items.add(UItem.asButton(TELEGRAM, R.drawable.msg_retry, getString(R.string.NgramSyncTelegram)).accent())
                items.add(UItem.asShadow(getString(R.string.NgramSyncTelegramInfo)))
                if (old) return
                items.add(UItem.asHeader(getString(R.string.NgramSyncGithub)))
                if (Hub.client.isNotEmpty()) items.add(UItem.asButton(SIGN_IN, R.drawable.msg_openin, getString(R.string.NgramSyncSignIn)))
                items.add(UItem.asButton(TOKEN, R.drawable.msg_permissions, getString(R.string.NgramSyncToken)))
                items.add(UItem.asShadow(getString(R.string.NgramSyncInfo)))
            }
            !Sync.ready -> {
                items.add(UItem.asButton(PASSWORD, R.drawable.msg_permissions, getString(R.string.NgramSyncPassword)))
                items.add(UItem.asShadow(getString(R.string.NgramSyncPasswordInfo)))
                items.add(UItem.asButton(SIGN_OUT, R.drawable.msg_leave, formatString(R.string.NgramSyncSignOut, Sync.name)).red())
            }
            else -> {
                val last = Sync.last
                items.add(UItem.asButton(NOW, R.drawable.msg_retry, getString(R.string.NgramSyncNow), if (last == 0L) "" else LocaleController.formatDateTime(last / 1000, true)))
                items.add(UItem.asCheck(ITSELF, getString(R.string.NgramSyncItself)).setChecked(Sync.itself))
                items.add(UItem.asShadow(getString(R.string.NgramSyncWhat)))
                if (Sync.inTelegram) {
                    if (!old) {
                        items.add(UItem.asButton(PASSWORD, R.drawable.msg_permissions, getString(R.string.NgramSyncLock), if (Sync.hasPassword) "✓" else ""))
                        items.add(UItem.asShadow(getString(R.string.NgramSyncLockInfo)))
                    }
                    if (Sync.channel != null) items.add(UItem.asButton(SHOW, R.drawable.msg_channel, getString(R.string.NgramSyncShowChannel)))
                    items.add(UItem.asButton(WIPE, R.drawable.msg_delete, getString(R.string.NgramSyncWipeChannel)).red())
                    items.add(UItem.asButton(SIGN_OUT, R.drawable.msg_cancel, getString(R.string.NgramSyncOff)))
                    items.add(UItem.asShadow(getString(R.string.NgramSyncOffInfo)))
                    return
                }
                items.add(UItem.asButton(SHOW, R.drawable.msg_link2, getString(R.string.NgramSyncShow)))
                items.add(UItem.asButton(WIPE, R.drawable.msg_delete, getString(R.string.NgramSyncWipe)).red())
                items.add(UItem.asButton(SIGN_OUT, R.drawable.msg_leave, formatString(R.string.NgramSyncSignOut, Sync.name)).red())
                items.add(UItem.asShadow(getString(R.string.NgramSyncSignOutInfo)))
            }
        }
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            TELEGRAM -> {
                val wait = wait()
                Sync.begin(currentAccount) { wait.dismiss(); told(it) }
            }
            SIGN_IN -> signIn()
            TOKEN -> TokenSheet(this, getString(R.string.NgramSyncToken), TokenSheet.Kind.SYNC, { token, answer ->
                Sync.signIn(token) { done ->
                    answer(if (done) null else getString(R.string.NgramSyncTokenWrong))
                    if (done) signedIn()
                }
            }) { ask(getString(R.string.NgramSyncToken), getString(R.string.NgramSyncTokenInfo), 1) { entered(it) } }.show()
            PASSWORD -> password()
            NOW -> {
                val wait = wait()
                Sync.now { wait.dismiss(); told(it) }
            }
            ITSELF -> toggleBooleanSettingAndRefresh(item) { Sync.itself = it }
            SHOW -> if (Sync.inTelegram) Sync.channel?.let { (account, id) ->
                if (account == currentAccount) presentFragment(ChatActivity.of(-id)) else BulletinFactory.of(this).createErrorBulletin(getString(R.string.NgramSyncOther)).show()
            } else Browser.openUrl(context, "https://gist.github.com/" + Sync.name)
            WIPE -> sure(if (Sync.inTelegram) R.string.NgramSyncWipeChannel else R.string.NgramSyncWipe, if (Sync.inTelegram) R.string.NgramSyncWipeChannelInfo else R.string.NgramSyncWipeInfo) {
                val wait = wait()
                Sync.wipe { wait.dismiss(); told(it) }
            }
            SIGN_OUT -> {
                Sync.signOut()
                listView.adapter.update(true)
            }
        }
    }

    private fun wait() = AlertDialog(parentActivity, AlertDialog.ALERT_TYPE_SPINNER).apply { setCanCancel(false); showDelayed(300) }

    private fun sure(title: Int, text: Int, yes: () -> Unit) {
        val dialog = AlertDialog.Builder(parentActivity).setTitle(getString(title)).setMessage(getString(text))
            .setPositiveButton(getString(R.string.Delete)) { _, _ -> yes() }.setNegativeButton(getString(R.string.Cancel), null).create()
        showDialog(dialog)
        (dialog.getButton(AlertDialog.BUTTON_POSITIVE) as? android.widget.TextView)?.setTextColor(Theme.getColor(Theme.key_text_RedBold))
    }

    private fun told(result: Sync.Result) {
        if (!alive) return
        listView?.adapter?.update(true)
        val factory = BulletinFactory.of(this)
        val telegram = Sync.inTelegram
        if (telegram && result == Sync.Result.WRONG_PASSWORD) return password()
        when (result) {
            Sync.Result.DONE -> factory.createSimpleBulletin(R.raw.done, getString(R.string.NgramSyncDone)).show()
            Sync.Result.WRONG_PASSWORD -> factory.createErrorBulletin(getString(R.string.NgramSyncWrong)).show()
            Sync.Result.NO_NETWORK -> factory.createErrorBulletin(getString(if (telegram) R.string.NgramSyncFailed else R.string.NgramSyncNoNetwork)).show()
            Sync.Result.SIGNED_OUT -> factory.createErrorBulletin(getString(if (telegram) R.string.NgramSyncTelegramAgain else R.string.NgramSyncAgain)).show()
            Sync.Result.FAILED -> factory.createErrorBulletin(getString(R.string.NgramSyncFailed)).show()
        }
    }

    /** One hidden field. The window is kept out of screenshots while it is open. */
    private fun ask(title: String, text: String, least: Int, done: (String) -> Unit) {
        val activity = parentActivity ?: return
        val field = EditTextBoldCursor(activity).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17f)
            setTextColor(Theme.getColor(Theme.key_dialogTextBlack))
            setHintTextColor(Theme.getColor(Theme.key_dialogTextHint))
            background = null
            setLineColors(Theme.getColor(Theme.key_dialogInputField), Theme.getColor(Theme.key_dialogInputFieldActivated), Theme.getColor(Theme.key_text_RedBold))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            setPadding(0, dp(6f), 0, dp(6f))
        }
        val box = LinearLayout(activity).apply { addView(field, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24f, 6f, 24f, 0f)) }
        val builder = AlertDialog.Builder(activity).setTitle(title).setMessage(text).setView(FrameLayout(activity).apply { addView(box) })
            .setPositiveButton(getString(R.string.OK), null).setNegativeButton(getString(R.string.Cancel), null)
        val dialog = builder.create()
        showDialog(dialog)
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            val value = field.text.toString().trim()
            if (value.length < least) {
                AndroidUtilities.shakeView(field)
            } else {
                dialog.dismiss()
                done(value)
            }
        }
        AndroidUtilities.runOnUIThread({ field.requestFocus(); AndroidUtilities.showKeyboard(field) }, 200)
    }

    // the code of GitHub

    private fun signIn() {
        val wait = wait()
        Utilities.globalQueue.postRunnable {
            val got = try {
                Hub.askCode()
            } catch (_: Exception) {
                null
            }
            AndroidUtilities.runOnUIThread {
                wait.dismiss()
                if (!alive) return@runOnUIThread
                if (got == null) return@runOnUIThread told(Sync.Result.NO_NETWORK)
                code = got
                showDialog(
                    AlertDialog.Builder(parentActivity).setTitle(got.user).setMessage(getString(R.string.NgramSyncCode))
                        .setPositiveButton(getString(R.string.NgramSyncCodeOpen)) { _, _ ->
                            AndroidUtilities.addToClipboard(got.user)
                            Browser.openUrl(context, got.address)
                        }.setNegativeButton(getString(R.string.Cancel)) { _, _ -> code = null }.create()
                )
                poll(got, got.pause)
            }
        }
    }

    private fun poll(at: Hub.Code, pause: Int) {
        Utilities.globalQueue.postRunnable({
            if (!alive || code !== at) return@postRunnable
            val answer = try {
                Hub.askToken(at)
            } catch (e: Hub.Refused) {
                null
            } catch (e: IOException) {
                // no network for a moment while the browser is open: try again; a refusal ends it
                if (e.message == "Refused") null else (null as String?) to pause
            }
            AndroidUtilities.runOnUIThread {
                if (!alive || code !== at) return@runOnUIThread
                val token = answer?.first
                when {
                    token != null -> {
                        code = null
                        dismissCurrentDialog()
                        entered(token)
                    }
                    answer == null || System.currentTimeMillis() > at.until -> {
                        code = null
                        dismissCurrentDialog()
                        told(Sync.Result.SIGNED_OUT)
                    }
                    else -> poll(at, answer.second)
                }
            }
        }, pause * 1000L)
    }

    private fun entered(token: String) {
        val wait = wait()
        Sync.signIn(token) { done ->
            wait.dismiss()
            if (!alive) return@signIn
            listView?.adapter?.update(true)
            if (done) signedIn() else BulletinFactory.of(this).createErrorBulletin(getString(R.string.NgramSyncTokenWrong)).show()
        }
    }

    /** What is left is the password, so it is asked for at once. */
    private fun signedIn() {
        if (!alive || parentActivity == null) return
        listView?.adapter?.update(true)
        if (!Sync.hasPassword) password()
    }

    private fun password() = ask(getString(R.string.NgramSyncPassword), getString(if (Sync.inTelegram) R.string.NgramSyncLocked else R.string.NgramSyncPasswordInfo), 8) { password ->
        val wait = wait()
        Sync.setPassword(password) { wait.dismiss(); told(it) }
    }

    override fun onFragmentDestroy() {
        super.onFragmentDestroy()
        alive = false
        code = null
    }

    private companion object {
        const val SIGN_IN = 1
        const val TOKEN = 2
        const val PASSWORD = 3
        const val NOW = 4
        const val ITSELF = 5
        const val SHOW = 6
        const val WIPE = 7
        const val SIGN_OUT = 8
        const val TELEGRAM = 9
    }
}
