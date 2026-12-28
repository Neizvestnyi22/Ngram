/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import android.os.SystemClock
import androidx.annotation.RequiresApi
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.BuildConfig
import org.telegram.messenger.ChatObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.MessagesStorage
import org.telegram.messenger.R
import org.telegram.messenger.SendMessagesHelper
import org.telegram.messenger.UserConfig
import org.telegram.messenger.Utilities
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLRPC
import java.io.File

/**
 * A private channel in the account of the user where Ngram writes about itself: new versions, notices, crashes.
 * It is created only when the user switches it on in the debug menu, and nobody else is in it.
 */
object Service {
    enum class Kind(val title: Int, val mark: String, val tag: String, val first: Boolean = true) {
        STATUS(R.string.NgramServiceStatus, "\uD83D\uDCCC", "ngram_status"),
        REPORT(R.string.NgramServiceReport, "\uD83D\uDCCA", "ngram_report"),
        VERSIONS(R.string.NgramServiceVersions, "\uD83D\uDE80", "ngram_version"),
        NOTICES(R.string.NgramServiceNotices, "\uD83D\uDCE3", "ngram_news"),
        CRASHES(R.string.NgramServiceCrashes, "\uD83D\uDCA5", "ngram_fault"),
        HEALTH(R.string.NgramServiceHealth, "\uD83E\uDE7A", "ngram_phone"),
        FEATURES(R.string.NgramServiceFeatures, "\uD83C\uDF9B", "ngram_functions"),
        BADGES(R.string.NgramServiceBadges, "\uD83C\uDFC5", "ngram_badges"),
        CLIPS(R.string.NgramServiceClips, "\uD83C\uDFAC", "ngram_clips"),
        PLUGINS(R.string.NgramServicePlugins, "\uD83E\uDDE9", "ngram_plugins"),
        SYNC(R.string.NgramSync, "\uD83D\uDD04", "ngram_sync"),
        BACKUP(R.string.NgramServiceBackup, "\uD83D\uDCBE", "ngram_backup", false),
        ADMIN(R.string.NgramServiceAdmin, "\uD83D\uDC51", "ngram_admin");

        /** News for the admin are of no use to anybody else. */
        fun shown(account: Int) = this != ADMIN || Admin.mine(account)
    }

    private const val LONGEST = 3500
    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_service", Context.MODE_PRIVATE) }
    private val crash by lazy { File(ApplicationLoader.applicationContext.filesDir, "ngram_crash.txt") }

    private fun user(account: Int) = UserConfig.getInstance(account).clientUserId

    fun on(account: Int = UserConfig.selectedAccount) = store.getBoolean("on_" + user(account), false) && channel(account) != 0L

    /** The number of the channel, 0 when there is none. */
    fun channel(account: Int = UserConfig.selectedAccount) = store.getLong("channel_" + user(account), 0)

    fun wants(kind: Kind) = store.getBoolean("kind_" + kind.name, kind.first)

    fun want(kind: Kind, on: Boolean) = store.edit().putBoolean("kind_" + kind.name, on).apply()

    /** Whether a message of this kind makes a sound; the others come silently. */
    fun rings(kind: Kind) = store.getBoolean("ring_" + kind.name, false)

    fun ring(kind: Kind, on: Boolean) = store.edit().putBoolean("ring_" + kind.name, on).apply()

    /** Days between the reports, and days after which old messages are deleted; 0 is never. */
    var every: Int
        get() = store.getInt("every", 7)
        set(value) = store.edit().putInt("every", value).apply()

    var keepDays: Int
        get() = store.getInt("keep", 0)
        set(value) = store.edit().putInt("keep", value).apply()

    /** One account is enough: the same words need not come twice. */
    internal fun place(): Int? = (0 until UserConfig.MAX_ACCOUNT_COUNT).firstOrNull { UserConfig.getInstance(it).isClientActivated && on(it) }

    fun takes(kind: Kind) = wants(kind) && place() != null

