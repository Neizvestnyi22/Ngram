/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.ngram.core.Sealed
import org.ngram.features.Feature
import org.ngram.guard.Guard
import org.ngram.guard.Reports
import org.ngram.look.Club
import org.ngram.look.Perk
import org.ngram.sync.Hub
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.DialogObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessagesController
import org.telegram.messenger.BuildConfig
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.TLRPC
import org.telegram.messenger.ChatObject
import org.ngram.admin.Board.objects
import java.io.File

/**
 * Changes the board that every copy of Ngram reads. There is no password in the app: the channel in Telegram belongs to
 * the account of the admin, and the files in the repository are changed with a token of their own. So it is Telegram and
 * GitHub that decide who may write; hiding the screens from everybody else only keeps the debug menu short.
 */
object Admin {
    const val REPO = "Neizvestnyi22/Ngram"
    const val BRANCH = "catalogue"
    const val CHANNELS = "catalogue.json"
    const val HISTORY = "https://github.com/$REPO/commits/$BRANCH"

    /** HALF: it is kept in the private channel, but the others cannot see it yet. */
    enum class Result { DONE, HALF, NO_RIGHT, NO_NETWORK, FAILED }

    /** What was done, for the journal; [english] goes to the history on GitHub. */
    enum class Act(val title: Int, val english: String) {
        BADGE(R.string.NgramAdminBadgeGiven, "Give a badge"),
        PERSON(R.string.NgramGiveAct, "Give functions or medals"),
        PERSON_TAKE(R.string.NgramGiveActTake, "Take functions or medals back"),
        ONLY(R.string.NgramGiveOnly, "Change who may use functions"),
        CLUB(R.string.NgramClub, "Change the group or the channel for everybody"),
        BADGE_TAKE(R.string.NgramAdminBadgeTake, "Take a badge back"),
        KIND(R.string.NgramAdminKind, "Change a kind of badge"),
        KIND_DELETE(R.string.NgramAdminKindDelete, "Delete a kind of badge"),
        NOTICE(R.string.NgramAdminNotice, "Publish a notice"),
        NOTICE_DELETE(R.string.NgramAdminNoticeDelete, "Withdraw a notice"),
        OFF(R.string.NgramAdminOff, "Switch functions off or on"),
        UPDATE(R.string.NgramAdminUpdate, "Ask to update"),
        MARK(R.string.NgramGuardActMark, "Warn about somebody"),
        MARK_TAKE(R.string.NgramGuardActTake, "Take a warning back"),
        SEAL(R.string.NgramGuardActSeal, "Take reports"),
        LINKS(R.string.NgramAdminLinks, "Change links"),
        HELPERS(R.string.NgramAdminHelpers, "Change helpers"),
        CLEAN(R.string.NgramAdminClean, "Remove what has expired"),
        PASTE(R.string.NgramAdminPaste, "Replace everything"),
        UNDO(R.string.NgramAdminUndo, "Undo"),
        CHANNEL_ADD(R.string.NgramAdminChannelAdd, "Add a channel"),
        CHANNEL_REMOVE(R.string.NgramAdminChannelRemoved, "Remove a channel"),
    }

    /** Whether the panel is shown to this account. */
    @JvmStatic
    fun mine(account: Int): Boolean =
        BuildConfig.NGRAM_OWNER != 0L && UserConfig.getInstance(account).clientUserId == BuildConfig.NGRAM_OWNER ||
            Board.isHelper(UserConfig.getInstance(account).clientUserId) || org.ngram.debug.Demo.on()

    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_admin", Context.MODE_PRIVATE) }

    val signedIn get() = store.contains("token")
    val name get() = store.getString("name", null).orEmpty()

    private fun token() = store.getString("token", null)?.let { Sealed.open(it) }

    fun signIn(token: String, done: (Result) -> Unit) = work(done) {
        val repository = JSONObject(Hub.send(Hub.api("/repos/$REPO", token).build()))
        if (repository.optJSONObject("permissions")?.optBoolean("push") != true) return@work Result.NO_RIGHT
        // the answer above is about the person; whether this token may write shows a piece of data that no file refers to
        Hub.send(Hub.api("/repos/$REPO/git/blobs", token).post(Hub.json(JSONObject().put("content", "ngram"))).build())
        store.edit().putString("name", Hub.name(token)).putString("token", Sealed.lock(token)).apply()
        Result.DONE
    }

    /** Whether the key of GitHub still opens the repository; null when there is none. Not on the screen's own thread. */
    internal fun key(): Boolean? {
        val token = token() ?: return null
        return try {
            JSONObject(Hub.send(Hub.api("/repos/$REPO", token).build())).optJSONObject("permissions")?.optBoolean("push") == true
        } catch (e: Hub.Refused) {
            // 403 may be only too many questions
            if (e.code == 401 || e.code == 404) false else throw e
        }
    }

    // the channel

    /** The channel in which the board is kept; without one it is the file on GitHub. */
    internal val place: Vault.Place? get() = Board.place
    val inChannel get() = place != null
    val ready get() = inChannel || signedIn

