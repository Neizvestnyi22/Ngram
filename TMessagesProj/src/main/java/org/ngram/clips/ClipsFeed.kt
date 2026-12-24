/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import org.ngram.core.NgramCore
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ChatObject
import org.telegram.messenger.FileLoader
import org.telegram.messenger.MediaDataController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_feed
import java.util.HashMap

/**
 * One tab of the clips. [added]: posts of the user's channels from the newest. Otherwise posts of any public channel of
 * Telegram: what its own news recommends (when they are open to the account), what comes by the topics, and the channels
 * like the ones the user watches. They are put in order on the phone and are not stored.
 */
class ClipsFeed(private val account: Int, private val added: Boolean, private val changed: (reset: Boolean) -> Unit) {

    var clips = ArrayList<Clip>()
        private set
    var loading = false
        private set
    var ended = false
        private set
    var loadedAt = 0L
        private set

    /** Posts have come since the last refresh. */
    var hasNew = false
    private var version = 0

    private class Source(val chat: TLRPC.Chat, var offset: Int = 0, var failures: Int = 0)

    /** The search by a tag through all public channels. */
    private class Tag(val text: String, val topic: ClipsTopic? = null) {
        var failures = 0
        var rate = 0
        var last: MessageObject? = null
        var pages = 0
    }

    private val controller = MessagesController.getInstance(account)
    private val taste = Taste.of(account)
    private val requests = HashSet<Int>()
    private val known = HashSet<String>()
    private var generation = 0
    private var replacing = false
    private var closed = false

    // the search through all the user's channels
    private var rate = 0
    private var last: MessageObject? = null
    private var ownEnded = false

    // recommended channels and posts that wait for their turn
    private var sources: ArrayDeque<Source>? = null
    private val pool = ArrayList<Clip>()
    private val skipped = ArrayList<Clip>()
    private val met = HashSet<Long>()
    private var expansions = 0
    private var asked = ArrayDeque<Tag>()
    private val topics = HashMap<ClipsTopic, ArrayDeque<Tag>>()

    /** The tags of the topics that are not chosen: the posts about something else have to come from somewhere. */
    private var elsewhere = ArrayDeque<Tag>()

    /** What the channels found by a tag are about, and how many views their posts get as a rule. */
    private val about = HashMap<Long, ClipsTopic>()
    private val usual = HashMap<Long, Float>()

    /** How many posts of every topic a channel has shown: a post without words is about the same as the others. */
    private val votes = HashMap<Long, IntArray>()
    private val ears = ClipEars(account, ::recognised)
    private val eyes = ClipEyes({ ears.listen(it) }, ::recognised)

    private val ai = ClipsAi(::judged)

    private fun judged(all: List<Clip>) {
        pool.removeAll { refused(it) }
        // the posts that come next compete again, now with what the AI thinks of them
        learned = -1
        all.firstOrNull { it.topic in ClipsConfig.topics && it in pool }?.let(::recognised)
    }

    /** The AI says that it is an advertisement or just what the user does not want. */
    private fun refused(clip: Clip) = clip.fit.let { it != null && it <= 1 } && !joined(clip)

    private fun recognised(clip: Clip) {
        // it has been waiting for this at the end of the feed
        if (ended && !loading && clip.topic in ClipsConfig.topics && clip in pool) {
            ended = false
            load()
        }
    }
    private var learned = 0

    /** The answers of the page that is being loaded. */
    private var answers = 0
    private var failures = 0

    /** Nothing has come because of the connection. */
    val failed get() = failures > 0 && answers == 0
    private var official = false
    private var officialEmpty = 0

    fun load() {
        if (loading || ended || closed) return
        loading = true
        answers = 0
        failures = 0
        if (added) loadAdded { finish(if (ClipsConfig.smartAdded) rank(it) else it) } else loadForYou()
    }

    /** Starts again from the newest posts; the old ones stay on the screen until the new ones come. */
    fun refresh() {
        if (closed) return
        cancel()
        generation++
        replacing = true
        loading = false
        ended = false
        hasNew = false
        rate = 0
        last = null
        ownEnded = false
        sources = null
        met.clear()
        expansions = 0
        eyes.forget()
        ears.forget()
        ai.forget()
        pool.clear()
        skipped.clear()
        known.clear()
        version = ClipsConfig.version
        load()
    }

