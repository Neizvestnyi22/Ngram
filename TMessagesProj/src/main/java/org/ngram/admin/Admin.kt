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
import org.ngram.sync.Hub
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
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
        BADGE_TAKE(R.string.NgramAdminBadgeTake, "Take a badge back"),
        KIND(R.string.NgramAdminKind, "Change a kind of badge"),
        KIND_DELETE(R.string.NgramAdminKindDelete, "Delete a kind of badge"),
        NOTICE(R.string.NgramAdminNotice, "Publish a notice"),
        NOTICE_DELETE(R.string.NgramAdminNoticeDelete, "Withdraw a notice"),
        OFF(R.string.NgramAdminOff, "Switch functions off or on"),
        UPDATE(R.string.NgramAdminUpdate, "Ask to update"),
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
        store.edit().putString("name", Hub.name(token)).putString("token", Sealed.seal(token)).apply()
        Result.DONE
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
        all.keys().asSequence().toList().forEach(all::remove)
        for (key in new.keys()) all.put(key, new.get(key))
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
        remark(dialogs, memo)
        change(Act.BADGE, listOf(what, memo).filter(String::isNotBlank).joinToString("\n"), done) { all -> for (dialog in dialogs) all.child("badges").put(dialog.toString(), write(badge)) }
    }

    fun takeBadge(dialog: Long, what: String, done: (Result) -> Unit) {
        remark(listOf(dialog), "")
        change(Act.BADGE_TAKE, what, done) { it.child("badges").remove(dialog.toString()) }
    }

    fun saveKind(key: String, badge: Board.Badge, done: (Result) -> Unit) = change(Act.KIND, badge.text.orEmpty(), done) { it.child("kinds").put(key, write(badge)) }

    /** Those who have such a badge keep it, only without the kind. */
    fun deleteKind(key: String, kind: Board.Badge, done: (Result) -> Unit) = change(Act.KIND_DELETE, kind.text.orEmpty(), done) { all ->
        val badges = all.child("badges")
        for (id in badges.keys().asSequence().toList()) {
            val one = badges.optJSONObject(id) ?: continue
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
                }
            }))
        }

    /** Null takes the request back. */
    fun askToUpdate(update: Board.Update?, done: (Result) -> Unit) = change(Act.UPDATE, listOfNotNull(update?.version, update?.text).joinToString("\n"), done) { all ->
        if (update == null) all.remove("update") else all.put("update", JSONObject().put("version", update.version).put("text", update.text.orEmpty()))
    }

    fun setLinks(links: List<Board.Link>, done: (Result) -> Unit) = change(Act.LINKS, links.joinToString("\n") { it.title + " " + it.url }, done) { all ->
        all.put("links", JSONArray(links.map { JSONObject().put("title", it.title).put("url", it.url) }))
    }

    fun setHelpers(helpers: Set<Long>, what: String, done: (Result) -> Unit) = change(Act.HELPERS, what, done) { all -> all.put("helpers", JSONArray(helpers.map { it.toString() })) }

    fun clean(done: (Result) -> Unit) = change(Act.CLEAN, "", done) { all ->
        val now = System.currentTimeMillis() / 1000
        val badges = all.child("badges")
        for (id in badges.keys().asSequence().toList()) if ((badges.optJSONObject(id)?.optLong("until") ?: 0) in 1..now) badges.remove(id)
        all.put("notices", JSONArray(all.optJSONArray("notices").objects().filter { it.optLong("until") !in 1..now }))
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
        val ending = board?.badges?.count { it.value.until in soon..soon + 3 * 86_400L } ?: 0
        val ended = board?.badges?.count { it.value.until in 1..soon } ?: 0
        if (ending > 0) row(R.string.NgramAdminEnding, ending)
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