    /** A public channel when there is a [name], otherwise a private one. */
    fun createChannel(account: Int, name: String?, done: (Result, String?) -> Unit) {
        var why: String? = null
        work({ done(it, why) }) {
            try {
                val before = Board.text()
                val place = Vault.create(account, name, getString(R.string.NgramVaultName), getString(R.string.NgramVaultAbout))
                own(account, place)
                // what has been there before moves into it
                if (before != null) {
                    val all = JSONObject(before).also { it.remove("channel") }
                    Vault.write(account, place, all)
                    Board.changed(all.toString(), true)
                }
                say(account, place, Words(getString(R.string.NgramVaultReady)).line(getString(if (place.open) R.string.NgramVaultInfo else R.string.NgramVaultInfoPrivate)))
                Result.DONE
            } catch (e: Vault.Refused) {
                why = e.text
                Result.FAILED
            }
        }
    }

    /** A channel that is there already, for example on another phone. */
    fun connect(account: Int, chat: TLRPC.Chat, done: (Result) -> Unit) = work(done) {
        if (!chat.creator && chat.admin_rights?.post_messages != true) return@work Result.NO_RIGHT
        val place = Vault.Place(ChatObject.getPublicUsername(chat).orEmpty(), chat.id)
        val text = Vault.read(account, place)
        own(account, place)
        if (text != null) {
            Board.changed(text, true)
            JSONObject(text).optJSONObject("memo")?.let { list -> for (id in list.keys()) id.toLongOrNull()?.let { remark(listOf(it), list.optString(id)) } }
        }
        Result.DONE
    }

    private fun own(account: Int, place: Vault.Place) {
        Board.own = place.toString()
        store.edit().putInt("account", account).apply()
    }

    fun disconnect() {
        Board.own = null
    }

    private fun say(account: Int, place: Vault.Place, words: Words) {
        try {
            Vault.post(account, place, words.signed("\uD83D\uDCD3", "ngram_admin").cut(3500))
        } catch (e: Exception) {
            // the change itself is done
            FileLog.e(e)
        }
    }

    private fun account() = store.getInt("account", UserConfig.selectedAccount).takeIf { UserConfig.getInstance(it).isClientActivated } ?: UserConfig.selectedAccount

    fun signOut() = store.edit().clear().apply()

    /** The file as it is now, not as it was an hour ago. */
    private fun read(file: String, token: String): Pair<JSONObject, String?> {
        val answer = try {
            JSONObject(Hub.send(Hub.api("/repos/$REPO/contents/$file?ref=$BRANCH", token).build()))
        } catch (e: Hub.Refused) {
            if (e.code == 404) return JSONObject() to null
            throw e
        }
        val content = answer.optString("content")
        // GitHub leaves the content of a long file out: writing then would lose all of it
        if (content.isBlank() && answer.optInt("size") > 0) throw IllegalStateException("The file is too long")
        return JSONObject(String(Base64.decode(content, Base64.DEFAULT)).ifBlank { "{}" }) to answer.getString("sha")
    }

    fun load(file: String, done: (JSONObject?) -> Unit) {
        Vault.queue.postRunnable {
            val channel = file == Board.FILE && inChannel
            val all = try {
                if (channel) JSONObject(Vault.read(account(), place!!) ?: "{}") else token()?.let { read(file, it).first }
            } catch (e: Exception) {
                FileLog.e(e)
                null
            }
            if (file == Board.FILE && all != null) Board.changed(all.toString(), channel)
            AndroidUtilities.runOnUIThread { done(all) }
        }
    }

    /** Changes the board: in the channel, and in the file that everybody reads when the channel is private. */
    private fun change(act: Act, what: String, done: (Result) -> Unit, edit: (JSONObject) -> Unit) = work(done) {
        val place = place
        if (place == null) {
            val token = token() ?: return@work Result.NO_RIGHT
            val before = Board.text()
            val text = commit(Board.FILE, act.english, token, edit)
            Board.changed(text, false)
            remember(act, what, before)
            return@work Result.DONE
        }
        val account = account()
        val before = Vault.read(account, place)
        val all = JSONObject(before ?: "{}")
        edit(all)
        if (!place.open) all.put("memo", JSONObject(memos.all.mapValues { it.value.toString() }))
        Vault.write(account, place, all)
        Board.changed(all.toString(), true)
        remember(act, what, before)
        if (place.open) {
            say(account, place, Words(getString(act.title)).line(what))
            return@work Result.DONE
        }
        val seen = mirror(all, act)
        say(account, place, Words(getString(act.title)).line(what).line(getString(if (seen == Result.DONE) R.string.NgramVaultSeen else R.string.NgramVaultUnseen)))
        if (seen == Result.DONE) Result.DONE else Result.HALF
    }

    /** What is meant for everybody goes to GitHub; the remarks stay in the private channel. */
    private fun mirror(all: JSONObject, act: Act): Result = try {
        val token = token()
        if (token == null) Result.NO_RIGHT else {
            val open = JSONObject(all.toString()).also { it.remove("memo") }
            val text = commit(Board.FILE, act.english, token) { file ->
                file.keys().asSequence().toList().forEach(file::remove)
                for (key in open.keys()) file.put(key, open.get(key))
            }
            Board.changed(text, false)
            store.edit().putBoolean("behind", false).apply()
            Result.DONE
        }
    } catch (e: Exception) {
        FileLog.e(e)
        Result.FAILED
    }.also { if (it != Result.DONE) store.edit().putBoolean("behind", true).apply() }

