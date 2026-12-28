/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.json.JSONArray
import org.json.JSONException
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.Field
import org.ngram.look.fields
import org.ngram.look.menu
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserObject
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.util.Date

/** Own ready texts for the message field. A text is only put there: sending stays with the user. */
object QuickTexts {
    class Text(val name: String, val text: String)

    @JvmStatic
    fun on() = Features.on(Feature.QUICK_TEXTS)

    fun all(): List<Text> = try {
        JSONArray(ExtraConfig.text("quick_texts", "[]")).let { list -> List(list.length()) { i -> list.getJSONArray(i).let { Text(it.getString(0), it.getString(1)) } } }
    } catch (e: JSONException) {
        emptyList()
    }

    fun keep(all: List<Text>) = ExtraConfig.put("quick_texts", JSONArray(all.map { JSONArray(listOf(it.name, it.text)) }).toString())

    /** {name}, {date} and {time} become what they stand for. */
    fun fill(text: String, name: String, date: String, time: String) = text.replace("{name}", name).replace("{date}", date).replace("{time}", time).replace(Regex(" +([,.!?])"), "$1")

    fun open(chat: ChatActivity) {
        val all = all()
        val choices = all.map { one -> Triple(R.string.FtQuickTexts, R.drawable.msg_text_outlined) { put(chat, one) } }
        chat.menu(getString(R.string.FtQuickTexts), choices + Triple(R.string.NgramQuickSetUp, R.drawable.msg_edit) { chat.presentFragment(QuickTextsActivity()); Unit }, all.map { it.name })
    }

    private fun put(chat: ChatActivity, one: Text) {
        val field = chat.chatActivityEnterView ?: return
        val formats = LocaleController.getInstance()
        val now = Date()
        val text = fill(one.text, chat.currentUser?.let { UserObject.getFirstName(it) }.orEmpty(), formats.formatterYear.format(now), formats.formatterDay.format(now))
        val old = field.fieldText?.toString().orEmpty()
        field.setFieldText(if (old.isBlank()) text else old.trimEnd() + " " + text)
        field.openKeyboard()
    }
}

class QuickTextsActivity : BasePreferencesActivity() {
    override fun getTitle(): String = getString(R.string.FtQuickTexts)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asButton(ADD, R.drawable.msg_add, getString(R.string.NgramQuickAdd)).accent())
        QuickTexts.all().forEachIndexed { i, one -> items.add(UItem.asButton(ONE + i, R.drawable.msg_text_outlined, one.name, one.text.replace('\n', ' ').take(24))) }
        items.add(UItem.asShadow(getString(R.string.NgramQuickInfo)))
    }

    private fun edit(at: Int) {
        val old = QuickTexts.all().getOrNull(at)
        fields(
            getString(R.string.NgramQuickAdd), getString(R.string.NgramQuickMarks),
            listOf(Field(getString(R.string.NgramQuickName), 40), Field(getString(R.string.NgramQuickText), 2000, lines = 6)), start = listOf(old?.name, old?.text),
        ) { (name, text) ->
            val fresh = QuickTexts.Text(name, text)
            QuickTexts.keep(QuickTexts.all().let { all -> if (old == null) all + fresh else all.mapIndexed { i, one -> if (i == at) fresh else one } })
            listView?.adapter?.update(true)
        }
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id == ADD) return edit(-1)
        val at = item.id - ONE
        val one = QuickTexts.all().getOrNull(at) ?: return
        fun change(all: List<QuickTexts.Text>) { QuickTexts.keep(all); listView?.adapter?.update(true) }
        menu(one.name, listOfNotNull(
            Triple(R.string.Edit, R.drawable.msg_edit) { edit(at) },
            Triple(R.string.NgramQuickUp, R.drawable.msg_go_up) { change(listOf(one) + QuickTexts.all().filterIndexed { i, _ -> i != at }) }.takeIf { at > 0 },
            Triple(R.string.Delete, R.drawable.msg_delete) { change(QuickTexts.all().filterIndexed { i, _ -> i != at }) },
        ))
    }

    private companion object {
        const val ADD = 1
        const val ONE = 10
    }
}