    val outdated get() = version != ClipsConfig.version || System.currentTimeMillis() - loadedAt > 10 * 60_000L

    fun close() {
        closed = true
        cancel()
        eyes.close()
        ears.forget()
        ai.forget()
    }

    private fun cancel() {
        requests.forEach { ConnectionsManager.getInstance(account).cancelRequest(it, true) }
        requests.clear()
    }

    fun hideChannel(channel: Long) {
        clips.removeAll { it.channel == channel }
        pool.removeAll { it.channel == channel }
        sources?.removeAll { it.chat.id == channel }
        changed(false)
    }

    fun remove(clip: Clip) {
        clips.remove(clip)
        changed(false)
    }

    /** Finds the parts of an album that the search has left out. */
    fun complete(clip: Clip, done: () -> Unit) {
        if (clip.whole) return
        clip.whole = true
        val request = TLRPC.TL_channels_getMessages()
        request.channel = controller.getInputChannel(clip.channel)
        val have = clip.messages.map { it.id }.toSet()
        for (id in have.min() - 9..have.max() + 9) if (id > 0 && id !in have) request.id.add(id)
        send(request) { response ->
            read(response) { all ->
                val more = all.filter { it.groupId == clip.group && (it.isVideo || it.isPhoto) }
                if (more.isNotEmpty()) {
                    clip.complete(more)
                    done()
                }
            }
        }
    }

    private fun send(request: TLObject, done: (TLObject?) -> Unit) {
        val current = generation
        var id = 0
        id = ConnectionsManager.getInstance(account).sendRequest(request) { response, _ ->
            AndroidUtilities.runOnUIThread {
                requests.remove(id)
                if (closed || current != generation) return@runOnUIThread
                if (response == null) failures++ else answers++
                done(response)
            }
        }
        requests.add(id)
    }

    private fun filter(): TLRPC.MessagesFilter =
        if (ClipsConfig.photos) TLRPC.TL_inputMessagesFilterPhotoVideo() else TLRPC.TL_inputMessagesFilterVideo()

    private fun loadAdded(done: (List<Clip>) -> Unit) {
        val request = TLRPC.TL_messages_searchGlobal()
        request.broadcasts_only = true
        request.q = ""
        request.filter = filter()
        request.limit = 40
        val from = last
        if (from != null) {
            request.offset_id = from.id
            request.offset_rate = rate
            request.offset_peer = controller.getInputPeer(from.dialogId)
        } else {
            request.offset_peer = TLRPC.TL_inputPeerEmpty()
        }
        send(request) { response ->
            read(response) { all ->
                last = all.lastOrNull() ?: last
                rate = (response as? TLRPC.messages_Messages)?.next_rate ?: 0
                // without a connection there is no end either
                ownEnded = response != null && all.size < 20
                if (added) ended = ownEnded
                done(posts(all))
            }
        }
    }

    private fun loadForYou() {
        val waiting = sources
        if (waiting == null) {
            loadSources()
            return
        }
        // the known channels are running out: ask for the ones like them
        if (waiting.size < 4 && (met.isNotEmpty() || about.isNotEmpty()) && expansions < 12) {
            expansions++
            val topics = ClipsConfig.topics
            val like = (met + about.keys).filter { topics.isEmpty() || about[it] in topics }.shuffled().sortedByDescending { taste.channel(it) }.take(6).shuffled().take(2).mapNotNull(controller::getChat)
            if (like.isNotEmpty()) {
                recommend(like) { found ->
                    waiting.addAll(found.map { Source(it) })
                    loadPage(waiting)
                }
                return
            }
        }
        loadPage(waiting)
    }