    /** The last change is in the channel only. */
    val behind get() = place?.open == false && store.getBoolean("behind", false)

    fun publishAgain(done: (Result) -> Unit) = work(done) {
        mirror(JSONObject(Vault.read(account(), place ?: return@work Result.FAILED) ?: "{}"), Act.PASTE).let { if (it == Result.NO_RIGHT) Result.HALF else it }
    }

    /** Reads the file, changes it and writes it back; when somebody was quicker, begins again. */
    private fun commit(file: String, about: String, token: String, edit: (JSONObject) -> Unit): String {
        var tries = 0
        while (true) {
            val (all, sha) = read(file, token)
            edit(all)
            val text = all.toString(2).replace("\\/", "/") + "\n"
            val body = JSONObject().put("message", about).put("branch", BRANCH).put("content", Base64.encodeToString(text.toByteArray(), Base64.NO_WRAP))
            if (sha != null) body.put("sha", sha)
            try {
                Hub.send(Hub.api("/repos/$REPO/contents/$file", token).put(Hub.json(body)).build())
                return text
            } catch (e: Hub.Refused) {
                if (e.code != 409 || ++tries >= 3) throw e
            }
        }
    }

    // the journal: kept on this phone, so that any change can be taken back

    class Entry(val at: Long, val act: Act, val what: String, val before: String?)

    private val diary by lazy { File(ApplicationLoader.applicationContext.filesDir, "ngram_admin_journal.json") }

    fun journal(): List<Entry> = try {
        if (!diary.exists()) emptyList() else JSONArray(diary.readText()).objects().mapNotNull { one ->
            Act.entries.find { it.name == one.optString("act") }?.let { Entry(one.optLong("at"), it, one.optString("what"), one.optString("before").ifEmpty { null }) }
        }
    } catch (e: Exception) {
        FileLog.e(e)
        emptyList()
    }

    private fun remember(act: Act, what: String, before: String?) {
        val list = JSONArray()
        (listOf(Entry(System.currentTimeMillis() / 1000, act, what, before)) + journal()).take(40).forEach {
            list.put(JSONObject().put("at", it.at).put("act", it.act.name).put("what", it.what).put("before", it.before.orEmpty()))
        }
        diary.writeText(list.toString())
    }

    /** Everything becomes as it was before the [entry]. */
    fun undo(entry: Entry, done: (Result) -> Unit) = replace(Act.UNDO, getString(entry.act.title) + ". " + entry.what, entry.before ?: "{}", done)

    fun paste(text: String, done: (Result) -> Unit) = replace(Act.PASTE, "", text, done)

    private fun replace(act: Act, what: String, text: String, done: (Result) -> Unit) = change(act, what, done) { all ->
        val new = JSONObject(text)
        // with an old key nobody could read the reports that are sent from now on
        val seals = all.optJSONArray("seals")
        all.keys().asSequence().toList().forEach(all::remove)
        for (key in new.keys()) all.put(key, new.get(key))
        if (seals != null) all.put("seals", seals)
    }

    // remarks for the admin alone: why a badge was given

    private val memos by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_admin_memo", Context.MODE_PRIVATE) }

    fun memo(dialog: Long): String = memos.getString(dialog.toString(), null).orEmpty()

    private fun remark(dialogs: Collection<Long>, words: String) = memos.edit().apply {
        for (dialog in dialogs) if (words.isBlank()) remove(dialog.toString()) else putString(dialog.toString(), words.trim())
    }.apply()

    // what is changed

    private fun write(badge: Board.Badge) = JSONObject().put("emoji", badge.emoji.toString()).apply {
        for ((key, text) in listOf("text" to badge.text, "about" to badge.about, "link" to badge.link, "kind" to badge.kind)) if (!text.isNullOrBlank()) put(key, text.trim())
        if (badge.until > 0) put("until", badge.until)
    }

    fun giveBadge(dialogs: Collection<Long>, badge: Board.Badge, memo: String, what: String, done: (Result) -> Unit) {
        // a remark about each of several people is not lost because they get something together
        if (memo.isNotBlank() || dialogs.size == 1) remark(dialogs, memo)
        change(Act.BADGE, listOf(what, memo).filter(String::isNotBlank).joinToString("\n"), done) { all ->
            for (dialog in dialogs) badges(all, dialog) { old ->
                val one = write(badge)
                if (old.any { sort(it) == sort(one) }) old.map { if (sort(it) == sort(one)) one else it } else (old + one).takeLast(Board.MOST_BADGES)
            }
        }
    }

    /** The [badge], or all of them. */
    fun takeBadge(dialog: Long, badge: Board.Badge?, what: String, done: (Result) -> Unit) {
        if (badge == null) remark(listOf(dialog), "")
        change(Act.BADGE_TAKE, what, done) { all -> badges(all, dialog) { old -> if (badge == null) emptyList() else old.filter { sort(it) != badge.sort } } }
    }

