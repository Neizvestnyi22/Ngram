/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.ngram.admin.Board.objects
import org.ngram.features.Feature
import org.ngram.look.Decor
import org.ngram.look.Edits
import org.ngram.look.Effect
import org.ngram.look.Frame
import org.ngram.look.Look
import org.ngram.look.Looks
import org.ngram.look.Palette
import org.ngram.look.Perk
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.DialogObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.TLRPC

/**
 * The panel from any device: a line in the private channel, such as "/badge @name team 7d", is done by the phone of the
 * author. Only the admins of the channel can write there, so it is Telegram that decides whose word it is.
 */
object Orders : NotificationCenter.NotificationCenterDelegate {
    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_orders", Context.MODE_PRIVATE) }
    private var watched = -1
    private var busy = false

    var on: Boolean
        get() = store.getBoolean("on", false)
        set(value) {
            // what was written before it was switched on is not done
            store.edit().clear().putBoolean("on", value).apply()
            if (value) maybe()
        }

    private fun place() = Admin.place?.takeIf { !it.open && Board.own != null }

    fun maybe() {
        val account = UserConfig.selectedAccount
        if (!on || place() == null || !Admin.mine(account)) return
        if (watched != account) {
            if (watched >= 0) NotificationCenter.getInstance(watched).removeObserver(this, NotificationCenter.didReceiveNewMessages)
            watched = account
            NotificationCenter.getInstance(account).addObserver(this, NotificationCenter.didReceiveNewMessages)
        }
        look(account)
    }

    override fun didReceivedNotification(id: Int, account: Int, vararg args: Any?) {
        if (id == NotificationCenter.didReceiveNewMessages && on && args[0] == place()?.let { -it.id }) AndroidUtilities.runOnUIThread({ look(account) }, 1500)
    }

    private fun look(account: Int) {
        if (busy) return
        val place = place() ?: return
        busy = true
        Vault.queue.postRunnable {
            val last = store.getInt("last", -1)
            val messages = try {
                (Vault.ask(account, TLRPC.TL_messages_getHistory().apply { peer = Vault.peer(account, place); limit = 50; min_id = maxOf(0, last) }) as TLRPC.messages_Messages).messages
            } catch (e: Exception) {
                FileLog.e(e)
                null
            }
            // marked before it is done: better once too few than twice
            if (messages != null) store.edit().putInt("last", maxOf(last, messages.maxOfOrNull { it.id } ?: 0)).apply()
            val orders = if (last < 0) emptyList() else messages.orEmpty().sortedBy { it.id }.mapNotNull { it.message?.trim() }.filter { it.startsWith("/") && it.length > 1 }
            AndroidUtilities.runOnUIThread { next(account, place, orders) }
        }
    }

    private fun next(account: Int, place: Vault.Place, orders: List<String>) {
        if (orders.isEmpty()) {
            busy = false
            return
        }
        order(account, orders[0]) { answer ->
            // a change is written down by the panel itself; the rest needs an answer
            if (answer != null) Vault.queue.postRunnable {
                try {
                    Vault.post(account, place, answer.cut(3500))
                } catch (e: Exception) {
                    FileLog.e(e)
                }
            }
            next(account, place, orders.drop(1))
        }
    }

    private val TERM = Regex("(?:\\d+[wdhmsндчмс])+", RegexOption.IGNORE_CASE)

    /** "1w2d", "3h30m", "1д12ч"; null when it is not a term. */
    internal fun seconds(text: String): Long? = if (!text.matches(TERM)) null else Regex("(\\d+)(\\D)").findAll(text.lowercase()).sumOf { (_, number, unit) ->
        (number.toLongOrNull() ?: 0).coerceAtMost(1_000_000) * when (unit) {
            "w", "н" -> 604_800
            "d", "д" -> 86_400
            "h", "ч" -> 3600
            "m", "м" -> 60
            else -> 1
        }
    }.takeIf { it > 0 }