    /** Goes on with the channel that is there already, or creates one. */
    fun start(account: Int, done: (Boolean) -> Unit) {
        val old = channel(account)
        if (old != 0L) {
            find(account, old) { chat ->
                if (chat != null && !ChatObject.isNotInChat(chat)) {
                    store.edit().putBoolean("on_" + user(account), true).apply()
                    done(true)
                } else {
                    anew(account, done)
                }
            }
        } else {
            anew(account, done)
        }
    }

    /** One that has been made before, by another phone or by an app that was deleted, is taken instead of a second one. */
    private fun anew(account: Int, done: (Boolean) -> Unit) = Setup.service(account) { found ->
        when (found) {
            // while that is not known a second one might be made
            null -> done(false)
            0L -> create(account, done)
            else -> {
                take(account, found)
                done(true)
            }
        }
    }

    internal fun take(account: Int, channel: Long) {
        store.edit().putLong("channel_" + user(account), channel).putBoolean("on_" + user(account), true).apply()
        Rounds.begin()
    }

    /** The channel stays with everything in it; only the user deletes it. */
    fun stop(account: Int) = store.edit().putBoolean("on_" + user(account), false).apply()

    private fun create(account: Int, done: (Boolean) -> Unit) {
        val request = TLRPC.TL_channels_createChannel()
        request.broadcast = true
        request.title = getString(R.string.NgramServiceName)
        request.about = getString(R.string.NgramServiceAbout)
        ConnectionsManager.getInstance(account).sendRequest(request, { response, _ ->
            val updates = response as? TLRPC.Updates
            if (updates != null) MessagesController.getInstance(account).processUpdates(updates, false)
            AndroidUtilities.runOnUIThread {
                val chat = updates?.chats?.firstOrNull()
                if (chat == null) return@runOnUIThread done(false)
                val controller = MessagesController.getInstance(account)
                controller.putUsers(updates.users, false)
                controller.putChats(updates.chats, false)
                MessagesStorage.getInstance(account).putUsersAndChats(updates.users, updates.chats, true, true)
                store.edit().putLong("channel_" + user(account), chat.id).putBoolean("on_" + user(account), true).apply()
                write(Kind.VERSIONS, Words(formatString(R.string.NgramServiceHello, BuildConfig.NGRAM_VERSION)).line(getString(R.string.NgramServiceInfo)), true)
                Rounds.begin()
                done(true)
            }
        }, ConnectionsManager.RequestFlagFailOnServerErrors)
    }

    private fun find(account: Int, id: Long, done: (TLRPC.Chat?) -> Unit) {
        val controller = MessagesController.getInstance(account)
        controller.getChat(id)?.let { return done(it) }
        val storage = MessagesStorage.getInstance(account)
        storage.storageQueue.postRunnable {
            val chat = storage.getChat(id)
            AndroidUtilities.runOnUIThread {
                if (chat != null) controller.putChat(chat, true)
                done(chat)
            }
        }
    }

    fun write(kind: Kind, text: String) = write(kind, Words(getString(kind.title)).line(text))

    fun write(kind: Kind, words: Words, always: Boolean = false) = AndroidUtilities.runOnUIThread {
        val account = place() ?: return@runOnUIThread
        if (!always && !wants(kind)) return@runOnUIThread
        val id = channel(account)
        find(account, id) { chat ->
            // the user has left or deleted the channel: that is an answer
            if (chat == null || ChatObject.isNotInChat(chat)) return@find stop(account)
            val whole = words.cut(LONGEST).signed(kind.mark, kind.tag)
            // it waits for the network by itself
            val params = SendMessagesHelper.SendMessageParams.of(whole.toString(), -id)
            params.entities = whole.entities
            params.notify = rings(kind)
            params.searchLinks = false
            SendMessagesHelper.getInstance(account).sendMessage(params)
        }
    }

    /** A new version that can be downloaded; told once. */
    @JvmStatic
    fun release(version: String, notes: String, url: String) {
        if (!takes(Kind.VERSIONS) || store.getString("release", null) == version) return
        store.edit().putString("release", version).apply()
        write(Kind.VERSIONS, Words(formatString(R.string.NgramUpdateTitle, version)).line(notes).line(url))
    }

