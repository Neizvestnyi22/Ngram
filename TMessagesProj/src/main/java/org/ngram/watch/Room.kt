/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.watch

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.ChatObject
import org.telegram.messenger.DialogObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MediaController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.SendMessagesHelper
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.PhotoViewer
import java.security.SecureRandom

/** What stands behind the link of a message of a room. It is not shown, but whoever is in the chat could read it. */
class Card(val room: String, val guest: Boolean, val tube: String, val title: String, val all: Boolean, val over: Boolean, val beat: Beat?) {
    fun link(): String = PAGE + Base64.encodeToString(
        JSONObject().put("r", room).put("g", guest).put("y", tube).put("t", title).put("a", all).put("x", over).put("b", beat?.let { JSONArray(it.list()) }).toString().toByteArray(),
        Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
    )

    companion object {
        private const val PAGE = "https://github.com/Neizvestnyi22/Ngram#together="

        fun of(link: String?, now: Long = Clock.now()): Card? {
            if (link == null || !link.startsWith(PAGE) || link.length > 4000) return null
            return try {
                val one = JSONObject(String(Base64.decode(link.substring(PAGE.length), Base64.URL_SAFE)))
                val beat = one.optJSONArray("b")?.let { all -> Beat.of(List(all.length()) { all.getLong(it) }, now) }
                val tube = one.optString("y")
                Card(one.getString("r").take(24), one.optBoolean("g"), if (TubeScreen.fits(tube)) tube else "", one.optString("t").take(120), one.optBoolean("a"), one.optBoolean("x"), beat)
            } catch (e: Exception) {
                null
            }
        }

        fun of(message: TLRPC.Message?): Card? = message?.entities?.firstNotNullOfOrNull { (it as? TLRPC.TL_messageEntityTextUrl)?.let { link -> of(link.url) } }
    }
}

/**
 * Several people watch or listen to the same thing at the same moment. There is no server of our own: the room is a message in the
 * chat, an answer to the video or song. Each person has a message in it, and whoever presses pause edits their own one; the newest
 * word counts for all. What is played each phone takes from Telegram or YouTube by itself.
 */
class Room private constructor(val account: Int, val dialog: Long, val id: String, val hosting: Boolean) : NotificationCenter.NotificationCenterDelegate {
    class Person(val who: Long, var message: Int, var beat: Beat?)

    var tube = ""
        private set
    var title = ""
        private set
    var all = true
        private set
    var media: MessageObject? = null
        private set
    var beat: Beat? = null
        private set
    var screen: Screen? = null
        private set
    var host = 0L
        private set
    var over = false
        private set

    /** The message the room lives in, and the first one that belongs to it. */
    private var root = 0
    var since = 0
        private set
    private var mine = 0
    private val people = LinkedHashMap<Long, Person>()
    private val listeners = HashSet<() -> Unit>()

    /** Where its picture is at the moment. */
    internal val window = RoomWindow(this)

    /** A voice or round message is being recorded: the film must not be heard in it. */
    var quiet = false
    private var loud = 1f
    private val self get() = UserConfig.getInstance(account).getClientUserId()
    private val center get() = NotificationCenter.getInstance(account)

    fun listen(one: () -> Unit) { listeners.add(one) }
    fun forget(one: () -> Unit) { listeners.remove(one) }
    private fun changed() = listeners.toList().forEach { it() }

    fun people(): List<Long> = (listOf(host, self) + people.keys).distinct()
    val leads get() = hosting || all && mine != 0

    /** By how much the sound comes later here, for headphones without a wire. */
    var shift: Int
        get() = org.ngram.extra.ExtraConfig.int("together_shift", 0)
        set(value) = org.ngram.extra.ExtraConfig.put("together_shift", value.coerceIn(-500, 500))

    /** The last measured difference, in milliseconds; null while there is nothing to measure. */
    var drift: Long? = null
        private set

    // ---- leading ----

    private fun next(pos: Long, plays: Boolean, speed: Float = beat?.speed ?: 1f, wait: Long = LEAD) = say(Beat((beat?.step ?: 0) + 1, Clock.now() + if (plays) wait else 0, pos.coerceAtLeast(0), speed, plays))

    fun toggle() {
        val now = beat ?: return
        val at = now.position(Clock.now())
        val end = screen?.duration ?: 0
        next(if (!now.plays && end > 0 && at >= end - 500) 0 else at, !now.plays)
    }