    /** The first one is what versions before 4.3 show, and what stands on small pictures. */
    fun badgeFirst(dialog: Long, badge: Board.Badge, what: String, done: (Result) -> Unit) =
        change(Act.BADGE, what, done) { all -> badges(all, dialog) { old -> old.sortedBy { sort(it) != badge.sort } } }

    /** Every badge that ends within a week gets [days] more. */
    fun longer(days: Int, done: (Result) -> Unit) = change(Act.BADGE, getString(R.string.NgramAdminLonger), done) { all ->
        val now = System.currentTimeMillis() / 1000
        for (id in all.child("badges").keys().asSequence().toList()) badges(all, id.toLongOrNull() ?: continue) { list ->
            list.onEach { if (it.optLong("until") in now..now + 7 * 86_400L) it.put("until", it.optLong("until") + days * 86_400L) }
        }
    }

    private fun sort(badge: JSONObject) = badge.optString("kind").ifEmpty { badge.optString("emoji") }

    /** The first badge is written as before, the others inside it, so that older versions still show one. */
    private fun badges(all: JSONObject, dialog: Long, edit: (List<JSONObject>) -> List<JSONObject>) {
        val badges = all.child("badges")
        val first = badges.optJSONObject(dialog.toString())
        val old = listOfNotNull(first) + first?.optJSONArray("more").objects()
        first?.remove("more")
        val new = edit(old)
        if (new.isEmpty()) badges.remove(dialog.toString()) else {
            if (new.size > 1) new[0].put("more", JSONArray(new.drop(1)))
            badges.put(dialog.toString(), new[0])
        }
    }

    // functions and medals

    /** Changes what is given to one or to several. */
    fun give(dialogs: Collection<Long>, act: Act, what: String, done: (Result) -> Unit, edit: (JSONObject) -> Unit) = change(act, what, done) { all ->
        val people = all.child("people")
        for (dialog in dialogs) {
            val one = people.optJSONObject(dialog.toString()) ?: JSONObject()
            edit(one)
            if (one.optJSONObject("open")?.length() == 0) one.remove("open")
            if (one.optJSONArray("medals")?.length() == 0) one.remove("medals")
            if (one.length() == 0) people.remove(dialog.toString()) else people.put(dialog.toString(), one)
        }
    }

    fun open(one: JSONObject, feature: Feature, until: Long?) = one.child("open").let { if (until == null) it.remove(feature.name) else it.put(feature.name, until) }

    /** Nothing that was given stays. */
    fun takeAll(dialog: Long, what: String, done: (Result) -> Unit) {
        remark(listOf(dialog), "")
        change(Act.PERSON_TAKE, what, done) { all ->
            all.child("badges").remove(dialog.toString())
            all.child("people").remove(dialog.toString())
        }
    }

    /** What everybody is told about them; null takes it back. Nobody can be warned about Telegram itself or the author. */
    fun mark(dialogs: Collection<Long>, mark: Guard.Mark?, what: String, done: (Result) -> Unit) = change(if (mark == null) Act.MARK_TAKE else Act.MARK, what, done) { all ->
        val marks = all.child("marks")
        for (dialog in dialogs) if (mark == null) marks.remove(dialog.toString()) else if (!Guard.isSafe(dialog)) marks.put(dialog.toString(), mark.write())
    }

    /** The open half of the key of this phone, the newest first. */
    internal fun addSeal(seal: String, done: (Result) -> Unit) = change(Act.SEAL, "", done) { all ->
        all.put("seals", JSONArray((listOf(seal) + strings(all, "seals")).distinct().take(Board.MOST_SEALS)))
    }

    /** Functions of the app that only those have to whom they are given. */
    fun setOnly(only: Collection<Feature>, done: (Result) -> Unit) = change(Act.ONLY, only.joinToString { getString(it.title) }, done) { it.put("only", JSONArray(only.map(Feature::name))) }

    /** Things in one's look that everybody may choose. All others are given by hand. */
    fun setFree(free: Collection<Perk>, done: (Result) -> Unit) = change(Act.ONLY, free.joinToString { getString(it.title) }, done) {
        it.put("free", JSONArray(free.map(Perk::key)))
    }

    /** Whether [user] may show how a channel or a bot looks. */
    fun trust(dialog: Long, user: Long, name: String, done: (Result) -> Unit) = change(Act.PERSON, getString(R.string.NgramTrust) + ": " + name, done) {
        val all = it.optJSONObject("trust") ?: JSONObject()
        if (user == 0L) all.remove(dialog.toString()) else all.put(dialog.toString(), user)
        it.put("trust", all)
    }

    /** The wall of everybody: [made] gets what stands there now. */
    internal fun common(perk: Perk, done: (Result) -> Unit, made: (String?) -> String?) = change(Act.CLUB, getString(R.string.NgramCommon) + ": " + getString(perk.title), done) {
        val all = it.optJSONObject("common") ?: JSONObject()
        val value = made(all.optString(perk.key).ifEmpty { null })
        if (value.isNullOrEmpty()) all.remove(perk.key) else all.put(perk.key, value)
        it.put("common", all)
    }

    /** [key] is club or news. */
    internal fun setPlace(key: String, place: Vault.Place?, done: (Result) -> Unit) = change(Act.CLUB, place?.name.orEmpty(), done) { if (place == null) it.remove(key) else it.put(key, place.toString()) }

