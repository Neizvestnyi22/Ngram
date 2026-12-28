/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import org.ngram.guard.Reports
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.BuildConfig
import org.telegram.messenger.ChatObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.MessagesStorage
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.tgnet.TLRPC
import java.io.IOException

/**
 * Every place outside the phone that Ngram works with: whether it is there and as it has to be, and what has to be done when it is
 * not. A channel that the user has already is taken before a new one is made, and nothing is made while Telegram does not answer:
 * otherwise there would soon be two of each.
 */
internal object Setup {
    /** What is [open] everybody reads and it has a public name; the others only the admin sees. */
    enum class What(val title: Int, val about: Int, val icon: Int, val open: Boolean, val group: Boolean = false) {
        PANEL(R.string.NgramSetupPanel, R.string.NgramSetupPanelInfo, R.drawable.msg_channel, false),
        GITHUB(R.string.NgramSetupGithub, R.string.NgramSetupGithubInfo, R.drawable.msg_link2, true),
        CLUB(R.string.NgramClub, R.string.NgramSetupClubInfo, R.drawable.msg_groups, true, true),
        NEWS(R.string.NgramNews, R.string.NgramSetupNewsInfo, R.drawable.msg_channel, true),
        SERVICE(R.string.NgramService, R.string.NgramSetupServiceInfo, R.drawable.msg_log, false),
    }

    enum class Level { GOOD, MISSING, WRONG, UNKNOWN }

    enum class Act(val title: Int) {
        CREATE(R.string.NgramSetupCreate), ATTACH(R.string.NgramSetupAttach), NAME(R.string.NgramSetupName), ALLOW(R.string.NgramSetupAllow)
    }

    class Step(val what: What, val act: Act, val chat: Seen? = null, var name: String = "")

    /** [words] tell what is wrong; [step] is what the button does about it, null when only the user can. */
    class State(val what: What, val level: Level, val words: String? = null, val step: Step? = null, val chat: Seen? = null)

    /** A channel or a group as Telegram describes it at this moment. */
    class Seen(val id: Long, val title: String, val name: String, val group: Boolean, val creator: Boolean, val writes: Boolean, val muted: Boolean = false, val people: Int = 0)

    private fun seen(chat: TLRPC.Chat) = Seen(
        chat.id, chat.title.orEmpty(), ChatObject.getPublicUsername(chat).orEmpty(), ChatObject.isMegagroup(chat), chat.creator,
        chat.creator || chat.admin_rights != null && (ChatObject.isMegagroup(chat) || chat.admin_rights.post_messages),
        chat.default_banned_rights?.run { send_messages || send_plain || send_media || send_photos || send_videos || send_roundvideos || send_voices } == true,
        chat.participants_count,
    )

    /** [kept] is what the app has written down, [now] is what stands at that number, [other] is one that the user has besides. */
    internal fun judge(what: What, kept: Vault.Place?, now: Seen?, other: Seen?, on: Boolean = true): State {
        val instead = if (other != null) Step(what, Act.ATTACH, other) else Step(what, Act.CREATE)
        fun words(id: Int) = getString(id)
        if (kept == null) return State(what, Level.MISSING, if (other == null) words(R.string.NgramSetupNone) else formatString(R.string.NgramSetupFound, title(other)), instead)
        if (now == null) return State(what, Level.WRONG, words(R.string.NgramSetupGone), instead)
        if (now.group != what.group) return State(what, Level.WRONG, words(R.string.NgramSetupKind), instead, now)
        // a new one would leave behind all who are in the old one: that is for the user to decide
        if (!now.writes) return State(what, Level.WRONG, words(R.string.NgramSetupNoRight), chat = now)
        if (what.open && now.name.isEmpty()) return State(what, Level.WRONG, words(R.string.NgramSetupNoName), if (now.creator) Step(what, Act.NAME, now) else null, now)
        if (what.open && now.name != kept.name) return State(what, Level.WRONG, words(R.string.NgramSetupRenamed), Step(what, Act.ATTACH, now), now)
        if (what == What.SERVICE && now.name.isNotEmpty()) return State(what, Level.WRONG, words(R.string.NgramSetupOpen), chat = now)
        if (what == What.CLUB && now.muted) return State(what, Level.WRONG, words(R.string.NgramSetupMuted), if (now.creator) Step(what, Act.ALLOW, now) else null, now)
        if (!on) return State(what, Level.MISSING, words(R.string.NgramSetupOff), Step(what, Act.ATTACH, now), now)
        return State(what, Level.GOOD, chat = now)
    }