    fun step(by: Long) = beat?.let { seek(it.position(Clock.now()) + by) }

    // ---- what is shown ----

    fun length() = screen?.duration ?: 0
    fun at() = beat?.position(Clock.now())?.coerceAtMost(length().takeIf { it > 0 } ?: Long.MAX_VALUE) ?: 0
    fun plays() = beat?.plays == true && length().let { it == 0L || at() < it }

    /** Said instead of the picture while there is none. */
    fun trouble(): String {
        val player = screen ?: return getString(R.string.Loading)
        val left = (beat?.at ?: 0) - Clock.now()
        return when {
            player.failed -> getString(R.string.NgramTogetherWrong)
            beat?.plays == true && left > 1000 -> formatString(R.string.NgramTogetherStarts, (left + 999) / 1000)
            !player.ready && player !is TubeScreen -> getString(R.string.Loading)
            else -> ""
        }
    }

    /** How well this phone keeps step; empty while there is nothing to say. */
    fun state(): String {
        val off = drift
        return when {
            media?.isMusic == true && trouble().isNotEmpty() -> trouble()
            Clock.error < 0 -> getString(R.string.NgramTogetherNoClock)
            off == null -> ""
            kotlin.math.abs(off) < 1000 -> formatString(R.string.NgramTogetherExact, kotlin.math.abs(off))
            else -> getString(R.string.NgramTogetherCatching)
        }
    }

    private fun hush() {
        val media = MediaController.getInstance()
        val other = media.playingMessageObject != null && !media.isMessagePaused || PhotoViewer.hasInstance() && PhotoViewer.getInstance().run { isVisible && isVideoPlaying }
        val want = if (quiet) 0f else if (other) .15f else 1f
        if (want != loud) { loud = want; screen?.volume(want) }
    }

    fun seek(to: Long) = beat?.let { next(to.coerceIn(0, screen?.duration?.takeIf { long -> long > 0 } ?: to), it.plays) }
    fun speed(value: Float) = beat?.let { next(it.position(Clock.now()), it.plays, value) }

    private fun say(fresh: Beat) {
        if (!leads) return
        beat = fresh
        write()
        tick()
        changed()
    }

    // ---- the message of this person ----

    private var writing = false
    private var again = false
    private var rested = 0L

    private fun card() = Card(id, !hosting, tube, title, all, over, beat)

    private fun words(): Pair<String, ArrayList<TLRPC.MessageEntity>> {
        val link = getString(if (hosting) R.string.NgramTogetherJoin else R.string.NgramTogetherHere)
        val text = if (hosting) formatString(if (over) R.string.NgramTogetherWas else R.string.NgramTogetherNow, title) + (if (over) "" else "\n$link") else link
        val entity = TLRPC.TL_messageEntityTextUrl().apply {
            // over: the name of what was played carries the card, so that no odd letter stands out
            offset = if (over) text.indexOf(title).coerceAtLeast(0) else text.length - link.length
            length = if (over) title.length.coerceAtLeast(1) else link.length
            url = card().link()
        }
        return text to arrayListOf(entity)
    }

    /** At most one change a second: several presses in a row become one. */
    private fun write() {
        if (mine <= 0) return
        if (writing) { again = true; return }
        writing = true
        val wait = (rested - System.currentTimeMillis()).coerceAtLeast(0)
        AndroidUtilities.runOnUIThread({
            again = false
            if (over) writing = false
            else edit { pause ->
                writing = false
                rested = System.currentTimeMillis() + maxOf(1000, pause * 1000)
                if (again || pause > 0) write()
            }
        }, wait)
    }

    private fun edit(done: (Long) -> Unit = {}) {
        val (text, links) = words()
        val controller = MessagesController.getInstance(account)
        val number = mine
        val request = TLRPC.TL_messages_editMessage().apply {
            peer = controller.getInputPeer(dialog)
            id = number
            message = text
            entities = links
            no_webpage = true
            flags = flags or 2048 or 8
        }
        said = beat
        ConnectionsManager.getInstance(account).sendRequest(request) { answer, error ->
            if (answer is TLRPC.Updates) controller.processUpdates(answer, false)
            val pause = error?.text?.let { WAIT.find(it)?.groupValues?.get(1)?.toLongOrNull() } ?: 0
            AndroidUtilities.runOnUIThread { done(pause) }
        }
    }

