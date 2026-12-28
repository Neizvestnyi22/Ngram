/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.content.Context
import android.net.Uri
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.browser.Browser
import org.telegram.ui.ActionBar.AlertDialog

/**
 * A link to a bot may carry a code that tells the bot who has invited you. Such a link is opened only after a question,
 * or always without the code. A code is also how some bots sign you in, so nothing is dropped silently by default.
 */
object BotLinks {
    const val ASK = 0
    const val ALWAYS_CLEAN = 1

    private val PARAMETERS = setOf("start", "startapp", "startgroup", "startchannel")

    var mode: Int
        get() = ExtraConfig.int("bot_links", ASK)
        set(value) = ExtraConfig.put("bot_links", value)

    class Link(val bot: String, val code: String, val clean: Uri)

    /** Null: not a link to a bot with a code. */
    fun parse(uri: Uri): Link? {
        val scheme = uri.scheme?.lowercase() ?: return null
        if (uri.isOpaque) return null
        val bot = when (scheme) {
            "tg" -> if (uri.host.equals("resolve", true)) uri.getQueryParameter("domain") else null
            "http", "https" -> when (uri.host?.lowercase()?.removePrefix("www.")) {
                "t.me", "telegram.me", "telegram.dog" -> uri.pathSegments.firstOrNull()
                else -> null
            }
            else -> null
        } ?: return null
        val code = PARAMETERS.firstNotNullOfOrNull { name -> uri.getQueryParameter(name)?.takeIf { it.isNotEmpty() } } ?: return null
        val query = uri.encodedQuery.orEmpty().split('&').filter { it.substringBefore('=').lowercase() !in PARAMETERS }.joinToString("&")
        return Link(bot, code, uri.buildUpon().encodedQuery(query.ifEmpty { null }).build())
    }

    /** True: the link is dealt with here; [open] goes on with the address the user has chosen. */
    @JvmStatic
    fun handle(context: Context, uri: Uri): Boolean {
        if (passing || !Features.on(Feature.BOT_LINKS)) return false
        val link = parse(uri) ?: return LinkCheck.handle(context, uri, ::open)
        if (link.bot.lowercase() in trusted()) return false
        if (mode == ALWAYS_CLEAN) {
            open(context, link.clean)
            return true
        }
        val activity = AndroidUtilities.findActivity(context) ?: return false
        AlertDialog.Builder(activity)
            .setTitle(getString(R.string.NgramBotLink))
            .setMessage(formatString(R.string.NgramBotLinkText, link.bot, link.code))
            .setItems(
                arrayOf<CharSequence>(getString(R.string.NgramBotLinkClean), getString(R.string.NgramBotLinkFull), formatString(R.string.NgramBotLinkTrust, link.bot)),
            ) { _, which ->
                if (which == 2) ExtraConfig.put("bot_links_trusted", (trusted() + link.bot.lowercase()).joinToString(" "))
                open(activity, if (which == 0) link.clean else uri)
            }
            .setNegativeButton(getString(R.string.Cancel), null)
            .show()
        return true
    }

    fun trusted(): Set<String> = ExtraConfig.text("bot_links_trusted").split(' ').filterTo(LinkedHashSet()) { it.isNotEmpty() }

    fun forgetTrusted() = ExtraConfig.put("bot_links_trusted", null)

    private var passing = false

    private fun open(context: Context, uri: Uri) {
        passing = true
        try {
            Browser.openUrl(context, uri)
        } finally {
            passing = false
        }
    }
}
