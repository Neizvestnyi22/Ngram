/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.Field
import org.ngram.look.fields
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.AlertsCreator
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.ProfileActivity
import org.telegram.ui.UsersSelectActivity

/** A search that takes several words at once, a person, a kind and a time. [chat] 0: in all chats. */
class FindActivity(private val chat: Long) : BasePreferencesActivity() {
    private class Found(val dialog: Long, val id: Int, val date: Int, val from: Long, val text: String)

    private var words = ""
    private var person = 0L
    private var kind = 0
    private var since = 0
    private var until = 0
    private var found: List<Found> = emptyList()
    private var people: List<Long> = emptyList()
    private var asked = false

    override fun getTitle(): String = getString(R.string.FtFind)

    /** Opened for music at once. */
    fun music() = apply { kind = KINDS.indexOfFirst { it.first == R.string.NgramNumbersMusic } }

    private fun name(id: Long) = messagesController.getUserOrChat(id)?.let { DialogObject.getName(it) }.orEmpty()

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asHeader(if (chat == 0L) getString(R.string.NgramFindEverywhere) else name(chat)))
        items.add(UItem.asButton(WORDS, R.drawable.msg_search, getString(R.string.NgramFindWords), words))
        if (chat < 0) items.add(UItem.asButton(PERSON, R.drawable.msg_openprofile, getString(R.string.NgramFindPerson), if (person == 0L) getString(R.string.NgramFindAny) else name(person)))
        items.add(UItem.asButton(KIND, R.drawable.msg_media, getString(R.string.NgramCardKind), getString(KINDS[kind].first)))
        items.add(UItem.asButton(SINCE, R.drawable.msg_calendar2, getString(R.string.NgramFindSince), if (since == 0) getString(R.string.NgramFindAny) else GiftDates.date(since)))
        items.add(UItem.asButton(UNTIL, R.drawable.msg_calendar2, getString(R.string.NgramFindUntil), if (until == 0) getString(R.string.NgramFindAny) else GiftDates.date(until)))
        items.add(UItem.asShadow(getString(R.string.NgramFindInfo)))
        items.add(UItem.asButton(GO, R.drawable.msg_search, getString(R.string.NgramFindGo)).accent())
        items.add(UItem.asShadow(if (asked && found.isEmpty() && people.isEmpty()) getString(R.string.NgramFindNothing) else null))
        if (people.isNotEmpty()) {
            items.add(UItem.asHeader(getString(R.string.NgramFindPeople)))
            people.forEachIndexed { i, id -> items.add(UItem.asFilterChat(true, id).apply { this.id = SOMEONE + i }) }
            items.add(UItem.asShadow(null))
        }
        if (found.isNotEmpty()) {
            items.add(UItem.asHeader(formatString(R.string.NgramFindFound, found.size)))
            found.forEachIndexed { i, one ->
                items.add(UItem.asFilterChat(true, if (chat == 0L || one.from == 0L) one.dialog else one.from).apply { id = ONE + i; subtext = GiftDates.date(one.date) + "  ·  " + one.text })
            }
            items.add(UItem.asShadow(null))
        }
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when {
            item.id == WORDS -> fields(getString(R.string.NgramFindWords), getString(R.string.NgramFindWordsInfo), listOf(Field(getString(R.string.NgramFindWords), 200)), start = listOf(words)) { (text) ->
                words = text
                listView?.adapter?.update(true)
            }
            item.id == PERSON -> presentFragment(UsersSelectActivity(true, ArrayList(), 0).apply {
                setDelegate { ids, _ ->
                    person = ids.firstOrNull() ?: 0L
                    this@FindActivity.listView?.adapter?.update(true)
                }
            })
            item.id == KIND -> org.ngram.ui.Pick.one(context, resourceProvider, getString(R.string.NgramCardKind), KINDS.map { getString(it.first) }, kind) { i ->
                kind = i
                listView?.adapter?.update(true)
            }?.show()
            item.id == SINCE -> day(since) { since = it }
            item.id == UNTIL -> day(until) { until = if (it == 0) 0 else it + 24 * 3600 - 1 }
            item.id == GO -> if (words.isBlank() && person == 0L && kind == 0 && since == 0 && until == 0) onClick(items().first { it.id == WORDS }, view, position, x, y) else find()
            item.id >= ONE -> found.getOrNull(item.id - ONE)?.let { presentFragment(ChatActivity.of(it.dialog, it.id)) }
            item.id >= SOMEONE -> people.getOrNull(item.id - SOMEONE)?.let { presentFragment(ProfileActivity.of(it)) }
        }
    }

    private fun items() = ArrayList<UItem>().also { fillItems(it, listView.adapter) }

    /** A second tap on a chosen day takes it away. */
    private fun day(now: Int, set: (Int) -> Unit) {
        if (now != 0) {
            set(0)
            listView?.adapter?.update(true)
            return
        }
        AlertsCreator.createCalendarPickerDialog(context, 1375315200000L, getString(R.string.Select), { day ->
            set(day)
            listView?.adapter?.update(true)
        }, resourceProvider).show()
    }

    private fun find() = ServerWork.start(this, getString(R.string.FtFind), { listView?.adapter?.update(true) }) {
        val parts = words.split('|').map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(8).ifEmpty { listOf("") }
        val all = LinkedHashMap<Pair<Long, Int>, Found>()
        val peer = if (chat != 0L) messagesController.getInputPeer(chat) else null
        val from = if (person != 0L) messagesController.getInputPeer(person) else null
        for (part in parts) {
            say(part.ifEmpty { getString(R.string.Loading) })
            var last = 0
            // two hundred of each word are enough to look through
            repeat(if (chat == 0L) 1 else 2) {
                val page = ask {
                    if (peer != null) TLRPC.TL_messages_search().apply {
                        this.peer = peer
                        q = part
                        if (from != null) { flags = flags or 1; from_id = from }
                        filter = KINDS[kind].second()
                        min_date = since
                        max_date = until
                        offset_id = last
                        limit = 100
                    } else TLRPC.TL_messages_searchGlobal().apply {
                        q = part
                        filter = KINDS[kind].second()
                        min_date = since
                        max_date = until
                        offset_peer = TLRPC.TL_inputPeerEmpty()
                        limit = 100
                    }
                } as? TLRPC.messages_Messages ?: return@repeat
                AndroidUtilities.runOnUIThread { messagesController.putUsers(page.users, false); messagesController.putChats(page.chats, false) }
                for (one in page.messages) {
                    val dialog = MessageObject.getDialogId(one)
                    val text = one.message.orEmpty().replace('\n', ' ').take(120).ifEmpty { org.telegram.messenger.FileLoader.getDocumentFileName(one.media?.document).orEmpty().ifEmpty { getString(R.string.NgramFindMedia) } }
                    all[dialog to one.id] = Found(dialog, one.id, one.date, MessageObject.getFromChatId(one), text)
                }
                last = page.messages.lastOrNull()?.id ?: return@repeat
            }
        }
        val someone = runCatching { someone(words.trim()) }.getOrDefault(emptyList())
        AndroidUtilities.runOnUIThread {
            found = all.values.sortedByDescending { it.date }
            people = someone
            asked = true
        }
        null
    }

    /** A number may be an ID or a phone, and a name with @ belongs to one person. */
    private fun ServerWork.someone(text: String): List<Long> {
        val digits = text.filter { it.isDigit() }
        val out = ArrayList<Long>()
        if (digits.length >= 5 && text.all { it.isDigit() || it in "+-() " }) {
            digits.toLongOrNull()?.takeIf { messagesController.getUserOrChat(it) != null || messagesController.getUserOrChat(-it) != null }?.let { out.add(if (messagesController.getUserOrChat(it) != null) it else -it) }
            if (text.startsWith("+")) (runCatching { ask { TLRPC.TL_contacts_resolvePhone().apply { phone = digits } } }.getOrNull() as? TLRPC.TL_contacts_resolvedPeer)?.let { found ->
                AndroidUtilities.runOnUIThread { messagesController.putUsers(found.users, false) }
                found.users.mapTo(out) { it.id }
            }
        }
        if (text.startsWith("@") && ' ' !in text) (runCatching { ask { TLRPC.TL_contacts_resolveUsername().apply { username = text.drop(1) } } }.getOrNull() as? TLRPC.TL_contacts_resolvedPeer)?.let { found ->
            AndroidUtilities.runOnUIThread { messagesController.putUsers(found.users, false); messagesController.putChats(found.chats, false) }
            out.add(MessageObject.getPeerId(found.peer))
        }
        return out.distinct()
    }

    companion object {
        private const val WORDS = 1
        private const val PERSON = 2
        private const val KIND = 3
        private const val SINCE = 4
        private const val UNTIL = 5
        private const val GO = 6
        private const val SOMEONE = 100
        private const val ONE = 1000
        private val KINDS: List<Pair<Int, () -> TLRPC.MessagesFilter>> = listOf(
            R.string.NgramFindAny to { TLRPC.TL_inputMessagesFilterEmpty() }, R.string.NgramNumbersPhotos to { TLRPC.TL_inputMessagesFilterPhotos() }, R.string.NgramNumbersVideos to { TLRPC.TL_inputMessagesFilterVideo() },
            R.string.NgramNumbersVoices to { TLRPC.TL_inputMessagesFilterVoice() }, R.string.NgramNumbersRounds to { TLRPC.TL_inputMessagesFilterRoundVideo() }, R.string.NgramNumbersMusic to { TLRPC.TL_inputMessagesFilterMusic() },
            R.string.NgramNumbersFiles to { TLRPC.TL_inputMessagesFilterDocument() }, R.string.NgramCardUrls to { TLRPC.TL_inputMessagesFilterUrl() }, R.string.NgramNumbersGifs to { TLRPC.TL_inputMessagesFilterGif() },
        )

        fun on() = Features.on(Feature.FIND)
    }
}
