/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.guard.Guard
import org.ngram.look.Look
import org.ngram.look.Looks
import org.ngram.look.Perk
import org.ngram.look.Several
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.ngram.update.NgramUpdater
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.DialogObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.BuildConfig
import org.telegram.messenger.UserConfig
import org.telegram.messenger.browser.Browser
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.LaunchActivity
import com.exteragram.messenger.badges.BadgesController
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * What the author of Ngram tells every copy of the app: badges, notices and functions that are switched off
 * until they are repaired. It is written in a public channel in Telegram ([Vault]) and, as a spare way, in a public
 * file in the repository: only their owner can write there. The app only reads both and tells nothing about itself.
 */
object Board {
    /** The [text] is the name of the badge, shown on a tap; [about] and [link] are shown in the profile. After [until] it is gone. */
    class Badge(val emoji: Long, val text: String?, val about: String? = null, val link: String? = null, val until: Long = 0, val kind: String? = null) {
        /** The name for a place where nobody is spoken about. */
        val name: String? get() = text?.takeIf { "{name}" !in it } ?: ReadyBadge.of(emoji)?.words

        override fun equals(other: Any?) = other is Badge && other.emoji == emoji && other.text == text && other.about == about && other.link == link && other.until == until
        override fun hashCode() = emoji.hashCode() * 31 + text.hashCode()

        /** What the badge does not say itself is said by its kind. */
        /** One of a sort: giving the same again changes it. */
        val sort get() = kind ?: emoji.toString()

        fun with(kind: Badge?) = if (kind == null) this else Badge(kind.emoji, text ?: kind.text, about ?: kind.about, link ?: kind.link, until, this.kind)
    }

    /** Shown from [from] until [until] to those whose version and language fit; a [loud] one is a window, the others are a line below. */
    class Notice(
        val id: String, val at: Long, val title: String, val text: String, val url: String?, val button: String? = null,
        val from: Long = 0, val until: Long = 0, val min: String? = null, val max: String? = null, val languages: Set<String> = emptySet(), val loud: Boolean = true, val share: Int = 100,
    ) {
        /** A notice for a part of the people: the phone itself decides by a number that it has drawn and tells nobody. */
        fun chosen(lot: Int) = share >= 100 || Math.floorMod(lot + id.hashCode(), 100) < share

        val time get() = maxOf(at, from)

        fun fits(now: Long, version: String, language: String) = time <= now && (until == 0L || until > now) && (languages.isEmpty() || language in languages) &&
            (min == null || NgramUpdater.compareVersions(version, min) >= 0) && (max == null || NgramUpdater.compareVersions(version, max) <= 0)
    }

    /** A function that is broken, [why], and the version in which it is repaired. */
    class Off(val feature: String, val why: String?, val until: String?, val till: Long = 0)

    class Update(val version: String, val text: String?)

    class Link(val title: String, val url: String, val about: String? = null)

    /** What the author has given to one person: how they look, and functions of the app with the moment when each ends (0 is never). */
    class Person(val look: Look, val open: Map<String, Long>)

    class Content(
        val badges: Map<Long, List<Badge>>, val notices: List<Notice>, val off: Map<String, Off>, val channel: String? = null,
        val kinds: Map<String, Badge> = emptyMap(), val update: Update? = null, val links: List<Link> = emptyList(), val helpers: Set<Long> = emptySet(),
        val people: Map<Long, Person> = emptyMap(), val only: Set<String> = emptySet(), val free: Set<String> = emptySet(), val club: String? = null, val news: String? = null,
        val marks: Map<Long, Guard.Mark> = emptyMap(), val seals: List<String> = emptyList(),
        val trust: Map<Long, Long> = emptyMap(), val common: Map<Perk, String> = emptyMap(),
    ) {
        operator fun plus(other: Content?) = if (other == null) this else Content(
            badges + other.badges, (notices + other.notices).distinctBy { it.id }.sortedByDescending { it.at }, off + other.off, channel,
            kinds + other.kinds, other.update ?: update, (links + other.links).distinctBy { it.url }, helpers + other.helpers,
            people + other.people, only + other.only, free + other.free, other.club ?: club, other.news ?: news,
            marks + other.marks, (other.seals + seals).distinct(), trust + other.trust, common + other.common,
        )
    }

