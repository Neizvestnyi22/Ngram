/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.look.Field
import org.ngram.look.fields
import org.ngram.look.menu
import org.telegram.messenger.ChatObject
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.tgnet.TLRPC
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/**
 * The user recommends public channels to everybody: any of them, not only those they follow. Nothing is chosen for them and
 * nothing goes by itself, see [Advices].
 */
class ClipsRecommendActivity : BasePreferencesActivity() {

    private val followed: List<TLRPC.Chat> by lazy {
        messagesController.dialogsChannelsOnly.mapNotNull { messagesController.getChat(-it.id) }.filter(Advices::can)
    }

    /** Those that the user has liked in the clips without following them, the best first. */
    private val met: List<TLRPC.Chat> by lazy {
        Taste.of(currentAccount).allChannels.entries.filter { it.value > .3f }.sortedByDescending { it.value }.mapNotNull { messagesController.getChat(it.key) }
            .filter { Advices.can(it) && ChatObject.isNotInChat(it) }.take(40)
    }

    override fun getTitle(): String = getString(R.string.NgramClipsRecommend)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val mine = Advices.all
        items.add(UItem.asShadow(getString(R.string.NgramClipsRecommendHow)))
        items.add(uButton(BY_NAME, getString(R.string.NgramRecommendByName), R.drawable.msg_add, accent = true, searchable = false))
        if (mine.isNotEmpty()) items.add(uButton(SEND, getString(if (Offers.there(currentAccount)) R.string.Send else R.string.NgramClipsRecommendGo), R.drawable.msg_send, mine.count { !it.sent }.let { if (it > 0) "$it" else getString(R.string.NgramRecommendSent) }, accent = true, searchable = false))
        items.add(UItem.asShadow(getString(R.string.NgramRecommendInfo)))
        if (mine.isNotEmpty()) {
            items.add(UItem.asHeader(getString(R.string.NgramRecommendMine)))
            mine.forEachIndexed { i, one ->
                val about = if (one.good) one.topics.joinToString(", ") { getString(it.title) } else getString(R.string.NgramRecommendBad)
                items.add(uButton(MINE + i, one.title.ifEmpty { "@" + one.name }, if (one.good) R.drawable.msg_channel else R.drawable.msg_block2, listOfNotNull(about, getString(R.string.NgramRecommendSent).takeIf { one.sent }).joinToString(" · "), searchable = false).also { it.`object` = one.name })
            }
            items.add(UItem.asShadow(null))
        }
        val names = mine.mapTo(HashSet()) { it.name.lowercase() }
        fun add(title: Int, all: List<TLRPC.Chat>, from: Int) {
            val left = all.withIndex().filter { ChatObject.getPublicUsername(it.value).lowercase() !in names }
            if (left.isEmpty()) return
            items.add(UItem.asHeader(getString(title)))
            for ((i, chat) in left) items.add(uButton(from + i, chat.title.orEmpty(), R.drawable.msg_channel, "@" + ChatObject.getPublicUsername(chat), searchable = false))
            items.add(UItem.asShadow(null))
        }
        add(R.string.NgramRecommendMet, met, MET)
        add(R.string.NgramRecommendFollowed, followed, FOLLOWED)
    }

    private fun redraw() {
        if (!isFinishing && fragmentView != null) listView.adapter.update(true)
    }

    override fun onResume() {
        super.onResume()
        listView?.adapter?.update(false)
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when {
            item.id == SEND -> Advices.send(this, ::redraw)
            item.id == BY_NAME -> fields(getString(R.string.NgramRecommendByName), null, listOf(Field(getString(R.string.NgramRecommendNameHint), 80))) { (text) -> byName(text) }
            item.id >= FOLLOWED -> Advices.ask(this, followed.getOrNull(item.id - FOLLOWED), ::redraw)
            item.id >= MET -> Advices.ask(this, met.getOrNull(item.id - MET), ::redraw)
            item.id >= MINE -> Advices.find(item.`object` as? String ?: return)?.let { change(it) }
        }
    }

    private fun byName(text: String) {
        val name = text.trim().removePrefix("https://").removePrefix("http://").removePrefix("t.me/").removePrefix("telegram.me/").removePrefix("s/").removePrefix("@").substringBefore('/').substringBefore('?')
        fun missing() = BulletinFactory.of(this).createSimpleBulletin(R.raw.error, getString(R.string.NgramRecommendNotFound)).show()
        if (!NAME.matches(name)) {
            missing()
            return
        }
        messagesController.userNameResolver.resolve(name) { id ->
            if (isFinishing || fragmentView == null) return@resolve
            if (id == null || id >= 0) missing() else Advices.ask(this, messagesController.getChat(-id), ::redraw)
        }
    }

    private fun change(one: Advices.Advice) = menu(
        one.title.ifEmpty { "@" + one.name },
        listOf(
            Triple(R.string.NgramRecommendTopics, R.drawable.msg_topics) { byName(one.name) },
            Triple(if (one.good) R.string.NgramRecommendMarkBad else R.string.NgramRecommendMarkGood, if (one.good) R.drawable.msg_unfave else R.drawable.msg_fave) {
                Advices.put(Advices.Advice(one.name, one.title, one.topics, one.language, !one.good))
                redraw()
            },
            Triple(R.string.OpenChannel2, R.drawable.msg_openin) { messagesController.openByUserName(one.name, this, 1) },
            Triple(R.string.NgramRecommendRemove, R.drawable.msg_delete) {
                Advices.remove(one.name)
                redraw()
            },
        ),
    )

    private companion object {
        const val SEND = 1
        const val BY_NAME = 2
        const val MINE = 1_000
        const val MET = 10_000
        const val FOLLOWED = 100_000
        val NAME = Regex("[A-Za-z][A-Za-z0-9_]{3,31}")
    }
}
