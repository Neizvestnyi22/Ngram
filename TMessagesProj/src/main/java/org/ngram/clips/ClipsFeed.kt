/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import org.ngram.core.NgramCore
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ChatObject
import org.telegram.messenger.FileLoader
import org.telegram.messenger.LocaleController.getString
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
class ClipsFeed(private val account: Int, private val added: Boolean, private val focus: Focus? = null, private val changed: (reset: Boolean) -> Unit) {

    /**
     * A feed about one thing: the posts of [chat] or of the channels like it, what is found by [query], what has been [watched],
     * the channels with these [names] or everything about a [topic].
     */
    class Focus(
        val title: String, val chat: TLRPC.Chat? = null, val similar: Boolean = false, val query: String? = null, val watched: List<Watched.Entry>? = null,
        val names: List<String>? = null, val topic: ClipsTopic? = null,
    ) {
        /** Shown as it is: the user has asked for these very posts. */
        val plain get() = watched != null || chat != null && !similar
    }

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

    private class Source(val chat: TLRPC.Chat, var offset: Int = 0, var failures: Int = 0) {
        /** Its posts before this date have not come yet. */
        var until = 0
    }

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

    /** Words that channels are looked for by their names: how the way begins for somebody of whom nothing is known yet. */
    private var doors = ArrayDeque<String>()

    /** The tags of the topics that are not chosen: the posts about something else have to come from somewhere. */
    private var elsewhere = ArrayDeque<Tag>()

    /** What the channels found by a tag are about, and how many views their posts get as a rule. */
    private val about = HashMap<Long, List<ClipsTopic>>()
    private val usual = HashMap<Long, Float>()

    /** For a channel the ones that it is similar to, and the channels that people have put on the open list. */
    private val kin = HashMap<Long, HashSet<Long>>()
    private val listed = HashMap<Long, Float>()

    /** What was on the screen before the last refresh, for somebody who has lost a clip by it. */
    var before: List<Clip> = emptyList()
        private set
    private var names = ArrayDeque<Catalogue.Channel>()

    /** How many posts of every topic a channel has shown: a post without words is about the same as the others. */
    private val votes = HashMap<Long, IntArray>()
    private val ears = ClipEars(account, ::recognised)
    private val eyes = ClipEyes({ ears.listen(it) }, ::recognised)

    private val ai = ClipsAi(::judged)

    private fun judged(all: List<Clip>) {
        pool.removeAll { refused(it) }
        // the posts that come next compete again, now with what the AI thinks of them
        learned = -1
        all.firstOrNull { isChosen(it) && it in pool }?.let(::recognised)
    }

    /** The AI says that it is an advertisement or just what the user does not want. */
    private fun refused(clip: Clip) = clip.fit.let { it != null && it <= 1 } && !joined(clip)

    private fun recognised(clip: Clip) {
        // it has been waiting for this at the end of the feed
        if (ended && !loading && isChosen(clip) && clip in pool) {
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
        if (focus != null) loadFocus(focus)
        else if (added) loadAdded { finish(arranged(it)) } else loadForYou()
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
        searched = false
        late = 0
        missed = null
        held.clear()
        aside.clear()
        sources = null
        around = null
        only = null
        turned = 0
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

    /** The old posts are shown again; those that have come since then follow them. */
    fun goBack() {
        val old = before
        if (old.isEmpty()) return
        before = emptyList()
        clips = ArrayList(old + clips.filter { clip -> old.none { key(it) == key(clip) } })
        changed(true)
    }

    /** Begins with what was on the screen when the clips were closed. */
    fun begin(old: List<Clip>) {
        clips = ArrayList(old)
        old.forEach { known.add(key(it)) }
        version = ClipsConfig.version
        loadedAt = System.currentTimeMillis()
    }

    val outdated get() = focus == null && (version != ClipsConfig.version || System.currentTimeMillis() - loadedAt > 10 * 60_000L)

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
        aside.removeAll { it.channel == channel }
        held.removeAll { it.channel == channel }
        sources?.removeAll { it.chat.id == channel }
        changed(false)
    }

    /** Gives what brings the clip back. */
    fun remove(clip: Clip): () -> Unit {
        val at = clips.indexOf(clip)
        clips.remove(clip)
        changed(false)
        return {
            if (at >= 0 && clip !in clips) {
                clips.add(at.coerceAtMost(clips.size), clip)
                changed(false)
            }
        }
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

    /** The search through all the user's channels at once has come to its end. */
    private var searched = false

    /**
     * That search leaves some channels out. Each of those is asked by itself, so that all of them are shown, and what is older
     * than the posts on the screen is [held] until its time comes: the feed goes strictly from the newest to the oldest.
     */
    private var missed: ArrayDeque<Source>? = null
    private val held = ArrayList<Clip>()

    /** Requests of the kind that have not been answered yet. */
    private var late = 0

    private fun loadAdded(done: (List<Clip>) -> Unit) {
        if (searched && focus == null) {
            askMissed(emptyList(), 0, done)
            return
        }
        val request = TLRPC.TL_messages_searchGlobal()
        request.broadcasts_only = true
        request.q = focus?.query ?: ""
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
                searched = response != null && all.size < 20
                if (focus == null) {
                    missed?.let { rest -> all.mapTo(HashSet()) { -it.dialogId }.let { here -> rest.removeAll { it.offset == 0 && it.chat.id in here } } }
                    askMissed(all, if (searched) 0 else all.lastOrNull()?.messageOwner?.date ?: 0, done)
                    return@read
                }
                ownEnded = searched
                if (added) ended = ownEnded
                done(posts(all))
            }
        }
    }