    /** A public group in which people show their look and write to each other, or else the public channel with news. */
    fun createClub(account: Int, name: String, club: Boolean = true, done: (Result, String?) -> Unit) {
        var why: String? = null
        work({ if (it != Result.DONE) done(it, why) }) {
            try {
                val place = if (club) Vault.create(account, name, getString(R.string.NgramClub), getString(R.string.NgramClubAbout), true)
                else Vault.create(account, name, getString(R.string.NgramSetupNewsName), getString(R.string.NgramSetupNewsInfo))
                AndroidUtilities.runOnUIThread {
                    setPlace(if (club) "club" else "news", place) {
                        // from now on people can send locked letters, and this phone is the one that opens them
                        if (club && it == Result.DONE && !Reports.reads) Reports.begin {}
                        done(it, null)
                    }
                }
                Result.DONE
            } catch (e: Vault.Refused) {
                why = e.text
                Result.FAILED
            }
        }
    }

    fun saveKind(key: String, badge: Board.Badge, done: (Result) -> Unit) = change(Act.KIND, badge.text.orEmpty(), done) { it.child("kinds").put(key, write(badge)) }

    /** Those who have such a badge keep it, only without the kind. */
    fun deleteKind(key: String, kind: Board.Badge, done: (Result) -> Unit) = change(Act.KIND_DELETE, kind.text.orEmpty(), done) { all ->
        val badges = all.child("badges")
        for (one in badges.keys().asSequence().toList().mapNotNull(badges::optJSONObject).flatMap { listOf(it) + it.optJSONArray("more").objects() }) {
            if (one.optString("kind") != key) continue
            one.remove("kind")
            val whole = write(kind)
            for (name in whole.keys()) if (name != "until" && (name == "emoji" || !one.has(name))) one.put(name, whole.get(name))
        }
        all.child("kinds").remove(key)
    }

    /** With the number of an old notice it changes that one, and those who have seen it do not see it again. */
    fun publish(notice: Board.Notice, done: (Result) -> Unit) = change(Act.NOTICE, listOf(notice.title, notice.text).filter(String::isNotBlank).joinToString("\n"), done) { all ->
        val old = all.optJSONArray("notices").objects()
        // a clock that is behind must not hide the new notice behind the last one
        val at = if (notice.id.isNotEmpty()) notice.at else maxOf(System.currentTimeMillis() / 1000, (old.maxOfOrNull { it.optLong("at") } ?: 0) + 1)
        val one = JSONObject().put("id", notice.id.ifEmpty { at.toString() }).put("at", at).put("title", notice.title).put("text", notice.text).put("loud", notice.loud)
        for ((key, text) in listOf("url" to notice.url, "button" to notice.button, "min" to notice.min, "max" to notice.max)) if (!text.isNullOrBlank()) one.put(key, text)
        if (notice.from > 0) one.put("from", notice.from)
        if (notice.until > 0) one.put("until", notice.until)
        if (notice.share < 100) one.put("share", notice.share)
        if (notice.languages.isNotEmpty()) one.put("languages", JSONArray(notice.languages.sorted()))
        all.put("notices", JSONArray((old.filter { it.optString("id") != notice.id } + one).sortedByDescending { it.optLong("at") }.take(Board.MOST_NOTICES)))
    }

    fun withdraw(notice: Board.Notice, done: (Result) -> Unit) = change(Act.NOTICE_DELETE, notice.title.ifBlank { notice.text }, done) { all ->
        all.put("notices", JSONArray(all.optJSONArray("notices").objects().filter { it.optString("id") != notice.id }))
    }

    fun switchOff(off: Collection<Board.Off>, done: (Result) -> Unit) =
        change(Act.OFF, off.joinToString("\n") { one -> listOfNotNull(Feature.entries.find { it.name == one.feature }?.let { getString(it.title) }, one.why?.takeIf(String::isNotBlank)).joinToString(": ") }, done) { all ->
            all.put("off", JSONArray(off.sortedBy { it.feature }.map { one ->
                JSONObject().put("name", one.feature).apply {
                    if (!one.why.isNullOrBlank()) put("why", one.why)
                    if (!one.until.isNullOrBlank()) put("until", one.until)
                    if (one.till > 0) put("till", one.till)
                }
            }))
        }

    /** Null takes the request back. */
    fun askToUpdate(update: Board.Update?, done: (Result) -> Unit) = change(Act.UPDATE, listOfNotNull(update?.version, update?.text).joinToString("\n"), done) { all ->
        if (update == null) all.remove("update") else all.put("update", JSONObject().put("version", update.version).put("text", update.text.orEmpty()))
    }

    fun setLinks(links: List<Board.Link>, done: (Result) -> Unit) = change(Act.LINKS, links.joinToString("\n") { it.title + " " + it.url }, done) { all ->
        all.put("links", JSONArray(links.map { JSONObject().put("title", it.title).put("url", it.url).apply { if (!it.about.isNullOrBlank()) put("about", it.about) } }))
    }