    const val MOST_NOTICES = 30
    const val MOST_LINKS = 20
    const val MOST_BADGES = 12
    internal const val MOST_SEALS = 3
    private val COMMON = listOf(Perk.PIN, Perk.HIDDEN, Perk.SHUT, Perk.ASK)
    const val FILE = "board.json"
    private const val ADDRESS = "https://raw.githubusercontent.com/${Admin.REPO}/${Admin.BRANCH}/$FILE"
    private const val EVERY = 900_000L
    private const val MOST_BYTES = 900_000

    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_board", Context.MODE_PRIVATE) }
    private val file by lazy { File(ApplicationLoader.applicationContext.filesDir, "ngram_board.json") }
    private val vaultFile by lazy { File(ApplicationLoader.applicationContext.filesDir, "ngram_board_channel.json") }
    @Volatile private var fromFile: Content? = null
    @Volatile private var fromChannel: Content? = null

    /** The channel that this copy of the app reads: the one of the admin, or that of Ngram. */
    internal val place: Vault.Place?
        get() = Vault.place(own) ?: Vault.place(fromFile?.channel) ?: Vault.place(BuildConfig.NGRAM_BOARD_CHANNEL)

    /** Set on the phone of the admin when the channel is created. */
    internal var own: String?
        get() = store.getString("own", null)
        set(value) {
            store.edit().putString("own", value).apply()
            // what was read from another channel is not true any more
            fromChannel = null
            vaultFile.delete()
            AndroidUtilities.runOnUIThread { take() }
        }

    @Volatile private var content: Content? = null

    /** The badges whose time has not run out. */
    @Volatile private var shown: Map<Long, List<Badge>> = emptyMap()
    private var asking = false
    private var started = false

    val links: List<Link> get() = content?.links.orEmpty()

    fun isHelper(user: Long) = content?.helpers?.contains(user) == true

    /** The author and the helpers: what others get by hand is theirs already. Every phone knows this the same way. */
    fun isAdmin(user: Long) = user != 0L && (user == BuildConfig.NGRAM_OWNER || isHelper(user))

    /** Read on every line of the list of chats, so it is only a look into a table. People have positive numbers, chats negative. */
    @JvmStatic
    fun badge(dialog: Long): Badge? = shown[dialog]?.first()

    @JvmStatic
    fun badges(dialog: Long): List<Badge> = shown[dialog].orEmpty()

    /** What stands next to the name: the number of an emoji, or of several that take turns. */
    @JvmStatic
    fun sign(dialog: Long): Long = shown[dialog]?.let { Several.sign(it.map(Badge::emoji)) } ?: 0

    /** What was given to somebody, as it is written: with what has ended. */
    fun person(dialog: Long): Person? = content?.people?.get(dialog)

    /** Whoever has been given something. */
    internal fun everybody(): Set<Long> = content?.people?.keys.orEmpty()

    /** Who has been confirmed as the owner of this channel or bot; null when nobody. */
    fun trusted(dialog: Long): Long? = content?.trust?.get(dialog)

    /** What the author has decided about the wall of everybody: the pinned post, the hidden ones, who may not write, the question. */
    internal fun common(perk: Perk): String? = content?.common?.get(perk)

    fun isFree(perk: Perk) = isFree(perk, content)

    fun isFree(perk: Perk, board: Content?) = board?.free?.contains(perk.key) == true

    /** Open halves of the keys with which reports to the author are locked. */
    internal val seals get() = content?.seals.orEmpty()

