/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.guard

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Build
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import org.ngram.extra.ExtraConfig
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.SharedConfig
import org.telegram.messenger.UserConfig
import org.telegram.messenger.Utilities
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_account
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.LaunchActivity
import java.util.EnumSet

/**
 * Looks after the sign-ins of the accounts: who has come, who has moved and whether the key of this phone works somewhere
 * else too. Only Telegram is asked, and what is remembered stays on the phone.
 */
object SessionWatch {

    enum class Sign(val text: Int) {
        NEW(R.string.NgramSessionNew), UNCONFIRMED(R.string.NgramSessionUnconfirmed), WAITS(R.string.NgramSessionWaits),
        SCRIPT(R.string.NgramSessionScript), MOVED(R.string.NgramSessionMoved), TWIN(R.string.NgramSessionTwin), ENDED(R.string.NgramSessionEnded)
    }

    class Session(val raw: TLRPC.TL_authorization, val signs: Set<Sign>) {
        val name get() = listOf(raw.device_model, listOf(raw.app_name, raw.app_version).filter { !it.isNullOrBlank() }.joinToString(" ")).filter { !it.isNullOrBlank() }.joinToString(", ")
        val place get() = listOf(raw.region, raw.country).filter { !it.isNullOrBlank() }.distinct().joinToString(", ")
    }

    class Event(val time: Long, val sign: Sign, val name: String, val place: String)

    private const val EVERY = 15 * 60_000L
    private const val GAP = 5 * 60_000L
    private const val DAY = 86_400L
    private const val CHANNEL = "ngram_sessions"

    // libraries that sign in as a user without being a messenger
    private val scripts = Regex("telethon|pyrogram|hydrogram|kurigram|opentele|gogram|mtcute|madeline|userbot|gramjs", RegexOption.IGNORE_CASE)

    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_sessions", Context.MODE_PRIVATE) }
    private val lookedAt = LongArray(UserConfig.MAX_ACCOUNT_COUNT)
    private val tick = Runnable { start() }

    var notices: Boolean
        get() = ExtraConfig.flag("sessions_notices", true)
        set(value) = ExtraConfig.put("sessions_notices", value)

    /** A new sign-in is ended at once, without asking. */
    var lock: Boolean
        get() = ExtraConfig.flag("sessions_lock", false)
        set(value) = ExtraConfig.put("sessions_lock", value)

    /** Whenever Ngram comes to the front, and every quarter of an hour while it works. */
    @JvmStatic
    fun start() {
        AndroidUtilities.cancelRunOnUIThread(tick)
        if (!Features.on(Feature.SESSIONS)) return
        for (account in 0 until UserConfig.MAX_ACCOUNT_COUNT) if (System.currentTimeMillis() - lookedAt[account] > GAP) look(account)
        AndroidUtilities.runOnUIThread(tick, EVERY)
    }

    /** Telegram says that somebody has signed in. */
    @JvmStatic
    fun now(account: Int) {
        if (Features.on(Feature.SESSIONS)) AndroidUtilities.runOnUIThread { look(account) }
    }

    /** [done] gets null when Telegram has not answered. */
    fun look(account: Int, done: ((List<Session>?) -> Unit)? = null) {
        val config = UserConfig.getInstance(account)
        if (!config.isClientActivated) return done?.invoke(null) ?: Unit
        val owner = config.clientUserId
        lookedAt[account] = System.currentTimeMillis()
        ConnectionsManager.getInstance(account).sendRequest(TL_account.getAuthorizations()) { answer, _ ->
            Utilities.globalQueue.postRunnable {
                val found = try {
                    (answer as? TL_account.authorizations)?.let { judge(account, owner, it.authorizations) }
                } catch (e: Exception) {
                    FileLog.e(e)
                    null
                }
                if (done != null) AndroidUtilities.runOnUIThread { done(found) }
            }
        }
    }

    private fun load(owner: Long) = try {
        JSONObject(store.getString("$owner", null) ?: "{}")
    } catch (e: Exception) {
        JSONObject()
    }

    private fun save(owner: Long, all: JSONObject) = store.edit().putString("$owner", all.toString()).apply()

