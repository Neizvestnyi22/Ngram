/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.sync

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject
import org.telegram.messenger.UserConfig
import org.ngram.admin.Vault
import org.ngram.core.Sealed
import org.ngram.admin.Service
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Keeps topics, tastes and settings the same on all phones of one person: through a private channel of their own Telegram
 * account, or, for those who like it better, through a secret gist of their GitHub account. The gist is always encrypted before
 * it leaves the phone, the channel when there is a password.
 */
object Sync {

    enum class Result { DONE, WRONG_PASSWORD, NO_NETWORK, SIGNED_OUT, FAILED }

    private const val EVERY = 6 * 3600_000L
    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_sync", Context.MODE_PRIVATE) }
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "sync").apply { priority = Thread.MIN_PRIORITY } }

    /** The number of the Telegram account that keeps the copy; 0 when it is on GitHub or nowhere. */
    private val keeper get() = store.getLong("keeper", 0)
    val inTelegram get() = keeper != 0L
    val signedIn get() = inTelegram || store.contains("token")
    val ready get() = inTelegram || hasPassword

    /** The channel with the copy and the account it belongs to. */
    val channel: Pair<Int, Long>? get() = store.getLong("nook", 0).takeIf { it > 0 }?.let { id -> account()?.let { it to id } }

    private fun account() = keeper.takeIf { it != 0L }?.let { id -> (0 until UserConfig.MAX_ACCOUNT_COUNT).firstOrNull { UserConfig.getInstance(it).isClientActivated && UserConfig.getInstance(it).clientUserId == id } }
    val hasPassword get() = store.contains("key")
    val name: String get() = store.getString("name", "").orEmpty()
    val last get() = store.getLong("last", 0)

    @Volatile
    var running = false
        private set

    var itself: Boolean
        get() = store.getBoolean("itself", true)
        set(value) = store.edit { putBoolean("itself", value) }

    private fun token() = store.getString("token", null)?.let { Sealed.open(it) }

    private fun <T> work(done: (T) -> Unit, what: () -> T) = worker.execute {
        val result = what()
        AndroidUtilities.runOnUIThread { done(result) }
    }

    /** Checks the token and keeps it encrypted on this phone. */
    fun signIn(token: String, done: (Boolean) -> Unit) = work(done) {
        try {
            val name = Hub.name(token)
            store.edit { putString("token", Sealed.lock(token)).putString("name", name) }
            true
        } catch (e: IOException) {
            FileLog.e(e)
            false
        }
    }

    /** One tap: the copy goes to this Telegram account. Nothing is made before the user asks for it. */
    fun begin(account: Int, done: (Result) -> Unit) {
        val user = UserConfig.getInstance(account).clientUserId
        store.edit { clear().putLong("keeper", user) }
        now(done)
    }

    fun signOut() = store.edit { clear() }

    /** The password opens what is already on GitHub, or closes the first file. */
    fun setPassword(password: String, done: (Result) -> Unit) = work(done) {
        guarded {
            if (inTelegram) return@guarded lock(password)
            val token = token() ?: return@guarded Result.SIGNED_OUT
            val id = Hub.find(token)
            val file = id?.let { Hub.read(token, it) }
            val head = file?.let { Envelope.head(it) }
            val key = if (head == null) Envelope.newKey(password) else Envelope.key(password, head.first, head.second)
            if (file != null && head != null && Envelope.open(file, key) == null) return@guarded Result.WRONG_PASSWORD
            keep(key)
            store.edit { putString("gist", id) }
            exchange()
        }
    }

    /** Opens the copy that another phone has closed, or closes it from now on. */
    private fun lock(password: String): Result {
        val account = account() ?: return Result.SIGNED_OUT
        val copy = (Nook.find(account) ?: store.getLong("nook", 0).takeIf { it > 0 })?.let { Vault.read(account, Nook.place(it)) }?.let(::JSONObject)
        val head = if (copy != null && Nook.isClosed(copy)) Envelope.head(copy.getString("e")) else null
        val key = if (head == null) Envelope.newKey(password) else Envelope.key(password, head.first, head.second)
        if (head != null && Nook.unpack(copy!!, key) == null) return Result.WRONG_PASSWORD
        keep(key)
        return exchange()
    }

    private fun keep(key: Envelope.Key) = store.edit {
        putString("key", Sealed.seal(Envelope.encode(key.salt) + ":" + key.rounds + ":" + Envelope.encode(key.bytes)))
    }

    private fun key(): Envelope.Key? = store.getString("key", null)?.let { Sealed.open(it) }?.split(':')?.takeIf { it.size == 3 }?.let { Envelope.Key(Envelope.decode(it[0]), Envelope.decode(it[2]), it[1].toInt()) }

    fun now(done: (Result) -> Unit) = work(done) { guarded { exchange() } }

    /** From time to time by itself: when the app is opened and when the clips are left. */
    @JvmStatic
    fun maybe(soon: Boolean) {
        if (!signedIn || !ready || !itself || running) return
        if (System.currentTimeMillis() - last < if (soon) EVERY / 12 else EVERY) return
        now {
            // it goes by itself, so the user would not know otherwise
            when (it) {
                Result.WRONG_PASSWORD -> Service.write(Service.Kind.SYNC, getString(if (inTelegram) R.string.NgramSyncLocked else R.string.NgramSyncWrong))
                Result.SIGNED_OUT -> Service.write(Service.Kind.SYNC, getString(if (inTelegram) R.string.NgramSyncTelegramAgain else R.string.NgramSyncAgain))
                else -> {}
            }
        }
    }

    /** Takes the copy away; the settings stay on the phone. */
    fun wipe(done: (Result) -> Unit) = work(done) {
        guarded {
            if (inTelegram) {
                val account = account() ?: return@guarded Result.SIGNED_OUT
                (Nook.find(account) ?: store.getLong("nook", 0).takeIf { it > 0 })?.let { Nook.delete(account, it) }
                store.edit { clear() }
                return@guarded Result.DONE
            }
            val token = token() ?: return@guarded Result.SIGNED_OUT
            Hub.find(token)?.let { Hub.delete(token, it) }
            store.edit { remove("gist").remove("key").remove("prints").remove("last") }
            Result.DONE
        }
    }

    private inline fun guarded(what: () -> Result): Result {
        running = true
        return try {
            what()
        } catch (e: Hub.Refused) {
            FileLog.e(e)
            if (e.code == 401) {
                store.edit { remove("token") }
                Result.SIGNED_OUT
            } else {
                Result.FAILED
            }
        } catch (e: Vault.Refused) {
            FileLog.e(e)
            // the channel is gone: the next time another one is made
            if (e.text.startsWith("CHANNEL_")) store.edit { remove("nook") }
            Result.FAILED
        } catch (e: IOException) {
            Result.NO_NETWORK
        } catch (e: Exception) {
            FileLog.e(e)
            Result.FAILED
        } finally {
            running = false
        }
    }

    private fun exchange(): Result = if (inTelegram) withChannel() else withGist()

    private fun withChannel(): Result {
        val account = account() ?: return Result.SIGNED_OUT
        val key = key()
        val found = Nook.find(account) ?: store.getLong("nook", 0).takeIf { it > 0 }
        val copy = found?.let { Vault.read(account, Nook.place(it)) }?.let(::JSONObject)
        val there = if (copy == null) JSONObject() else JSONObject(Nook.unpack(copy, key) ?: return Result.WRONG_PASSWORD).getJSONObject("sections")
        val prints = JSONObject(store.getString("prints", null) ?: "{}")
        val changed = merge(there, prints)
        val id = found ?: Nook.create(account)
        store.edit { putLong("nook", id) }
        if (changed || copy == null || Nook.isClosed(copy) != (key != null)) {
            Vault.write(account, Nook.place(id), Nook.pack(JSONObject().put("v", 1).put("sections", there).toString(), key))
        }
        store.edit { putString("prints", prints.toString()).putLong("last", System.currentTimeMillis()) }
        return Result.DONE
    }

    private fun withGist(): Result {
        val token = token() ?: return Result.SIGNED_OUT
        val key = key() ?: return Result.WRONG_PASSWORD
        var id = store.getString("gist", null) ?: Hub.find(token)
        val file = try {
            id?.let { Hub.read(token, it) }
        } catch (e: Hub.Refused) {
            // deleted by hand on the site
            if (e.code != 404) throw e
            id = null
            null
        }
        var there = JSONObject()
        if (file != null) {
            // the password may have been changed on another phone
            val text = Envelope.open(file, key) ?: return Result.WRONG_PASSWORD
            there = JSONObject(text).getJSONObject("sections")
        }
        val prints = JSONObject(store.getString("prints", null) ?: "{}")
        val send = merge(there, prints) || file == null
        if (send) {
            val closed = Envelope.close(JSONObject().put("v", 1).put("sections", there).toString(), key)
            if (id == null) id = Hub.create(token, closed) else Hub.write(token, id, closed)
        }
        store.edit { putString("gist", id).putString("prints", prints.toString()).putLong("last", System.currentTimeMillis()) }
        return Result.DONE
    }

    /** Puts together what is here and what is [there]; true when there is something new for the other phones. */
    private fun merge(there: JSONObject, prints: JSONObject): Boolean {
        var send = false
        for (section in Sections.here()) {
            val values = Sections.read(section)
            val here = Sections.print(values)
            val other = there.optJSONObject(section.id)
            val otherPrint = other?.let { Sections.print(it.getJSONObject("values")) }
            when (Merge.choose(here, prints.optString(section.id).ifEmpty { null }, otherPrint, Sections.changed(section), other?.optLong("at") ?: 0, values.length() == 0)) {
                Merge.Side.SAME -> prints.put(section.id, here)
                Merge.Side.HERE -> {
                    there.put(section.id, JSONObject().put("at", Sections.changed(section)).put("values", values))
                    prints.put(section.id, here)
                    send = true
                }
                Merge.Side.THERE -> {
                    val taken = other!!.getJSONObject("values")
                    AndroidUtilities.runOnUIThread { Sections.write(section, taken) }
                    prints.put(section.id, otherPrint)
                }
            }
        }
        return send
    }
}