    internal val club get() = Vault.place(content?.club)
    internal val newsPlace get() = Vault.place(content?.news)

    /** What the profile tells about the badge, or null when there is nothing to tell. */
    @JvmStatic
    fun about(dialog: Long): String? {
        val all = badges(dialog)
        if (all.size <= 1) return all.firstOrNull()?.let { listOfNotNull(told(it, dialog), it.link).joinToString("\n") }
        return all.joinToString("\n\n") { listOfNotNull(it.name ?: getString(R.string.NgramBadgeRow), told(it, dialog), it.link).joinToString("\n") }
    }

    /** The badge's own description, or else its words about this very person, or else what is said about all of its kind. */
    fun told(badge: Badge, dialog: Long): String {
        badge.about?.let { return it }
        val said = badge.text?.takeIf { "{name}" in it }
        val known = if (said == null) null else MessagesController.getInstance(UserConfig.selectedAccount).getUserOrChat(dialog)
        if (known != null) return said!!.replace("{name}", DialogObject.getName(known).orEmpty())
        return ReadyBadge.of(badge.emoji)?.story ?: getString(R.string.NgramStoryOwn)
    }

    /** The small line under it. */
    @JvmStatic
    fun aboutTitle(dialog: Long): String {
        val title = getString(R.string.NgramBadgeRow)
        val all = badges(dialog)
        return if (all.size > 1) title + ": " + all.size else listOfNotNull(title, all.firstOrNull()?.name).joinToString(" · ")
    }

    /** Names of the functions that do not work until they are repaired. Kept apart: it is needed before anything is drawn. */
    @Volatile
    private var offNames: Set<String>? = null

    fun isOff(feature: Feature): Boolean {
        val names = offNames ?: store.getStringSet("off", null)?.toSet().orEmpty().also { offNames = it }
        return feature.name in names
    }

    /** The words under the name of a function that does not work for now. */
    fun whyOff(feature: Feature): String = if (feature.name in content?.only.orEmpty()) getString(R.string.NgramOnlyGiven) else listOfNotNull(getString(R.string.NgramFeatureBroken), content?.off?.get(feature.name)?.why).joinToString(". ")

    /** From the start of the app and each time it is opened again. */
    @JvmStatic
    fun maybe() {
        if (!started) {
            started = true
            Vault.queue.postRunnable {
                val file = attempt { if (file.exists()) parse(file.readText()) else null }
                val channel = attempt { if (vaultFile.exists()) parse(vaultFile.readText()) else null }
                AndroidUtilities.runOnUIThread {
                    if (fromFile == null) fromFile = file
                    if (fromChannel == null) fromChannel = channel
                    if (fromFile != null || fromChannel != null) take()
                    ask()
                }
            }
            return
        }
        if (content != null) take()
        org.ngram.look.Club.maybe()
        Orders.maybe()
        News.maybe()
        ask()
    }

    private fun ask() {
        val now = System.currentTimeMillis()
        if (asking || now - store.getLong("checked", 0) in 0 until EVERY) return
        asking = true
        Vault.queue.postRunnable {
            val file = attempt { download() }
            if (file != null) fromFile = file
            val account = UserConfig.selectedAccount
            val text = place?.takeIf { UserConfig.getInstance(account).isClientActivated }?.let { attempt { Vault.read(account, it) } }
            val channel = text?.let { attempt { parse(it) } }
            if (channel != null) {
                attempt { keep(vaultFile, text) }
                fromChannel = channel
                store.edit().putLong("checked", System.currentTimeMillis()).apply()
            }
            AndroidUtilities.runOnUIThread {
                asking = false
                if (file != null || channel != null) take()
            }
        }
    }

