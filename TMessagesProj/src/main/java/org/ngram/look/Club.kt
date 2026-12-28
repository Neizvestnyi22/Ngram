/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.content.Context
import com.exteragram.messenger.badges.BadgesController
import androidx.core.content.edit
import org.json.JSONObject
import org.ngram.admin.Board
import org.ngram.admin.Vault
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.ChatObject
import org.telegram.messenger.FileLoader
import org.telegram.messenger.MessagesController
import org.telegram.messenger.MessagesStorage
import org.telegram.messenger.NotificationCenter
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
    enum class Tag(val word: String) { LOOK("#ngramlook"), THANKS("#ngramthanks"), GUEST("#ngramguest"), IDEA("#ngramidea"), REPORT("#ngramreport"), SEALED("#ngramsealed"), SONG("#ngramnow"), FRAME("#ngramframe") }

    /** A message of the group with the name of the one who wrote it. */
    class Entry(val id: Int, val from: Long, val name: String, val text: String, val date: Int, val votes: Int = 0, val voted: Boolean = false,
        val reply: Int = 0, val answer: String? = null, val parts: List<Int> = emptyList(), val media: List<org.telegram.messenger.MessageObject> = emptyList()) {
        internal fun with(text: String = this.text, media: List<org.telegram.messenger.MessageObject> = this.media) = Entry(id, from, name, text, date, votes, voted, reply, answer, parts, media)
    }

    /** WAITS: it is sent, and the author of Ngram has to confirm that the channel or the bot is really theirs. */
    enum class Result { DONE, ALREADY, NO_NETWORK, REFUSED, WAITS, TOO_LONG, TOO_OFTEN, TOO_BIG }

    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_club", Context.MODE_PRIVATE) }
    private val asked = ConcurrentHashMap<Long, Long>()

    internal val place: Vault.Place? get() = Board.club?.takeIf { it.open }
    val there get() = (place != null || org.telegram.messenger.BuildConfig.NGRAM_DEMO && org.ngram.debug.Demo.on()) && Features.on(Feature.LOOKS)

    private fun user(account: Int) = UserConfig.getInstance(account).clientUserId

    private fun find(account: Int, place: Vault.Place, words: String, from: TLRPC.InputPeer? = null, limit: Int = 100, before: Int = 0, after: Int = 0): TLRPC.messages_Messages {
        val found = Vault.ask(account, TLRPC.TL_messages_search().apply {
            peer = Vault.peer(account, place)
            q = words
            from_id = from
            saved_reaction = null
            filter = TLRPC.TL_inputMessagesFilterEmpty()
            this.limit = limit
            offset_id = before
            min_id = after
        }) as TLRPC.messages_Messages
        MessagesStorage.getInstance(account).putUsersAndChats(found.users, found.chats, true, true)
        AndroidUtilities.runOnUIThread {
            MessagesController.getInstance(account).putUsers(found.users, false)
            MessagesController.getInstance(account).putChats(found.chats, false)
        }
        return found
    }

    /** A person, or a channel that has written itself: Telegram lets only its owner do that. */
    private val TLRPC.Message.sender: Long get() = when (val from = from_id) {
        is TLRPC.TL_peerUser -> from.user_id
        is TLRPC.TL_peerChannel -> -from.channel_id
        else -> 0
    }

    /** Names have no minus in Telegram's search, so chats are marked by a letter. */
    private fun code(dialog: Long) = if (dialog < 0) "c${-dialog}" else dialog.toString()

    private fun of(dialog: Long) = "#ngramof" + code(dialog)

    /** Whose look it is: of the one who wrote it, or of a channel, a group or a bot. */
    private fun subject(message: TLRPC.Message): Long {
        val words = message.message.orEmpty().substringBefore('\n').split(' ').firstOrNull { it.startsWith("#ngramof") }?.removePrefix("#ngramof") ?: return message.sender
        return if (words.startsWith("c")) -(words.drop(1).toLongOrNull() ?: 0) else words.toLongOrNull() ?: 0
    }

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

    /** Messages of one place come from several people; the first who may speak for it counts. */
    private fun take(account: Int, messages: List<TLRPC.Message>, ask: Boolean): Set<Long> {
        val got = HashSet<Long>()
        for ((dialog, all) in messages.filter { has(it, Tag.LOOK.word) }.groupBy(::subject)) {
            if (dialog == 0L) continue
            val (from, words) = all.groupBy { it.sender }.entries.firstOrNull { it.key != 0L && speaks(account, it.key, dialog, ask) } ?: continue
            val look = look(words) ?: continue
            Looks.found(dialog, look.with(look.photo, from))
            got.add(dialog)
        }
        return got
    }

    private val proofs = ConcurrentHashMap<String, Boolean>()

    /**
     * Nobody may dress up what is not theirs. A channel speaks for itself. For a group Telegram is asked who runs it.
     * For a bot, and a channel that cannot write itself, the author of Ngram confirms it once.
     */
    private fun speaks(account: Int, from: Long, dialog: Long, ask: Boolean): Boolean {
        if (from == dialog) return true
        if (Board.trusted(dialog) == from) return true
        if (dialog > 0 || from < 0) return false
        val key = "$dialog/$from"
        proofs[key]?.let { return it }
        if (!ask) return store.getBoolean("runs_$key", false)
        val runs = runs(account, from, -dialog) ?: return store.getBoolean("runs_$key", false)
        proofs[key] = runs
        store.edit { if (runs) putBoolean("runs_$key", true) else remove("runs_$key") }
        return runs
    }

    private fun runs(account: Int, user: Long, id: Long): Boolean? {
        val controller = MessagesController.getInstance(account)
        val chat = controller.getChat(id) ?: return null
        if (!ChatObject.isChannel(chat)) return controller.getChatFull(id)?.participants?.participants
            ?.any { it.user_id == user && (it is TLRPC.TL_chatParticipantCreator || it is TLRPC.TL_chatParticipantAdmin) }
        if (!chat.megagroup) return null
        val found = Looks.attempt {
            Vault.ask(account, TLRPC.TL_channels_getParticipants().apply {
                channel = controller.getInputChannel(id)
                limit = 100
                filter = TLRPC.TL_channelParticipantsAdmins()
            }) as? TLRPC.TL_channels_channelParticipants
        } ?: return null
        return found.participants.any {
            (if (it.user_id != 0L) it.user_id else org.telegram.messenger.MessageObject.getPeerId(it.peer)) == user &&
                (it is TLRPC.TL_channelParticipantCreator || it.admin_rights?.change_info == true)
        }
    }

    private val file by lazy { java.io.File(ApplicationLoader.applicationContext.filesDir, "ngram_looks.json") }
    private var kept = false

    /**
     * All looks once in a few hours, and every few minutes those that are new. They stay on the phone, so names and frames are
     * there from the start of the app and without a network.
     */
    fun maybe() {
        val account = UserConfig.selectedAccount
        // the two test phones have no group: they tell each other directly
        if (org.ngram.debug.DemoPair.on) Listening.start()
        val place = place ?: return
        if (!there || user(account) == 0L) return
        if (!kept) {
            kept = true
            listen()
            Listening.start()
            Vault.queue.postRunnable {
                Looks.attempt { Looks.remember(file) }
                AndroidUtilities.runOnUIThread { Looks.renew() }
            }
        }
        retry()
        val now = System.currentTimeMillis()
        val whole = now - store.getLong("whole_${place.id}", 0) !in 0 until ALL_EVERY
        if (!whole && now - store.getLong("fresh_${place.id}", 0) in 0 until NEW_EVERY) return
        store.edit { putLong("fresh_${place.id}", now) }
        Vault.queue.postRunnable {
            Looks.attempt {
                val last = if (whole) 0 else store.getInt("last_${place.id}", 0)
                val all = ArrayList<TLRPC.Message>()
                do {
                    val page = find(account, place, Tag.LOOK.word, before = all.lastOrNull()?.id ?: 0, after = last).messages.filter { it.id > last }
                    all.addAll(page)
                } while (page.size >= 100 && all.size < MOST)
                val got = take(account, all, false)
                if (whole && all.size < MOST) Looks.forget(got + all.map(::subject))
                store.edit {
                    if (whole) putLong("whole_${place.id}", now)
                    all.maxOfOrNull { it.id }?.let { putInt("last_${place.id}", maxOf(it, last)) }
                }
                if (whole || got.isNotEmpty()) {
                    Looks.keep(file)
                    AndroidUtilities.runOnUIThread { Looks.renew() }
                }
            }
        }
    }

    private const val ALL_EVERY = 6 * 3_600_000L
    private const val NEW_EVERY = 5 * 60_000L
    private const val ONE_EVERY = 3 * 60_000L
    private const val MOST = 3000

    /** Who is in the group sees a change at once, without asking. */
    private fun listen() {
        val told = NotificationCenter.NotificationCenterDelegate { id, account, args ->
            val place = place ?: return@NotificationCenterDelegate
            if (id != NotificationCenter.didReceiveNewMessages || args[0] != -place.id) return@NotificationCenterDelegate
            val fresh = (args[1] as? List<*>).orEmpty().mapNotNull { (it as? org.telegram.messenger.MessageObject)?.messageOwner }.filter { has(it, Tag.LOOK.word) }
            // the photo and the words are two messages, so both are read again
            for (dialog in fresh.map(::subject).distinct()) {
                asked.remove(dialog)
                AndroidUtilities.runOnUIThread({ load(account, dialog) { BadgesController.notifyBadgesChanged() } }, 1500)
            }
        }
        for (account in 0 until UserConfig.MAX_ACCOUNT_COUNT) NotificationCenter.getInstance(account).addObserver(told, NotificationCenter.didReceiveNewMessages)
    }

    /** When a profile or a chat is opened, and not more often than every few minutes. [done] runs when there is something to show. */
    @JvmStatic
    fun load(account: Int, dialog: Long, done: Runnable?) {
        val place = place ?: return
        if (dialog == 0L || !there) return
        maybe()
        val now = System.currentTimeMillis()
        if (now - (asked[dialog] ?: 0) in 0 until ONE_EVERY) return
        val from = MessagesController.getInstance(account).getInputPeer(dialog) ?: return
        val bot = dialog > 0 && MessagesController.getInstance(account).getUser(dialog)?.bot == true
        asked[dialog] = now
        Vault.queue.postRunnable {
            Looks.attempt {
                val before = Looks.of(dialog)
                val messages = ArrayList<TLRPC.Message>()
                if (dialog > 0 && !bot) messages.addAll(find(account, place, Tag.LOOK.word, from, 10).messages.filter { subject(it) == dialog })
                else messages.addAll(find(account, place, of(dialog), limit = 20).messages.filter { subject(it) == dialog })
                if (dialog !in take(account, messages, true)) Looks.found(dialog, null)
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

    fun joined(account: Int): Boolean = org.telegram.messenger.BuildConfig.NGRAM_DEMO && org.ngram.debug.DemoPair.on || place?.let { MessagesController.getInstance(account).getChat(it.id) }?.let { !it.left && !it.kicked } == true

    /** Only those who are in the group can write; it makes no sound. */
    private fun join(account: Int, place: Vault.Place) {
        if (joined(account)) return
        val done = Vault.ask(account, TLRPC.TL_channels_joinChannel().apply { channel = Vault.channel(account, place) })
        (done as? TLRPC.TL_chatInviteJoinResultOk)?.updates?.let { Vault.apply(account, it) }
        AndroidUtilities.runOnUIThread { NotificationsController.getInstance(account).setDialogNotificationsSettings(-place.id, 0, NotificationsController.SETTING_MUTE_FOREVER) }
    }

    private fun send(account: Int, place: Vault.Place, text: String, photo: TLRPC.InputFile? = null, by: TLRPC.InputPeer? = null, piece: TLRPC.InputMedia? = null): Int {
        val peer = Vault.peer(account, place)
        val sent = Vault.ask(
            account,
            if (photo == null && piece == null) TLRPC.TL_messages_sendMessage().apply {
                this.peer = peer
                message = text
                random_id = Utilities.random.nextLong()
                no_webpage = true
                silent = true
                if (by != null) {
                    flags = flags or 8192
                    send_as = by
                }
            } else TLRPC.TL_messages_sendMedia().apply {
                this.peer = peer
                message = text
                media = piece ?: TLRPC.TL_inputMediaUploadedPhoto().apply { file = photo }
                random_id = Utilities.random.nextLong()
                silent = true
                if (by != null) {
                    flags = flags or 8192
                    send_as = by
                }
            },
        )
        if (sent !is TLRPC.Updates) return 0
        MessagesController.getInstance(account).processUpdates(sent, false)
        return sent.updates.firstNotNullOfOrNull { (it as? org.telegram.tgnet.tl.TL_update.TL_updateMessageID)?.id } ?: 0
    }

    private fun delete(place: Vault.Place, account: Int, messages: List<Int>) {
        if (messages.isEmpty()) return
        AndroidUtilities.runOnUIThread { MessagesController.getInstance(account).deleteMessages(ArrayList(messages), null, null, -place.id, 0, true, 0) }
    }

    /** Shows one's own look to everybody, or that of a channel, a group or a bot; takes it back when there is nothing in it. */
    fun publish(account: Int, dialog: Long = user(account), done: (Result) -> Unit) {
        val place = place ?: return done(Result.REFUSED)
        val file = Looks.localPhoto(dialog)
        val sent = store.getLong("photo_$dialog", 0)
        val frame = Looks.mine(dialog)[Perk.FRAME]?.takeIf { it.startsWith("P.my") }?.let { OwnFrame.sent(it.removePrefix("P.")) }
        upload(account, file?.takeIf { it.lastModified() != sent }, done) { photo ->
            upload(account, frame, done) { ring -> publish(account, dialog, place, photo, file?.lastModified() ?: sent, ring, done) }
        }
    }

    /** Goes on with null when there is nothing to send. */
    private fun upload(account: Int, file: java.io.File?, failed: (Result) -> Unit, done: (TLRPC.InputFile?) -> Unit) {
        if (file == null) return done(null)
        FileLoader.getInstance(account).uploadFile(file.path) { input -> if (input == null) failed(Result.NO_NETWORK) else done(input) }
    }

    /** The channel itself, when Telegram lets it write in the group. */
    private fun self(account: Int, dialog: Long, place: Vault.Place): TLRPC.InputPeer? {
        val chat = MessagesController.getInstance(account).getChat(-dialog)?.takeIf { dialog < 0 && ChatObject.isChannelAndNotMegaGroup(it) } ?: return null
        val all = Looks.attempt { Vault.ask(account, TLRPC.TL_channels_getSendAs().apply { peer = Vault.peer(account, place) }) as? TLRPC.TL_channels_sendAsPeers }
        val one = all?.peers?.firstOrNull { (it.peer as? TLRPC.TL_peerChannel)?.channel_id == chat.id } ?: return null
        return if (one.premium_required && !UserConfig.getInstance(account).isPremium) null else MessagesController.getInputPeer(chat)
    }

    private fun publish(account: Int, dialog: Long, place: Vault.Place, photo: TLRPC.InputFile?, stamp: Long, ring: TLRPC.InputFile?, done: (Result) -> Unit) = work(done) {
        val user = user(account)
        var look = Looks.mine(dialog)
        fun body() = look.write().toString().replace("\\/", "/")
        if (body().length > 3900) return@work Result.TOO_LONG
        if (!look.empty) join(account, place)
        val by = if (dialog == user) null else self(account, dialog, place)
        look = ring(account, dialog, place, look, ring, by)
        val tags = if (dialog == user) Tag.LOOK.word else Tag.LOOK.word + " " + of(dialog)
        val old = if (dialog == user) find(account, place, Tag.LOOK.word, TLRPC.TL_inputPeerSelf()).messages.filter { it.sender == user && subject(it) == user }
        else find(account, place, of(dialog)).messages.filter { has(it, Tag.LOOK.word) && (it.sender == user || it.sender == dialog) }
        if (photo != null) send(account, place, tags, photo, by)
        if (!look.empty) send(account, place, tags + "\n" + body(), by = by)
        // the new one stands already, so nobody sees an empty profile in between
        val keepsPhoto = photo == null && look[Perk.PHOTO] != null
        delete(place, account, old.filter { !keepsPhoto || it.media?.photo == null }.map { it.id })
        store.edit { if (look[Perk.PHOTO] == null) remove("photo_$dialog") else putLong("photo_$dialog", stamp) }
        // what was changed while it was on its way goes next
        if (Looks.mine(dialog) === look) Looks.published(dialog) else soon(dialog)
        val group = MessagesController.getInstance(account).getChat(-dialog)?.megagroup == true || dialog < 0 && !ChatObject.isChannel(-dialog, account)
        if (dialog == user || by != null || group || look.empty || Board.trusted(dialog) == user) Result.DONE else Result.WAITS
    }

    /** The picture of a frame is a message of its own; the old ones go away. */
    private fun ring(account: Int, dialog: Long, place: Vault.Place, old: Look, ring: TLRPC.InputFile?, by: TLRPC.InputPeer?): Look {
        var look = old
        val self = dialog == user(account)
        if (ring != null) {
            val name = look[Perk.FRAME]!!.removePrefix("P.")
            val id = send(account, place, Tag.FRAME.word + if (self) "" else " " + of(dialog), ring, by)
            if (id == 0) throw IOException()
            OwnFrame.renamed(name, id)
            look = Looks.framed(dialog, name, id)
            AndroidUtilities.runOnUIThread { Looks.renew() }
        }
        val now = look[Perk.FRAME]?.takeIf { it.startsWith("P.") }?.removePrefix("P.")?.toIntOrNull()
        if (ring != null || now == null && store.getBoolean("ring_$dialog", false)) {
            val found = if (self) find(account, place, Tag.FRAME.word, TLRPC.TL_inputPeerSelf()) else find(account, place, of(dialog))
            delete(place, account, found.messages.filter { has(it, Tag.FRAME.word) && subject(it) == dialog && it.id != now }.map { it.id })
            store.edit { putBoolean("ring_$dialog", now != null) }
        }
        return look
    }

    private val waiting = HashMap<Long, Runnable>()
    private val tried = HashMap<Long, Long>()

    /** Once a look is shown to everybody, its changes follow by themselves, a few seconds after the last one. */
    internal fun soon(dialog: Long) = AndroidUtilities.runOnUIThread {
        waiting.remove(dialog)?.let(AndroidUtilities::cancelRunOnUIThread)
        val run = Runnable {
            waiting.remove(dialog)
            val account = account(dialog) ?: return@Runnable
            tried[dialog] = System.currentTimeMillis()
            if (there && Looks.changed(dialog)) publish(account, dialog) { NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.reloadInterface) }
        }
        waiting[dialog] = run
        AndroidUtilities.runOnUIThread(run, 4000)
    }

    private fun account(dialog: Long): Int? {
        val by = Looks.maker(dialog)
        return (0 until UserConfig.MAX_ACCOUNT_COUNT).firstOrNull { user(it) != 0L && (user(it) == dialog || user(it) == by) }
    }

    /** What could not be sent without a network. */
    private fun retry() {
        val all = (0 until UserConfig.MAX_ACCOUNT_COUNT).map(::user).filter { it != 0L } + Looks.places()
        for (dialog in all) if (Looks.public(dialog) && Looks.changed(dialog) && dialog !in waiting && System.currentTimeMillis() - (tried[dialog] ?: 0) > 60_000) soon(dialog)
    }

    /** Looks of channels and bots that nobody has confirmed yet, with those who sent them. */
    internal fun unproven(account: Int, done: (List<Entry>?) -> Unit) = list(done) { place ->
        val found = find(account, place, Tag.LOOK.word)
        found.messages.filter { message ->
            val dialog = subject(message)
            body(message).startsWith("{") && dialog != 0L && dialog != message.sender && message.sender > 0 && Board.trusted(dialog) != message.sender &&
                !(dialog < 0 && store.getBoolean("runs_$dialog/${message.sender}", false))
        }.map { one -> entry(one, found).let { Entry(it.id, it.from, it.name, subject(one).toString(), it.date) } }
    }

    // what somebody listens to

    /** The message with the song: one for each person, and it is changed, not written again. */
    internal class Song(val id: Int, val text: String, val edited: Int)

    internal fun song(account: Int, user: Long): Song? {
        if (org.telegram.messenger.BuildConfig.NGRAM_DEMO && org.ngram.debug.DemoPair.on) return org.ngram.debug.DemoPair.heard(user)?.let { Song(it.first, it.second, 0) }
        val place = place ?: return null
        val peer = if (user == user(account)) TLRPC.TL_inputPeerSelf() else MessagesController.getInstance(account).getInputPeer(user) ?: return null
        val message = find(account, place, Tag.SONG.word, peer, 5).messages.firstOrNull { it.sender == user && has(it, Tag.SONG.word) } ?: return null
        return Song(message.id, body(message), maxOf(message.date, message.edit_date))
    }

    /** The same message again: much lighter than a search. */
    internal fun songAgain(account: Int, id: Int, user: Long): Song? {
        if (org.telegram.messenger.BuildConfig.NGRAM_DEMO && org.ngram.debug.DemoPair.on) return song(account, user)
        val place = place ?: return null
        val found = Vault.ask(account, TLRPC.TL_channels_getMessages().apply {
            channel = Vault.channel(account, place)
            this.id.add(id)
        }) as? TLRPC.messages_Messages
        val message = found?.messages?.firstOrNull { it.id == id && it.sender == user && has(it, Tag.SONG.word) } ?: return null
        return Song(message.id, body(message), maxOf(message.date, message.edit_date))
    }

    internal fun sing(account: Int, id: Int, text: String): Int {
        if (org.telegram.messenger.BuildConfig.NGRAM_DEMO && org.ngram.debug.DemoPair.on) return org.ngram.debug.DemoPair.sing(text)
        val place = place ?: return 0
        val words = Tag.SONG.word + "\n" + text
        if (id != 0) try {
            Vault.ask(account, TLRPC.TL_messages_editMessage().apply {
                peer = Vault.peer(account, place)
                this.id = id
                message = words
                no_webpage = true
                flags = flags or 2048
            })
            return id
        } catch (e: Vault.Refused) {
            // too old to be changed, or deleted: a new one takes its place
            delete(place, account, listOf(id))
        }
        join(account, place)
        send(account, place, words)
        return song(account, user(account))?.id ?: 0
    }

    // what people write to each other

    /** The part after a sign that no language has: names are only a word for Telegram's search. */
    private fun about(dialog: Long) = "#ngramto" + code(dialog)

    fun count(account: Int, dialog: Long, done: (thanks: Int) -> Unit) {
        val place = place ?: return
        Vault.queue.postRunnable {
            Looks.attempt {
                val found = find(account, place, about(dialog))
                val thanks = found.messages.filter { has(it, Tag.THANKS.word) && it.sender != dialog }.distinctBy { it.sender }.size
                AndroidUtilities.runOnUIThread { done(thanks) }
            }
        }
    }

    private fun entry(message: TLRPC.Message, all: TLRPC.messages_Messages): Entry {
        val from = message.sender
        val name = if (from > 0) org.telegram.messenger.UserObject.getUserName(all.users.firstOrNull { it.id == from }) else all.chats.firstOrNull { it.id == -from }?.title.orEmpty()
        val likes = message.reactions?.results.orEmpty().filter { (it.reaction as? TLRPC.TL_reactionEmoji)?.emoticon == LIKE }
        fun tag(start: String) = message.message.orEmpty().substringBefore('\n').split(' ').firstOrNull { it.startsWith(start) }?.removePrefix(start)
        return Entry(message.id, from, name, body(message), message.date, likes.sumOf { it.count }, likes.any { it.chosen }, tag(REPLY)?.toIntOrNull() ?: 0, tag(ANSWER), Pieces.read(tag(MEDIA)))
    }

    /** What is written on the wall of [dialog], the newest first. */
    internal fun wall(account: Int, dialog: Long, done: (List<Entry>?) -> Unit) {
        if (org.telegram.messenger.BuildConfig.NGRAM_DEMO) org.ngram.debug.DemoLooks.wall(dialog)?.let { return done(it) }
        list(done) { place ->
            val all = ArrayList<Entry>()
            var last = 0
            do {
                val found = find(account, place, Tag.GUEST.word + " " + about(dialog), before = last)
                last = found.messages.lastOrNull()?.id ?: 0
                found.messages.filter { has(it, Tag.GUEST.word) && has(it, about(dialog)) }.mapTo(all) { one -> entry(one, found).let { it.with(Wall.clean(it.text)) } }
            } while (found.messages.size >= 100 && all.size < 300)
            val media = pieces(account, place, all.flatMap { it.parts }.distinct().take(600))
            // a post shows only what its own author has sent
            all.map { one -> if (one.parts.isEmpty()) one else one.with(media = one.parts.mapNotNull(media::get).filter { it.messageOwner.sender == one.from }) }
        }
    }

    private fun pieces(account: Int, place: Vault.Place, numbers: List<Int>): Map<Int, org.telegram.messenger.MessageObject> {
        val got = HashMap<Int, org.telegram.messenger.MessageObject>()
        for (some in numbers.chunked(100)) {
            val found = Vault.ask(account, TLRPC.TL_channels_getMessages().apply {
                channel = Vault.channel(account, place)
                id.addAll(some)
            }) as? TLRPC.messages_Messages ?: continue
            for (message in found.messages) {
                if (Pieces.kind(message) == null) continue
                message.dialog_id = -place.id
                // hearing it here is not reported to anybody
                message.media_unread = false
                got[message.id] = org.telegram.messenger.MessageObject(account, message, false, true)
            }
        }
        return got
    }

    private var posted = 0L

    private fun often() = System.currentTimeMillis() - posted in 0 until 15_000

    /** With photos, videos and voices: they are made ready and uploaded first. */
    internal fun post(account: Int, dialog: Long, text: String, reply: Int, answer: String?, drafts: List<Pieces.Draft>, done: (Result) -> Unit) {
        if (drafts.isEmpty()) {
            post(account, dialog, text, reply, answer, emptyList<TLRPC.InputMedia>(), done)
            return
        }
        if (Wall.clean(text).length > Wall.MOST_WORDS || !Wall.isOpen(dialog)) return done(Result.REFUSED)
        if (often()) return done(Result.TOO_OFTEN)
        val ready = ArrayList<Pieces.Ready>()
        fun end(result: Result) {
            ready.forEach { it.forget() }
            done(result)
        }
        fun next(sent: List<TLRPC.InputMedia>) {
            val one = ready.getOrNull(sent.size)
            if (one == null) {
                post(account, dialog, text, reply, answer, sent, ::end)
                return
            }
            upload(account, one.file, ::end) { file ->
                upload(account, one.thumb, ::end) { thumb -> next(sent + Pieces.input(one, file!!, thumb)) }
            }
        }
        Pieces.queue.postRunnable {
            val wrong = try {
                drafts.take(Pieces.MOST).forEach { ready.add(Pieces.make(it)) }
                null
            } catch (_: Pieces.TooBig) {
                Result.TOO_BIG
            } catch (e: Throwable) {
                org.telegram.messenger.FileLog.e(e)
                Result.REFUSED
            }
            AndroidUtilities.runOnUIThread {
                if (wrong != null) end(wrong)
                else if (org.telegram.messenger.BuildConfig.NGRAM_DEMO && org.ngram.debug.DemoLooks.post(dialog, text, reply, answer, ready)) end(Result.DONE)
                else next(emptyList())
            }
        }
    }

    /** A post on a wall, an answer to a post or to a question of the owner. */
    internal fun post(account: Int, dialog: Long, text: String, reply: Int, answer: String?, media: List<TLRPC.InputMedia>, done: (Result) -> Unit) = work(done) {
        val place = place ?: return@work Result.REFUSED
        val words = Wall.clean(text)
        if (words.isEmpty() && media.isEmpty() || !Wall.isOpen(dialog)) return@work Result.REFUSED
        if (often()) return@work Result.TOO_OFTEN
        join(account, place)
        val parts = ArrayList<Int>()
        try {
            for (one in media) parts.add(send(account, place, "", piece = one).also { if (it == 0) throw IOException("Not sent") })
            send(account, place, listOfNotNull(
                Tag.GUEST.word, about(dialog), if (reply > 0) REPLY + reply else null, answer?.let { ANSWER + it }, if (parts.isEmpty()) null else MEDIA + Pieces.write(parts),
            ).joinToString(" ") + "\n" + words)
        } catch (e: Exception) {
            // photos without their post would lie in the group for nothing
            delete(place, account, parts)
            throw e
        }
        posted = System.currentTimeMillis()
        Result.DONE
    }

    private const val REPLY = "#ngramre"
    private const val ANSWER = "#ngramq"
    private const val MEDIA = "#ngrammedia"

    /** One message of the group by its number. */
    internal fun message(account: Int, id: Int): TLRPC.Message? {
        val place = place ?: return null
        val found = Vault.ask(account, TLRPC.TL_channels_getMessages().apply {
            channel = Vault.channel(account, place)
            this.id.add(id)
        }) as? TLRPC.messages_Messages
        return found?.messages?.firstOrNull { it.id == id }?.also { it.dialog_id = -place.id }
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
    internal fun sendSealed(account: Int, seal: () -> String, sent: (Int) -> Unit = {}, done: (Result) -> Unit) = work(done) {
        val place = place ?: return@work Result.REFUSED
        val text = Tag.SEALED.word + "\n" + seal()
        if (text.length > 4000) return@work Result.REFUSED
        join(account, place)
        sent(send(account, place, text))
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

    /** Whether the message is not in the group any more. False when nobody can tell. */
    internal fun isGone(account: Int, id: Int) = place != null && message(account, id).let { it == null || it is TLRPC.TL_messageEmpty }

    /** Ideas and problems that people have written. Runs apart from the screen. */
    internal fun notes(account: Int): List<Entry> {
        val place = place ?: return emptyList()
        return listOf(Tag.IDEA, Tag.REPORT).flatMap { tag ->
            val found = find(account, place, tag.word)
            found.messages.filter { has(it, tag.word) && body(it).isNotEmpty() }.map { entry(it, found) }
        }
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