    fun title(one: Seen) = "«" + one.title + "»" + if (one.name.isEmpty()) "" else " @" + one.name

    /** In words for the user, before anything is done. */
    fun describe(step: Step): String {
        val kind = getString(if (step.what.group) R.string.NgramSetupOpenGroup else if (step.what.open) R.string.NgramSetupOpenChannel else R.string.NgramSetupClosedChannel)
        return "• " + when (step.act) {
            Act.CREATE -> getString(step.act.title) + ": " + kind + " «" + called(step.what) + "»" + if (step.name.isEmpty()) "" else ", @" + step.name
            Act.NAME -> getString(step.act.title) + ": «" + step.chat!!.title + "» → @" + step.name
            Act.ATTACH, Act.ALLOW -> getString(step.act.title) + ": " + title(step.chat!!)
        }
    }

    private fun called(what: What) = getString(
        when (what) {
            What.PANEL -> R.string.NgramVaultName
            What.CLUB -> R.string.NgramClub
            What.NEWS -> R.string.NgramSetupNewsName
            What.SERVICE, What.GITHUB -> R.string.NgramServiceName
        }
    )

    private fun kept(account: Int, what: What): Vault.Place? = when (what) {
        What.PANEL -> Admin.place
        What.CLUB -> Board.club
        What.NEWS -> Board.newsPlace
        What.SERVICE -> Service.channel(account).takeIf { it != 0L }?.let { Vault.Place("", it) }
        What.GITHUB -> null
    }

    /** Asks Telegram and GitHub about everything. */
    fun look(account: Int, done: (List<State>) -> Unit) {
        if (BuildConfig.NGRAM_DEMO) org.ngram.debug.DemoLooks.places()?.let { return done(it) }
        Vault.queue.postRunnable {
            val github = github()
            val own = attempt { own(account) }
            val taken = What.entries.mapNotNullTo(HashSet()) { kept(account, it)?.id }
            val states = What.entries.map { what ->
                if (what == What.GITHUB) return@map github
                attempt {
                    val kept = kept(account, what)
                    val now = kept?.let { at(account, it) }
                    val first = judge(what, kept, now, null, what != What.SERVICE || Service.on(account))
                    if (first.step?.act != Act.CREATE) first
                    // without the list of what the user has nobody knows whether a new one is needed
                    else judge(what, kept, now, find(account, what, own ?: throw IOException("No list"), taken - listOfNotNull(kept?.id).toSet())?.also { taken.add(it.id) })
                } ?: State(what, Level.UNKNOWN, getString(R.string.NgramSetupUnknown))
            }
            for (state in states) state.step?.let { if (it.what.open && (it.act == Act.CREATE || it.act == Act.NAME)) it.name = attempt { free(account, it.what) }.orEmpty() }
            AndroidUtilities.runOnUIThread { done(states) }
        }
    }

    private fun <T> attempt(action: () -> T): T? = try {
        action()
    } catch (e: Exception) {
        FileLog.e(e)
        null
    }

    private fun github(): State {
        fun state(level: Level, words: Int) = State(What.GITHUB, level, getString(words))
        return try {
            when (Admin.key()) {
                null -> state(Level.MISSING, R.string.NgramSetupGithubNone)
                false -> state(Level.WRONG, R.string.NgramSetupGithubOld)
                true -> if (Admin.behind) state(Level.WRONG, R.string.NgramVaultUnseen) else State(What.GITHUB, Level.GOOD)
            }
        } catch (e: Exception) {
            FileLog.e(e)
            state(Level.UNKNOWN, R.string.NgramSetupUnknown)
        }
    }

    /** Null when it is not there any more; when Telegram has not answered that is not known, and it is an exception. */
    private fun at(account: Int, place: Vault.Place): Seen? {
        fun gone(e: Vault.Refused) = listOf("CHANNEL_", "USERNAME_", "ANOTHER_CHANNEL", "CHAT_").any(e.text::startsWith)
        val input = try {
            Vault.channel(account, place)
        } catch (e: Vault.Refused) {
            if (!gone(e)) throw e
            // the public name is gone, but the channel itself may be there
            val chat = MessagesController.getInstance(account).getChat(place.id) ?: MessagesStorage.getInstance(account).getChatSync(place.id) ?: return null
            TLRPC.TL_inputChannel().apply { channel_id = chat.id; access_hash = chat.access_hash }
        }
        val found = try {
            Vault.ask(account, TLRPC.TL_channels_getChannels().apply { id.add(input) }) as TLRPC.messages_Chats
        } catch (e: Vault.Refused) {
            if (gone(e)) return null else throw e
        }
        val chat = found.chats.firstOrNull { it.id == place.id } ?: return null
        if (chat is TLRPC.TL_channelForbidden || ChatObject.isNotInChat(chat) && !chat.creator) return null
        return seen(chat)
    }

