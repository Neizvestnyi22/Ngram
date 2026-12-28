/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme

/** Whose site stands behind a mini app, and a way to make it forget everything it keeps on this phone. */
object MiniApps {
    @JvmStatic
    fun on(url: String?) = Features.on(Feature.MINI_APP_FACTS) && host(url) != null

    /** Only the address of the site: the rest of the link holds the pass of the user. */
    private fun host(url: String?): String? = try {
        java.net.URI(url.orEmpty().substringBefore('#').substringBefore('?')).host?.lowercase()
    } catch (e: java.net.URISyntaxException) {
        null
    }

    @JvmStatic
    fun heard(message: android.webkit.ConsoleMessage) {
        if (!Features.on(Feature.MINI_APP_FACTS)) return
        synchronized(journal) {
            if (journal.size == 200) journal.removeFirst()
            journal.addLast("[" + message.messageLevel().name.lowercase() + "] " + message.message().take(500))
        }
    }

    private val journal = ArrayDeque<String>()

    /** What the page has said and which addresses it has loaded; what follows "?" is left out, for it may hold passes. */
    private fun journal(context: Context, page: android.webkit.WebView, resources: Theme.ResourcesProvider?) =
        page.evaluateJavascript("JSON.stringify(performance.getEntriesByType('resource').slice(-150).map(function(e){return Math.round(e.duration)+' ms  '+Math.round((e.transferSize||0)/1024)+' KB  '+e.name.split('?')[0].split('#')[0]}))") { answer ->
            val loaded = try {
                org.json.JSONArray(org.json.JSONTokener(answer.orEmpty()).nextValue().toString()).let { list -> List(list.length()) { list.getString(it).take(200) } }
            } catch (e: org.json.JSONException) {
                emptyList()
            }
            val said = synchronized(journal) { journal.toList() }
            val text = (listOf(getString(R.string.NgramMiniAppSaid)) + said.ifEmpty { listOf("–") } + "" + getString(R.string.NgramMiniAppLoaded) + loaded.ifEmpty { listOf("–") }).joinToString("\n")
            AlertDialog.Builder(context, resources).setTitle(getString(R.string.NgramMiniAppJournal)).setMessage(text).setPositiveButton(getString(R.string.OK), null)
                .setNegativeButton(getString(R.string.Copy)) { _, _ -> AndroidUtilities.addToClipboard(text) }.show()
        }

    @JvmStatic
    fun open(context: Context, page: android.webkit.WebView, name: CharSequence?, resources: Theme.ResourcesProvider?, reload: Runnable) {
        val url = page.url
        val host = host(url) ?: return
        val secure = url.orEmpty().startsWith("https://")
        val text = formatString(R.string.NgramMiniAppText, host, getString(if (secure) R.string.NgramMiniAppSecure else R.string.NgramMiniAppOpen))
        AlertDialog.Builder(context, resources).setTitle(name?.toString().orEmpty().ifEmpty { host }).setMessage(AndroidUtilities.replaceTags(text))
            .setPositiveButton(getString(R.string.OK), null)
            .setNeutralButton(getString(R.string.NgramMiniAppJournal)) { _, _ -> journal(context, page, resources) }
            .setNegativeButton(getString(R.string.NgramMiniAppForget)) { _, _ ->
                WebStorage.getInstance().deleteOrigin((if (secure) "https://" else "http://") + host)
                val cookies = CookieManager.getInstance()
                cookies.getCookie(url)?.split(';')?.forEach { cookies.setCookie(url, it.substringBefore('=').trim() + "=; Max-Age=0; Path=/") }
                cookies.flush()
                reload.run()
            }.show()
    }
}