    /** The message of the room says that it is over; nothing after it may write into it again. */
    private fun close() {
        over = true
        if (mine > 0) edit()
    }

    /** What the message of this person says at the moment. */
    private var said: Beat? = null

    private fun send(answer: MessageObject?) {
        val (text, links) = words()
        said = beat
        SendMessagesHelper.getInstance(account).sendMessage(SendMessagesHelper.SendMessageParams.of(text, dialog, answer, null, null, false, links, null, null, false, 0, 0, null, false))
    }

    // ---- what comes from the chat ----

    private fun watch(on: Boolean) = EVENTS.forEach { if (on) center.addObserver(this, it) else center.removeObserver(this, it) }

    override fun didReceivedNotification(event: Int, account: Int, vararg args: Any?) {
        when (event) {
            NotificationCenter.didReceiveNewMessages, NotificationCenter.replaceMessagesObjects -> {
                if (args[0] as? Long != dialog || args.getOrNull(2) == true && event == NotificationCenter.didReceiveNewMessages) return
                @Suppress("UNCHECKED_CAST")
                (args[1] as? ArrayList<MessageObject>)?.forEach { take(it) }
                changed()
            }
            NotificationCenter.messageReceivedByServer -> {
                val message = args[2] as? TLRPC.Message ?: return
                if (args[3] as? Long != dialog || Card.of(message)?.room != id) return
                mine = message.id
                if (hosting) { root = message.id; if (since == 0) since = root }
                if (over) close() else if (beat !== said) write()
            }
            NotificationCenter.messagesDeleted -> {
                if ((args[1] as? Long ?: 0L) != (if (dialog < 0 && ChatObject.isChannel(MessagesController.getInstance(account).getChat(-dialog))) -dialog else 0L)) return
                val gone = args[0] as? ArrayList<*> ?: return
                if (!hosting && root in gone) return stop()
                people.values.removeAll { it.message in gone }
                changed()
            }
        }
    }

    private fun take(message: MessageObject) {
        val from = message.senderId
        val card = Card.of(message.messageOwner) ?: return
        if (card.room != id || from == self || message.isOut) return
        if (!card.guest) {
            // only who has made the room may change what it shows
            if (host != 0L && from != host) return
            if (message.id < root) return
            all = card.all
            if (card.over) {
                BulletinFactory.global()?.createSimpleBulletin(R.raw.chats_infotip, getString(R.string.NgramTogetherOver))?.show()
                return if (hosting) stop() else leave()
            }
            if (message.id != root) {
                root = message.id
                beat = null
                AndroidUtilities.runOnUIThread { load(message, card) }
            }
        } else {
            people.getOrPut(from) { Person(from, message.id, null) }.message = message.id
            if (!all) return
        }
        val said = card.beat ?: return
        if (said.step > (beat?.step ?: 0) + 1000 && beat != null) return
        if (said.newer(beat)) {
            beat = said
            tick()
        }
    }

    // ---- playing ----

    /** [card] is the host's message: it answers the video or names one of YouTube. */
    private fun load(message: MessageObject, card: Card) {
        tube = card.tube
        title = card.title
        if (tube.isNotEmpty()) return put(null)
        val answer = message.replyMessageObject
        if (answer != null && plays(answer)) return put(answer)
        val number = message.replyMsgId
        val controller = MessagesController.getInstance(account)
        val chat = controller.getChat(-dialog)
        val request: TLObject = if (ChatObject.isChannel(chat)) TLRPC.TL_channels_getMessages().apply { channel = controller.getInputChannel(-dialog); id = arrayListOf(number) }
        else TLRPC.TL_messages_getMessages().apply { id = arrayListOf(number) }
        ConnectionsManager.getInstance(account).sendRequest(request) { found, _ ->
            AndroidUtilities.runOnUIThread {
                val one = (found as? TLRPC.messages_Messages)?.messages?.firstOrNull()?.let { MessageObject(account, it, false, false) }
                if (one != null && plays(one)) put(one) else fail()
            }
        }
    }

    private fun fail() {
        BulletinFactory.global()?.createErrorBulletin(getString(R.string.NgramTogetherGone))?.show()
        stop()
    }

