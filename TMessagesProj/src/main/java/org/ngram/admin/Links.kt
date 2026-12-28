/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.TLRPC
import java.net.HttpURLConnection
import java.net.URL

/** What is known about an address: its picture, whether two are the same, and whether it opens. */
object Links {
    private val states = HashMap<String, Boolean>()

    /** What a project usually shows; the address is only a beginning to go on with. */
    val READY = listOf(
        Triple(R.string.NgramLinkChannel, R.drawable.msg_channel, "https://t.me/"),
        Triple(R.string.NgramLinkChat, R.drawable.msg_groups, "https://t.me/"),
        Triple(R.string.NgramLinkBot, R.drawable.msg_bots, "https://t.me/"),
        Triple(R.string.NgramLinkCode, R.drawable.msg_link2, "https://github.com/" + Admin.REPO),
        Triple(R.string.NgramLinkVersions, R.drawable.msg_download, "https://github.com/" + Admin.REPO + "/releases"),
        Triple(R.string.NgramLinkIdeas, R.drawable.msg_help, "https://github.com/" + Admin.REPO + "/issues"),
        Triple(R.string.NgramLinkSite, R.drawable.msg_language, "https://"),
    )

    private fun host(url: String) = url.substringAfter("://").substringBefore('/').substringBefore('?').lowercase().removePrefix("www.")

    @JvmStatic
    fun icon(url: String): Int = when (host(url)) {
        "t.me", "telegram.me", "telegram.org" -> {
            val name = url.trimEnd('/').substringAfterLast('/').lowercase()
            if (name.endsWith("bot")) R.drawable.msg_bots else if ("chat" in name || "group" in name || "club" in name || name.startsWith("+")) R.drawable.msg_groups else R.drawable.msg_channel
        }
        "github.com", "gitlab.com" -> if ("/releases" in url) R.drawable.msg_download else R.drawable.msg_link2
        "youtube.com", "youtu.be", "tiktok.com", "twitch.tv" -> R.drawable.msg_videocall
        "instagram.com" -> R.drawable.msg_photos
        "discord.gg", "discord.com" -> R.drawable.msg_discussion
        else -> R.drawable.msg_language
    }

    private fun plain(url: String) = host(url).replace("telegram.me", "t.me") + "/" + url.substringAfter("://").substringAfter('/', "").trimEnd('/').let { if (host(url) in setOf("t.me", "telegram.me", "github.com")) it.lowercase() else it }

    fun same(one: String, two: String) = plain(one) == plain(two)

    /** Who makes Ngram, on Telegram. */
    const val AUTHOR = "https://t.me/Ne1zvestny1c"

    /** Whether the address stands on the board, with what is under it. */
    fun official(url: String): Boolean {
        val asked = plain(url)
        return (Board.links.map { it.url } + AUTHOR + ("https://github.com/" + Admin.REPO)).any { plain(it).let { ours -> asked == ours || '/' in ours.trimEnd('/') && asked.startsWith(ours.trimEnd('/') + "/") } }
    }

    fun state(url: String) = if (states[url] == false) "⚠ " else null

    /** Tells how many do not open. Telegram answers for its own names, since its site has a page for any. */
    fun check(all: List<String>, done: (Int) -> Unit) {
        val account = UserConfig.selectedAccount
        Vault.queue.postRunnable {
            for (url in all) states[url] = try {
                val name = Regex("https://(?:t|telegram)\\.me/([A-Za-z][A-Za-z0-9_]{3,31})/?").matchEntire(url)?.groupValues?.get(1)
                if (name != null) (Vault.ask(account, TLRPC.TL_contacts_resolveUsername().apply { username = name }) as TLRPC.TL_contacts_resolvedPeer).peer != null else opens(url)
            } catch (_: Exception) {
                false
            }
            AndroidUtilities.runOnUIThread { done(all.count { states[it] == false }) }
        }
    }

    private fun opens(url: String): Boolean {
        val connection = URL(url).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            // some sites refuse a program and are there all the same
            connection.responseCode.let { it < 400 || it == 403 || it == 405 || it == 429 }
        } finally {
            connection.disconnect()
        }
    }
}