    /** The user's own channels and groups with the word Ngram in the title or in the public name. */
    private fun own(account: Int): List<TLRPC.Chat> {
        val controller = MessagesController.getInstance(account)
        val found = Vault.ask(account, TLRPC.TL_contacts_search().apply { q = "Ngram"; limit = 50 }) as TLRPC.TL_contacts_found
        val named = Vault.ask(account, TLRPC.TL_channels_getAdminedPublicChannels()) as TLRPC.messages_Chats
        val all = (named.chats + found.chats + controller.chats.values).filter {
            ChatObject.isChannel(it) && it.creator && !it.left && !it.min && ("ngram" in it.title.orEmpty().lowercase() || "ngram" in ChatObject.getPublicUsername(it).orEmpty().lowercase())
        }.distinctBy { it.id }.sortedBy { it.id }
        if (all.isNotEmpty()) MessagesStorage.getInstance(account).putUsersAndChats(ArrayList(), ArrayList(all), true, true)
        AndroidUtilities.runOnUIThread { controller.putChats(ArrayList(all), false) }
        return all
    }

    /** One of the user's own that is meant for this: a closed one is known by what is written in it. */
    private fun find(account: Int, what: What, own: List<TLRPC.Chat>, taken: Set<Long>): Seen? {
        val fit = own.filter { it.id !in taken && ChatObject.isMegagroup(it) == what.group && ChatObject.getPublicUsername(it).isNullOrEmpty() != what.open }.map(::seen)
        fun place(one: Seen) = Vault.Place(one.name, one.id)
        return when (what) {
            What.PANEL -> fit.sortedByDescending { it.id == BuildConfig.NGRAM_ADMIN_CHANNEL }.firstOrNull { Vault.read(account, place(it)) != null }
            What.SERVICE -> fit.firstOrNull { said(account, place(it), "#" + Service.Kind.VERSIONS.tag) }
            // the board in an open channel is not news
            What.NEWS -> fit.sortedByDescending { it.people }.firstOrNull { Vault.read(account, place(it)) == null }
            What.CLUB -> fit.maxByOrNull { it.people }
            What.GITHUB -> null
        }
    }

    private fun said(account: Int, place: Vault.Place, words: String): Boolean {
        val found = Vault.ask(account, TLRPC.TL_messages_search().apply {
            peer = Vault.peer(account, place)
            q = words
            filter = TLRPC.TL_inputMessagesFilterEmpty()
            limit = 5
        }) as? TLRPC.messages_Messages
        return found?.messages?.any { words in it.message.orEmpty() } == true
    }

    /** The service channel that this person has already; 0 when there is none, null when it is not known. */
    fun service(account: Int, done: (Long?) -> Unit) = Vault.queue.postRunnable {
        val id = attempt { find(account, What.SERVICE, own(account), setOfNotNull(Admin.place?.id))?.id ?: 0L }
        AndroidUtilities.runOnUIThread { done(id) }
    }

    /** A public name that nobody has. */
    private fun free(account: Int, what: What): String {
        val names = if (what == What.CLUB) listOf("ngram_community", "ngram_people", "ngram_club") else listOf("ngram_news", "ngram_app_news", "ngram_android")
        for (one in names + List(5) { names[0] + "_" + (100 + Utilities.random.nextInt(900)) }) try {
            if (Vault.ask(account, TLRPC.TL_channels_checkUsername().apply { channel = TLRPC.TL_inputChannelEmpty(); username = one }) is TLRPC.TL_boolTrue) return one
        } catch (e: Vault.Refused) {
            if ("USERNAME" !in e.text) throw e
        }
        throw IOException("No name")
    }

