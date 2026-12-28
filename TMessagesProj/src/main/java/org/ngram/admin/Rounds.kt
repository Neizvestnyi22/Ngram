/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.util.Base64
import androidx.core.app.NotificationManagerCompat
import com.exteragram.messenger.ai.CONFIG_NAME
import com.exteragram.messenger.backup.InvisibleEncryptor
import com.exteragram.messenger.backup.PreferencesUtils
import com.exteragram.messenger.badges.BadgesController
import com.exteragram.messenger.plugins.PluginsController
import org.json.JSONObject
import org.ngram.admin.Service.Kind
import org.ngram.clips.Taste
import org.ngram.clips.Watched
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.sync.Sections
import org.ngram.sync.Sync
import org.telegram.messenger.AccountInstance
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.BuildConfig
import org.telegram.messenger.DialogObject
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.SendMessagesHelper
import org.telegram.messenger.StatsController
import org.telegram.messenger.UserConfig
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Looks what has changed since the last time and writes about it in the service channel. */
object Rounds {
    private const val DAY = 86_400_000L
    private const val LITTLE = 500L shl 20

    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_rounds", Context.MODE_PRIVATE) }
    private val context get() = ApplicationLoader.applicationContext

    /** When the channel has just been created: what is so already is not news. */
    fun begin() {
        store.edit().clear().putLong("report", System.currentTimeMillis()).apply()
        remember(numbers(Service.place() ?: return))
        AndroidUtilities.runOnUIThread(::go, 1500)
    }

    fun go() {
        val account = Service.place() ?: return
        step { versions() }
        step { features() }
        step { badges(account) }
        step { plugins() }
        step { health() }
        val now = System.currentTimeMillis()
        val every = Service.every
        if (every > 0 && due("report", every * DAY, now)) step { report(account) }
        if (Service.wants(Kind.BACKUP) && due("backup", 7 * DAY, now)) step { backup(account) }
        // questions to the server, one after another
        val status = Service.wants(Kind.STATUS) && due("status", DAY / 4, now)
        val clean = Service.keepDays > 0 && due("clean", DAY, now)
        val news = Admin.mine(account) && Service.wants(Kind.ADMIN) && due("news", DAY, now)
        val events = Admin.mine(account) && Service.wants(Kind.ADMIN) && due("events", DAY / 24, now)
        Vault.queue.postRunnable {
            if (Admin.mine(account) && due("voices", DAY / 12, now)) {
                step { org.ngram.clips.Offers.round(account) }
                step { Admin.carry() }
            }
            if (events) step { Admin.events(account).take(12).forEach { Service.write(Kind.ADMIN, it) } }
            if (status) step { status(account) }
            if (clean) step { clean(account) }
            if (news) step { org.ngram.look.Club.numbersNow(account)?.let { Stats.put(Stats.What.MEMBERS, it.members) } }
            if (news) step { Admin.news()?.let { Service.write(Kind.ADMIN, it) } }
        }
    }

    private fun due(name: String, every: Long, now: Long): Boolean {
        if (now - store.getLong(name, 0) in 0 until every) return false
        store.edit().putLong(name, now).apply()
        return true
    }

    private inline fun step(action: () -> Unit) = try {
        action()
    } catch (e: Exception) {
        FileLog.e(e)
    }

    private fun place(account: Int) = Vault.Place("", Service.channel(account), "ngram-copy")

    // what has changed

    /** The value kept under [name] before, or null the first time. */
    private fun swap(name: String, now: Set<String>): Set<String>? {
        val before = store.getStringSet(name, null)?.toSet()
        if (before != now) store.edit().putStringSet(name, now).apply()
        return before
    }

    private fun swap(name: String, now: String): String? {
        val before = store.getString(name, null)
        if (before != now) store.edit().putString(name, now).apply()
        return before
    }

    private fun versions() {
        val now = BuildConfig.NGRAM_VERSION
        val before = swap("version", now)
        if (before != null && before != now) {
            Service.write(Kind.VERSIONS, Words(formatString(R.string.NgramServiceUpdated, before, now)).line("https://github.com/${Admin.REPO}/releases/tag/v$now"))
        }
        val system = "Android ${Build.VERSION.RELEASE}, ${Build.DISPLAY}"
        val old = swap("system", system)
        if (old != null && old != system) Service.write(Kind.HEALTH, formatString(R.string.NgramServiceAndroid, system))
    }

    private fun titles(names: Collection<String>) = names.mapNotNull { name -> Feature.entries.find { it.name == name } }.map { getString(it.title) }.sorted()
        .let { list -> if (list.size > 12) list.take(12).joinToString() + "… (" + list.size + ")" else list.joinToString() }