    private fun loadPage(waiting: ArrayDeque<Source>) {
        val some = List(minOf(4, waiting.size)) { waiting.removeFirst() }
        // the first page tries more topics: that is how the taste is found out
        val asked = nextTags(if (clips.isEmpty() || replacing) 6 else 4).toMutableList()
        // without anything about the chosen topics the rest would be the whole feed
        if (asked.isNotEmpty() || some.isNotEmpty()) repeat((ClipsConfig.others + 1) / 2) { elsewhere.removeFirstOrNull()?.let(asked::add) }
        val own = ClipsConfig.own > 0 && !ownEnded
        var left = some.size + asked.size + (if (own) 1 else 0) + if (official) 1 else 0
        val total = left
        var shown = false
        if (left == 0) {
            ended = true
            // everything has been watched: better the same again than an empty screen
            val rest = mix(rank(pool)).ifEmpty { if (clips.isEmpty() || replacing) mix(rank(skipped)) else emptyList() }
            // the covers of the others may still be looked at
            pool.removeAll(rest.toSet())
            finish(rest)
            return
        }
        fun ready(found: List<Clip>) {
            for (clip in found) {
                val mine = joined(clip)
                if (ClipsConfig.own == 0 && mine) continue
                // known to be about something else and never to be shown; without a topic it waits until its cover is looked at
                if (!mine && ClipsConfig.others == 0 && clip.topic != null && !wanted(clip)) continue
                if (ClipsConfig.hideSeen && taste.wasSeen(clip)) skipped.add(clip)
                else if (key(clip) !in known && pool.none { key(it) == key(clip) || clip.file != 0L && it.file == clip.file } && clips.none { !replacing && clip.file != 0L && it.file == clip.file }) {
                    pool.add(clip)
                    if (clip.topic == null || clip.guessed) eyes.look(clip)
                    if (!mine) controller.getChat(clip.channel)?.takeIf { ChatObject.isPublic(it) }?.let { ai.look(clip, it.title.orEmpty()) }
                    if (refused(clip)) pool.remove(clip)
                }
            }
            taste.met(found)
            left--
            // the first screen does not wait for the slowest answers: they join the choice of the next page
            val enough = left > 0 && left <= total / 2 && pool.size >= 14 && (clips.isEmpty() || replacing)
            if (shown || left > 0 && !enough) return
            shown = true
            val order = rank(pool)
            // the best third goes on the screen, the others wait and compete with the next ones
            val last = left == 0 && !failed && waiting.isEmpty() && noTags && !official && !(ClipsConfig.own > 0 && !ownEnded)
            val take = mix(order).let { if (last) it else it.take(maxOf(8, it.size / 3)) }
            pool.removeAll(take.toSet())
            order.sortedBy { if (wanted(it)) 0 else 1 }.drop(MOST).let { pool.removeAll(it.toSet()) }
            finish(take)
        }
        if (own) loadAdded(::ready)
        if (official) loadOfficial(::ready)
        for (tag in asked) loadTag(tag) { ready(it) }
        for (source in some) {
            val request = TLRPC.TL_messages_search()
            request.peer = MessagesController.getInputPeer(source.chat)
            request.q = ""
            request.filter = filter()
            request.limit = 20
            request.offset_id = source.offset
            request.saved_reaction = null
            send(request) { response ->
                read(response) { all ->
                    val posts = posts(all)
                    // with topics chosen, a recommended channel that has nothing about them is not asked again
                    val useful = posts.isEmpty() || ClipsConfig.others > 0 || posts.any { it.topic == null || wanted(it) }
                    all.lastOrNull()?.let {
                        source.offset = it.id
                        if (useful) waiting.addLast(source)
                    }
                    if (response == null && ++source.failures < 3) waiting.addLast(source)
                    val old = ConnectionsManager.getInstance(account).currentTime - 86_400
                    val views = all.filter { it.messageOwner.date < old && it.messageOwner.views > 0 }.map { it.messageOwner.views }.sorted()
                    if (views.size >= 3) usual[source.chat.id] = views[views.size / 2].toFloat()
                    // the newest ones or the ones most passed on, as the sliders ask
                    ready((if (ClipsConfig.popular > ClipsConfig.fresh) posts.sortedByDescending { it.views + 20 * it.forwards } else posts).take(6))
                }
            }
        }
    }