    private fun download(): Content? {
        val connection = URL(ADDRESS).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = false
            if (file.exists()) store.getString("mark", null)?.let { connection.setRequestProperty("If-None-Match", it) }
            val code = connection.responseCode
            // there may be no file yet: that is an answer too
            if (code in 200..499) store.edit().putLong("checked", System.currentTimeMillis()).apply()
            if (code != HttpURLConnection.HTTP_OK) return null
            val out = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(16_384)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (out.size() + count > MOST_BYTES) return null
                    out.write(buffer, 0, count)
                }
            }
            val text = out.toByteArray().decodeToString()
            val new = parse(text)
            if (!keep(file, text)) return null
            store.edit().putString("mark", connection.getHeaderField("ETag")).apply()
            return new
        } finally {
            connection.disconnect()
        }
    }

    /** What was read last, with everything in it. */
    internal fun text(): String? = attempt { (if (place != null) vaultFile else file).takeIf { it.exists() }?.readText() }

    /** The file as anybody gets it, asked for anew. */
    internal fun outside(): Content? {
        store.edit().remove("mark").apply()
        return download()?.also { fromFile = it }
    }

    private fun keep(file: File, text: String): Boolean {
        val part = File(file.path + ".part")
        part.writeText(text)
        return part.renameTo(file)
    }

    /** The admin sees the change at once, without waiting for the file to come back. */
    internal fun changed(text: String, channel: Boolean) {
        val new = attempt { parse(text) } ?: return
        attempt { keep(if (channel) vaultFile else file, text); if (!channel) store.edit().remove("mark").apply() }
        if (channel) fromChannel = new else fromFile = new
        AndroidUtilities.runOnUIThread { take() }
    }

    private val again = Runnable { take() }

    private fun take() {
        val file = fromFile ?: Content(emptyMap(), emptyList(), emptyMap())
        // the private channel of the admin holds everything, and the file is only a copy of it
        val new = fromChannel?.takeIf { place?.open == false } ?: (file + fromChannel)
        content = new
        val now = System.currentTimeMillis() / 1000
        val badges = new.badges.mapValues { (_, all) -> all.filter { it.until == 0L || it.until > now } }.filterValues { it.isNotEmpty() }
        if (badges != shown) {
            shown = badges
            BadgesController.notifyBadgesChanged()
        }
        Guard.take(new.marks, now)
        val mine = (0 until UserConfig.MAX_ACCOUNT_COUNT).map { UserConfig.getInstance(it).clientUserId }.mapNotNull { new.people[it] }
        val open = mine.flatMap { one -> one.open.filterValues { it == 0L || it > now }.keys } + if (mine.any { it.look.alive(now)[Perk.EARLY] != null }) new.off.keys else emptySet()
        val off = new.off.values.filter { (it.till == 0L || it.till > now) && (it.until == null || NgramUpdater.compareVersions(BuildConfig.NGRAM_VERSION, it.until) < 0) }.mapTo(HashSet()) { it.feature }
        if ((0 until UserConfig.MAX_ACCOUNT_COUNT).none { isAdmin(UserConfig.getInstance(it).clientUserId) }) off.addAll(new.only)
        off.removeAll(open.toSet())
        if ((offNames ?: store.getStringSet("off", null).orEmpty()) != off) {
            offNames = off
            store.edit().putStringSet("off", off).apply()
            Features.refresh()
        }
        Looks.renew()
        org.ngram.look.Gifts.look()
        tell(new, now)
        ask(new.update)
        // what ends or begins while the app is open does so to the second
        AndroidUtilities.cancelRunOnUIThread(again)
        val next = (new.badges.values.flatten().map { it.until } + new.people.values.flatMap { it.look.ends + it.open.values } + new.off.values.map { it.till } + new.notices.map { it.time } + new.marks.values.map { it.until }).filter { it > now }.minOrNull() ?: return
        if (next - now < 86_400) AndroidUtilities.runOnUIThread(again, (next - now) * 1000 + 200)
    }

    // notices

    private fun tell(new: Content, now: Long) {
        // whoever installs the app today does not need the news of the last month
        if (!store.contains("told")) {
            store.edit().putLong("told", new.notices.filter { it.time <= now }.maxOfOrNull { it.time } ?: 0).apply()
            return
        }
        val told = store.getLong("told", 0)
        val language = LocaleController.getInstance().currentLocale.language
        val fresh = new.notices.filter { it.time > told && it.fits(now, BuildConfig.NGRAM_VERSION, language) && it.chosen(lot) }.sortedBy { it.time }
        if (fresh.isEmpty() || !Features.on(Feature.NOTICES)) return
        val channel = Service.takes(Service.Kind.NOTICES)
        if (channel) fresh.forEach { notice ->
            Service.write(Service.Kind.NOTICES, Words(notice.title.ifBlank { getString(R.string.NgramNotice) }).line(notice.text).also { words -> notice.url?.let(words::line) })
        }
        // the important one is shown even to those who have the channel
        if (!channel || fresh.last().loud) if (!show(fresh.last())) return
        store.edit().putLong("told", fresh.last().time).apply()
    }

    /** False when there is nothing to show it over: then it is shown the next time. */
    internal fun show(notice: Notice): Boolean {
        val fragment = LaunchActivity.getSafeLastFragment() ?: return false
        val activity = fragment.parentActivity
        if (activity == null || activity.isFinishing) return false
        val title = notice.title.ifBlank { getString(R.string.NgramNotice) }
        val button = notice.button ?: getString(R.string.Open)
        if (!notice.loud) {
            val factory = BulletinFactory.of(fragment)
            if (notice.url == null) factory.createSimpleBulletin(R.raw.chats_infotip, title, notice.text).show()
            else factory.createSimpleBulletin(R.raw.chats_infotip, title, notice.text, button) { Browser.openUrl(activity, notice.url) }.show()
            return true
        }
        val builder = AlertDialog.Builder(activity).setTitle(title).setMessage(notice.text).setNegativeButton(getString(R.string.Close), null)
        if (notice.url != null) builder.setPositiveButton(button) { _, _ -> Browser.openUrl(activity, notice.url) }
        builder.show()
        return true
    }

    /** Asks to install a version without which something important does not work, once a day at most. */
    private fun ask(update: Update?) {
        if (update == null || NgramUpdater.compareVersions(BuildConfig.NGRAM_VERSION, update.version) >= 0 || !Features.on(Feature.NOTICES)) return
        val now = System.currentTimeMillis()
        if (now - store.getLong("asked", 0) in 0 until 86_400_000L) return
        val notice = Notice(
            "update", now / 1000, formatString(R.string.NgramUpdateTitle, update.version), update.text ?: getString(R.string.NgramUpdateNeeded),
            "https://github.com/${Admin.REPO}/releases", getString(R.string.NgramUpdateOpen),
        )
        if (show(notice)) store.edit().putLong("asked", now).apply()
    }

    // the file

    private val lot: Int by lazy { store.getInt("lot", -1).takeIf { it >= 0 } ?: java.security.SecureRandom().nextInt(100).also { store.edit().putInt("lot", it).apply() } }

    fun parse(text: String): Content {
        val all = JSONObject(text)
        val kinds = HashMap<String, Badge>()
        all.optJSONObject("kinds")?.let { list -> for (key in list.keys()) list.optJSONObject(key)?.let(::badge)?.let { kinds[key] = it } }
        val badges = HashMap<Long, List<Badge>>()
        all.optJSONObject("badges")?.let { list ->
            for (key in list.keys()) {
                val id = key.toLongOrNull() ?: continue
                val one = list.optJSONObject(key) ?: continue
                val list = (listOf(one) + one.optJSONArray("more").objects()).mapNotNull { each ->
                    val kind = kinds[each.optString("kind")]
                    badge(each, kind?.emoji)?.with(kind)
                }.distinctBy { it.sort }.take(MOST_BADGES)
                if (list.isNotEmpty()) badges[id] = list
            }
        }
        val notices = all.optJSONArray("notices").objects().take(MOST_NOTICES).map { one ->
            Notice(
                one.optString("id"), one.optLong("at"), one.words("title", 100).orEmpty(), one.words("text", 1500).orEmpty(), one.link("url"), one.words("button", 30),
                one.optLong("from"), one.optLong("until"), one.words("min", 20), one.words("max", 20), one.optJSONArray("languages").strings().toSet(), one.optBoolean("loud", true), one.optInt("share", 100).coerceIn(1, 100),
            )
        }.filter { it.id.isNotEmpty() && it.at > 0 && (it.title + it.text).isNotEmpty() }
        // a name alone, or a name with the reason
        val off = all.optJSONArray("off").strings().map { Off(it, null, null) } +
            all.optJSONArray("off").objects().map { Off(it.optString("name"), it.words("why", 300), it.words("until", 20), it.optLong("till")) }
        val update = all.optJSONObject("update")?.let { one -> one.words("version", 20)?.let { Update(it, one.words("text", 500)) } }
        val links = all.optJSONArray("links").objects().take(MOST_LINKS).mapNotNull { one -> one.link("url")?.let { Link(one.words("title", 60) ?: it, it, one.words("about", 120)) } }
        val helpers = all.optJSONArray("helpers").strings().mapNotNull { it.toLongOrNull() }.toSet()
        val people = HashMap<Long, Person>()
        all.optJSONObject("people")?.let { list ->
            for (key in list.keys()) {
                val id = key.toLongOrNull() ?: continue
                val one = list.optJSONObject(key) ?: continue
                val open = one.optJSONObject("open")?.let { given -> given.keys().asSequence().associateWith { given.optLong(it) } }.orEmpty()
                people[id] = Person(Look.parse(one), open)
            }
        }
        fun features(name: String) = all.optJSONArray(name).strings().filterTo(HashSet()) { name2 -> Feature.entries.any { it.name == name2 } }
        return Content(
            badges, notices, off.filter { one -> Feature.entries.any { it.name == one.feature } }.associateBy { it.feature },
            all.optString("channel").ifEmpty { null }, kinds, update, links, helpers,
            people, features("only"), all.optJSONArray("free").strings().toSet(), all.optString("club").ifEmpty { null }, all.optString("news").ifEmpty { null },
            all.optJSONObject("marks")?.let { list -> list.keys().asSequence().mapNotNull { key -> key.toLongOrNull()?.let { id -> list.optJSONObject(key)?.let { id to Guard.Mark.parse(it) } } }.toMap() }.orEmpty(),
            all.optJSONArray("seals").strings().filter { it.length in 80..200 }.take(MOST_SEALS),
            all.optJSONObject("trust")?.let { list -> list.keys().asSequence().mapNotNull { key -> key.toLongOrNull()?.let { it to list.optLong(key) } }.toMap() }.orEmpty(),
            all.optJSONObject("common")?.let { one -> COMMON.mapNotNull { perk -> one.words(perk.key, 8000)?.let { perk to it } }.toMap() }.orEmpty(),
        )
    }

    /** Numbers of emoji are written as text: they are longer than what JSON is exact for. */
    private fun badge(one: JSONObject, emoji: Long? = null) = (one.optString("emoji").toLongOrNull() ?: emoji)?.let {
        Badge(it, one.words("text", 200), one.words("about", 600), one.link("link"), one.optLong("until"), one.words("kind", 40))
    }

    private fun JSONObject.words(name: String, longest: Int) = optString(name).trim().take(longest).ifEmpty { null }

    private fun JSONObject.link(name: String) = optString(name).trim().takeIf { it.startsWith("https://") && it.length < 500 }

    internal fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    internal fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).mapNotNull { opt(it) as? String }

    private inline fun <T> attempt(action: () -> T): T? = try {
        action()
    } catch (e: Exception) {
        FileLog.e(e)
        null
    }
}