    private fun features() {
        val off = Feature.entries.filter { Board.isOff(it) }.mapTo(HashSet()) { it.name }
        val offBefore = swap("off", off)
        // what the author has switched off is not what the user has switched off
        val on = Feature.entries.filter { Features.on(it) || it.name in off }.mapTo(HashSet()) { it.name }
        val onBefore = swap("on", on)
        if (offBefore == null || onBefore == null) return
        val words = Words(getString(Kind.FEATURES.title))
        var something = false
        for ((title, names) in listOf(
            R.string.NgramServiceBroken to off - offBefore, R.string.NgramServiceRepaired to offBefore - off,
            R.string.NgramServiceOn to on - onBefore - offBefore, R.string.NgramServiceOff to onBefore - on - offBefore,
        )) {
            if (names.isEmpty()) continue
            something = true
            words.row(getString(title), titles(names))
        }
        for (feature in Feature.entries) if (feature.name in off - offBefore) words.line(getString(feature.title) + ". " + Board.whyOff(feature))
        if (something) Service.write(Kind.FEATURES, words)
    }

    /** Those of the user and of the channels and groups that belong to them. */
    private fun badges(account: Int) {
        val controller = MessagesController.getInstance(account)
        val mine = listOf(UserConfig.getInstance(account).clientUserId) +
            controller.getDialogs(0).map { it.id }.filter { id -> DialogObject.isChatDialog(id) && controller.getChat(-id)?.creator == true }
        val now = mine.flatMap { id -> Board.badges(id).map { "$id:${it.emoji}:${it.name.orEmpty()}" } }.toSet()
        val before = swap("badges", now) ?: return
        fun name(one: String) = controller.getUserOrChat(one.substringBefore(':').toLong())?.let { DialogObject.getName(it) } ?: one.substringBefore(':')
        for (one in now - before) {
            val id = one.substringBefore(':').toLong()
            Service.write(Kind.BADGES, Words(formatString(R.string.NgramServiceBadge, name(one), one.substringAfter(':').substringAfter(':').ifEmpty { "★" })).line(Board.badges(id).firstOrNull { it.emoji.toString() == one.split(':')[1] }?.about.orEmpty()))
        }
        for (one in before - now) {
            if (now.none { it.substringBefore(':') == one.substringBefore(':') }) Service.write(Kind.BADGES, formatString(R.string.NgramServiceBadgeGone, name(one)))
        }
    }

    private fun plugins() {
        val all = PluginsController.getInstance().plugins.values.toList()
        // they are loaded a while after the start
        if (all.isEmpty()) return
        val now = all.associate { it.getName() to it.getVersion().orEmpty() }
        val before = swap("plugins", now.mapTo(HashSet()) { it.key + "\n" + it.value })?.associate { it.substringBefore('\n') to it.substringAfter('\n') }
        val faults = all.filter { it.getError() != null }.mapTo(HashSet()) { it.getName() }
        val faultsBefore = swap("pluginFaults", faults)
        if (before == null || faultsBefore == null) return
        val words = Words(getString(Kind.PLUGINS.title))
        val rows = listOf(
            R.string.NgramServiceInstalled to (now.keys - before.keys).map { it + " " + now[it] },
            R.string.NgramServiceRemoved to (before.keys - now.keys).toList(),
            R.string.NgramServiceRenewed to now.keys.filter { it in before && before[it] != now[it] }.map { "$it ${before[it]} → ${now[it]}" },
            R.string.NgramServicePluginFault to (faults - faultsBefore).toList(),
        ).filter { it.second.isNotEmpty() }
        if (rows.isEmpty()) return
        rows.forEach { (title, names) -> words.row(getString(title), names.sorted().joinToString()) }
        Service.write(Kind.PLUGINS, words)
    }

    private fun free() = StatFs(Environment.getDataDirectory().path).availableBytes