    /** Adds to the page that has been [found] the posts of the channels that are not on it, down to the date [low]. */
    private fun askMissed(found: List<MessageObject>, low: Int, done: (List<Clip>) -> Unit) {
        val rest = missed ?: ArrayDeque<Source>().also { all ->
            val here = found.mapTo(HashSet()) { -it.dialogId }
            // the ones that have written lately come first
            controller.dialogsChannelsOnly.sortedByDescending { it.last_message_date }.mapNotNull { controller.getChat(-it.id) }
                .filter { ChatObject.isChannelAndNotMegaGroup(it) && !ChatObject.isNotInChat(it) && it.id !in here }.mapTo(all) { Source(it) }
            missed = all
        }
        val hidden = ClipsConfig.away
        rest.removeAll { it.chat.id in hidden }
        // a channel that has been silent for longer than this page reaches back can wait
        val now = rest.filter { low == 0 || (if (it.until > 0) it.until else controller.dialogs_dict.get(-it.chat.id)?.last_message_date ?: 0) >= low }.take(if (added) 5 else 2)
        rest.removeAll(now.toSet())
        val more = ArrayList<MessageObject>()
        var left = now.size
        var shown = false
        fun ready() {
            if (shown) return
            shown = true
            held.addAll(posts(found + more).filter { clip -> held.none { key(it) == key(clip) } })
            // a channel that has more to say may have something newer than what others hold ready
            val from = maxOf(low, rest.maxOfOrNull { it.until } ?: 0)
            val out = held.filter { it.date >= from }.sortedByDescending { it.date }
            held.removeAll(out.toSet())
            ownEnded = searched && rest.isEmpty() && late == 0 && held.isEmpty()
            if (added) ended = ownEnded && !failed
            done(out)
        }
        if (left == 0) {
            // nobody else to ask, but some have not answered yet
            if (late > 0 && held.isEmpty()) generation.let { AndroidUtilities.runOnUIThread({ if (!closed && it == generation) ready() }, SLOW) } else ready()
            return
        }
        late += left
        // one channel that is slow to answer does not hold the others back: its posts come with the next page
        val current = generation
        AndroidUtilities.runOnUIThread({ if (!closed && current == generation) ready() }, SLOW)
        for (source in now) {
            val request = TLRPC.TL_messages_search()
            request.peer = MessagesController.getInputPeer(source.chat)
            request.q = ""
            request.filter = filter()
            request.limit = 20
            request.offset_id = source.offset
            request.saved_reaction = null
            send(request) { response ->
                read(response) { all ->
                    if (shown) held.addAll(posts(all).filter { clip -> held.none { key(it) == key(clip) } && clips.none { key(it) == key(clip) } }) else more.addAll(all)
                    all.lastOrNull()?.let {
                        source.offset = it.id
                        source.until = it.messageOwner.date
                    }
                    if (all.size >= 20 || response == null && ++source.failures < 3) rest.addLast(source)
                    late--
                    if (--left == 0) ready()
                }
            }
        }
    }

    /** The posts of the user's own channels in the order that they have chosen. */
    private fun arranged(posts: List<Clip>): List<Clip> = when (ClipsConfig.addedOrder) {
        ClipsConfig.BY_INTEREST -> rank(posts)
        ClipsConfig.IN_TURN -> posts.groupBy { it.channel }.values.let { all -> (0 until (all.maxOfOrNull { it.size } ?: 0)).flatMap { i -> all.mapNotNull { it.getOrNull(i) } } }
        else -> posts
    }

    // a feed about one thing
    private var around: ArrayDeque<Source>? = null
    private var only: Source? = null
    private var turned = 0

    private fun loadFocus(focus: Focus) {
        when {
            focus.watched != null -> loadWatched(focus.watched)
            focus.chat != null && !focus.similar -> page(only ?: Source(focus.chat).also { only = it }) { posts, end ->
                ended = end
                finish(posts)
            }
            else -> loadAround(focus)
        }
    }

    private fun page(source: Source, done: (List<Clip>, Boolean) -> Unit) {
        val request = TLRPC.TL_messages_search()
        request.peer = MessagesController.getInputPeer(source.chat)
        request.q = ""
        request.filter = filter()
        request.limit = 40
        request.offset_id = source.offset
        request.saved_reaction = null
        send(request) { response ->
            read(response) { all ->
                all.lastOrNull()?.let { source.offset = it.id }
                done(posts(all), response != null && all.isEmpty())
            }
        }
    }