    private fun put(message: MessageObject?) {
        if (now !== this) return
        screen?.release()
        media = message
        val context = org.telegram.ui.LaunchActivity.instance ?: ApplicationLoader.applicationContext
        MediaController.getInstance().cleanupPlayer(true, true)
        org.ngram.extra.Radio.stop()
        screen = (if (message == null) TubeScreen(context, tube) else FileScreen(context, account, message)).also { it.changed = { tick(); changed(); window.invalidate() } }
        loud = 1f
        window.changed()
        changed()
        tick()
    }

    private val ticking = Runnable { tick() }

    /** Four times a second while it plays: whoever has drifted away is led back. */
    private fun tick() {
        AndroidUtilities.cancelRunOnUIThread(ticking)
        window.tick()
        hush()
        val player = screen ?: return
        val now = beat ?: return
        if (over || player.failed) return
        val time = Clock.now()
        val left = now.at - time
        when {
            !now.plays || left > 0 -> {
                drift = null
                if (player.running) player.pause()
                if (player.ready && kotlin.math.abs(player.position - now.pos) > 60) player.seek(now.pos)
                if (!now.plays) return
                // the start is hit by a call of its own and not by the next look
                AndroidUtilities.runOnUIThread(ticking, left.coerceIn(1, 250))
                return
            }
            player.duration > 0 && now.position(time) >= player.duration -> {
                drift = null
                if (player.running) player.pause()
                return
            }
            !player.running -> {
                drift = null
                player.play()
            }
            else -> {
                val want = now.position(time) + shift
                drift = player.position - want
                player.follow(want, now.speed)
            }
        }
        AndroidUtilities.runOnUIThread(ticking, 250)
    }

    // ---- coming and going ----

    private fun begin() {
        now?.leave()
        now = this
        watch(true)
        tell()
        AndroidUtilities.runOnUIThread(look, LOOK)
    }

    /** What is in the chat since the room was made: who is here and what was said last. Also catches what got lost on the way. */
    private val look = object : Runnable {
        override fun run() {
            if (now !== this@Room) return
            if (since > 0) catchUp()
            AndroidUtilities.runOnUIThread(this, LOOK)
        }
    }

    private fun catchUp(done: () -> Unit = {}) {
        val controller = MessagesController.getInstance(account)
        val request = TLRPC.TL_messages_getHistory().apply { peer = controller.getInputPeer(dialog); min_id = since - 1; limit = 100 }
        ConnectionsManager.getInstance(account).sendRequest(request) { answer, _ ->
            val page = answer as? TLRPC.messages_Messages
            AndroidUtilities.runOnUIThread {
                if (now === this && page != null) {
                    controller.putUsers(page.users, false)
                    controller.putChats(page.chats, false)
                    val got = page.messages.sortedBy { it.id }.map { MessageObject(account, it, false, false) }
                    val there = got.map { it.id }.toSet()
                    people.values.removeAll { got.size < 100 && it.message !in there }
                    got.forEach(::take)
                    changed()
                }
                done()
            }
        }
    }

    fun leave() {
        if (hosting) close()
        else if (mine > 0) MessagesController.getInstance(account).deleteMessages(arrayListOf(mine), null, null, dialog, 0, true, 0)
        stop()
    }

    private fun stop() {
        over = true
        AndroidUtilities.cancelRunOnUIThread(ticking)
        AndroidUtilities.cancelRunOnUIThread(look)
        watch(false)
        window.close()
        screen?.release()
        screen = null
        if (now === this) now = null
        changed()
        listeners.clear()
        tell()
    }

    /** The room is in its chat, at the top. */
    private fun show(from: BaseFragment) {
        if (from is ChatActivity && from.dialogId == dialog && from.chatMode == 0) window.back() else from.presentFragment(ChatActivity.of(dialog))
    }

    /** The same people go on to another video or song. */
    fun change(message: MessageObject) {
        if (!hosting) return
        val video = TubeScreen.id(message.messageText)
        if (!plays(message) && video == null) return
        close()
        over = false
        mine = 0
        root = 0
        tube = if (plays(message)) "" else video.orEmpty()
        title = name(message)
        // a new number, so that the end of the old one does not end the new one
        beat = Beat((beat?.step ?: 0) + 1, Clock.now() + FIRST, 0, 1f, true)
        send(message)
        put(if (tube.isEmpty()) message else null)
    }

