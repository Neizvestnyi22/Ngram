/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.sync

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject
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
 * Keeps topics, tastes and settings the same on all phones of one person through a secret gist of their own GitHub account.
 * The file is encrypted before it leaves the phone.
 */
object Sync {

    enum class Result { DONE, WRONG_PASSWORD, NO_NETWORK, SIGNED_OUT, FAILED }

    private const val EVERY = 6 * 3600_000L
    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_sync", Context.MODE_PRIVATE) }
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "sync").apply { priority = Thread.MIN_PRIORITY } }

    val signedIn get() = store.contains("token")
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
            store.edit { putString("token", Sealed.seal(token)).putString("name", name) }
            true
        } catch (e: IOException) {
            FileLog.e(e)
            false
        }
    }

    fun signOut() = store.edit { clear() }

    /** The password opens what is already on GitHub, or closes the first file. */
    fun setPassword(password: String, done: (Result) -> Unit) = work(done) {
        guarded {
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

    private fun keep(key: Envelope.Key) = store.edit {
        putString("key", Sealed.seal(Envelope.encode(key.salt) + ":" + key.rounds + ":" + Envelope.encode(key.bytes)))
    }

    private fun key(): Envelope.Key? = store.getString("key", null)?.let { Sealed.open(it) }?.split(':')?.takeIf { it.size == 3 }?.let { Envelope.Key(Envelope.decode(it[0]), Envelope.decode(it[2]), it[1].toInt()) }

    fun now(done: (Result) -> Unit) = work(done) { guarded { exchange() } }

    /** From time to time by itself: when the app is opened and when the clips are left. */
    @JvmStatic
    fun maybe(soon: Boolean) {
        if (!signedIn || !hasPassword || !itself || running) return
        if (System.currentTimeMillis() - last < if (soon) EVERY / 12 else EVERY) return
        now {
            // it goes by itself, so the user would not know otherwise
            when (it) {
                Result.WRONG_PASSWORD -> Service.write(Service.Kind.SYNC, getString(R.string.NgramSyncWrong))
                Result.SIGNED_OUT -> Service.write(Service.Kind.SYNC, getString(R.string.NgramSyncAgain))
                else -> {}
            }
        }
    }

    /** Takes the file away from GitHub; the settings stay on the phone. */
    fun wipe(done: (Result) -> Unit) = work(done) {
        guarded {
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
        } catch (e: IOException) {
            Result.NO_NETWORK
        } catch (e: Exception) {
            FileLog.e(e)
            Result.FAILED
        } finally {
            running = false
        }
    }

    private fun exchange(): Result {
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
        var send = file == null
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
        if (send) {
            val closed = Envelope.close(JSONObject().put("v", 1).put("sections", there).toString(), key)
            if (id == null) id = Hub.create(token, closed) else Hub.write(token, id, closed)
        }
        store.edit { putString("gist", id).putString("prints", prints.toString()).putLong("last", System.currentTimeMillis()) }
        return Result.DONE
    }
}