    private fun loadAround(focus: Focus) {
        val waiting = around
        if (waiting == null) {
            fun begin(chats: List<TLRPC.Chat>) {
                around = ArrayDeque(chats.filter { it.id !in ClipsConfig.away }.map { Source(it) })
                loadAround(focus)
            }
            when {
                focus.names != null -> named(focus.names) { begin(it) }
                focus.topic != null -> {
                    // the ones that people recommend and those that Telegram finds by the name of the topic
                    val best = Picks.order(Catalogue.channels(setOf(focus.topic)), likes(), taste::topic, .3f, java.util.Random()).take(8).map { it.name }
                    named(best) { chats -> find(getString(focus.topic.title)) { more -> begin((chats + more).distinctBy { it.id }) } }
                }
                focus.query != null -> find(focus.query, ::begin)
                else -> recommend(listOf(focus.chat)) { begin(it) }
            }
            return
        }
        val some = List(minOf(5, waiting.size)) { waiting.removeFirst() }
        // the words themselves are looked for in the channels of the user
        val own = focus.query != null && !ownEnded
        var left = some.size + if (own) 1 else 0
        if (left == 0) {
            ended = !failed
            finish(emptyList())
            return
        }
        val found = ArrayList<Clip>()
        fun ready(posts: List<Clip>) {
            found.addAll(posts)
            if (--left > 0) return
            ended = !failed && waiting.isEmpty() && (focus.query == null || ownEnded)
            // a channel may write about other things too
            if (focus.topic != null) found.retainAll { it.topic == null || isAbout(it, setOf(focus.topic)) }
            finish(if (ClipsConfig.smart) rank(found) else found.sortedByDescending { it.date })
        }
        if (own) loadAdded(::ready)
        for (source in some) page(source) { posts, end ->
            if (!end) waiting.addLast(source)
            ready(posts.take(10))
        }
    }

    /** Finds the channels by their names; those that Telegram does not know any more are left out. */
    private fun named(names: List<String>, done: (List<TLRPC.Chat>) -> Unit) {
        val found = arrayOfNulls<TLRPC.Chat>(names.size)
        val current = generation
        var left = 1
        fun ready() {
            if (--left == 0 && !closed && current == generation) done(found.filterNotNull().filter { ChatObject.isChannelAndNotMegaGroup(it) }.distinctBy { it.id })
        }
        names.forEachIndexed { i, name ->
            val known = controller.getUserOrChat(name.lowercase())
            if (known is TLRPC.Chat) found[i] = known
            else if (known == null && Catalogue.mayAsk()) {
                left++
                controller.userNameResolver.resolve(name) { id ->
                    if (id != null && id < 0) found[i] = controller.getChat(-id)
                    ready()
                }
            }
        }
        ready()
    }

    /** How much the user likes the public channels they have met, by name. It is put together here and stays here. */
    private fun likes(): Map<String, Float> {
        val out = HashMap<String, Float>()
        // what somebody follows they like a little, unless it is known better
        for (dialog in controller.dialogsChannelsOnly) controller.getChat(-dialog.id)?.let { chat -> ChatObject.getPublicUsername(chat)?.let { out[it.lowercase()] = 1f; ids[it.lowercase()] = chat.id } }
        for ((id, score) in taste.allChannels) controller.getChat(id)?.let { chat -> ChatObject.getPublicUsername(chat)?.let { out[it.lowercase()] = score; ids[it.lowercase()] = id } }
        return out
    }

    private val ids = HashMap<String, Long>()

