/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject
import org.ngram.admin.Board
import org.ngram.admin.Vault
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLoader
import org.telegram.messenger.MessagesController
import org.telegram.messenger.MessagesStorage
import org.telegram.messenger.NotificationsController
import org.telegram.messenger.UserConfig
import org.telegram.messenger.Utilities
import org.telegram.tgnet.TLRPC
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * The open group of Ngram in Telegram. People write in it themselves, each message has a tag that says what it is, and
 * every copy of Ngram reads it. Who wrote a message is told by Telegram, so nobody can show a look for somebody else.
 * Nothing is written without a press of a button, and there is no server besides Telegram.
 */
object Club {
    enum class Tag(val word: String) { LOOK("#ngramlook"), THANKS("#ngramthanks"), GUEST("#ngramguest"), IDEA("#ngramidea"), REPORT("#ngramreport"), SEALED("#ngramsealed") }

    /** A message of the group with the name of the one who wrote it. */
    class Entry(val id: Int, val from: Long, val name: String, val text: String, val date: Int, val votes: Int = 0, val voted: Boolean = false)

    enum class Result { DONE, ALREADY, NO_NETWORK, REFUSED }

    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_club", Context.MODE_PRIVATE) }
    private val asked = ConcurrentHashMap<Long, Long>()

    internal val place: Vault.Place? get() = Board.club?.takeIf { it.open }
    val there get() = place != null && Features.on(Feature.LOOKS)

    private fun user(account: Int) = UserConfig.getInstance(account).clientUserId

    private fun find(account: Int, place: Vault.Place, words: String, from: TLRPC.InputPeer? = null, limit: Int = 100, before: Int = 0): TLRPC.messages_Messages {
        val found = Vault.ask(account, TLRPC.TL_messages_search().apply {
            peer = Vault.peer(account, place)
            q = words
            from_id = from
            saved_reaction = null
            filter = TLRPC.TL_inputMessagesFilterEmpty()
            this.limit = limit
            offset_id = before
        }) as TLRPC.messages_Messages
        MessagesStorage.getInstance(account).putUsersAndChats(found.users, found.chats, true, true)
        AndroidUtilities.runOnUIThread {
            MessagesController.getInstance(account).putUsers(found.users, false)
            MessagesController.getInstance(account).putChats(found.chats, false)
        }
        return found
    }

    private val TLRPC.Message.sender: Long get() = (from_id as? TLRPC.TL_peerUser)?.user_id ?: 0

    /** The words after the tags. */
    private fun body(message: TLRPC.Message) = message.message.orEmpty().substringAfter('\n', "").trim()

    private fun has(message: TLRPC.Message, tag: String) = message.message.orEmpty().substringBefore('\n').split(' ').any { it == tag }

    private fun look(messages: List<TLRPC.Message>): Look? {
        val text = messages.firstOrNull { has(it, Tag.LOOK.word) && body(it).startsWith("{") } ?: return null
        val look = Looks.attempt { Look.parse(JSONObject(body(text))) } ?: return null
        val photo = if (look[Perk.PHOTO] == null) null else messages.firstOrNull { has(it, Tag.LOOK.word) && it.media?.photo is TLRPC.TL_photo }
        photo?.dialog_id = -(place?.id ?: 0)
        return Look(look.values, emptyList(), photo)
    }

    /** The newest looks at once, a few times a day: that is enough for the list of chats. */
    fun maybe() {
        val account = UserConfig.selectedAccount
        val place = place ?: return
        val now = System.currentTimeMillis()
        if (!there || user(account) == 0L) return
        if (now - store.getLong("all", 0) in 0 until 6 * 3_600_000L && asked.isNotEmpty()) return
        asked[0] = now
        store.edit { putLong("all", now) }
        Vault.queue.postRunnable {
            Looks.attempt {
                val all = find(account, place, Tag.LOOK.word).messages.groupBy { it.sender }
                for ((from, messages) in all) if (from > 0) look(messages)?.let { Looks.found(from, it) }
                AndroidUtilities.runOnUIThread { Looks.renew() }
            }
        }
    }

    /** When a profile or a chat is opened; asked for once in an hour. [done] runs when there is something new. */
    @JvmStatic
    fun load(account: Int, dialog: Long, done: Runnable?) {
        val place = place ?: return
        if (dialog <= 0 || !there || dialog == user(account)) return
        val now = System.currentTimeMillis()
        if (now - (asked[dialog] ?: 0) in 0 until 3_600_000L) return
        val from = MessagesController.getInstance(account).getInputPeer(dialog) ?: return
        asked[dialog] = now
        Vault.queue.postRunnable {
            Looks.attempt {
                val before = Looks.of(dialog)
                Looks.found(dialog, look(find(account, place, Tag.LOOK.word, from, 10).messages))
                if (before != null || Looks.of(dialog) != null) AndroidUtilities.runOnUIThread { done?.run() }
            } ?: asked.remove(dialog)
        }
    }