    /** What the News tab of Telegram recommends to this account; it goes on by itself with every request. */
    private fun loadOfficial(done: (List<Clip>) -> Unit) {
        val request = TL_feed.TL_feed_getForYou()
        request.limit = 30
        send(request) { response ->
            val feed = response as? TL_feed.ForYouFeed
            val messages = TLRPC.TL_messages_messages()
            for (item in feed?.items ?: emptyList<TL_feed.FeedItem>()) when (item) {
                is TL_feed.TL_feedItemMessage -> messages.messages.add(item.message)
                is TL_feed.TL_feedItemMessageGroup -> item.messages?.let { messages.messages.addAll(it) }
            }
            if (feed != null) {
                messages.users.addAll(feed.users)
                messages.chats.addAll(feed.chats)
            }
            // a refusal is an answer as well after a few times
            if (messages.messages.isNotEmpty()) officialEmpty = 0 else if (response != null || ++officialEmpty >= 3) official = false
            read(messages) { all -> done(posts(all)) }
        }
    }

    private fun loadTag(tag: Tag, done: (List<Clip>) -> Unit) {
        val request = TLRPC.TL_channels_searchPosts()
        request.flags = request.flags or 1
        request.hashtag = tag.text
        request.limit = 50
        val from = tag.last
        if (from != null) {
            request.offset_rate = tag.rate
            request.offset_id = from.id
            request.offset_peer = controller.getInputPeer(from.dialogId)
        } else {
            request.offset_peer = TLRPC.TL_inputPeerEmpty()
        }
        send(request) { response ->
            read(response) { all ->
                if (response == null) {
                    if (++tag.failures < 3) giveBack(tag)
                    done(emptyList())
                    return@read
                }
                tag.last = all.lastOrNull()
                tag.rate = (response as? TLRPC.messages_Messages)?.next_rate ?: 0
                if (all.size >= 25 && ++tag.pages < 12) giveBack(tag)
                // anyone may put a tag under anything: something nobody has looked at waits until somebody does
                val found = posts(all).filter { it.views >= FEW }
                if (tag.topic != null) for (clip in found) {
                    if (clip.topic == null) clip.topic = tag.topic
                }
                // a channel that uses the tag again and again is about it: its other posts will do as well
                if (tag.topic != null) for ((channel, some) in found.groupBy { it.channel }) {
                    if (some.size < 2 || channel in about) continue
                    about[channel] = tag.topic
                    if (met.add(channel)) controller.getChat(channel)?.let { sources?.addLast(Source(it)) }
                }
                // nor does one channel get everything by putting it under all of its posts
                done(found.groupBy { it.channel }.values.flatMap { it.take(3) })
            }
        }
    }

    /**
     * Public posts about the chosen topics (about anything when none are chosen). Among them, in the shares that are set,
     * the user's own channels and posts about something else: without public posts those two do not fill the feed alone.
     */
    private fun mix(order: List<Clip>, before: List<Clip> = if (replacing) emptyList() else clips): List<Clip> {
        val kinds = order.groupBy(::kind)
        val about = kinds[ABOUT].orEmpty().iterator()
        val few = listOf(kinds[OWN].orEmpty().iterator(), kinds[OTHER].orEmpty().iterator())
        val shares = floatArrayOf(ClipsConfig.own.coerceIn(0, MOST_OWN) / 10f, ClipsConfig.others.coerceIn(0, MOST_OWN) / 10f)
        // both together leave room for the rest
        val scale = minOf(1f, .6f / shares.sum().coerceAtLeast(.1f))
        // How much of its share each of the two is owed. It is counted from what has been shown and not kept: the posts to
        // come are chosen anew after every one that has been watched.
        val owed = FloatArray(2)
        fun turn(shown: Int?): Int {
            for (i in owed.indices) owed[i] = minOf(owed[i] + shares[i] * scale, 1.5f)
            val kind = shown ?: owed.indices.filter { owed[it] > .999f && few[it].hasNext() }.maxByOrNull { owed[it] } ?: ABOUT
            if (kind != ABOUT) owed[kind] -= 1f
            return kind
        }
        for (clip in before.takeLast(40)) turn(kind(clip))
        val out = ArrayList<Clip>(order.size)
        while (about.hasNext()) {
            val kind = turn(null)
            out.add(if (kind == ABOUT) about.next() else few[kind].next())
        }
        return out
    }

    private fun kind(clip: Clip) = if (joined(clip)) OWN else if (wanted(clip)) ABOUT else OTHER