    private fun loadWatched(all: List<Watched.Entry>) {
        val some = all.drop(turned).take(30)
        if (some.isEmpty()) {
            ended = true
            finish(emptyList())
            return
        }
        val places = some.withIndex().associate { (i, it) -> (it.channel to it.id) to i }
        val channels = some.groupBy { it.channel }
        var left = channels.size
        val found = ArrayList<Clip>()
        for ((channel, entries) in channels) {
            val request = TLRPC.TL_channels_getMessages()
            request.channel = TLRPC.TL_inputChannel().apply {
                channel_id = channel
                access_hash = controller.getChat(channel)?.access_hash ?: entries.first().hash
            }
            entries.forEach { request.id.add(it.id) }
            send(request) { response ->
                read(response) { messages ->
                    found.addAll(posts(messages))
                    if (--left == 0) {
                        if (!failed) turned += some.size
                        ended = turned >= all.size
                        finish(found.sortedBy { places[it.channel to it.id] ?: 0 })
                    }
                }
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
        if (waiting.size < 4 && (met.isNotEmpty() || about.isNotEmpty()) && expansions < MOST_STEPS) {
            expansions++
            val topics = ClipsConfig.topics
            val like = (met + about.keys).filter { topics.isEmpty() || about[it].orEmpty().any { topic -> topic in topics } }.shuffled().sortedByDescending { taste.channel(it) }.take(6).shuffled().take(2).mapNotNull(controller::getChat)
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

    /** Posts that several people have watched to the end, by the names of their channels. */
    private var best = ArrayDeque<Pair<String, List<Int>>>()

    /** The captions of what has been found: the same post goes through many channels, often as another file. */
    private val captions = HashMap<Int, String>()

    private fun repeated(clip: Clip): Boolean {
        val letters = clip.text?.lowercase()?.filter { it.isLetter() } ?: return false
        if (letters.length < 40) return false
        val key = key(clip)
        return captions.getOrPut(letters.take(120).hashCode()) { key } != key
    }

    private fun loadBest(name: String, ids: List<Int>, done: (List<Clip>) -> Unit) {
        fun ask(chat: TLRPC.Chat?) {
            if (chat == null || !ChatObject.isChannelAndNotMegaGroup(chat) || chat.id in ClipsConfig.away) return done(emptyList())
            val request = TLRPC.TL_channels_getMessages()
            request.channel = MessagesController.getInputChannel(chat)
            request.id.addAll(ids)
            send(request) { response -> read(response) { all -> done(posts(all)) } }
        }
        val known = controller.getUserOrChat(name) as? TLRPC.Chat
        if (known != null) ask(known)
        else if (!Catalogue.mayAsk()) done(emptyList())
        else {
            val current = generation
            controller.userNameResolver.resolve(name) { id -> if (!closed && current == generation) ask(if (id == null || id >= 0) null else controller.getChat(-id)) }
        }
    }

    private fun loadPage(waiting: ArrayDeque<Source>) {
        waiting.removeAll { taste.resting(it.chat.id) && ChatObject.isNotInChat(it.chat) }
        meetListed(waiting)
        val some = List(minOf(if (ClipsConfig.byTags) 4 else 7, waiting.size)) { waiting.removeFirst() }
        // the first page tries more topics: that is how the taste is found out
        val asked = nextTags(if (clips.isEmpty() || replacing) 6 else 4).toMutableList()
        // without anything about the chosen topics the rest would be the whole feed
        if (asked.isNotEmpty() || some.isNotEmpty()) repeat((ClipsConfig.others + 1) / 2) { elsewhere.removeFirstOrNull()?.let(asked::add) }
        // with few channels at hand names help to find more of them
        val byName = List(if (some.size < 4) minOf(3, doors.size) else 0) { doors.removeFirst() }
        val liked = List(minOf(if (clips.isEmpty() || replacing) 3 else 2, best.size)) { best.removeFirst() }
        val own = ClipsConfig.own > 0 && !ownEnded
        var left = some.size + asked.size + byName.size + liked.size + (if (own) 1 else 0) + if (official) 1 else 0
        val total = left
        var shown = false
        var late = false
        if (left == 0) {
            ended = true
            // everything has been watched: better the same again than an empty screen
            val rest = mix(rank(pool)).ifEmpty { mix(rank(aside.filter { key(it) !in known }.distinctBy(::key))).also { aside.clear() } }.ifEmpty { if (clips.isEmpty() || replacing) mix(rank(skipped)) else emptyList() }
            // the covers of the others may still be looked at
            pool.removeAll(rest.toSet())
            finish(rest)
            return
        }
        fun ready(found: List<Clip>) {
            for (clip in found) {
                val mine = joined(clip)
                if (ClipsConfig.own == 0 && mine) continue
                if (!mine && (taste.resting(clip.channel) || repeated(clip))) continue
                // known to be about something else and never to be shown; without a topic it waits until its cover is looked at
                if (!mine && ClipsConfig.others == 0 && clip.topic != null && !wanted(clip)) continue
                if (!mine && clip.tags > 0 && ClipsConfig.tagged >= ClipsConfig.TAGS_HIDE && !asksFor(clip)) {
                    if (ClipsConfig.tagged == ClipsConfig.TAGS_LAST && !taste.wasSeen(clip)) aside.add(clip)
                    continue
                }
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
            val first = clips.isEmpty() || replacing
            val enough = left > 0 && (first && left <= total / 2 && pool.size >= 14 || late && pool.size >= 3)
            if (shown || left > 0 && !enough) return
            shown = true
            val order = rank(pool)
            // the best third goes on the screen, the others wait and compete with the next ones
            val last = left == 0 && !failed && waiting.isEmpty() && noTags && !official && !(ClipsConfig.own > 0 && !ownEnded)
            val take = mix(order).let { if (last) it else thin(it).take(maxOf(8, it.size / 3)) }
            pool.removeAll(take.toSet())
            order.sortedBy { if (wanted(it)) 0 else 1 }.drop(MOST).let { pool.removeAll(it.toSet()) }
            finish(take)
        }
        // one lost answer must not keep the screen empty
        val current = generation
        AndroidUtilities.runOnUIThread({
            if (closed || current != generation || shown) return@runOnUIThread
            late = true
            // counts as an answer of its own
            left++
            ready(emptyList())
        }, SLOW)
        if (own) loadAdded(::ready)
        if (official) loadOfficial(::ready)
        for (tag in asked) loadTag(tag) { ready(it) }
        for (name in byName) loadByName(name, waiting, ::ready)
        for ((name, ids) in liked) loadBest(name, ids, ::ready)
        for (source in some) loadSource(source, waiting, ::ready)
    }

    private fun loadSource(source: Source, waiting: ArrayDeque<Source>, done: (List<Clip>) -> Unit) {
        val request = TLRPC.TL_messages_search()
        request.peer = MessagesController.getInputPeer(source.chat)
        request.q = ""
        request.filter = filter()
        request.limit = 20
        request.offset_id = source.offset
        request.saved_reaction = null
        send(request) { response ->
            read(response) { all ->
                follow(all)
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
                // the newest ones or the ones most passed on, as the character of the feed asks
                done((if (ClipsConfig.order == ClipsConfig.BY_TIME) posts.sortedByDescending { it.date } else if (ClipsConfig.order == ClipsConfig.BY_VIEWS || ClipsMode.current.let { it.popular > it.fresh }) posts.sortedByDescending { it.views + 20 * it.forwards } else posts).take(6))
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

    /** Channels with this word in the name, and at once the newest posts of the first two. */
    private fun loadByName(name: String, waiting: ArrayDeque<Source>, done: (List<Clip>) -> Unit) {
        find(name) { chats ->
            val new = chats.filter { it.id !in ClipsConfig.away && met.add(it.id) }.map { Source(it) }
            val first = new.take(2)
            waiting.addAll(new.drop(2))
            if (first.isEmpty()) {
                done(emptyList())
                return@find
            }
            var left = first.size
            val found = ArrayList<Clip>()
            for (source in first) loadSource(source, waiting) {
                found.addAll(it)
                if (--left == 0) done(found)
            }
        }
    }

    /** Public channels by their names, in the order of Telegram. */
    private fun find(name: String, done: (List<TLRPC.Chat>) -> Unit) {
        val request = TLRPC.TL_contacts_search()
        request.broadcasts = true
        request.q = name
        request.limit = 30
        send(request) { response ->
            val result = response as? TLRPC.TL_contacts_found
            if (result != null) {
                controller.putUsers(result.users, false)
                controller.putChats(result.chats, false)
            }
            val places = result?.results.orEmpty().mapNotNull { (it as? TLRPC.TL_peerChannel)?.channel_id }
            done(result?.chats.orEmpty().filter { it.id in places && ChatObject.isChannelAndNotMegaGroup(it) }.sortedBy { places.indexOf(it.id) })
        }
    }

    /** The channels that others repost: where a video comes from there are more like it. */
    private fun follow(all: List<MessageObject>) {
        val waiting = sources ?: return
        for (message in all) {
            val id = message.messageOwner.fwd_from?.from_id?.channel_id?.takeIf { it != 0L } ?: continue
            val chat = controller.getChat(id) ?: continue
            if (!ChatObject.isChannelAndNotMegaGroup(chat) || !ChatObject.isPublic(chat) || id in ClipsConfig.away) continue
            kin.getOrPut(id) { HashSet() }.add(-message.dialogId)
            if (met.add(id)) waiting.addLast(Source(chat))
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
                val found = posts(all)
                if (tag.topic != null) for (clip in found) {
                    if (clip.topic == null) clip.topic = tag.topic
                }
                // a channel that uses the tag again and again is about it: its other posts will do as well
                if (tag.topic != null) for ((channel, some) in found.groupBy { it.channel }) {
                    if (some.size < 2 || channel in about) continue
                    about[channel] = listOf(tag.topic)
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

    /** Posts with hashtags that the user would rather not see: they are for the time when nothing else is left. */
    private val aside = ArrayList<Clip>()

    /** One post with hashtags out of ten at most, when the user wants few of them; the others wait. */
    private fun thin(order: List<Clip>): List<Clip> {
        if (ClipsConfig.tagged != ClipsConfig.TAGS_FEW) return order
        var since = if (replacing) 10 else clips.takeLast(9).reversed().indexOfFirst { it.tags > 0 && !joined(it) }.let { if (it < 0) 10 else it }
        val out = order.filter { clip ->
            if (clip.tags == 0 || joined(clip)) { since++; true } else (since >= 9).also { if (it) since = 0 }
        }
        return out.ifEmpty { order }
    }

    /** "Other" is a post that is about none of the topics, as far as can be told. */
    private fun isAbout(clip: Clip, topics: Set<ClipsTopic>) = clip.topics.any { it in topics || it.wider in topics } || clip.topics.isEmpty() && ClipsTopic.OTHER in topics

    private fun isChosen(clip: Clip) = isAbout(clip, ClipsConfig.topics)

    /** The user has asked for one of its words. */
    private fun asksFor(clip: Clip) = ClipsConfig.loved.let { loved -> loved.isNotEmpty() && clip.text?.lowercase()?.let { text -> loved.any { it in text } } == true }

    /** About one of the chosen topics. What the user has asked for by a word is as good as a topic. */
    private fun wanted(clip: Clip): Boolean {
        val topics = ClipsConfig.topics
        return topics.isEmpty() || isAbout(clip, topics) || (clip.fit ?: 0) >= 8 || asksFor(clip)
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
        val tagged = ClipsConfig.byTags
        asked = ArrayDeque(if (tagged) words.map { Tag(it) } else emptyList())
        doors = ArrayDeque((words + topics.flatMap { topic -> listOf(getString(topic.title)) + topic.tags }.shuffled()).distinct())
        for (topic in topics) this.topics[topic] = ArrayDeque(if (tagged) tags(topic).shuffled().map { Tag(it, topic) } else emptyList())
        elsewhere = ArrayDeque(if (tagged && ClipsConfig.others > 0) (ClipsTopic.entries - topics).flatMap { topic -> tags(topic).map { Tag(it, topic) } }.shuffled() else emptyList())
        val liked = if (ClipsConfig.smart) taste.bestChannels(3).mapNotNull { controller.getChat(it) } else emptyList()
        // what the user already reads says a lot, even though it is not shown again
        val read = controller.dialogsChannelsOnly.mapNotNull { controller.getChat(-it.id) }.filter { ChatObject.isPublic(it) && it.id !in ClipsConfig.away }
        val kinds = NgramCore.topics(Array(read.size) { "" }, Array(read.size) { read[it].title.orEmpty() })
        val near = read.filterIndexed { i, _ -> ClipsConfig.topics.isEmpty() || kinds?.get(i)?.let(ClipsTopic::at)?.let { it in ClipsConfig.topics || it.wider in ClipsConfig.topics } == true }.shuffled().take(if (liked.isEmpty()) 4 else 2)
        val listed = Catalogue.channels(ClipsConfig.topics).let { all -> if (ClipsConfig.smart) Picks.order(all, likes(), taste::topic, ClipsMode.current.explore / 10f, java.util.Random()) else all.shuffled() }
        val visited = Catalogue.visited()
        val (old, new) = listed.partition { it.key in visited }
        // all of them have had their turn: from the beginning
        if (new.isEmpty() && old.isNotEmpty()) Catalogue.newRound()
        // two that have not been shown yet, then one of the best known
        names = ArrayDeque<Catalogue.Channel>(listed.size).also { out ->
            val a = new.iterator()
            val b = old.iterator()
            while (a.hasNext() || b.hasNext()) {
                repeat(2) { if (a.hasNext()) out.add(a.next()) }
                if (b.hasNext()) out.add(b.next())
            }
        }
        best = ArrayDeque(if (ClipsConfig.smart) Catalogue.best().shuffled() else emptyList())
        Catalogue.update()
        // the topics do not wait for the channels
        val waiting = ArrayDeque<Source>()
        sources = waiting
        recommend((listOf(null) + liked + near).distinctBy { it?.id }) { found -> waiting.addAll(found.map { Source(it) }) }
        loadPage(waiting)
    }

    /** With the words of the open list, if it knows the language, otherwise the ones that the app has. */
    private fun tags(topic: ClipsTopic) = Catalogue.tags(topic).ifEmpty { topic.tags }

    /** Three channels of the open list for every page, the most suitable first. What Telegram answers about a name is kept, so it is asked once. */
    private fun meetListed(waiting: ArrayDeque<Source>) {
        val current = generation
        repeat(3) {
            val next = names.removeFirstOrNull() ?: return
            val known = controller.getUserOrChat(next.key) as? TLRPC.Chat
            fun meet(chat: TLRPC.Chat?) {
                if (chat == null || !ChatObject.isChannelAndNotMegaGroup(chat) || chat.id in ClipsConfig.away) return
                listed[chat.id] = next.score
                Catalogue.visit(next.key)
                // the user knows some of the channels that the same people recommend
                next.near.keys.mapNotNull(ids::get).let { if (it.isNotEmpty()) kin.getOrPut(chat.id) { HashSet() }.addAll(it) }
                about.putIfAbsent(chat.id, next.topics)
                if (met.add(chat.id)) waiting.addFirst(Source(chat))
            }
            if (known != null) meet(known)
            else if (Catalogue.mayAsk()) controller.userNameResolver.resolve(next.name) { id ->
                if (!closed && current == generation && id != null && id < 0) meet(controller.getChat(-id))
            }
        }
    }

    private val noTags get() = doors.isEmpty() && asked.isEmpty() && topics.values.all { it.isEmpty() }

    /** One word of the user's and the topics they like, with a new one from time to time. */
    private fun nextTags(count: Int): List<Tag> {
        val out = ArrayList<Tag>()
        asked.removeFirstOrNull()?.let(out::add)
        val left = topics.filterValues { it.isNotEmpty() }.keys.toList()
        val order = if (ClipsConfig.smart) taste.order(left, ClipsMode.current.explore / 10f) else left.shuffled()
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
        val next = mix(rank(all, recent = shown.takeLast(6)), shown).take(tail.size)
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
                    if (chat != null) kin.getOrPut(one.id) { HashSet() }.add(chat.id)
                }
                if (--left > 0) return@send
                val hidden = ClipsConfig.away
                val fresh = found.values.filter { it.id !in hidden && met.add(it.id) }.shuffled()
                // the liked ones come sooner, but chance has its say as well
                done(if (ClipsConfig.smart) fresh.map { it to taste.channel(it.id) + Math.random() * (2 + ClipsMode.current.explore) }.sortedByDescending { it.second }.map { it.first } else fresh)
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
        val blocked = ClipsConfig.blocked + Catalogue.filtered()
        val hidden = ClipsConfig.away
        return Clip.of(all.filter(::fits)).filter { added || seenEnough(it) }.let(::sort).filter { clip ->
            clip.channel !in hidden && (focus?.plain == true || !(ClipsConfig.noReposts && clip.forwarded || ClipsConfig.noCalls && clip.calls)) && (blocked.isEmpty() || clip.text?.lowercase()?.let { text -> blocked.none { it in text } } != false)
        }
    }

    /** As many followers and views as the user asks for. The followers of some channels are not told: those pass. */
    private fun seenEnough(clip: Clip): Boolean {
        val chat = controller.getChat(clip.channel)
        if (chat != null && !ChatObject.isNotInChat(chat)) return true
        val age = ClipsConfig.AGES[ClipsConfig.age.coerceIn(ClipsConfig.AGES.indices)]
        if (age > 0 && ConnectionsManager.getInstance(account).currentTime - clip.date > age * 86_400) return false
        if (!ClipsLanguagesActivity.fits(clip.language)) return false
        return clip.views >= ClipsConfig.leastViews && (chat?.participants_count ?: 0).let { it == 0 || it >= ClipsConfig.leastFollowers && (ClipsConfig.mostFollowers == 0 || it <= ClipsConfig.mostFollowers) }
    }

    /** Finds out what the posts are about: by their words, by the name of the channel, then by its other posts. Advertisements go. */
    private fun sort(posts: List<Clip>): List<Clip> {
        if (posts.isEmpty()) return posts
        val found = NgramCore.about(
            Array(posts.size) { posts[it].text ?: "" },
            Array(posts.size) { at ->
                val message = posts[at].messages.first()
                val from = message.messageOwner.fwd_from?.from_id?.let { controller.getChat(it.channel_id)?.title }
                listOfNotNull(controller.getChat(posts[at].channel)?.title, from, message.document?.let(FileLoader::getDocumentFileName)).joinToString(" ").replace('_', ' ')
            },
        )
        posts.forEachIndexed { i, clip ->
            val name = publicName(clip.channel)
            val told = Corrections.video(clip, name)
            if (told != null) clip.fix(told) else {
                val own = (if (found == null) emptyList() else (0 until NgramCore.MOST_TOPICS).mapNotNull { ClipsTopic.at(found[i * NgramCore.MOST_TOPICS + it]) }).ifEmpty { listOfNotNull(ClipsTopic.of(clip.text)) }
                // of what the words seem to say only that counts which the channel really is about
                val whole = Corrections.channel(clip.channel, name)
                clip.about(if (whole == null) own else own.filter { it in whole || it.wider in whole }.ifEmpty { whole })
            }
            for (topic in clip.topics) votes.getOrPut(clip.channel) { IntArray(ClipsTopic.entries.size) }[topic.ordinal]++
        }
        for (clip in posts) if (clip.topic == null) {
            val all = votes[clip.channel]
            val sum = all?.sum() ?: 0
            // a channel may be about several things: all that it writes about again and again count
            val often = all?.indices?.filter { all[it] >= 2 && all[it] * 4 >= sum }?.sortedByDescending { all[it] }.orEmpty().take(NgramCore.MOST_TOPICS).mapNotNull(ClipsTopic::at)
            clip.about(often.ifEmpty { about[clip.channel].orEmpty() })
            // with one topic that is most of the channel there is nothing to doubt, otherwise the cover is looked at
            clip.guessed = clip.topic != null && !(often.isNotEmpty() && all!![often[0].ordinal] * 10 >= sum * 6)
        }
        return posts.filterIndexed { i, clip -> found?.get(i * NgramCore.MOST_TOPICS) != ClipsTopic.SPAM || clip.fixed || joined(clip) }
    }

    private fun publicName(channel: Long): String? = controller.getChat(channel)?.let { ChatObject.getPublicUsername(it) }?.ifEmpty { null }

    /** The user has said what the [clip], or everything of its channel, is about. */
    fun corrected(clip: Clip, topics: List<ClipsTopic>, whole: Boolean) {
        if (whole) {
            votes.remove(clip.channel)
            about[clip.channel] = topics
        }
        for (one in clips + pool) if (one === clip || whole && one.channel == clip.channel && !one.fixed) one.fix(topics)
        learned = -1
    }

    /** The length and the shape that the user has asked for. */
    private fun suits(message: MessageObject): Boolean {
        if (message.duration > ClipsConfig.LENGTHS[ClipsConfig.length.coerceIn(0, 3)] || message.duration < ClipsConfig.SHORTEST[ClipsConfig.shortest.coerceIn(0, 3)]) return false
        val size = message.document.attributes.firstOrNull { it.w > 0 && it.h > 0 } ?: return true
        return when (ClipsConfig.shape) {
            1 -> size.h >= size.w
            2 -> size.w > size.h
            else -> true
        }
    }

    /** Not a square note, not a GIF and nothing that asks to be opened first. */
    private fun fits(message: MessageObject): Boolean {
        val chat = controller.getChat(-message.dialogId) ?: return false
        if (!ChatObject.isChannelAndNotMegaGroup(chat) || chat.scam || chat.fake || chat.restricted || message.isSensitive || message.hasMediaSpoilers() || message.messageOwner.media is TLRPC.TL_messageMediaPaidMedia) return false
        if (message.isPhoto) return (ClipsConfig.photos || focus?.watched != null) && !message.photoThumbs.isNullOrEmpty()
        return message.isVideo && !message.isRoundVideo && message.document != null && message.duration >= 1.0 && (focus?.plain == true || suits(message))
    }

    private fun rank(posts: List<Clip>, seed: Long = System.nanoTime(), recent: List<Clip> = if (replacing) emptyList() else clips.takeLast(6)): List<Clip> {
        if (posts.isEmpty()) return posts
        // the user's own channels have an order of their own, see [arranged]
        if (!added) when (ClipsConfig.order) {
            ClipsConfig.BY_TIME -> return posts.sortedByDescending { it.date }
            ClipsConfig.BY_VIEWS -> return posts.sortedByDescending { it.views + 20L * it.forwards + 5L * it.reactions }
        }
        val few = ClipsConfig.tagged == ClipsConfig.TAGS_FEW
        val now = ConnectionsManager.getInstance(account).currentTime
        val loved = ClipsConfig.loved
        val numbers = FloatArray(posts.size * FEATURES)
        posts.forEachIndexed { i, clip ->
            val chat = controller.getChat(clip.channel)
            val text = clip.text?.lowercase()
            var at = i * FEATURES
            numbers[at++] = taste.channel(clip.channel)
            numbers[at++] = taste.text(clip) + taste.topics(clip)
            numbers[at++] = (now - clip.date) / 3600f
            numbers[at++] = clip.views.toFloat()
            numbers[at++] = clip.reactions.toFloat()
            numbers[at++] = (clip.replies?.replies ?: 0).toFloat()
            numbers[at++] = clip.forwards.toFloat()
            // about a quarter of the followers see a post, as a rule
            numbers[at++] = usual[clip.channel] ?: ((chat?.participants_count ?: 0) * .25f)
            numbers[at++] = if (text == null) 0f else loved.count { it in text }.toFloat()
            numbers[at++] = if (chat != null && !ChatObject.isNotInChat(chat)) 1f else 0f
            numbers[at++] = clip.fit?.let { (it - 5) / 5f } ?: 0f
            numbers[at++] = taste.mood(clip)
            numbers[at++] = taste.length(clip)
            numbers[at++] = taste.language(clip)
            numbers[at++] = (listed[clip.channel] ?: .5f).let { before -> Catalogue.rated(publicName(clip.channel))?.over(before) ?: before }
            // how much the user likes the channels that Telegram calls similar to this one
            numbers[at++] = kin[clip.channel]?.maxOf { taste.channel(it) }?.let { (it / 3f).coerceIn(0f, 1f) } ?: 0f
            numbers[at++] = if (few && !joined(clip)) clip.tags.toFloat() else 0f
            numbers[at] = taste.waited(clip.channel)
        }
        val order = NgramCore.rankClips(numbers, posts.map { it.channel }.toLongArray(), (posts + recent).map { it.topic?.ordinal ?: -1 }.toIntArray(), ClipsConfig.weights(), seed, recent.map { it.channel }.toLongArray())
            ?: return posts.sortedByDescending { it.date }
        return List(posts.size) { at -> posts[order[at]].also { it.reason = order[posts.size + at] } }
    }

    /** What would come first with the chosen character out of the posts found so far. Empty when there is nothing to choose from yet. */
    fun preview(count: Int): List<Clip> {
        val topics = ClipsConfig.topics
        val posts = (clips + pool).filter { it.channel !in ClipsConfig.away && (topics.isEmpty() || it.topic == null || isAbout(it, topics)) }.takeLast(120)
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
            if (clips.size > 1) before = clips.takeLast(60)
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
        /** How many numbers clips.rs takes for every clip. */
        const val FEATURES = 18

        /** How long the first screen waits for all the answers, in milliseconds. */
        const val SLOW = 3500L

        /** Posts that wait for their turn. */
        const val MOST = 150

        /** How many times one feed asks for channels like the ones it knows. */
        const val MOST_STEPS = 40

        /** Tenths of the feed. */
        const val MOST_OWN = 5

        /** The user's own channels, posts about something else, and the usual ones. */
        const val OWN = 0
        const val OTHER = 1
        const val ABOUT = 2
    }
}