    private operator fun MatchResult.component1() = value
    private operator fun MatchResult.component2() = groupValues[1]
    private operator fun MatchResult.component3() = groupValues[2]

    private fun named(account: Int, dialog: Long) = MessagesController.getInstance(account).getUserOrChat(dialog)?.let { DialogObject.getName(it) } ?: dialog.toString()

    private inline fun <T> find(all: Iterable<T>, words: String, names: (T) -> List<String>): T? =
        all.firstOrNull { one -> names(one).any { it.equals(words, true) } } ?: all.filter { one -> names(one).any { it.startsWith(words, true) } }.singleOrNull()

    private fun value(perk: Perk, text: String): String? = when (perk.kind) {
        Perk.Kind.TONE -> find(Palette.entries, text) { listOf(it.name, getString(it.title)) }?.name
        Perk.Kind.DECOR -> find(Decor.entries, text) { listOf(it.name, getString(it.title)) }?.name
        Perk.Kind.EFFECT -> find(Effect.entries, text) { listOf(it.name, getString(it.title)) }?.name
        Perk.Kind.FRAME -> {
            val palette = find(Palette.entries, text.substringBefore(' ')) { listOf(it.name, getString(it.title)) }
            val style = find(Frame.Style.entries, text.substringAfter(' ', "RING")) { listOf(it.name, getString(it.title)) }
            if (palette == null || style == null) null else palette.name + "." + style.name
        }
        Perk.Kind.FLAG, Perk.Kind.PHOTO -> "1"
        Perk.Kind.NUMBER -> text.filter(Char::isDigit).take(7).ifEmpty { null }
        Perk.Kind.LINKS -> Edits.link(text)
        else -> text.take(perk.longest)
    }

