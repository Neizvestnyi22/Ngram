/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import org.json.JSONObject
import org.ngram.sync.Hub
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R

/** Whether everything the panel stands on works: asked for by the admin, one thing after another. */
object Health {
    enum class What(val title: Int, val icon: Int) {
        SEEN(R.string.NgramHealthSeen, R.drawable.msg_views),
        SENT(R.string.NgramHealthSent, R.drawable.msg_send),
        KEY(R.string.NgramHealthKey, R.drawable.msg_permissions),
        JOBS(R.string.NgramHealthJobs, R.drawable.msg_settings),
        LINKS(R.string.NgramHealthLinks, R.drawable.msg_link2),
    }

    /** [good] null: there was nothing to check. */
    class Answer(val good: Boolean?, val words: String)

    fun check(board: Board.Content, each: (What, Answer) -> Unit) {
        Admin.look { found ->
            val same = found != null && found.badges.size == board.badges.size && found.notices.size == board.notices.size && found.off.size == board.off.size && found.links.size == board.links.size
            each(What.SEEN, Answer(same, getString(if (found == null) R.string.NgramHealthNotRead else if (same) R.string.NgramHealthGood else R.string.NgramHealthOlder)))
        }
        each(What.SENT, Answer(!Admin.behind, getString(if (Admin.behind) R.string.NgramVaultUnseen else R.string.NgramHealthGood)))
        if (!Admin.signedIn) each(What.KEY, Answer(null, getString(R.string.NgramHealthNoKey)))
        else Admin.numbers { found -> each(What.KEY, Answer(found != null, getString(if (found != null) R.string.NgramHealthGood else R.string.NgramHealthKeyBad))) }
        Vault.queue.postRunnable {
            val answer = try {
                val failed = failed(JSONObject(Hub.send(okhttp3.Request.Builder().url("https://api.github.com/repos/${Admin.REPO}/actions/runs?per_page=30").header("User-Agent", "Ngram").build())))
                Answer(failed.isEmpty(), if (failed.isEmpty()) getString(R.string.NgramHealthGood) else formatString(R.string.NgramHealthFailed, failed.joinToString()))
            } catch (e: Exception) {
                FileLog.e(e)
                Answer(null, getString(R.string.NgramHealthNotRead))
            }
            AndroidUtilities.runOnUIThread { each(What.JOBS, answer) }
        }
        val links = board.links.map { it.url }
        if (links.isEmpty()) each(What.LINKS, Answer(null, "–"))
        else Links.check(links) { bad -> each(What.LINKS, Answer(bad == 0, if (bad == 0) getString(R.string.NgramHealthGood) else formatString(R.string.NgramHealthLinksBad, bad, links.size))) }
    }

    /** The jobs whose last finished run did not succeed; the answer lists the newest runs first. */
    fun failed(answer: JSONObject): List<String> {
        val last = LinkedHashMap<String, String>()
        val runs = answer.optJSONArray("workflow_runs") ?: return emptyList()
        for (i in 0 until runs.length()) runs.getJSONObject(i).let { run ->
            val end = run.optString("conclusion")
            if (run.optString("status") == "completed" && end != "cancelled" && end != "skipped") last.putIfAbsent(run.optString("name").take(60), end)
        }
        return last.filterValues { it != "success" }.keys.toList()
    }
}