    fun setHelpers(helpers: Set<Long>, what: String, done: (Result) -> Unit) = change(Act.HELPERS, what, done) { all -> all.put("helpers", JSONArray(helpers.map { it.toString() })) }

    fun clean(done: (Result) -> Unit) = change(Act.CLEAN, "", done) { all ->
        val now = System.currentTimeMillis() / 1000
        for (id in all.child("badges").keys().asSequence().toList()) badges(all, id.toLongOrNull() ?: continue) { list -> list.filter { it.optLong("until") !in 1..now } }
        val people = all.child("people")
        for (id in people.keys().asSequence().toList()) {
            val one = people.optJSONObject(id) ?: continue
            for (key in one.keys().asSequence().toList()) if ((one.optJSONObject(key)?.optLong("until") ?: 0) in 1..now) one.remove(key)
            one.optJSONObject("open")?.let { open -> open.keys().asSequence().toList().forEach { if (open.optLong(it) in 1..now) open.remove(it) } }
            one.optJSONArray("medals")?.let { list -> one.put("medals", JSONArray(list.objects().filter { it.optLong("until") !in 1..now })) }
        }
        all.put("notices", JSONArray(all.optJSONArray("notices").objects().filter { it.optLong("until") !in 1..now }))
        val marks = all.child("marks")
        for (id in marks.keys().asSequence().toList()) if ((marks.optJSONObject(id)?.optLong("until") ?: 0) in 1..now) marks.remove(id)
    }

    /** The channels of the feed are only on GitHub. */
    private fun channels(act: Act, name: String, done: (Result) -> Unit, edit: (JSONObject) -> Unit) = work(done) {
        val token = token() ?: return@work Result.NO_RIGHT
        commit(CHANNELS, act.english + " @" + name, token, edit)
        place?.let { say(account(), it, Words(getString(act.title)).line("@$name")) }
        Result.DONE
    }

    /** What somebody without the panel gets now: the file, or the public channel. */
    fun look(done: (Board.Content?) -> Unit) {
        Vault.queue.postRunnable {
            val found = try {
                val place = place
                if (place?.open == true) Vault.read(account(), place)?.let(Board::parse) else Board.outside()
            } catch (e: Exception) {
                FileLog.e(e)
                null
            }
            AndroidUtilities.runOnUIThread { done(found) }
        }
    }

    fun addChannel(name: String, topics: List<String>, language: String?, done: (Result) -> Unit) = channels(Act.CHANNEL_ADD, name, done) { all ->
        val old = all.optJSONArray("channels") ?: JSONArray()
        val rest = (0 until old.length()).map { old.getJSONObject(it) }.filter { !it.optString("name").equals(name, true) }
        all.put("channels", JSONArray(rest + JSONObject().put("name", name).put("topics", JSONArray(topics)).put("languages", JSONArray(listOfNotNull(language)))))
        all.put("blocked", JSONArray(strings(all, "blocked").filter { !it.equals(name, true) }))
    }

    private fun strings(all: JSONObject, name: String) = all.optJSONArray(name).let { list -> if (list == null) emptyList() else (0 until list.length()).map { list.optString(it) } }

    /** It does not come back even when people recommend it. */
    fun removeChannel(name: String, done: (Result) -> Unit) = channels(Act.CHANNEL_REMOVE, name, done) { all ->
        val old = all.optJSONArray("channels") ?: JSONArray()
        all.put("channels", JSONArray((0 until old.length()).map { old.getJSONObject(it) }.filter { !it.optString("name").equals(name, true) }))
        all.put("blocked", JSONArray((strings(all, "blocked").filter { !it.equals(name, true) } + name)))
    }

    private fun JSONObject.child(name: String) = optJSONObject(name) ?: JSONObject().also { put(name, it) }

    // numbers

    class Numbers(
        val stars: Int, val issues: Int, val forks: Int, val pushed: String, val downloads: List<Pair<String, Int>>, val latest: List<String>,
    )

    /** Counted by GitHub itself; the app does not report on its users. */
    fun numbers(done: (Numbers?) -> Unit) {
        Vault.queue.postRunnable {
            val found = try {
                token()?.let(::count)
            } catch (e: Exception) {
                FileLog.e(e)
                null
            }
            AndroidUtilities.runOnUIThread { done(found) }
        }
    }

    /**
     * What people like together goes to where everybody reads it, see [org.ngram.clips.Together]. True when there was something
     * new. Runs apart from the screen.
     */
    internal fun carry(): Boolean {
        val token = token() ?: return false
        val ratings = org.ngram.clips.Together.publish()
        val print = ratings.toString().hashCode()
        if (store.getInt("ratings", 0) == print || ratings.getJSONObject("channels").length() == 0 && !store.contains("ratings")) return false
        commit(org.ngram.clips.Together.FILE, "What people like together", token) { file ->
            file.keys().asSequence().toList().forEach(file::remove)
            for (key in ratings.keys()) file.put(key, ratings.get(key))
        }
        store.edit().putInt("ratings", print).apply()
        return true
    }

    /** The answers to what people have offered, see [org.ngram.clips.Decisions]. They are in force on this phone at once. */
    internal fun decide(answers: List<org.ngram.clips.Decisions.Answer>, done: (Result) -> Unit) = decisions(done) { org.ngram.clips.Decisions.write(it, answers, (System.currentTimeMillis() / 1000).toInt()) }