    // crashes

    /** Called as early as possible. What was being done is not written down, only where the code broke. */
    @JvmStatic
    fun watch() {
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                if (takes(Kind.CRASHES)) crash.writeText(describe(error, circumstances()))
            } catch (_: Throwable) {
            }
            next?.uncaughtException(thread, error)
        }
    }

    private fun head() = "Ngram ${BuildConfig.NGRAM_VERSION}, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}\n" +
        LocaleController.getInstance().formatterStats.format(System.currentTimeMillis())

    /** How long the app had been working and how much memory was left. */
    private fun circumstances(): String {
        val heap = Runtime.getRuntime()
        val worked = (SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()) / 1000
        return "\nup ${worked / 60}:${"%02d".format(worked % 60)}, heap ${(heap.totalMemory() - heap.freeMemory()) shr 20}/${heap.maxMemory() shr 20} MB, thread ${Thread.currentThread().name}"
    }

    /** The words of an error may hold a piece of a message, so only its kind and the lines of the code are kept. */
    internal fun describe(error: Throwable, more: String = ""): String {
        val out = StringBuilder(head()).append(more)
        var one: Throwable? = error
        var depth = 0
        while (one != null && depth < 5) {
            out.append("\n\n").append(one.javaClass.name)
            one.stackTrace.take(if (depth == 0) 18 else 8).forEach { out.append("\n  ").append(it) }
            one = one.cause?.takeIf { it !== one }
            depth++
        }
        return out.toString()
    }

    /** Each time the app is opened. */
    @JvmStatic
    fun report() {
        Usage.opened()
        if (place() == null) return
        AndroidUtilities.runOnUIThread(Rounds::go, 8000)
        if (!wants(Kind.CRASHES)) return
        Utilities.globalQueue.postRunnable {
            try {
                val found = ArrayList<String>()
                if (crash.exists()) {
                    found.add(crash.readText())
                    crash.delete()
                }
                if (Build.VERSION.SDK_INT >= 30) quiet()?.let(found::add)
                found.forEach(::fault)
            } catch (e: Exception) {
                FileLog.e(e)
            }
        }
    }

    private fun fault(text: String) {
        Usage.faults++
        // the same place in the code is the same fault
        val mark = "fault_" + text.substringAfter("\n\n").lineSequence().take(3).joinToString("").hashCode()
        val times = store.getInt(mark, 0) + 1
        store.edit().putInt(mark, times).apply()
        val words = Words(getString(Kind.CRASHES.title))
        if (times > 1) words.row(getString(R.string.NgramServiceTimes), times)
        write(Kind.CRASHES, words.line(text.substringBefore("\n\n")).code(text.substringAfter("\n\n").take(2800)))
    }

    /** The app hung, or broke in the code that is not Java: only the system knows about these. */
    @RequiresApi(30)
    private fun quiet(): String? {
        val context = ApplicationLoader.applicationContext
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val seen = store.getLong("exit", 0)
        val all = manager.getHistoricalProcessExitReasons(context.packageName, 0, 5)
        val last = all.maxOfOrNull { it.timestamp } ?: return null
        store.edit().putLong("exit", last).apply()
        // on the first look there is no knowing which of them are news
        if (seen == 0L) return null
        val one = all.filter { it.timestamp > seen }.firstOrNull { it.reason == ApplicationExitInfo.REASON_ANR || it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE } ?: return null
        if (one.reason != ApplicationExitInfo.REASON_ANR) return head() + "\n\nNative crash, signal ${one.status}"
        // where the screen was stuck: lines of the code, nothing else is taken from the file
        val lines = one.traceInputStream?.bufferedReader()?.useLines { all ->
            all.dropWhile { !it.startsWith("\"main\"") }.drop(1).takeWhile { it.isNotBlank() }.map(String::trim).filter { it.startsWith("at ") || it.startsWith("native: ") }.take(16).toList()
        }.orEmpty()
        return head() + "\n\nANR" + lines.joinToString("") { "\n  $it" }
    }
}
