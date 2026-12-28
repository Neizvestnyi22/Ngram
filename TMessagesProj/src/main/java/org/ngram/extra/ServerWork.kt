/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.os.SystemClock
import org.ngram.admin.Vault
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.tgnet.TLObject
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.Components.BulletinFactory

/**
 * A long piece of work made of many requests: a window with what is going on and a button to stop it. When the server asks
 * to wait, the work waits as long as it is told to; a wait that is too long ends it.
 */
class ServerWork private constructor(private val fragment: BaseFragment, private val title: String) {
    class Stopped : Exception()
    class TooLong(val seconds: Int) : Exception()

    val account = fragment.currentAccount

    @Volatile
    var stopped = false
        private set
    private var window: AlertDialog? = null
    private var shown = 0L

    /** What the window says; called as often as wanted. */
    fun say(text: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - shown < 150) return
        shown = now
        AndroidUtilities.runOnUIThread { window?.setMessage(text) }
    }

    fun check() {
        if (stopped) throw Stopped()
    }

    fun rest(ms: Long) {
        var left = ms
        while (left > 0) {
            check()
            Thread.sleep(minOf(left, 200))
            left -= 200
        }
    }

    fun ask(request: () -> TLObject): TLObject {
        while (true) {
            check()
            try {
                return Vault.ask(account, request()) { stopped }
            } catch (e: Vault.Left) {
                throw Stopped()
            } catch (e: Vault.Refused) {
                val wait = WAIT.find(e.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull() ?: throw e
                if (wait > LONGEST_WAIT) throw TooLong(wait)
                shown = 0
                say(formatString(R.string.NgramServerWait, wait))
                rest(wait * 1000L + 500)
            }
        }
    }

    companion object {
        private val WAIT = Regex("(?:FLOOD_WAIT|SLOWMODE_WAIT|FLOOD_PREMIUM_WAIT)_(\\d+)")
        private const val LONGEST_WAIT = 180

        /** Without a window and without words: what does not come is simply not shown. */
        fun BaseFragment.quietly(work: ServerWork.() -> Unit) {
            val job = ServerWork(this, "")
            Utilities.externalNetworkQueue.postRunnable {
                try {
                    job.work()
                } catch (e: Exception) {
                    FileLog.e(e)
                }
            }
        }

        /** [work] runs aside; its answer is the text shown at the end, null shows nothing. */
        fun start(fragment: BaseFragment, title: String, done: () -> Unit = {}, wrong: Int = R.string.NgramSyncNoNetwork, work: ServerWork.() -> String?) {
            val context = fragment.parentActivity ?: return
            val job = ServerWork(fragment, title)
            job.window = AlertDialog.Builder(context).setTitle(title).setMessage(getString(R.string.Loading))
                .setPositiveButton(getString(R.string.Stop)) { _, _ -> job.stopped = true }.create().apply {
                    setCanceledOnTouchOutside(false)
                    setOnCancelListener { job.stopped = true }
                    show()
                }
            Utilities.externalNetworkQueue.postRunnable {
                var well = false
                val end = try {
                    job.work().also { well = true }
                } catch (e: Stopped) {
                    null
                } catch (e: TooLong) {
                    formatString(R.string.NgramServerTooLong, e.seconds / 60 + 1)
                } catch (e: Exception) {
                    FileLog.e(e)
                    getString(wrong)
                }
                AndroidUtilities.runOnUIThread {
                    try {
                        job.window?.dismiss()
                    } catch (e: Exception) {
                        FileLog.e(e)
                    }
                    if (well && fragment.parentActivity != null) done()
                    if (end != null && fragment.parentActivity != null) BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info, end).show()
                }
            }
        }
    }
}
