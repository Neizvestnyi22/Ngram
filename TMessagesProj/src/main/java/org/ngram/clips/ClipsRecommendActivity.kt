/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.net.Uri
import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.admin.Admin
import org.ngram.core.NgramCore
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ChatObject
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.browser.Browser
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/**
 * The user recommends public channels to everybody. Nothing is chosen for them and nothing goes by itself: the app only opens
 * the page of GitHub with the lines filled in, and the user sends it there under their own name.
 */
class ClipsRecommendActivity : BasePreferencesActivity() {

    private val channels: List<TLRPC.Chat> by lazy {
        messagesController.dialogsChannelsOnly.mapNotNull { messagesController.getChat(-it.id) }.filter { ChatObject.isChannelAndNotMegaGroup(it) && ChatObject.isPublic(it) && !it.scam && !it.fake }
    }
    private val topics: Map<Long, ClipsTopic?> by lazy {
        val found = NgramCore.topics(Array(channels.size) { "" }, Array(channels.size) { channels[it].title.orEmpty() })
        channels.withIndex().associate { (i, chat) -> chat.id to found?.get(i)?.let(ClipsTopic::at) }
    }
    private val chosen = LinkedHashMap<Long, ClipsTopic>()

    override fun getTitle(): String = getString(R.string.NgramClipsRecommend)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asShadow(getString(R.string.NgramClipsRecommendHow)))
        if (channels.isEmpty()) {
            items.add(UItem.asShadow(getString(R.string.NgramClipsRecommendNone)))
            return
        }
        items.add(uButton(SEND, getString(R.string.NgramClipsRecommendGo), R.drawable.msg_send, "${chosen.size}", accent = chosen.isNotEmpty(), searchable = false))
        items.add(UItem.asShadow(null))
        channels.forEachIndexed { i, chat ->
            val topic = chosen[chat.id] ?: topics[chat.id]
            items.add(uCheck(i + 1, chat.title.orEmpty(), chat.id in chosen, listOfNotNull("@" + ChatObject.getPublicUsername(chat), topic?.let { getString(it.title) }).joinToString(" · "), searchable = false))
        }
        items.add(UItem.asShadow(getString(R.string.NgramClipsRecommendHold)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id == SEND) {
            send()
            return
        }
        val chat = channels.getOrNull(item.id - 1) ?: return
        if (chat.id in chosen) chosen.remove(chat.id)
        else {
            if (chosen.size >= Picks.MOST) {
                BulletinFactory.of(this).createSimpleBulletin(R.raw.info, formatString(R.string.NgramClipsRecommendMost, Picks.MOST)).show()
                return
            }
            val topic = topics[chat.id]
            if (topic == null) {
                askTopic(chat)
                return
            }
            chosen[chat.id] = topic
        }
        listView.adapter.update(true)
    }

    override fun onLongClick(item: UItem, view: View, position: Int, x: Float, y: Float): Boolean {
        askTopic(channels.getOrNull(item.id - 1) ?: return false)
        return true
    }

    /** The name of the channel has not told what it is about, or has told it wrong. */
    private fun askTopic(chat: TLRPC.Chat) {
        val all = ClipsTopic.entries
        showDialog(
            AlertDialog.Builder(context, resourceProvider)
                .setTitle(chat.title)
                .setItems(all.map { getString(it.title) as CharSequence }.toTypedArray()) { _, which ->
                    if (chosen.size < Picks.MOST || chat.id in chosen) chosen[chat.id] = all[which]
                    listView.adapter.update(true)
                }
                .setNegativeButton(getString(R.string.Cancel), null)
                .create(),
        )
    }

    private fun send() {
        if (chosen.isEmpty()) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.info, getString(R.string.NgramClipsRecommendChoose)).show()
            return
        }
        val lines = Picks.letter(chosen.mapNotNull { (id, topic) -> channels.firstOrNull { it.id == id }?.let { Triple(ChatObject.getPublicUsername(it), listOf(topic), Clip.languageOf(it.title.orEmpty())?.takeIf { code -> code.length == 2 }) } })
        showDialog(
            AlertDialog.Builder(context, resourceProvider)
                .setTitle(getString(R.string.NgramClipsRecommend))
                .setMessage(AndroidUtilities.replaceTags(formatString(R.string.NgramClipsRecommendSure, chosen.size)))
                .setPositiveButton(getString(R.string.Continue)) { _, _ ->
                    val page = Uri.parse("https://github.com/${Admin.REPO}/issues/new").buildUpon().appendQueryParameter("title", "[feed] ${chosen.size}").appendQueryParameter("body", lines).build()
                    Browser.openUrl(context, page, false)
                }
                .setNegativeButton(getString(R.string.Cancel), null)
                .create(),
        )
    }

    private companion object {
        const val SEND = 100_000
    }
}
