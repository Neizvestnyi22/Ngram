/*

 This is the source code of exteraGram for Android.

 We do not and cannot prevent the use of our code,
 but be respectful and credit the original author.

 Copyright @exteraGram, 2022-2026

 Licensed under the GNU GPL v. 3 or later, with the additional terms
 in ADDITIONAL_TERMS.md at the root of the repository.

*/

package com.exteragram.messenger.badges

import com.exteragram.messenger.api.ApiController
import com.exteragram.messenger.getApiBotInfo
import com.exteragram.messenger.utils.network.RemoteUtils
import org.ngram.extra.ExteraServer
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.messenger.browser.Browser
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import java.util.Locale

object DonationLauncher {

    private const val APP_NAME = "donate"
    private const val START_CUSTOM_BADGE = "custom"
    private const val REMOTE_NAME = "universal"

    @JvmStatic
    fun isEnabled(): Boolean = ExteraServer.on

    @JvmStatic
    fun isDonationEntry(name: String, details: String): Boolean {
        return isDonationLink(details) || name.lowercase(Locale.ROOT).contains(REMOTE_NAME)
    }

    private fun donates(): Set<String> = RemoteUtils.getStringSetConfigValue(RemoteUtils.DONATES, emptySet())

    @JvmStatic
    fun isDonationLink(url: String): Boolean {
        val path = url.trim().substringAfter("://", url.trim()).substringBefore('?').trimEnd('/').lowercase()
        return path.removePrefix("www.").startsWith("t.me/") && path.substringAfter('/').let {
            it.equals(getApiBotInfo().second + "/" + APP_NAME, ignoreCase = true)
        }
    }

    @JvmStatic
    fun open(fragment: BaseFragment, customBadge: Boolean) {
        val activity = fragment.parentActivity ?: return
        // Ngram: only this address, nothing about money is taken from the network. Paying is between the user and that bot.
        val url = "https://t.me/" + getApiBotInfo().second + "/" + APP_NAME + if (customBadge) "?startapp=$START_CUSTOM_BADGE" else ""
        fragment.showDialog(
            AlertDialog.Builder(activity, fragment.resourceProvider).setTitle(getString(R.string.NgramExteraDonate)).setMessage(getString(R.string.NgramExteraDonateAsk))
                .setPositiveButton(getString(R.string.Continue)) { _, _ -> go(fragment, url) }.setNegativeButton(getString(R.string.Cancel), null).create()
        )
    }

    private fun go(fragment: BaseFragment, url: String) {
        val activity = fragment.parentActivity ?: return
        Browser.openUrl(activity, url)
        ApiController.watchDonation(UserConfig.getInstance(fragment.currentAccount).clientUserId)
    }
}
