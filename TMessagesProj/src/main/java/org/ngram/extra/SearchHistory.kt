/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.look.sure
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.ngram.features.Feature
import org.ngram.features.Features
import org.json.JSONArray
import org.json.JSONObject

/** What was looked for inside chats. Kept only on the phone, for each account apart. */
object SearchHistory {
    private const val MOST = 50

    class One(val words: String, val dialog: Long)

    @JvmStatic
    fun on() = Features.on(Feature.SEARCH_HISTORY)

    private fun key(account: Int) = "searches_" + org.telegram.messenger.UserConfig.getInstance(account).clientUserId

    fun all(account: Int): List<One> = try {
        val list = JSONArray(ExtraConfig.text(key(account), "[]"))
        List(list.length()) { i -> list.getJSONObject(i).let { One(it.getString("w"), it.getLong("d")) } }
    } catch (e: org.json.JSONException) {
        emptyList()
    }

    private fun save(account: Int, all: List<One>) = ExtraConfig.put(key(account), JSONArray(all.map { JSONObject().put("w", it.words).put("d", it.dialog) }).toString())

    /** A secret chat leaves no traces. */
    @JvmStatic
    fun add(account: Int, dialog: Long, words: String?) {
        val text = words?.trim().orEmpty()
        if (!on() || text.length < 2 || DialogObject.isEncryptedDialog(dialog)) return
        save(account, with(all(account), One(text.take(100), dialog)))
    }

    fun with(all: List<One>, one: One) = (listOf(one) + all.filterNot { it.dialog == one.dialog && it.words.equals(one.words, true) }).take(MOST)

    fun remove(account: Int, one: One) = save(account, all(account).filterNot { it.dialog == one.dialog && it.words == one.words })

    fun clear(account: Int, dialog: Long) = save(account, if (dialog == 0L) emptyList() else all(account).filterNot { it.dialog == dialog })

    @JvmStatic
    fun open(chat: ChatActivity) = chat.presentFragment(SearchHistoryActivity(chat))
}

class SearchHistoryActivity(private val chat: ChatActivity) : BasePreferencesActivity() {
    private var rows: List<SearchHistory.One> = emptyList()

    override fun getTitle(): String = getString(R.string.FtSearchHistory)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val (here, others) = SearchHistory.all(currentAccount).partition { it.dialog == chat.dialogId }
        rows = here + others
        if (rows.isEmpty()) return run { items.add(UItem.asShadow(getString(R.string.NgramSearchesEmpty))) }
        var i = 0
        for ((title, part) in listOf(getString(R.string.NgramSearchesHere) to here, getString(R.string.NgramSearchesOther) to others)) {
            if (part.isEmpty()) continue
            items.add(UItem.asHeader(title))
            for (one in part) items.add(UItem.asButton(ONE + i++, R.drawable.msg_recent, one.words, if (one.dialog == chat.dialogId) "" else name(one.dialog)))
            items.add(UItem.asShadow(if (part === rows || part === others || others.isEmpty()) getString(R.string.NgramSearchesInfo) else null))
        }
        items.add(UItem.asButton(CLEAR, R.drawable.msg_clear, getString(R.string.NgramSearchesClear)).red())
        items.add(UItem.asShadow(null))
    }

    private fun name(dialog: Long) = messagesController.getUserOrChat(dialog)?.let { DialogObject.getName(it) }.orEmpty()

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id == CLEAR) return sure(getString(R.string.FtSearchHistory), getString(R.string.NgramSearchesSure), getString(R.string.Delete)) {
            SearchHistory.clear(currentAccount, 0)
            listView?.adapter?.update(true)
        }
        val one = rows.getOrNull(item.id - ONE) ?: return
        if (one.dialog == chat.dialogId) {
            finishFragment()
            AndroidUtilities.runOnUIThread({ chat.openSearchWithText(one.words) }, 300)
        } else {
            val next = ChatActivity.of(one.dialog)
            presentFragment(next, true)
            AndroidUtilities.runOnUIThread({ if (next.parentActivity != null) next.openSearchWithText(one.words) }, 700)
        }
    }

    override fun onLongClick(item: UItem, view: View, position: Int, x: Float, y: Float): Boolean {
        val one = rows.getOrNull(item.id - ONE) ?: return false
        sure(one.words, getString(R.string.NgramSearchesOne), getString(R.string.Delete)) {
            SearchHistory.remove(currentAccount, one)
            listView?.adapter?.update(true)
        }
        return true
    }

    private companion object {
        const val CLEAR = 1
        const val ONE = 100
    }
}