    /** The same from the rounds, apart from the screen. */
    internal fun decideNow(answers: List<org.ngram.clips.Decisions.Answer>) {
        val text = commit(org.ngram.clips.Decisions.FILE, "Channels and topics", token() ?: return) { org.ngram.clips.Decisions.write(it, answers, (System.currentTimeMillis() / 1000).toInt()) }
        org.ngram.clips.Catalogue.decide(text)
    }

    /** Whether what is beyond doubt is accepted without asking. */
    internal fun setAuto(on: Boolean, done: (Result) -> Unit) = decisions(done) { it.put("auto", on) }

    internal fun drop(name: String, done: (Result) -> Unit) = decisions(done) { org.ngram.clips.Decisions.drop(it, name) }

    private fun decisions(done: (Result) -> Unit, edit: (JSONObject) -> Unit) = work(done) {
        val text = commit(org.ngram.clips.Decisions.FILE, "Channels and topics", token() ?: return@work Result.NO_RIGHT, edit)
        org.ngram.clips.Catalogue.decide(text)
        Result.DONE
    }

    internal fun counted(): Numbers? = token()?.let(::count)

    private fun count(token: String): Numbers {
        val repository = JSONObject(Hub.send(Hub.api("/repos/$REPO", token).build()))
        val releases = JSONArray(Hub.send(Hub.api("/repos/$REPO/releases?per_page=30", token).build())).objects()
        val issues = JSONArray(Hub.send(Hub.api("/repos/$REPO/issues?per_page=10&state=open", token).build())).objects()
        return Numbers(
            repository.optInt("stargazers_count"), repository.optInt("open_issues_count"), repository.optInt("forks_count"), repository.optString("pushed_at").take(10),
            releases.map { release -> release.optString("tag_name").removePrefix("v") to release.optJSONArray("assets").objects().sumOf { it.optInt("download_count") } },
            issues.map { "#" + it.optInt("number") + " " + it.optString("title").take(120) },
        )
    }

    private val ROUND = listOf(10, 25, 50, 100, 250, 500, 1000, 2500, 5000, 10_000, 25_000, 50_000, 100_000, 250_000, 500_000, 1_000_000)

    /** What has happened since the last look and should not wait for the news of the day. Runs apart from the screen. */
    internal fun events(account: Int): List<Words> {
        val all = ArrayList<Words>()
        val now = System.currentTimeMillis() / 1000
        val last = store.getLong("events_at", now)
        store.edit().putLong("events_at", now).apply()
        val controller = MessagesController.getInstance(account)
        fun named(dialog: Long) = controller.getUserOrChat(dialog)?.let { DialogObject.getName(it) } ?: dialog.toString()
        fun just(time: Long) = time in (last + 1)..now
        Board.text()?.let(Board::parse)?.let { board ->
            for (one in board.notices) {
                if (just(one.from)) all.add(Words(getString(R.string.NgramEventNoticeOn)).line(one.title))
                if (just(one.until)) all.add(Words(getString(R.string.NgramEventNoticeOff)).line(one.title))
            }
            val over = board.badges.entries.flatMap { (dialog, badges) -> badges.filter { just(it.until) }.map { named(dialog) + ": " + it.name.orEmpty() } }
            if (over.isNotEmpty()) all.add(Words(getString(R.string.NgramAdminEnded)).line(over.take(30).joinToString("\n")))
            for ((name, off) in board.off) if (just(off.till)) all.add(Words(getString(R.string.NgramEventBack)).line(Feature.entries.find { it.name == name }?.let { getString(it.title) } ?: name))
        }
        // each of these asks its own server: one that does not answer must not hide the others
        try {
            token()?.let { token ->
                val failed = JSONObject(Hub.send(Hub.api("/repos/$REPO/actions/runs?status=failure&per_page=5", token).build())).optJSONArray("workflow_runs").objects()
                val seen = store.getLong("seen_run", -1)
                val newest = failed.maxOfOrNull { it.optLong("id") } ?: 0
                if (seen >= 0) for (run in failed) if (run.optLong("id") > seen) all.add(Words(getString(R.string.NgramEventFailed)).line(run.optString("name")).line(run.optString("html_url")))
                store.edit().putLong("seen_run", maxOf(seen, newest)).apply()
                val numbers = count(token)
                for ((key, name, value) in listOf(Triple("stars", R.string.NgramAdminStars, numbers.stars), Triple("total", R.string.NgramAdminDownloaded, numbers.downloads.sumOf { it.second }))) {
                    val reached = ROUND.lastOrNull { it <= value } ?: 0
                    val before = store.getInt("round_$key", -1)
                    if (before in 0 until reached) all.add(Words("\uD83C\uDF89 " + getString(name) + ": " + reached))
                    if (reached > before) store.edit().putInt("round_$key", reached).apply()
                }
            }
        } catch (e: Exception) {
            FileLog.e(e)
        }
        try {
            for ((tag, entry) in Club.fresh(account)) {
                all.add(Words(getString(if (tag == Club.Tag.IDEA) R.string.NgramEventIdea else R.string.NgramEventProblem) + ". " + entry.name).line(entry.text.take(1500)))
            }
        } catch (e: Exception) {
            FileLog.e(e)
        }
        try {
            val reports = Reports.fresh(account).groupBy { it.dialog }.values.toList()
            for (some in reports.take(5)) {
                val last = some.last()
                all.add(Words(getString(R.string.NgramGuardEvent) + ": " + last.title).line(some.map { getString(it.kind.title) }.distinct().joinToString() + if (some.size > 1) " · " + some.size else "")
                    .line(last.words).line(last.username?.let { "@$it" } ?: last.dialog.toString()).line(getString(R.string.NgramGuardFromWhom) + ": " + last.name))
            }
            if (reports.size > 5) all.add(Words(getString(R.string.NgramGuardEvent) + ": +" + (reports.size - 5)))
        } catch (e: Exception) {
            FileLog.e(e)
        }
        try {
            for (wish in Requests.fresh(account).take(10)) all.add(Words(getString(R.string.NgramRequestWish) + ": " + wish.name).line(getString(wish.kind.title) + wish.badge?.let { " «" + it.words + "»" }.orEmpty()).line(wish.words))
        } catch (e: Exception) {
            FileLog.e(e)
        }
        try {
            val offers = org.ngram.clips.Offers.fresh(account)
            if (offers.isNotEmpty()) all.add(offers.take(10).fold(Words(getString(R.string.NgramOfferEvent) + ": " + offers.size)) { words, one ->
                words.line(getString(one.kind.title) + ": @" + one.name + (if (one.post > 0) "/" + one.post else "") + " · " + one.topics.joinToString { getString(it.title) } +
                    one.voices.joinToString { it.name }.let { if (it.isEmpty()) "" else " · " + getString(R.string.NgramRequestFrom) + ": " + it.take(100) })
            })
        } catch (e: Exception) {
            FileLog.e(e)
        }
        return all
    }