    private fun work(done: (Result) -> Unit, action: () -> Result) = Vault.queue.postRunnable {
        val result = try {
            action()
        } catch (_: Vault.Refused) {
            Result.REFUSED
        } catch (_: IOException) {
            Result.NO_NETWORK
        } catch (e: Exception) {
            org.telegram.messenger.FileLog.e(e)
            Result.REFUSED
        }
        AndroidUtilities.runOnUIThread { done(result) }
    }

    fun joined(account: Int): Boolean = place?.let { MessagesController.getInstance(account).getChat(it.id) }?.let { !it.left && !it.kicked } == true

    /** Only those who are in the group can write; it makes no sound. */
    private fun join(account: Int, place: Vault.Place) {
        if (joined(account)) return
        val done = Vault.ask(account, TLRPC.TL_channels_joinChannel().apply { channel = Vault.channel(account, place) })
        (done as? TLRPC.TL_chatInviteJoinResultOk)?.updates?.let { Vault.apply(account, it) }
        AndroidUtilities.runOnUIThread { NotificationsController.getInstance(account).setDialogNotificationsSettings(-place.id, 0, NotificationsController.SETTING_MUTE_FOREVER) }
    }

    private fun send(account: Int, place: Vault.Place, text: String, photo: TLRPC.InputFile? = null) {
        val peer = Vault.peer(account, place)
        val sent = Vault.ask(
            account,
            if (photo == null) TLRPC.TL_messages_sendMessage().apply {
                this.peer = peer
                message = text
                random_id = Utilities.random.nextLong()
                no_webpage = true
                silent = true
            } else TLRPC.TL_messages_sendMedia().apply {
                this.peer = peer
                message = text
                media = TLRPC.TL_inputMediaUploadedPhoto().apply { file = photo }
                random_id = Utilities.random.nextLong()
                silent = true
            },
        )
        if (sent is TLRPC.Updates) MessagesController.getInstance(account).processUpdates(sent, false)
    }

    private fun delete(place: Vault.Place, account: Int, messages: List<Int>) {
        if (messages.isEmpty()) return
        AndroidUtilities.runOnUIThread { MessagesController.getInstance(account).deleteMessages(ArrayList(messages), null, null, -place.id, 0, true, 0) }
    }

    /** Shows one's own look to everybody, or takes it back when there is nothing in it. */
    fun publish(account: Int, done: (Result) -> Unit) {
        val place = place ?: return done(Result.REFUSED)
        val user = user(account)
        val file = Looks.localPhoto(user)
        val sent = store.getLong("photo_$user", 0)
        if (file != null && file.lastModified() != sent) {
            FileLoader.getInstance(account).uploadFile(file.path) { input -> if (input == null) done(Result.NO_NETWORK) else publish(account, place, input, file.lastModified(), done) }
        } else publish(account, place, null, sent, done)
    }

    private fun publish(account: Int, place: Vault.Place, photo: TLRPC.InputFile?, stamp: Long, done: (Result) -> Unit) = work(done) {
        val user = user(account)
        val look = Looks.mine(user)
        if (!look.empty) join(account, place)
        val old = find(account, place, Tag.LOOK.word, TLRPC.TL_inputPeerSelf()).messages.filter { it.sender == user }
        if (photo != null) send(account, place, Tag.LOOK.word, photo)
        if (!look.empty) send(account, place, Tag.LOOK.word + "\n" + look.write().toString().replace("\\/", "/"))
        // the new one stands already, so nobody sees an empty profile in between
        val keepsPhoto = photo == null && look[Perk.PHOTO] != null
        delete(place, account, old.filter { !keepsPhoto || it.media?.photo == null }.map { it.id })
        store.edit { if (look[Perk.PHOTO] == null) remove("photo_$user") else putLong("photo_$user", stamp) }
        Looks.published(user)
        Result.DONE
    }

    // what people write to each other

    /** The part after a sign that no language has: names are only a word for Telegram's search. */
    private fun about(dialog: Long) = "#ngramto$dialog"

    fun count(account: Int, dialog: Long, done: (thanks: Int, guests: List<Entry>) -> Unit) {
        val place = place ?: return
        Vault.queue.postRunnable {
            Looks.attempt {
                val found = find(account, place, about(dialog))
                val hidden = Looks.value(dialog, Perk.HIDDEN)?.split(',').orEmpty().toSet()
                val thanks = found.messages.filter { has(it, Tag.THANKS.word) && it.sender != dialog }.distinctBy { it.sender }.size
                val guests = found.messages.filter { has(it, Tag.GUEST.word) && it.id.toString() !in hidden }.map { entry(it, found) }
                AndroidUtilities.runOnUIThread { done(thanks, guests) }
            }
        }
    }