    /** About one of the chosen topics. What the user has asked for by a word is as good as a topic. */
    private fun wanted(clip: Clip): Boolean {
        val topics = ClipsConfig.topics
        return topics.isEmpty() || clip.topic in topics || (clip.fit ?: 0) >= 8 || clip.text?.lowercase()?.let { text -> ClipsConfig.loved.any { it in text } } == true
    }

    private fun joined(clip: Clip) = controller.getChat(clip.channel).let { it != null && !ChatObject.isNotInChat(it) }

    /** Channels that Telegram recommends, and the ones it calls similar to what the user likes most. */
    private fun loadSources() {
        // the news know nothing of the topics: they are for a feed of everything or for the part about something else
        official = (ClipsConfig.topics.isEmpty() || ClipsConfig.others > 0) && controller.newsFeedOffered()
        officialEmpty = 0
        learned = taste.changes
        // the words the user asks for are looked for as tags too
        val topics = ClipsConfig.topics.ifEmpty { ClipsTopic.entries.toSet() }
        val words = ClipsConfig.loved.filter { word -> word.all { it.isLetterOrDigit() || it == '_' || it == '#' } }.map { it.trim('#') }.filter { it.isNotEmpty() }
        this.topics.clear()
        asked = ArrayDeque(words.map { Tag(it) })
        for (topic in topics) this.topics[topic] = ArrayDeque(topic.tags.shuffled().map { Tag(it, topic) })
        elsewhere = ArrayDeque(if (ClipsConfig.others > 0) (ClipsTopic.entries - topics).flatMap { topic -> topic.tags.map { Tag(it, topic) } }.shuffled() else emptyList())
        val liked = if (ClipsConfig.smart) taste.bestChannels(3).mapNotNull { controller.getChat(it) } else emptyList()
        // the topics do not wait for the channels
        val waiting = ArrayDeque<Source>()
        sources = waiting
        recommend(listOf(null) + liked) { found -> waiting.addAll(found.map { Source(it) }) }
        loadPage(waiting)
    }

    private val noTags get() = asked.isEmpty() && topics.values.all { it.isEmpty() }

    /** One word of the user's and the topics they like, with a new one from time to time. */
    private fun nextTags(count: Int): List<Tag> {
        val out = ArrayList<Tag>()
        asked.removeFirstOrNull()?.let(out::add)
        val left = topics.filterValues { it.isNotEmpty() }.keys.toList()
        val order = if (ClipsConfig.smart) taste.order(left, ClipsConfig.explore / 10f) else left.shuffled()
        // with few topics chosen, more tags of each
        do {
            val before = out.size
            for (topic in order) if (out.size < count) topics[topic]?.removeFirstOrNull()?.let(out::add)
        } while (out.size in before + 1 until count)
        while (out.size < count) out.add(asked.removeFirstOrNull() ?: break)
        return out
    }

    private fun giveBack(tag: Tag) {
        (if (tag.topic == null) asked else topics[tag.topic] ?: elsewhere).addLast(tag)
    }

    /**
     * What has just been watched changes what comes next: the posts after the next one compete again with those that wait.
     * Returns the first changed place, or -1.
     */
    fun adapt(position: Int): Int {
        if (added || position < 0 || !ClipsConfig.smart || replacing || learned == taste.changes) return -1
        learned = taste.changes
        val from = position + 2
        if (from >= clips.size) return -1
        val tail = clips.subList(from, clips.size).toList()
        val all = tail + pool
        val shown = clips.subList(0, from).toList()
        val next = mix(rank(all, recent = shown.takeLast(6).map { it.channel }), shown).take(tail.size)
        if (next.size < tail.size || next == tail) return -1
        clips = ArrayList(clips.subList(0, from) + next)
        val chosen = next.toSet()
        pool.clear()
        pool.addAll(all.filter { it !in chosen && !refused(it) })
        tail.forEach { known.remove(key(it)) }
        next.forEach { known.add(key(it)) }
        return from
    }

