/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.app.Activity
import android.content.Context
import android.net.Uri
import org.ngram.core.NgramCore
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.messenger.browser.Browser
import org.telegram.ui.ActionBar.AlertDialog
import java.net.HttpURLConnection
import java.net.URL

/** Looks at a web address before it opens: says where it really leads, warns of forgeries and takes off the marks that follow the reader. */
object LinkCheck {
    private const val NAME_BEFORE = 1
    private const val NUMBERS = 2
    private const val MIXED = 4
    private const val LOOKALIKE = 8
    private const val PROGRAM = 16
    private const val SHORT = 32
    private const val OPEN = 64

    const val SUSPICIOUS = 0
    const val SHORT_TOO = 1
    const val EVERY = 2

    var level: Int
        get() = ExtraConfig.int("link_level", SUSPICIOUS)
        set(value) = ExtraConfig.put("link_level", value)

    var cleaning: Boolean
        get() = ExtraConfig.int("link_clean", 1) == 1
        set(value) = ExtraConfig.put("link_clean", if (value) 1 else 0)

    fun trusted(): Set<String> = ExtraConfig.text("link_trusted").split(' ').filterTo(LinkedHashSet()) { it.isNotEmpty() }
    fun forgetTrusted() = ExtraConfig.put("link_trusted", null)

    private val OWN = setOf("t.me", "telegram.me", "telegram.dog", "telegram.org", "telegra.ph", "telesco.pe", "graph.org")

    /** True: the link is dealt with here; [open] goes on with the address that is to be opened. */
    fun handle(context: Context, uri: Uri, open: (Context, Uri) -> Unit): Boolean {
        val link = NgramCore.link(uri.toString()) ?: return false
        if (link.domain in OWN) return false
        val wanted = if (cleaning) Uri.parse(link.clean) else uri
        // an open address alone is no reason to stop anybody: it is only mentioned beside the others
        val reasons = link.signs and OPEN.inv() and if (level == SUSPICIOUS) SHORT.inv() else -1
        val activity = AndroidUtilities.findActivity(context)
        if (activity == null || link.domain in trusted() || (level != EVERY && reasons == 0)) {
            if (wanted == uri) return false
            open(context, wanted)
            return true
        }
        ask(activity, link, wanted, open)
        return true
    }

    private fun ask(activity: Activity, link: NgramCore.Link, wanted: Uri, open: (Context, Uri) -> Unit) {
        val short = link.signs and SHORT != 0
        val actions = ArrayList<Pair<String, () -> Unit>>()
        actions.add(getString(R.string.NgramLinkOpen) to { open(activity, wanted) })
        if (short) actions.add(getString(R.string.NgramLinkWhere) to { follow(activity, wanted, open) })
        actions.add(getString(R.string.NgramLinkCopy) to { AndroidUtilities.addToClipboard(wanted.toString()); Unit })
        // a forged address is never put among the trusted by a slip of the finger
        if (link.signs and (LOOKALIKE or MIXED or NAME_BEFORE or NUMBERS) == 0) {
            actions.add(formatString(R.string.NgramBotLinkTrust, link.domain) to {
                ExtraConfig.put("link_trusted", (trusted() + link.domain).joinToString(" "))
                open(activity, wanted)
            })
        }
        AlertDialog.Builder(activity)
            .setTitle(link.host)
            .setMessage((why(link) + shorten(wanted.toString())).joinToString("\n\n"))
            .setItems(actions.map { it.first }.toTypedArray<CharSequence>()) { _, i -> actions[i].second() }
            .setNegativeButton(getString(R.string.Cancel), null)
            .show()
    }

    private fun why(link: NgramCore.Link) = buildList {
        fun has(sign: Int) = link.signs and sign != 0
        if (has(LOOKALIKE)) add(formatString(R.string.NgramLinkLooks, link.like, link.domain))
        if (has(NAME_BEFORE)) add(formatString(R.string.NgramLinkName, link.host))
        if (has(MIXED) && !has(LOOKALIKE)) add(getString(R.string.NgramLinkMixed))
        if (has(NUMBERS)) add(getString(R.string.NgramLinkNumbers))
        if (has(PROGRAM)) add(getString(R.string.NgramLinkProgram))
        if (has(SHORT)) add(getString(R.string.NgramLinkShort))
        if (has(OPEN)) add(getString(R.string.NgramLinkPlain))
    }

    private fun shorten(text: String) = if (text.length <= 300) text else text.take(300) + "…"

    /** Asks the short address where it leads, without opening the page there. */
    private fun follow(activity: Activity, from: Uri, open: (Context, Uri) -> Unit) {
        val waiting = AlertDialog(activity, AlertDialog.ALERT_TYPE_SPINNER)
        waiting.show()
        Utilities.globalQueue.postRunnable {
            var at = from.toString()
            val found = try {
                for (step in 1..6) at = next(at) ?: break
                true
            } catch (e: Exception) {
                false
            }
            AndroidUtilities.runOnUIThread {
                if (activity.isFinishing || activity.isDestroyed || !waiting.isShowing) return@runOnUIThread
                waiting.dismiss()
                val link = NgramCore.link(at)
                if (!found || link == null || at == from.toString()) {
                    AlertDialog.Builder(activity).setTitle(from.host).setMessage(getString(R.string.NgramLinkUnknown)).setPositiveButton(getString(R.string.OK), null).show()
                } else {
                    ask(activity, link, Uri.parse(if (cleaning) link.clean else at), open)
                }
            }
        }
    }

    private fun next(address: String): String? {
        val url = URL(address)
        if (url.protocol != "http" && url.protocol != "https") return null
        // a page of the home network is not to be reached by way of somebody's link
        if (java.net.InetAddress.getAllByName(url.host).any { it.isSiteLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress }) return null
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.requestMethod = "HEAD"
            connection.connectTimeout = 6000
            connection.readTimeout = 6000
            if (connection.responseCode !in 300..399) return null
            return connection.getHeaderField("Location")?.let { URL(url, it).toString() }
        } finally {
            connection.disconnect()
        }
    }
}