    @Synchronized
    private fun judge(account: Int, owner: Long, sessions: List<TLRPC.TL_authorization>): List<Session> {
        val all = load(owner)
        val first = !all.has("known")
        val known = all.optJSONObject("known") ?: JSONObject()
        val left = JSONObject()
        val now = System.currentTimeMillis() / 1000
        val result = ArrayList<Session>()
        for (one in sessions) {
            val signs = EnumSet.noneOf(Sign::class.java)
            if (one.current) {
                if (twin(account, all, one)) signs.add(Sign.TWIN)
                result.add(Session(one, signs))
                val told = all.optBoolean("twinTold")
                if (Sign.TWIN in signs && !told) alarm(account, owner, all, result.last(), signs)
                all.put("twinTold", Sign.TWIN in signs)
                continue
            }
            val script = scripts.containsMatchIn("${one.app_name} ${one.device_model} ${one.platform} ${one.system_version}")
            val old = known.optJSONObject("${one.hash}")
            val kept = old ?: JSONObject().put("place", one.country.orEmpty()).put("mine", first && !script && now - one.date_created > DAY).put("told", JSONArray())
            val mine = kept.optBoolean("mine")
            if (!mine) signs.add(Sign.NEW)
            if (!mine && script) signs.add(Sign.SCRIPT)
            if (one.unconfirmed) signs.add(Sign.UNCONFIRMED)
            if (one.password_pending) signs.add(Sign.WAITS)
            if (!one.country.isNullOrEmpty() && kept.optString("place").let { it.isNotEmpty() && it != one.country }) signs.add(Sign.MOVED)
            val session = Session(one, signs)
            val told = kept.optJSONArray("told")?.let { list -> (0 until list.length()).map { list.optString(it) } }.orEmpty()
            val fresh = signs.filterTo(EnumSet.noneOf(Sign::class.java)) { it.name !in told }
            kept.put("told", JSONArray(signs.map { it.name }))
            // what was there before the first look is only shown
            if (first) {
                left.put("${one.hash}", kept)
            } else if (old == null && lock) {
                left.put("${one.hash}", kept)
                end(account, one.hash) { problem ->
                    if (problem == null) tell(account, Session(one, EnumSet.of(Sign.ENDED))) else tell(account, session)
                }
                note(all, session, EnumSet.of(Sign.ENDED))
            } else {
                left.put("${one.hash}", kept)
                if (fresh.isNotEmpty()) alarm(account, owner, all, session, fresh)
            }
            result.add(session)
        }
        save(owner, all.put("known", left).put("at", System.currentTimeMillis()))
        return result
    }

    /**
     * The key of this phone in two places: Telegram names another country for this very session, although the phone has
     * been in the same network all the while. One strange answer is not enough, it is asked again a minute later.
     */
    private fun twin(account: Int, all: JSONObject, one: TLRPC.TL_authorization): Boolean {
        val place = one.country.orEmpty()
        if (place.isEmpty()) return false
        val now = System.currentTimeMillis()
        val network = network()
        val own = all.optJSONObject("own")
        if (own == null || network == null || own.optString("net") != network) {
            all.put("own", JSONObject().put("net", network.orEmpty()).put("place", place).put("since", now).put("seen", 1))
            return false
        }
        if (own.optString("place") == place) {
            own.put("seen", own.optInt("seen") + 1).put("odd", 0)
            return false
        }
        if (own.optInt("seen") < 3 || now - own.optLong("since") < 2 * EVERY) {
            own.put("place", place).put("since", now).put("seen", 1)
            return false
        }
        val odd = own.optInt("odd") + 1
        own.put("odd", odd)
        if (odd == 1) AndroidUtilities.runOnUIThread({ look(account) }, 60_000)
        return odd >= 2
    }

    private fun network(): String? = try {
        val manager = ApplicationLoader.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        manager.activeNetwork?.let { "$it ${if (SharedConfig.isProxyEnabled()) SharedConfig.currentProxy?.settings?.hashCode()?.toString().orEmpty() else ""}" }
    } catch (e: Exception) {
        null
    }

    private fun alarm(account: Int, owner: Long, all: JSONObject, session: Session, signs: Set<Sign>) {
        note(all, session, signs)
        tell(account, Session(session.raw, signs))
    }

    private fun note(all: JSONObject, session: Session, signs: Set<Sign>) {
        val log = all.optJSONArray("log") ?: JSONArray()
        val next = JSONArray()
        signs.forEach { next.put(JSONObject().put("t", System.currentTimeMillis()).put("s", it.name).put("n", session.name).put("p", session.place)) }
        for (i in 0 until minOf(log.length(), 50 - next.length())) next.put(log.get(i))
        all.put("log", next)
    }