    /** Null in [like] asks for the ones that suit the user in general. */
    private fun recommend(like: List<TLRPC.Chat?>, done: (List<TLRPC.Chat>) -> Unit) {
        val found = LinkedHashMap<Long, TLRPC.Chat>()
        var left = like.size
        for (chat in like) {
            val request = TLRPC.TL_channels_getChannelRecommendations()
            if (chat != null) {
                request.flags = request.flags or 1
                request.channel = MessagesController.getInputChannel(chat)
            }
            send(request) { response ->
                val chats = (response as? TLRPC.messages_Chats)?.chats ?: ArrayList()
                controller.putChats(chats, false)
                for (one in chats) {
                    found.putIfAbsent(one.id, one)
                    // similar channels write about the same
                    if (chat != null) about[chat.id]?.let { about.putIfAbsent(one.id, it) }
                }
                if (--left > 0) return@send
                val hidden = ClipsConfig.hidden
                val fresh = found.values.filter { it.id !in hidden && met.add(it.id) }.shuffled()
                // the liked ones come sooner, but chance has its say as well
                done(if (ClipsConfig.smart) fresh.map { it to taste.channel(it.id) + Math.random() * (2 + ClipsConfig.explore) }.sortedByDescending { it.second }.map { it.first } else fresh)
            }
        }
    }

    /** Builds the messages away from the main thread: checking their files takes time. */
    private fun read(response: TLObject?, done: (List<MessageObject>) -> Unit) {
        val result = response as? TLRPC.messages_Messages
        if (result == null || result.messages.isEmpty()) {
            done(emptyList())
            return
        }
        controller.putUsers(result.users, false)
        controller.putChats(result.chats, false)
        val current = generation
        MediaDataController.getInstance(account)
        org.telegram.messenger.Utilities.searchQueue.postRunnable {
            val users = HashMap<Long, TLRPC.User>()
            val chats = HashMap<Long, TLRPC.Chat>()
            result.users.forEach { users[it.id] = it }
            result.chats.forEach { chats[it.id] = it }
            val all = result.messages.filter { it !is TLRPC.TL_messageEmpty }.map { MessageObject(account, it, users, chats, false, true) }
            AndroidUtilities.runOnUIThread { if (!closed && current == generation) done(all) }
        }
    }

    private fun posts(all: List<MessageObject>): List<Clip> {
        val blocked = ClipsConfig.blocked
        val hidden = ClipsConfig.hidden
        return Clip.of(all.filter(::fits)).let(::sort).filter { clip ->
            clip.channel !in hidden && (blocked.isEmpty() || clip.text?.lowercase()?.let { text -> blocked.none { it in text } } != false)
        }
    }

    /** Finds out what the posts are about: by their words, by the name of the channel, then by its other posts. Advertisements go. */
    private fun sort(posts: List<Clip>): List<Clip> {
        if (added || posts.isEmpty()) return posts
        val found = NgramCore.topics(
            Array(posts.size) { posts[it].text ?: "" },
            Array(posts.size) { at ->
                val message = posts[at].messages.first()
                val from = message.messageOwner.fwd_from?.from_id?.let { controller.getChat(it.channel_id)?.title }
                listOfNotNull(controller.getChat(posts[at].channel)?.title, from, message.document?.let(FileLoader::getDocumentFileName)).joinToString(" ").replace('_', ' ')
            },
        )
        posts.forEachIndexed { i, clip ->
            clip.topic = found?.get(i)?.let(ClipsTopic::at) ?: ClipsTopic.of(clip.text)
            clip.topic?.let { votes.getOrPut(clip.channel) { IntArray(ClipsTopic.entries.size) }[it.ordinal]++ }
        }
        for (clip in posts) if (clip.topic == null) {
            val all = votes[clip.channel]
            val best = all?.indices?.maxByOrNull { all[it] }
            clip.topic = if (all != null && best != null && all[best] >= 2 && all[best] * 10 >= all.sum() * 6) ClipsTopic.at(best) else about[clip.channel].also { clip.guessed = it != null }
        }
        return posts.filterIndexed { i, clip -> found?.get(i) != ClipsTopic.SPAM || joined(clip) }
    }