    private fun entry(message: TLRPC.Message, all: TLRPC.messages_Messages): Entry {
        val from = all.users.firstOrNull { it.id == message.sender }
        val likes = message.reactions?.results.orEmpty().filter { (it.reaction as? TLRPC.TL_reactionEmoji)?.emoticon == LIKE }
        return Entry(message.id, message.sender, org.telegram.messenger.UserObject.getUserName(from), body(message), message.date, likes.sumOf { it.count }, likes.any { it.chosen })
    }

    /** One thanks from one person. */
    fun thank(account: Int, dialog: Long, done: (Result) -> Unit) = work(done) {
        val place = place ?: return@work Result.REFUSED
        val old = find(account, place, about(dialog), TLRPC.TL_inputPeerSelf()).messages
        if (old.any { has(it, Tag.THANKS.word) }) return@work Result.ALREADY
        join(account, place)
        send(account, place, Tag.THANKS.word + " " + about(dialog))
        Result.DONE
    }

    fun visit(account: Int, dialog: Long, text: String, done: (Result) -> Unit) = write(account, Tag.GUEST.word + " " + about(dialog), text, done)

    fun write(account: Int, tag: Tag, text: String, done: (Result) -> Unit) = write(account, tag.word, text, done)

    private fun write(account: Int, tags: String, text: String, done: (Result) -> Unit) = work(done) {
        val place = place ?: return@work Result.REFUSED
        join(account, place)
        send(account, place, tags + "\n" + text.trim().take(1500))
        Result.DONE
    }

    /** The user has just agreed to it: letters go through the group. */
    internal fun enter(account: Int) = work({}) {
        join(account, place ?: return@work Result.REFUSED)
        Result.DONE
    }

    /** A letter that only the author can read; [seal] runs apart from the screen. */
    internal fun sendSealed(account: Int, seal: () -> String, done: (Result) -> Unit) = work(done) {
        val place = place ?: return@work Result.REFUSED
        val text = Tag.SEALED.word + "\n" + seal()
        if (text.length > 4000) return@work Result.REFUSED
        join(account, place)
        send(account, place, text)
        Result.DONE
    }

    /** Whole lines, as many in one message as fit. */
    internal fun portions(lines: List<String>, most: Int): List<String> {
        val out = ArrayList<StringBuilder>()
        for (line in lines) {
            val last = out.lastOrNull()
            if (last == null || last.length + line.length + 1 > most) out.add(StringBuilder(line)) else last.append('\n').append(line)
        }
        return out.map { it.toString() }
    }

    /** Such letters, the newest first. Runs apart from the screen. */
    internal fun sealedNow(account: Int): List<Entry> {
        val place = place ?: return emptyList()
        val all = ArrayList<Entry>()
        var before = 0
        while (all.size < 2000) {
            val found = find(account, place, Tag.SEALED.word, before = before)
            found.messages.filter { has(it, Tag.SEALED.word) && it.sender > 0 }.mapTo(all) { entry(it, found) }
            if (found.messages.size < 100) break
            before = found.messages.minOf { it.id }
        }
        return all
    }

    internal fun <T> sealed(account: Int, read: (List<Entry>) -> T, done: (T?) -> Unit) = list(done) { read(sealedNow(account)) }

    internal class Members(val total: Int, val people: List<TLRPC.User>)

    /** The people of the group from the number [from] on; with [words] those whose names have them. */
    internal fun members(account: Int, words: String, from: Int, done: (Members?) -> Unit) = list(done) { place -> members(account, place, words, from, 200) }

    private fun members(account: Int, place: Vault.Place, words: String, from: Int, most: Int): Members {
        val found = Vault.ask(account, TLRPC.TL_channels_getParticipants().apply {
            channel = Vault.channel(account, place)
            filter = if (words.isBlank()) TLRPC.TL_channelParticipantsRecent() else TLRPC.TL_channelParticipantsSearch().apply { q = words.trim().removePrefix("@") }
            offset = from
            limit = most
        }) as? TLRPC.TL_channels_channelParticipants ?: return Members(0, emptyList())
        MessagesStorage.getInstance(account).putUsersAndChats(found.users, found.chats, true, true)
        AndroidUtilities.runOnUIThread { MessagesController.getInstance(account).putUsers(found.users, false) }
        val order = found.participants.map { if (it.user_id != 0L) it.user_id else org.telegram.messenger.MessageObject.getPeerId(it.peer) }
        return Members(found.count, order.mapNotNull { id -> found.users.firstOrNull { it.id == id && !it.deleted } })
    }

    /** What is written in the group, counted by Telegram, and how many people are in it. */
    internal class Numbers(val members: Int, val letters: Map<Tag, Int>)