    fun journal(account: Int): List<Event> {
        val log = load(UserConfig.getInstance(account).clientUserId).optJSONArray("log") ?: return emptyList()
        return (0 until log.length()).mapNotNull { i ->
            val one = log.optJSONObject(i) ?: return@mapNotNull null
            val sign = Sign.entries.firstOrNull { it.name == one.optString("s") } ?: return@mapNotNull null
            Event(one.optLong("t"), sign, one.optString("n"), one.optString("p"))
        }
    }

    /** The owner knows this sign-in, with the place where it is now. */
    @Synchronized
    fun mine(account: Int, session: Session) {
        val owner = UserConfig.getInstance(account).clientUserId
        val all = load(owner)
        if (session.raw.current) {
            all.remove("own")
        } else {
            val known = all.optJSONObject("known") ?: JSONObject()
            known.put("${session.raw.hash}", JSONObject().put("place", session.raw.country.orEmpty()).put("mine", true).put("told", JSONArray()))
            all.put("known", known)
        }
        save(owner, all)
    }

    /** [done] gets null when the session is ended, otherwise what to tell. */
    fun end(account: Int, hash: Long, done: (String?) -> Unit) {
        ConnectionsManager.getInstance(account).sendRequest(TL_account.resetAuthorization().apply { this.hash = hash }) { answer, problem ->
            AndroidUtilities.runOnUIThread {
                done(
                    when {
                        answer is TLRPC.TL_boolTrue -> null
                        problem?.text?.startsWith("FRESH_RESET_AUTHORISATION") == true -> getString(R.string.NgramSessionFresh)
                        else -> getString(R.string.UnknownError)
                    }
                )
            }
        }
    }

    private fun tell(account: Int, session: Session) = AndroidUtilities.runOnUIThread {
        if (!notices) return@runOnUIThread
        val words = session.signs.joinToString("\n") { getString(it.text) }
        val text = listOf(words, session.name, session.place).filter { it.isNotEmpty() }.joinToString("\n")
        val fragment = LaunchActivity.getSafeLastFragment()
        if (!ApplicationLoader.mainInterfacePaused && fragment?.parentActivity != null && fragment.currentAccount == account) {
            ask(fragment.parentActivity, account, session, text) {}?.let(fragment::showDialog)
        } else {
            notify(account, session, text)
        }
    }

    /** The question about one session; [done] when something was decided. */
    fun ask(context: Context, account: Int, session: Session, text: CharSequence, done: () -> Unit): AlertDialog? {
        val window = AlertDialog.Builder(context).setTitle(getString(R.string.FtSessions)).setMessage(text)
        if (Sign.ENDED in session.signs) return window.setPositiveButton(getString(R.string.OK), null).create()
        window.setPositiveButton(getString(R.string.NgramSessionMine)) { _, _ ->
            mine(account, session)
            done()
        }
        if (session.raw.current) {
            // this very session can only be left: that makes the stolen key useless
            window.setNegativeButton(getString(R.string.Cancel), null)
        } else {
            window.setNegativeButton(getString(R.string.Terminate)) { _, _ ->
                end(account, session.raw.hash) { problem ->
                    done()
                    AlertDialog.Builder(context).setTitle(getString(R.string.FtSessions)).setMessage(problem ?: getString(R.string.NgramSessionAfter))
                        .setPositiveButton(getString(R.string.OK), null).show()
                }
            }
        }
        return window.create()
    }

    private fun notify(account: Int, session: Session, text: String) = try {
        val context = ApplicationLoader.applicationContext
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.FtSessions), NotificationManager.IMPORTANCE_HIGH))
        val open = Intent(context, LaunchActivity::class.java).setAction("org.ngram.SESSIONS").putExtra("currentAccount", account)
        val tag = (session.raw.hash xor (session.raw.hash ushr 32)).toInt()
        manager.notify(
            CHANNEL, tag,
            NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.notification).setContentTitle(getString(R.string.FtSessions))
                .setContentText(text.substringBefore('\n')).setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(context, tag, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build()
        )
    } catch (e: Exception) {
        FileLog.e(e)
    }

    /** The notice was pressed. */
    @JvmStatic
    fun open(intent: Intent?): Boolean {
        if (intent?.action != "org.ngram.SESSIONS") return false
        intent.action = null
        AndroidUtilities.runOnUIThread({ LaunchActivity.getSafeLastFragment()?.presentFragment(SessionWatchActivity()) }, 400)
        return true
    }
}
