/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.content.Intent
import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.features.Features
import org.ngram.look.Edits
import org.ngram.look.Field
import org.ngram.look.fields
import org.ngram.look.menu
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.browser.Browser
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** The places that belong to Ngram, so that nobody has to guess which channel is the real one. */
class LinksActivity : BasePreferencesActivity() {
    private val own = listOf(
        Triple(R.string.NgramAuthor, R.drawable.msg_openprofile, Links.AUTHOR),
        Triple(R.string.NgramLinkCode, R.drawable.msg_link2, "https://github.com/" + Admin.REPO),
        Triple(R.string.NgramLinkVersions, R.drawable.msg_download, "https://github.com/" + Admin.REPO + "/releases"),
        Triple(R.string.NgramLinkIdeas, R.drawable.msg_help, "https://github.com/" + Admin.REPO + "/issues"),
    )

    override fun getTitle(): String = getString(R.string.NgramLinks)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val board = if (Features.plainMode) emptyList() else Board.links
        val news = Board.newsPlace?.takeIf { it.open && !Features.plainMode }
        val club = Board.club?.takeIf { it.open && !Features.plainMode }
        if (news != null) items.add(link(1, R.drawable.msg_channel, getString(R.string.NgramNews), "https://t.me/" + news.name))
        if (club != null) items.add(link(2, R.drawable.msg_groups, getString(R.string.NgramClub), "https://t.me/" + club.name))
        if (news != null || club != null) items.add(UItem.asShadow(null))
        board.forEachIndexed { i, link ->
            items.add(link(FIRST + i, Links.icon(link.url), link.title, link.url))
            // the words under a link belong to it alone
            if (link.about != null) items.add(UItem.asShadow(link.about))
        }
        if (board.isNotEmpty() && board.last().about == null) items.add(UItem.asShadow(null))
        val rest = own.filter { (_, _, url) -> board.none { Links.same(it.url, url) } }
        rest.forEachIndexed { i, (title, icon, url) -> items.add(link(OWN + i, icon, getString(title), url)) }
        if (rest.isNotEmpty()) items.add(UItem.asShadow(null))
        items.add(UItem.asButton(ASK, R.drawable.menu_factcheck, getString(R.string.NgramLinkAsk)).accent())
        items.add(UItem.asShadow(getString(R.string.NgramLinksInfo)))
    }

    private fun link(id: Int, icon: Int, title: String, url: String) = UItem.asButton(id, icon, title, url.removePrefix("https://").removePrefix("t.me/").let { if ("t.me/" in url) "@$it" else it.substringBefore('/') }.take(24)).also { it.`object` = url }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id != ASK) return Browser.openUrl(context, item.`object` as? String ?: return)
        fields(getString(R.string.NgramLinkAsk), getString(R.string.NgramLinkAskInfo), listOf(Field("https://", 400))) { (entered) ->
            val url = Edits.link(entered)
            val factory = BulletinFactory.of(this)
            if (url != null && Links.official(url)) factory.createSimpleBulletin(R.raw.done, getString(R.string.NgramLinkOurs)).show()
            else factory.createErrorBulletin(getString(R.string.NgramLinkNotOurs)).show()
        }
    }

    override fun onLongClick(item: UItem, view: View, position: Int, x: Float, y: Float): Boolean {
        val url = item.`object` as? String ?: return false
        menu(item.text.toString(), listOf(
            Triple(R.string.Copy, R.drawable.msg_copy) {
                AndroidUtilities.addToClipboard(url)
                BulletinFactory.of(this).createCopyLinkBulletin().show()
            },
            Triple(R.string.ShareFile, R.drawable.msg_share) {
                parentActivity?.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), null))
                Unit
            },
        ))
        return true
    }

    private companion object {
        const val ASK = 90
        const val FIRST = 100
        const val OWN = 200
    }
}