    companion object {
        /** The room this phone is in. */
        @JvmStatic
        var now: Room? = null
            private set

        private val watchers = LinkedHashSet<() -> Unit>()
        fun watch(one: () -> Unit) { watchers.add(one) }
        fun unwatch(one: () -> Unit) { watchers.remove(one) }
        private fun tell() = watchers.toList().forEach { it() }

        /** The start lies a little ahead, so that the word about it reaches everybody before. */
        private const val LEAD = 900L
        private const val FIRST = 4000L
        private const val LOOK = 30_000L
        private val WAIT = Regex("FLOOD_WAIT_(\\d+)")
        private val EVENTS = intArrayOf(NotificationCenter.didReceiveNewMessages, NotificationCenter.replaceMessagesObjects, NotificationCenter.messageReceivedByServer, NotificationCenter.messagesDeleted)

        fun plays(message: MessageObject) = message.document != null && (message.isVideo || message.isMusic) && !message.isRoundVideo

        private fun name(message: MessageObject): String = when {
            message.isMusic -> listOfNotNull(message.getMusicAuthor(false), message.getMusicTitle(false)).filter { it.isNotBlank() }.joinToString(" - ")
            plays(message) -> message.caption?.lineSequence()?.firstOrNull()?.takeIf { it.isNotBlank() } ?: getString(R.string.AttachVideo)
            else -> (message.messageOwner.media?.webpage?.title ?: "").ifBlank { "YouTube" }
        }.trim().take(100)

        @JvmStatic
        fun may(chat: ChatActivity, message: MessageObject?): Boolean {
            if (message == null || message.id <= 0 || !Features.on(Feature.TOGETHER) || chat.chatMode != 0 || DialogObject.isEncryptedDialog(chat.dialogId)) return false
            if (chat.dialogId == UserConfig.getInstance(chat.currentAccount).getClientUserId() || !chat.canSendMessage()) return false
            if (MessagesController.getInstance(chat.currentAccount).getSendPaidMessagesStars(chat.dialogId) > 0 || chat.currentUser?.bot == true) return false
            return plays(message) || TubeScreen.id(message.messageText) != null
        }

        @JvmStatic
        fun create(chat: ChatActivity, message: MessageObject) {
            now?.let { room ->
                if (room.hosting && room.dialog == chat.dialogId && !room.over) {
                    room.change(message)
                    return
                }
            }
            Clock.tune {
                val room = Room(chat.currentAccount, chat.dialogId, ByteArray(9).also { SecureRandom().nextBytes(it) }.let { Base64.encodeToString(it, Base64.URL_SAFE or Base64.NO_WRAP) }, true)
                room.host = room.self
                room.tube = if (plays(message)) "" else TubeScreen.id(message.messageText).orEmpty()
                room.title = name(message)
                room.beat = Beat(1, Clock.now() + FIRST, 0, 1f, true)
                room.begin()
                room.send(message)
                room.put(if (room.tube.isEmpty()) message else null)
            }
        }

        /** The link in a message of a room was pressed. */
        @JvmStatic
        fun open(chat: BaseFragment, message: MessageObject?, url: String?): Boolean {
            val card = Card.of(url) ?: return false
            val old = now
            if (old != null && old.id == card.room) {
                old.show(chat)
                return true
            }
            if (message == null || !Features.on(Feature.TOGETHER) || card.guest) return true
            if (card.over) {
                BulletinFactory.of(chat).createSimpleBulletin(R.raw.chats_infotip, getString(R.string.NgramTogetherOver)).show()
                return true
            }
            Clock.tune {
                val room = Room(message.currentAccount, message.dialogId, card.room, message.isOut)
                if (message.isOut) room.mine = message.id
                room.host = message.senderId
                room.root = message.id
                room.since = message.id
                room.all = card.all
                room.beat = card.beat
                room.begin()
                room.load(message, card)
                room.catchUp {
                    if (now !== room || room.over) return@catchUp
                    val controller = MessagesController.getInstance(room.account)
                    val place = controller.getChat(-room.dialog)
                    // who may not write here still watches, only without a word of their own
                    if (!room.hosting && (place == null || ChatObject.canSendMessages(place))) room.send(message)
                }
                room.show(chat)
            }
            return true
        }

        /** From the bar below: to the chat of the room, or how to make one. */
        fun visit(from: BaseFragment) {
            now?.show(from) ?: BulletinFactory.of(from).createSimpleBulletin(R.raw.chats_infotip, getString(R.string.NgramTogetherHow)).show()
        }
    }
}