    /** One after another, the panel first: the others are written down in it. [done] gets what has failed, and why. */
    fun make(account: Int, steps: List<Step>, done: (List<Pair<Step, String>>) -> Unit) {
        val failed = ArrayList<Pair<Step, String>>()
        fun next(i: Int) {
            val step = steps.getOrNull(i)
            if (step == null) {
                if (Admin.behind && Admin.signedIn) Admin.publishAgain { done(failed) } else done(failed)
                return
            }
            act(account, step) { why ->
                if (why != null) failed.add(step to why)
                // without the panel there is nowhere to write the others down
                if (why != null && step.what == What.PANEL && !Admin.ready) done(failed) else next(i + 1)
            }
        }
        next(0)
    }

    private fun act(account: Int, step: Step, done: (String?) -> Unit) {
        fun told(result: Admin.Result, why: String? = null) = done(
            if (result == Admin.Result.DONE || result == Admin.Result.HALF) null else why?.let(::plain) ?: getString(
                when (result) {
                    Admin.Result.NO_RIGHT -> R.string.NgramAdminNoRight
                    Admin.Result.NO_NETWORK -> R.string.NgramSyncNoNetwork
                    else -> R.string.NgramSyncFailed
                }
            )
        )
        val chat = step.chat
        fun attach(name: String) = Admin.setPlace(if (step.what == What.CLUB) "club" else "news", Vault.Place(name, chat!!.id)) {
            if (step.what == What.CLUB && it == Admin.Result.DONE && !Reports.reads) Reports.begin {}
            told(it)
        }
        if (step.what.open && step.name.isEmpty() && (step.act == Act.CREATE || step.act == Act.NAME)) return done(getString(R.string.NgramSetupNoFree))
        when (step.act) {
            Act.CREATE -> when (step.what) {
                What.PANEL -> Admin.createChannel(account, null, ::told)
                What.CLUB, What.NEWS -> Admin.createClub(account, step.name, step.what == What.CLUB, ::told)
                What.SERVICE -> Service.start(account) { done(if (it) null else getString(R.string.NgramSyncFailed)) }
                What.GITHUB -> done(null)
            }
            Act.ATTACH -> when (step.what) {
                What.PANEL -> MessagesController.getInstance(account).getChat(chat!!.id)?.let { Admin.connect(account, it, ::told) } ?: done(getString(R.string.NgramSyncFailed))
                What.CLUB, What.NEWS -> attach(chat!!.name)
                What.SERVICE -> {
                    Service.take(account, chat!!.id)
                    done(null)
                }
                What.GITHUB -> done(null)
            }
            Act.NAME, Act.ALLOW -> Vault.queue.postRunnable {
                val why = try {
                    val place = Vault.Place(chat!!.name, chat.id)
                    if (step.act == Act.NAME) Vault.ask(account, TLRPC.TL_channels_updateUsername().apply { channel = Vault.channel(account, place); username = step.name })
                    else allow(account, place)
                    null
                } catch (e: Vault.Refused) {
                    plain(e.text)
                } catch (e: Exception) {
                    FileLog.e(e)
                    getString(R.string.NgramSyncNoNetwork)
                }
                AndroidUtilities.runOnUIThread { if (why == null && step.act == Act.NAME) attach(step.name) else done(why) }
            }
        }
    }

    /** Words, photos, videos and voices for everybody in the group; the other rights stay as they are. */
    private fun allow(account: Int, place: Vault.Place) {
        val chat = (Vault.ask(account, TLRPC.TL_channels_getChannels().apply { id.add(Vault.channel(account, place)) }) as TLRPC.messages_Chats).chats.first { it.id == place.id }
        val rights = chat.default_banned_rights ?: return
        rights.send_messages = false
        rights.send_plain = false
        rights.send_media = false
        rights.send_photos = false
        rights.send_videos = false
        rights.send_roundvideos = false
        rights.send_voices = false
        val done = Vault.ask(account, TLRPC.TL_messages_editChatDefaultBannedRights().apply { peer = Vault.peer(account, place); banned_rights = rights })
        if (done is TLRPC.Updates) Vault.apply(account, done)
    }

    internal fun plain(why: String): String = when {
        why.startsWith("FLOOD_WAIT") -> formatString(R.string.NgramSetupWait, ((why.substringAfterLast('_').toIntOrNull() ?: 60) + 59) / 60)
        "PUBLIC_TOO_MUCH" in why -> getString(R.string.NgramSetupManyNames)
        why == "CHANNELS_TOO_MUCH" -> getString(R.string.NgramSetupManyChannels)
        "USERNAME" in why -> getString(R.string.NgramVaultTaken)
        else -> why
    }
}