    /** Not a square note, not a GIF and nothing that asks to be opened first. */
    private fun fits(message: MessageObject): Boolean {
        val chat = controller.getChat(-message.dialogId) ?: return false
        if (!ChatObject.isChannelAndNotMegaGroup(chat) || chat.scam || chat.fake || chat.restricted || message.isSensitive || message.hasMediaSpoilers() || message.messageOwner.media is TLRPC.TL_messageMediaPaidMedia) return false
        if (message.isPhoto) return ClipsConfig.photos && !message.photoThumbs.isNullOrEmpty()
        return message.isVideo && !message.isRoundVideo && message.document != null && message.duration >= 1.0 && message.duration <= ClipsConfig.LENGTHS[ClipsConfig.length.coerceIn(0, 3)]
    }

    private fun rank(posts: List<Clip>, seed: Long = System.nanoTime(), recent: List<Long> = if (replacing) emptyList() else clips.takeLast(6).map { it.channel }): List<Clip> {
        if (posts.isEmpty()) return posts
        if (!ClipsConfig.smart) return if (added) posts else posts.shuffled()
        val now = ConnectionsManager.getInstance(account).currentTime
        val loved = ClipsConfig.loved
        val numbers = FloatArray(posts.size * 11)
        posts.forEachIndexed { i, clip ->
            val chat = controller.getChat(clip.channel)
            val text = clip.text?.lowercase()
            var at = i * 11
            numbers[at++] = taste.channel(clip.channel)
            numbers[at++] = taste.text(clip) + taste.topic(clip.topic)
            numbers[at++] = (now - clip.date) / 3600f
            numbers[at++] = clip.views.toFloat()
            numbers[at++] = clip.reactions.toFloat()
            numbers[at++] = (clip.replies?.replies ?: 0).toFloat()
            numbers[at++] = clip.forwards.toFloat()
            // about a quarter of the followers see a post, as a rule
            numbers[at++] = usual[clip.channel] ?: ((chat?.participants_count ?: 0) * .25f)
            numbers[at++] = if (text == null) 0f else loved.count { it in text }.toFloat()
            numbers[at++] = if (chat != null && !ChatObject.isNotInChat(chat)) 1f else 0f
            numbers[at] = clip.fit?.let { (it - 5) / 5f } ?: 0f
        }
        val order = NgramCore.rankClips(numbers, posts.map { it.channel }.toLongArray(), ClipsConfig.weights(), seed, recent.toLongArray())
            ?: return posts.sortedByDescending { it.date }
        return List(posts.size) { at -> posts[order[at]].also { it.reason = order[posts.size + at] } }
    }

    /** What the sliders would put first out of the posts found so far. Empty when there is nothing to choose from yet. */
    fun preview(count: Int): List<Clip> {
        val topics = ClipsConfig.topics
        val posts = (clips + pool).filter { it.channel !in ClipsConfig.hidden && (topics.isEmpty() || it.topic == null || it.topic in topics) }.takeLast(120)
        if (posts.size < 4 || !ClipsConfig.smart) return emptyList()
        return mix(rank(posts, 1, emptyList()), emptyList()).take(count)
    }

    private fun key(clip: Clip) = "${clip.channel}/${if (clip.group != 0L) "g${clip.group}" else clip.id}"

    private fun finish(more: List<Clip>) {
        loading = false
        // a cover has been recognised while the last page was loading
        if (ended && !added && more.isNotEmpty() && pool.any { !joined(it) && wanted(it) }) ended = false
        val fresh = more.filter { known.add(key(it)) }
        val reset = replacing && (fresh.isNotEmpty() || ended)
        if (reset) {
            replacing = false
            clips = ArrayList(fresh)
        } else {
            // the rest of an album may come with the next page
            clips.addAll(fresh)
        }
        if (loadedAt == 0L) version = ClipsConfig.version
        // somebody who scrolls on is not thrown back to the beginning
        loadedAt = System.currentTimeMillis()
        if (reset || fresh.isNotEmpty() || ended || failed) changed(reset)
        // without a connection the next scroll or tap tries again
        if (fresh.size < 3 && !ended && !failed) load()
    }

    private companion object {
        /** Posts that wait for their turn. */
        const val MOST = 150
        const val FEW = 100

        /** Tenths of the feed. */
        const val MOST_OWN = 5

        /** The user's own channels, posts about something else, and the usual ones. */
        const val OWN = 0
        const val OTHER = 1
        const val ABOUT = 2
    }
}