    internal fun numbersNow(account: Int): Numbers? {
        val place = place ?: return null
        val people = members(account, place, "", 0, 1).total
        return Numbers(people, Tag.entries.associateWith { tag -> find(account, place, tag.word, limit = 1).let { if (it.count > 0) it.count else it.messages.size } })
    }

    internal fun numbers(account: Int, done: (Numbers?) -> Unit) = list(done) { numbersNow(account) }

    /** Takes somebody out of the group for good, or lets them come back. Only for those who run it. */
    internal fun shut(account: Int, user: Long, out: Boolean, done: (Result) -> Unit) = work(done) {
        val place = place ?: return@work Result.REFUSED
        val who = MessagesController.getInstance(account).getInputPeer(user) ?: return@work Result.REFUSED
        val answer = Vault.ask(account, TLRPC.TL_channels_editBanned().apply {
            channel = Vault.channel(account, place)
            participant = who
            banned_rights = TLRPC.TL_chatBannedRights().apply { view_messages = out }
        })
        if (answer is TLRPC.Updates) MessagesController.getInstance(account).processUpdates(answer, false)
        Result.DONE
    }

    /** Only for those who run the group; Telegram refuses it to others. */
    internal fun remove(account: Int, messages: List<Int>) {
        delete(place ?: return, account, messages)
    }

    /** Ideas and problems that nobody has told the author of yet, the oldest first. Runs apart from the screen. */
    internal fun fresh(account: Int): List<Pair<Tag, Entry>> {
        val place = place ?: return emptyList()
        val all = listOf(Tag.IDEA, Tag.REPORT).flatMap { tag ->
            val found = find(account, place, tag.word, limit = 30)
            found.messages.filter { has(it, tag.word) && body(it).isNotEmpty() }.map { tag to entry(it, found) }
        }
        val store = ApplicationLoader.applicationContext.getSharedPreferences("ngram_admin_club", 0)
        val seen = store.getInt(place.name, -1)
        store.edit().putInt(place.name, maxOf(seen, all.maxOfOrNull { it.second.id } ?: 0)).apply()
        return if (seen < 0) emptyList() else all.filter { it.second.id > seen && it.second.from != user(account) }.sortedBy { it.second.id }
    }

    fun ideas(account: Int, done: (List<Entry>?) -> Unit) = list(done) { place ->
        val found = find(account, place, Tag.IDEA.word)
        found.messages.filter { has(it, Tag.IDEA.word) && body(it).isNotEmpty() }.map { entry(it, found) }.sortedByDescending { it.votes }
    }

    /** Those who are thanked most, with how many have thanked them. */
    fun best(account: Int, done: (List<Pair<Long, Int>>?) -> Unit) = list(done) { place ->
        val all = ArrayList<TLRPC.Message>()
        do {
            val page = find(account, place, Tag.THANKS.word, before = all.lastOrNull()?.id ?: 0).messages
            all.addAll(page)
        } while (page.size >= 100 && all.size < 500)
        all.mapNotNull { message -> message.message.orEmpty().substringBefore('\n').split(' ').firstNotNullOfOrNull { it.removePrefix("#ngramto").takeIf { rest -> rest != it }?.toLongOrNull() }?.let { it to message.sender } }
            .filter { it.first != it.second }.distinct().groupBy { it.first }.map { it.key to it.value.size }.sortedByDescending { it.second }.take(50)
    }

    /** People whose interests or words have it; without words it is the newest ones. */
    fun people(account: Int, words: String, done: (List<Pair<Long, Look>>?) -> Unit) = list(done) { place ->
        find(account, place, (Tag.LOOK.word + " " + words).trim()).messages.filter { it.sender > 0 }.groupBy { it.sender }.mapNotNull { (from, messages) ->
            val look = look(messages) ?: return@mapNotNull null
            Looks.found(from, look)
            from to look
        }
    }

    private fun <T> list(done: (T?) -> Unit, action: (Vault.Place) -> T) {
        val place = place ?: return done(null)
        Vault.queue.postRunnable {
            val found = Looks.attempt { action(place) }
            AndroidUtilities.runOnUIThread { done(found) }
        }
    }

    fun vote(account: Int, entry: Entry, done: (Result) -> Unit) = work(done) {
        val place = place ?: return@work Result.REFUSED
        join(account, place)
        val sent = Vault.ask(account, TLRPC.TL_messages_sendReaction().apply {
            peer = Vault.peer(account, place)
            msg_id = entry.id
            flags = flags or 1
            if (!entry.voted) reaction.add(TLRPC.TL_reactionEmoji().apply { emoticon = LIKE })
        })
        if (sent is TLRPC.Updates) MessagesController.getInstance(account).processUpdates(sent, false)
        Result.DONE
    }

    private const val LIKE = "\uD83D\uDC4D"
}