    /** Things because of which messages are late or nothing can be saved. Told when they appear, not every time. */
    private fun health() {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val free = free()
        val now = LinkedHashMap<String, String>()
        if (free < LITTLE) now["space"] = formatString(R.string.NgramServiceSpace, AndroidUtilities.formatFileSize(free))
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) now["notifications"] = getString(R.string.NgramServiceNotifications)
        if (Build.VERSION.SDK_INT >= 28 && manager.isBackgroundRestricted) now["background"] = getString(R.string.NgramServiceBackground)
        val before = store.getStringSet("health", emptySet()).orEmpty().toSet()
        if (before != now.keys) store.edit().putStringSet("health", HashSet(now.keys)).apply()
        val new = now.filterKeys { it !in before }
        if (new.isNotEmpty()) Service.write(Kind.HEALTH, new.values.joinToString("\n\n"))
    }

    // the report

    private fun numbers(account: Int): JSONObject {
        val stats = StatsController.getInstance(account)
        fun bytes(network: Int) = stats.getReceivedBytesCount(network, StatsController.TYPE_TOTAL) + stats.getSentBytesCount(network, StatsController.TYPE_TOTAL)
        val networks = listOf(StatsController.TYPE_MOBILE, StatsController.TYPE_WIFI, StatsController.TYPE_ROAMING)
        return JSONObject().put("at", System.currentTimeMillis()).put("opens", Usage.opens).put("seconds", Usage.seconds).put("starts", Usage.starts).put("startMillis", Usage.startMillis)
            .put("faults", Usage.faults).put("mobile", bytes(StatsController.TYPE_MOBILE) + bytes(StatsController.TYPE_ROAMING)).put("wifi", bytes(StatsController.TYPE_WIFI))
            .put("sent", networks.sumOf { stats.getSentItemsCount(it, StatsController.TYPE_MESSAGES) }).put("received", networks.sumOf { stats.getRecivedItemsCount(it, StatsController.TYPE_MESSAGES) })
    }

    private fun remember(numbers: JSONObject) = store.edit().putString("numbers", numbers.toString()).apply()

    fun report(account: Int) {
        val now = numbers(account)
        val before = store.getString("numbers", null)?.let(::JSONObject) ?: JSONObject()
        val last = store.getString("lastReport", null)?.let(::JSONObject) ?: JSONObject()
        remember(now)
        // the user may have reset the counters of Telegram in the meantime
        fun since(name: String) = now.optLong(name).let { value -> val old = before.optLong(name); if (value >= old) value - old else value }
        val change = JSONObject()
        fun compared(name: String, value: Long, words: String): String {
            val old = last.optLong(name)
            change.put(name, value)
            if (old <= 0 || value == old) return words
            val percent = (value - old) * 100 / old
            return if (percent in -999..999 && percent != 0L) "$words (${if (percent > 0) "+" else "−"}${kotlin.math.abs(percent)} %)" else words
        }
        val date = LocaleController.getInstance().formatterStats
        val words = Words(getString(Kind.REPORT.title))
        val from = before.optLong("at")
        words.line((if (from > 0) date.format(from) + " – " else "") + date.format(System.currentTimeMillis()))
        val seconds = since("seconds")
        words.row(getString(R.string.NgramReportOpened), compared("opens", since("opens"), since("opens").coerceAtLeast(1).toString()))
        words.row(getString(R.string.NgramReportTime), compared("seconds", seconds, LocaleController.formatDuration(seconds.toInt())))
        words.row(getString(R.string.NgramReportMessages), "${since("sent")} / ${since("received")}")
        val days = if (from > 0) ((System.currentTimeMillis() - from) / DAY).toInt().coerceIn(1, 30) else 1
        val (watched, clips) = Watched.of(account).total(days).toList()
        if (clips > 0) words.row(getString(R.string.NgramReportClips), "$clips, " + LocaleController.formatDuration(watched.toInt()))
        words.row(getString(R.string.NgramReportTopics), Taste.of(account).bestTopics().take(5).joinToString { getString(it.title) })
        val traffic = since("mobile") + since("wifi")
        words.row(getString(R.string.NgramReportTraffic), compared("traffic", traffic, AndroidUtilities.formatFileSize(traffic)))
        words.row(getString(R.string.NgramReportMobile), AndroidUtilities.formatFileSize(since("mobile")))
        if (since("starts") > 0) words.row(getString(R.string.NgramReportStart), compared("start", since("startMillis") / since("starts"), "%.1f s".format(since("startMillis") / since("starts") / 1000f)))
        words.row(getString(R.string.NgramServiceCrashes), since("faults"))
        words.row(getString(R.string.NgramReportFree), AndroidUtilities.formatFileSize(free()))
        store.edit().putString("lastReport", change.toString()).apply()
        Service.write(Kind.REPORT, words)
    }

    // the summary that stays on top

    private fun size(dir: File?): Long = dir?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0

    private fun summary(account: Int): Words {
        val date = LocaleController.getInstance().formatterStats
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        val words = Words(getString(Kind.STATUS.title))
        words.row(getString(R.string.NgramStatusVersion), "${BuildConfig.NGRAM_VERSION} (Telegram ${BuildConfig.BUILD_VERSION_STRING})")
        words.row(getString(R.string.NgramStatusPhone), "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, ${Build.SUPPORTED_ABIS.firstOrNull().orEmpty()}")
        words.row(getString(R.string.NgramStatusMemory), "${AndroidUtilities.formatFileSize(memory.availMem)} / ${AndroidUtilities.formatFileSize(memory.totalMem)}")
        words.row(getString(R.string.NgramReportFree), AndroidUtilities.formatFileSize(free()))
        words.row(getString(R.string.NgramStatusFiles), AndroidUtilities.formatFileSize(size(context.cacheDir) + size(context.externalCacheDir)))
        words.row(getString(R.string.NgramStatusBase), AndroidUtilities.formatFileSize(size(context.filesDir)))
        words.head(getString(R.string.NgramFeatures))
        words.row(getString(R.string.NgramStatusOn), "${Feature.entries.count { Features.on(it) }} / ${Feature.entries.size}")
        words.row(getString(R.string.NgramServiceBroken), titles(Feature.entries.filter { Board.isOff(it) }.map { it.name }))
        val plugins = PluginsController.getInstance().plugins.values
        if (plugins.isNotEmpty()) words.row(getString(R.string.NgramServicePlugins), "${plugins.count { it.isEnabled() }} / ${plugins.size}")
        words.row(getString(R.string.NgramSync), if (Sync.signedIn && Sync.last > 0) date.format(Sync.last) else "—")
        words.row(getString(R.string.NgramServiceBadges), Board.badges(UserConfig.getInstance(account).clientUserId).mapNotNull { it.name }.joinToString().ifEmpty { null })
        words.row(getString(R.string.NgramServiceCrashes), Usage.faults)
        return words.line(formatString(R.string.NgramStatusRenewed, date.format(System.currentTimeMillis())))
    }

    /** One message that is changed again and again. Called apart from the screen. */
    fun status(account: Int) {
        val place = place(account)
        val words = summary(account).signed(Kind.STATUS.mark, Kind.STATUS.tag)
        val key = "statusMessage_${place.id}"
        val id = store.getInt(key, 0)
        if (id != 0 && Vault.change(account, place, id, words)) return
        val new = Vault.post(account, place, words)
        if (new == 0) return
        store.edit().putInt(key, new).apply()
        Vault.pin(account, place, new)
    }

    private fun clean(account: Int) {
        val place = place(account)
        Vault.clean(account, place, (System.currentTimeMillis() / 1000 - Service.keepDays * 86_400L).toInt(), setOf(store.getInt("statusMessage_${place.id}", 0)))
    }

    // by hand

    fun now(account: Int, kind: Kind, done: (Boolean) -> Unit) = Vault.queue.postRunnable {
        val fine = try {
            when (kind) {
                Kind.STATUS -> status(account)
                Kind.REPORT -> report(account)
                else -> backup(account)
            }
            true
        } catch (e: Exception) {
            FileLog.e(e)
            false
        }
        AndroidUtilities.runOnUIThread { done(fine) }
    }

    // a copy of the settings

    /** The file of exteraGram opens with a tap. Keys of AI services are not in it: they are secrets. */
    private fun backup(account: Int) {
        val settings = JSONObject(PreferencesUtils.getInstance().getBackup(false)).also { it.remove(CONFIG_NAME)
            // older versions kept the services here
            it.optJSONObject("pillstackconfig")?.let { old -> for (key in listOf("services", "roles", "history")) old.remove(key) }
        }
        val file = File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), PreferencesUtils.generateBackupName(null))
        file.writeText(InvisibleEncryptor.encode(settings.toString()))
        val place = place(account)
        AndroidUtilities.runOnUIThread {
            SendMessagesHelper.prepareSendingDocument(
                AccountInstance.getInstance(account), file.absolutePath, file.absolutePath, null, Kind.BACKUP.mark + " " + getString(R.string.NgramServiceBackupFile) + "\n\n#" + Kind.BACKUP.tag,
                "application/octet-stream", -place.id, null, null, null, null, null, Service.rings(Kind.BACKUP), 0, null, null, false,
            )
        }
        val own = JSONObject()
        for (section in Sections.here()) if (section.account < 0 || section.account == account) own.put(section.id, Sections.read(section))
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(own.toString().toByteArray()) }
        Vault.queue.postRunnable {
            step { Vault.write(account, place, JSONObject().put("settings", Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))) }
        }
    }

    /** False when there is no copy in the channel. */
    fun restore(account: Int, done: (Boolean) -> Unit) = Vault.queue.postRunnable {
        val found = try {
            Vault.read(account, place(account))?.let { JSONObject(it).optString("settings") }?.takeIf { it.isNotEmpty() }?.let { text ->
                JSONObject(GZIPInputStream(ByteArrayInputStream(Base64.decode(text, Base64.DEFAULT))).readBytes().decodeToString())
            }
        } catch (e: Exception) {
            FileLog.e(e)
            null
        }
        AndroidUtilities.runOnUIThread {
            if (found != null) {
                for (section in Sections.here()) if (section.account < 0 || section.account == account) found.optJSONObject(section.id)?.let { Sections.write(section, it) }
                BadgesController.notifyBadgesChanged()
                NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_CHAT)
            }
            done(found != null)
        }
    }
}
