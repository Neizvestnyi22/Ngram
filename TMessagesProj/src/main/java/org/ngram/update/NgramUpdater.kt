/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.update

import android.app.Activity
import com.exteragram.messenger.utils.network.ExteraHttpClient
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.BuildConfig
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.browser.Browser
import org.telegram.ui.ActionBar.AlertDialog
import java.io.IOException

/**
 * Looks at the public GitHub releases of Ngram and offers to open the page of a newer one.
 * Nothing is downloaded or installed by the app itself, and no user data is sent.
 */
object NgramUpdater {

    const val REPO_URL = "https://github.com/Neizvestnyi22/Ngram"
    const val BASE_URL = "https://github.com/exteraSquad/exteraGram"
    private const val API_URL = "https://api.github.com/repos/Neizvestnyi22/Ngram/releases?per_page=10"

    class Release(val version: String, val notes: String, val url: String)

    fun interface Result {
        fun onResult(release: Release?, failed: Boolean)
    }

    @JvmStatic
    fun check(result: Result) {
        val request = Request.Builder()
            .url(API_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Ngram")
            .build()
        ExteraHttpClient.client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = deliver(result, null, true)

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use {
                        if (!it.isSuccessful) return deliver(result, null, true)
                        deliver(result, newest(JSONArray(it.body?.string().orEmpty())), false)
                    }
                } catch (e: Exception) {
                    FileLog.e(e)
                    deliver(result, null, true)
                }
            }
        })
    }

    @JvmStatic
    fun show(activity: Activity, release: Release) {
        if (activity.isFinishing) return
        AlertDialog.Builder(activity)
            .setTitle(formatString(R.string.NgramUpdateTitle, release.version))
            .setMessage(release.notes.ifBlank { getString(R.string.NgramUpdateNoNotes) })
            .setPositiveButton(getString(R.string.NgramUpdateOpen)) { _, _ -> Browser.openUrl(activity, release.url) }
            .setNegativeButton(getString(R.string.AppUpdateRemindMeLater), null)
            .show()
    }

    private fun deliver(result: Result, release: Release?, failed: Boolean) {
        AndroidUtilities.runOnUIThread { result.onResult(release, failed) }
    }

    private fun newest(releases: JSONArray): Release? {
        var best: Release? = null
        for (i in 0 until releases.length()) {
            val item = releases.optJSONObject(i) ?: continue
            if (item.optBoolean("draft") || item.optBoolean("prerelease")) continue
            val version = item.optString("tag_name").removePrefix("v")
            val url = item.optString("html_url")
            if (!url.startsWith("$REPO_URL/")) continue
            if (compareVersions(version, best?.version ?: BuildConfig.NGRAM_VERSION) > 0) {
                best = Release(version, item.optString("body").trim().take(1500), url)
            }
        }
        return best
    }

    /** Compares dotted numeric versions, ignoring anything that is not a number. */
    @JvmStatic
    fun compareVersions(a: String, b: String): Int {
        val left = a.split('.', '-').mapNotNull { it.toIntOrNull() }
        val right = b.split('.', '-').mapNotNull { it.toIntOrNull() }
        for (i in 0 until maxOf(left.size, right.size)) {
            val diff = left.getOrElse(i) { 0 }.compareTo(right.getOrElse(i) { 0 })
            if (diff != 0) return diff
        }
        return 0
    }
}
