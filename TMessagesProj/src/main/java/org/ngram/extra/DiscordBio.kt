/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.json.JSONObject
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import org.telegram.messenger.UserConfig
import org.telegram.messenger.Utilities
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_account
import java.net.HttpURLConnection
import java.net.URL

/**
 * What the user plays or hears in Discord, in the bio of Telegram. No token of Discord is asked for: the status is read from
 * the open service Lanyard, which shows it only to those who have joined its server themselves. Works while Ngram runs.
 */
object DiscordBio {
    private const val EVERY = 10 * 60 * 1000L
    private const val LONGEST = 70
    private var running = false

    var id: String
        get() = ExtraConfig.text("discord")
        set(value) = ExtraConfig.put("discord", value.filter { it.isDigit() })
    var template: String
        get() = ExtraConfig.text("discord_words", "{activity}")
        set(value) = ExtraConfig.put("discord_words", value.ifBlank { "{activity}" })

    private val step = Runnable { tick() }

    @JvmStatic
    fun start() {
        if (running) return
        running = true
        AndroidUtilities.runOnUIThread(step, 5000)
    }

    /** After a change in the settings the bio follows at once. */
    fun renew() {
        AndroidUtilities.cancelRunOnUIThread(step)
        running = true
        AndroidUtilities.runOnUIThread(step, 300)
    }

    private fun tick() {
        val on = Features.on(Feature.DISCORD_BIO) && id.length > 15
        val kept = ExtraConfig.preferences.contains("discord_bio")
        if (!on && !kept) { running = false; return }
        AndroidUtilities.runOnUIThread(step, EVERY)
        Utilities.globalQueue.postRunnable {
            try {
                val doing = if (on) read() else ""
                AndroidUtilities.runOnUIThread { show(doing) }
            } catch (e: Exception) {
                FileLog.e(e)
            }
        }
    }

    private fun read(): String {
        val connection = URL("https://api.lanyard.rest/v1/users/$id").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10000
            connection.readTimeout = 10000
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return ""
            val data = JSONObject(connection.inputStream.use { it.bufferedReader().readText() }).getJSONObject("data")
            data.optJSONObject("spotify")?.let { return "🎧 " + it.optString("artist").replace(";", ",") + " – " + it.optString("song") }
            val all = data.optJSONArray("activities") ?: return ""
            val one = (0 until all.length()).map { all.getJSONObject(it) }.firstOrNull { it.optInt("type") != 4 } ?: return ""
            val sign = when (one.optInt("type")) { 1 -> "📺"; 2 -> "🎧"; 3 -> "🎬"; else -> "🎮" }
            return sign + " " + one.optString("name") + one.optString("details").takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
        } finally {
            connection.disconnect()
        }
    }

    private fun show(doing: String) {
        val account = ExtraConfig.int("discord_account", UserConfig.selectedAccount).takeIf { UserConfig.isValidAccount(it) } ?: return
        val controller = org.telegram.messenger.MessagesController.getInstance(account)
        val me = UserConfig.getInstance(account).getClientUserId()
        val full = controller.getUserFull(me) ?: return controller.loadFullUser(UserConfig.getInstance(account).currentUser, 0, true)
        val shown = ExtraConfig.text("discord_shown")
        val now = full.about.orEmpty()
        val own = if (ExtraConfig.preferences.contains("discord_bio") && now == shown) ExtraConfig.text("discord_bio") else now
        val wanted = if (doing.isEmpty()) own else template.replace("{activity}", doing).replace("{bio}", own).take(LONGEST)
        if (wanted == now) return
        ConnectionsManager.getInstance(account).sendRequest(TL_account.updateProfile().apply { flags = 4; about = wanted }) { answer, _ ->
            if (answer is TLRPC.User) AndroidUtilities.runOnUIThread {
                full.about = wanted
                if (doing.isEmpty()) { ExtraConfig.put("discord_bio", null); ExtraConfig.put("discord_shown", null) }
                else { ExtraConfig.put("discord_account", account); ExtraConfig.put("discord_bio", own); ExtraConfig.put("discord_shown", wanted) }
            }
        }
    }
}