    /** Once a day, for the service channel of the admin: what is new since yesterday. Runs apart from the screen. */
    internal fun news(): Words? {
        val words = Words(getString(R.string.NgramServiceAdmin))
        var something = false
        fun row(name: Int, value: Any) {
            something = true
            words.row(getString(name), value)
        }
        token()?.let { token ->
            val now = count(token)
            val total = now.downloads.sumOf { it.second }
            Stats.put(Stats.What.STARS, now.stars)
            Stats.put(Stats.What.DOWNLOADS, total)
            for ((key, name, value) in listOf(
                Triple("stars", R.string.NgramAdminStars, now.stars), Triple("total", R.string.NgramAdminDownloaded, total), Triple("issues", R.string.NgramAdminIssues, now.issues),
            )) {
                val before = store.getInt("seen_$key", -1)
                if (before != value) row(name, if (before < 0) value else "$value (${if (value > before) "+" else ""}${value - before})")
                store.edit().putInt("seen_$key", value).apply()
            }
            val seen = store.getStringSet("seen_list", emptySet()).orEmpty()
            val fresh = now.latest.filter { it !in seen }
            if (fresh.isNotEmpty()) {
                something = true
                words.line(fresh.joinToString("\n"))
            }
            store.edit().putStringSet("seen_list", now.latest.toSet()).apply()
        }
        val soon = System.currentTimeMillis() / 1000
        val board = Board.text()?.let(Board::parse)
        val ending = board?.badges?.entries?.flatMap { (dialog, badges) -> badges.filter { it.until in soon..soon + 3 * 86_400L }.map { dialog to it } }.orEmpty().sortedBy { it.second.until }
        val ended = board?.badges?.values?.flatten()?.count { it.until in 1..soon } ?: 0
        if (ending.isNotEmpty()) {
            row(R.string.NgramAdminEnding, ending.size)
            for ((dialog, badge) in ending.take(15)) {
                val name = Service.place()?.let { MessagesController.getInstance(it).getUserOrChat(dialog) }?.let { DialogObject.getName(it) } ?: dialog.toString()
                words.line("$name: ${badge.name.orEmpty()} — ${TermSheet.moment(badge.until)}")
            }
        }
        if (ended > 0) row(R.string.NgramAdminEnded, ended)
        if (behind) {
            something = true
            words.line(getString(R.string.NgramVaultUnseen))
        }
        return words.takeIf { something }
    }

    private fun work(done: (Result) -> Unit, action: () -> Result) {
        Vault.queue.postRunnable {
            val result = try {
                action()
            } catch (e: Hub.Refused) {
                FileLog.e(e)
                // a file that may be read and not written is 403 or 404 for GitHub
                if (e.code in intArrayOf(401, 403, 404)) Result.NO_RIGHT else Result.FAILED
            } catch (e: Vault.Refused) {
                FileLog.e(e)
                if ("WRITE_FORBIDDEN" in e.text || "ADMIN_REQUIRED" in e.text || "CHANNEL_PRIVATE" in e.text) Result.NO_RIGHT else Result.FAILED
            } catch (e: java.io.IOException) {
                Result.NO_NETWORK
            } catch (e: Exception) {
                FileLog.e(e)
                Result.FAILED
            }
            AndroidUtilities.runOnUIThread { done(result) }
        }
    }
}