    private fun order(account: Int, text: String, answer: (Words?) -> Unit) {
        val name = text.substringBefore(' ').substringBefore('\n').drop(1).substringBefore('@').lowercase()
        val rest = text.drop(name.length + 1).let { if (it.startsWith("@") && !text.substringBefore(' ').endsWith("/$name")) it.substringAfter(' ', "") else it }.trim()
        fun wrong(words: String) = answer(Words("\u26A0\uFE0F " + getString(R.string.NgramOrdersWrong)).line(words))
        fun ended(result: Admin.Result) = if (result == Admin.Result.DONE) answer(null) else wrong(getString(when (result) {
            Admin.Result.NO_RIGHT -> R.string.NgramAdminNoRight
            Admin.Result.NO_NETWORK -> R.string.NgramSyncNoNetwork
            Admin.Result.HALF -> R.string.NgramVaultUnseen
            else -> R.string.NgramSyncFailed
        }))
        val board = Board.text()?.let { Looks.attempt { Board.parse(it) } }
        val now = System.currentTimeMillis() / 1000

        /** "@name words 7d" */
        fun person(then: (Long, String, Long) -> Unit) {
            val who = rest.substringBefore(' ').removePrefix("https://").removePrefix("t.me/").removePrefix("@")
            val words = rest.substringAfter(' ', "").trim()
            val term = seconds(words.substringAfterLast(' '))
            val said = if (term == null) words else words.substringBeforeLast(' ', "").trim()
            val until = if (term == null) 0 else now + term
            if (who.isEmpty()) return wrong(getString(R.string.NgramOrdersHelp))
            who.toLongOrNull()?.let { return then(it, said, until) }
            MessagesController.getInstance(account).userNameResolver.resolve(who) { id ->
                if (id == null || id == 0L || id == Long.MAX_VALUE) wrong(formatString(R.string.NgramAdminNotFound, who)) else then(id, said, until)
            }
        }
        fun told(dialog: Long, thing: String, until: Long) = "$thing\n${named(account, dialog)} $dialog" + if (until > 0) "\n" + formatString(R.string.NgramAdminUntil, TermSheet.moment(until)) else ""
        fun timed(text: String, until: Long): Any = if (until == 0L) text else JSONObject().put("v", text).put("until", until)
        fun feature(words: String) = find(Feature.entries, words) { listOf(it.name, getString(it.title)) }
        fun perk(words: String) = find(Perk.entries.filter { it != Perk.HIDDEN }, words) { listOf(it.key, getString(it.title)) }

        when (name) {
            "badge", "бейдж" -> person { dialog, words, until ->
                val ready = find(ReadyBadge.entries, words) { listOf(it.name, it.words) }
                val kind = board?.kinds?.entries?.firstOrNull { it.value.text.equals(words, true) }
                val badge = kind?.let { Board.Badge(it.value.emoji, null, until = until, kind = it.key) } ?: ready?.let { Board.Badge(it.number, null, until = until) }
                if (badge == null) wrong(formatString(R.string.NgramOrdersUnknown, words)) else Admin.giveBadge(listOf(dialog), badge, Admin.memo(dialog), told(dialog, words, until), ::ended)
            }
            "medal", "медаль" -> person { dialog, words, until ->
                val metal = Edits.metals().firstOrNull { words.endsWith(" " + it.name, true) || words.endsWith(" " + (it.value as Palette).name, true) }?.value as? Palette
                val sign = find(ReadyBadge.entries, if (metal == null) words else words.substringBeforeLast(' ')) { listOf(it.name, it.words) } ?: return@person wrong(formatString(R.string.NgramOrdersUnknown, words))
                val medal = Look.Medal(now.toString(36) + sign.number, sign.number, metal ?: Palette.GOLD, null, null, now, until)
                Admin.give(listOf(dialog), Admin.Act.PERSON, told(dialog, medal.name, until), ::ended) { one ->
                    one.put("medals", JSONArray((listOf(Look.write(medal)) + one.optJSONArray("medals").objects()).take(Look.MOST_MEDALS)))
                }
            }
            "title", "титул" -> person { dialog, words, until ->
                if (words.isEmpty()) wrong(getString(R.string.NgramOrdersHelp))
                else Admin.give(listOf(dialog), Admin.Act.PERSON, told(dialog, words, until), ::ended) { it.put(Perk.TITLE.key, timed(words.take(Perk.TITLE.longest), until)) }
            }
            "give", "дать" -> person { dialog, words, until ->
                val perk = perk(words.substringBefore('=').trim())
                val open = if (perk == null) feature(words) else null
                val value = perk?.let { one -> words.substringAfter('=', "").trim().let { if (it.isEmpty() && !one.given) Looks.CHOOSE else value(one, it) } }
                when {
                    open != null -> Admin.give(listOf(dialog), Admin.Act.PERSON, told(dialog, getString(open.title), until), ::ended) { Admin.open(it, open, until) }
                    perk == null || value.isNullOrEmpty() -> wrong(formatString(R.string.NgramOrdersUnknown, words))
                    else -> Admin.give(listOf(dialog), Admin.Act.PERSON, told(dialog, getString(perk.title) + ": " + Edits.words(perk, value), until), ::ended) { it.put(perk.key, timed(value, until)) }
                }
            }
            "take", "забрать" -> person { dialog, words, _ ->
                val badge = board?.badges?.get(dialog)?.firstOrNull { it.name.equals(words, true) }
                val medal = board?.people?.get(dialog)?.look?.medals?.firstOrNull { it.name.equals(words, true) }
                val perk = perk(words)
                val open = feature(words)
                when {
                    words.equals("all", true) || words.equals("всё", true) || words.equals("все", true) -> Admin.takeAll(dialog, told(dialog, words, 0), ::ended)
                    words.isEmpty() -> wrong(getString(R.string.NgramOrdersHelp))
                    badge != null -> Admin.takeBadge(dialog, badge, told(dialog, words, 0), ::ended)
                    medal != null -> Admin.give(listOf(dialog), Admin.Act.PERSON_TAKE, told(dialog, words, 0), ::ended) { one -> one.put("medals", JSONArray(one.optJSONArray("medals").objects().filter { it.optString("id") != medal.id })) }
                    perk != null -> Admin.give(listOf(dialog), Admin.Act.PERSON_TAKE, told(dialog, words, 0), ::ended) { it.remove(perk.key) }
                    open != null -> Admin.give(listOf(dialog), Admin.Act.PERSON_TAKE, told(dialog, words, 0), ::ended) { Admin.open(it, open, null) }
                    else -> wrong(formatString(R.string.NgramOrdersUnknown, words))
                }
            }
            "who", "кто" -> person { dialog, _, _ ->
                val one = board?.people?.get(dialog)
                val words = Words(named(account, dialog)).line(dialog.toString())
                for (badge in board?.badges?.get(dialog).orEmpty()) words.row(getString(R.string.NgramAdminBadges), badge.name.orEmpty() + if (badge.until > 0) " (" + TermSheet.moment(badge.until) + ")" else "")
                for (medal in one?.look?.medals.orEmpty()) words.row(getString(R.string.NgramGiveMedals), medal.name)
                for ((perk, value) in one?.look?.values.orEmpty()) words.row(getString(perk.title), Edits.words(perk, value.text))
                for (key in one?.open?.keys.orEmpty()) Feature.entries.find { it.name == key }?.let { words.row(getString(R.string.NgramGiveFeatures), getString(it.title)) }
                answer(words.line(Admin.memo(dialog)))
            }
            "notice", "объявление" -> {
                val title = rest.substringBefore('|').trim()
                if (title.isEmpty()) wrong(getString(R.string.NgramOrdersHelp)) else Admin.publish(Board.Notice("", 0, title, rest.substringAfter('|', "").trim(), null), ::ended)
            }
            "off", "выключить" -> {
                val term = seconds(rest.substringAfterLast(' '))
                val feature = feature(if (term == null) rest else rest.substringBeforeLast(' '))
                if (feature == null) wrong(formatString(R.string.NgramOrdersUnknown, rest))
                else Admin.switchOff(board?.off?.values.orEmpty().filter { it.feature != feature.name } + Board.Off(feature.name, null, null, if (term == null) 0 else now + term), ::ended)
            }
            "on", "включить" -> {
                val feature = feature(rest)
                if (feature == null) wrong(formatString(R.string.NgramOrdersUnknown, rest)) else Admin.switchOff(board?.off?.values.orEmpty().filter { it.feature != feature.name }, ::ended)
            }
            "update", "обновить" -> if (rest.matches(Regex("\\d+(\\.\\d+)*"))) Admin.askToUpdate(Board.Update(rest, null), ::ended) else wrong(getString(R.string.NgramOrdersHelp))
            "news", "новость" -> if (rest.isEmpty()) wrong(getString(R.string.NgramOrdersHelp)) else News.post(account, rest.substringBefore('|').trim(), rest.substringAfter('|', "").trim()) {
                if (it == Admin.Result.DONE) answer(Words("\u2705 " + getString(R.string.NgramNewsPost))) else ended(it)
            }
            "stats", "статистика" -> Admin.numbers { numbers ->
                val words = Words(getString(R.string.NgramAdminNumbers))
                    .row(getString(R.string.NgramAdminBadges), board?.badges?.size).row(getString(R.string.NgramGive), board?.people?.size).row(getString(R.string.NgramAdminNotices), board?.notices?.size)
                if (numbers != null) words.row(getString(R.string.NgramAdminStars), numbers.stars).row(getString(R.string.NgramAdminDownloaded), numbers.downloads.sumOf { it.second }).row(getString(R.string.NgramAdminIssues), numbers.issues)
                answer(words)
            }
            "help", "start", "помощь" -> answer(Words(getString(R.string.NgramOrders)).line(getString(R.string.NgramOrdersHelp)))
            else -> answer(null)
        }
    }
}
