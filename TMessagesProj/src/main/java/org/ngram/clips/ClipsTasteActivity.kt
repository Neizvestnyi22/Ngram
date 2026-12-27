/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.tanh

/** What the clips have learned about the user, and a way to correct every line of it. */
class ClipsTasteActivity : BasePreferencesActivity() {

    private class Row(val name: String, val prefer: (Boolean) -> Unit, val forget: () -> Unit)

    private var rows: List<Row> = emptyList()

    override fun getTitle(): String = getString(R.string.NgramClipsLearned)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val taste = Taste.of(currentAccount)
        val rows = ArrayList<Row>()
        fun head(title: Int) = items.add(UItem.asHeader(getString(title)))
        fun add(name: String, value: Float?, prefer: (Boolean) -> Unit, forget: () -> Unit) {
            rows.add(Row(name, prefer, forget))
            items.add(uButton(rows.size, name, 0, value?.let(::percent), searchable = false))
        }
        val topics = taste.allTopics.filter { abs(it.value) > .05f }.entries.sortedByDescending { it.value }
        if (topics.isNotEmpty()) {
            head(R.string.NgramClipsTopics)
            for ((topic, value) in topics) add(getString(topic.title), tanh(value / 2), { taste.prefer(topic, it) }) { taste.forgetTopic(topic) }
            items.add(UItem.asShadow(null))
        }
        val channels = taste.allChannels.entries.filter { abs(it.value) > .3f }.mapNotNull { (id, value) -> messagesController.getChat(id)?.title?.let { Triple(id, it, value) } }.sortedByDescending { it.third }
        if (channels.isNotEmpty()) {
            head(R.string.NgramClipsLearnedAllChannels)
            for ((id, title, value) in channels.take(15) + channels.drop(15).takeLast(10)) add(title, tanh(value / 3), { taste.preferChannel(id, it) }) { taste.forgetChannel(id) }
            items.add(UItem.asShadow(null))
        }
        for ((title, liked) in listOf(R.string.NgramClipsLearnedWords to true, R.string.NgramClipsLearnedNot to false)) {
            val words = taste.topWords(liked, 20)
            if (words.isEmpty()) continue
            head(title)
            for (word in words) add(word, null, { taste.preferWord(word, it) }) { taste.forgetWord(word) }
            items.add(UItem.asShadow(null))
        }
        if (rows.isEmpty()) items.add(UItem.asShadow(getString(R.string.NgramClipsLearnedNothing)))
        else {
            items.add(uButton(MOOD, getString(R.string.NgramClipsForgetMood), R.drawable.msg_reset, searchable = false))
            items.add(UItem.asShadow(getString(R.string.NgramClipsForgetMoodInfo)))
        }
        this.rows = rows
    }

    private fun percent(value: Float) = (value * 100).roundToInt().let { if (it > 0) "+$it %" else if (it < 0) "−${-it} %" else "0 %" }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id == MOOD) {
            Taste.of(currentAccount).forgetMood()
            BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(R.string.NgramClipsForgetMoodDone)).show()
            return
        }
        val row = rows.getOrNull(item.id - 1) ?: return
        val names = arrayOf<CharSequence>(getString(R.string.NgramClipsTasteMore), getString(R.string.NgramClipsTasteLess), getString(R.string.NgramClipsTasteForget))
        showDialog(
            AlertDialog.Builder(context, resourceProvider)
                .setTitle(row.name)
                .setItems(names) { _, which ->
                    if (which == 2) row.forget() else row.prefer(which == 0)
                    listView.adapter.update(true)
                }
                .setNegativeButton(getString(R.string.Cancel), null)
                .create(),
        )
    }

    private companion object {
        const val MOOD = 100_000
    }
}
