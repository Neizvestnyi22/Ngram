/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.feed

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.ngram.extra.ExtraConfig
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.SharedConfig
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.TLRPC
import java.util.Calendar
import java.util.Date

/**
 * What Ngram adds to the news of Telegram: what is shown, in which order and how it looks. Everything is counted on the
 * phone from the posts Telegram has sent; its own ads and its choice of recommendations are not touched.
 */
object News {
    enum class Kind(val title: Int) {
        ALL(R.string.NgramNewsAll), PHOTOS(R.string.NgramNumbersPhotos), VIDEOS(R.string.NgramNumbersVideos), TEXTS(R.string.NgramNewsTexts), LONG(R.string.NgramNewsLong),
        LINKS(R.string.NgramCardUrls), FILES(R.string.NgramNumbersFiles), MUSIC(R.string.NgramNumbersMusic)
    }

    enum class Order(val title: Int) { USUAL(R.string.NgramNewsUsual), POPULAR(R.string.NgramNewsPopular), LOVED(R.string.NgramNewsLoved), IMPORTANT(R.string.NgramNewsImportantFirst) }

    enum class Rule(val title: Int) {
        ADS(R.string.NgramNewsNoAds), POLLS(R.string.NgramNewsNoPolls), GIVEAWAYS(R.string.NgramNewsNoGiveaways), BARE(R.string.NgramNewsNoBare), TWINS(R.string.NgramNewsNoTwins), SEEN(R.string.NgramNewsNoSeen)
    }

    enum class View(val title: Int, val usual: Boolean) {
        CLOCK(R.string.NgramNewsClock, false), READING(R.string.NgramNewsReading, true), COUNTS(R.string.NgramNewsCounts, true), STILL(R.string.NgramNewsStill, false),
        SAVING(R.string.NgramNewsSaving, false), CALM(R.string.NgramNewsCalm, false)
    }

    /** All that was chosen, in one object: a post is checked without a look into the preferences. */
    private class Choice(
        val only: List<String>, val important: List<String>, val rules: BooleanArray, val views: BooleanArray, val kind: Kind, val order: Order,
        val letters: Int, val daily: Int, val hours: Int, val popular: Int, val away: Map<Long, Int>, val loved: Set<Long>,
    ) {
        val filters = only.isNotEmpty() || rules.any { it } || kind != Kind.ALL || letters > 0 || daily > 0 || hours > 0 || popular > 0 || away.isNotEmpty()
    }

    @Volatile private var ready: Choice? = null

    /** Grows with every change of what is shown; the news load themselves again after it. */
    @Volatile var changes = 0
        private set

    private fun list(key: String) = ExtraConfig.text(key).split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    private fun ids(key: String) = ExtraConfig.text(key).split(' ').mapNotNullTo(LinkedHashSet()) { it.toLongOrNull() }

    private fun choice() = ready ?: Choice(
        list("news_only").map { it.lowercase() }, list("news_important").map { it.lowercase() }, BooleanArray(Rule.entries.size) { ExtraConfig.flag("news_no_${Rule.entries[it].name}", false) },
        BooleanArray(View.entries.size) { ExtraConfig.flag("news_view_${View.entries[it].name}", View.entries[it].usual) }, Kind.entries[ExtraConfig.int("news_kind", 0).coerceIn(Kind.entries.indices)],
        Order.entries[ExtraConfig.int("news_order", 0).coerceIn(Order.entries.indices)], ExtraConfig.int("news_letters", 0), ExtraConfig.int("news_daily", 0), ExtraConfig.int("news_hours", 0), ExtraConfig.int("news_popular", 0),
        away(), ids("news_loved"),
    ).also { ready = it }

    private fun put(key: String, value: Any?, filter: Boolean = true) {
        ExtraConfig.put(key, value)
        ready = null
        if (filter) synchronized(this) { bodies.clear(); days.clear(); changes++ }
    }

    val on get() = Features.on(Feature.NEWS_PLUS)

    fun rule(one: Rule) = choice().rules[one.ordinal]
    fun setRule(one: Rule, on: Boolean) = put("news_no_${one.name}", on)
    fun view(one: View) = on && choice().views[one.ordinal]
    fun setView(one: View, on: Boolean) = put("news_view_${one.name}", on, false)
    var only: List<String> get() = list("news_only"); set(value) = put("news_only", value.joinToString("\n"))
    var important: List<String> get() = list("news_important"); set(value) = put("news_important", value.joinToString("\n"))
    var kind: Kind get() = choice().kind; set(value) = put("news_kind", value.ordinal)
    var order: Order get() = choice().order; set(value) = put("news_order", value.ordinal)
    var letters: Int get() = choice().letters; set(value) = put("news_letters", value)
    var daily: Int get() = choice().daily; set(value) = put("news_daily", value)
    var hours: Int get() = choice().hours; set(value) = put("news_hours", value)
    var popular: Int get() = choice().popular; set(value) = put("news_popular", value)

    // Channels

    const val FOREVER = Int.MAX_VALUE
    private fun now() = (System.currentTimeMillis() / 1000).toInt()

    /** Channels that are away from the news for some time, on this phone only. */
    fun away(): Map<Long, Int> = ExtraConfig.text("news_away").split(' ').mapNotNull { one -> one.split(':').takeIf { it.size == 2 }?.let { (it[0].toLongOrNull() ?: return@mapNotNull null) to (it[1].toIntOrNull() ?: 0) } }.filter { it.second > now() }.toMap()
    fun send(dialog: Long, until: Int) = put("news_away", (away() - dialog + (if (until > now()) mapOf(dialog to until) else emptyMap())).entries.joinToString(" ") { "${it.key}:${it.value}" })
    fun loved(): Set<Long> = choice().loved
    fun love(dialog: Long, on: Boolean) = put("news_loved", (if (on) loved() + dialog else loved() - dialog).joinToString(" "))

    // What is shown

    private val bodies = LinkedHashMap<String, Long>()
    private val days = HashMap<String, HashSet<Long>>()

    private fun key(message: TLRPC.Message) = if (message.grouped_id != 0L) message.grouped_id else message.id.toLong()
    private fun reactions(message: TLRPC.Message) = message.reactions?.results?.sumOf { it.count } ?: 0

    private val AD = Regex("(?i)\\berid\\b|erid[:=]|#реклам|#ad\\b|#ads\\b|#sponsored|#промо\\b|#партн[её]р|на правах рекламы|рекламодатель")

    fun hides(message: TLRPC.Message): Boolean {
        if (!on) return false
        val c = choice()
        if (!c.filters) return false
        val dialog = MessageObject.getDialogId(message)
        val text = message.message.orEmpty()
        val media = message.media
        // the pictures of an album have no words of their own, so words are only asked of the one that has them
        val silent = message.grouped_id != 0L && text.isEmpty()
        if ((c.away[dialog] ?: 0) > now()) return true
        if (c.hours > 0 && message.date < now() - c.hours * 3600) return true
        if (c.rules[Rule.POLLS.ordinal] && media is TLRPC.TL_messageMediaPoll) return true
        if (c.rules[Rule.GIVEAWAYS.ordinal] && (media is TLRPC.TL_messageMediaGiveaway || media is TLRPC.TL_messageMediaGiveawayResults || media is TLRPC.TL_messageMediaPaidMedia)) return true
        if (c.popular > 0 && message.views in 1 until c.popular) return true
        if (!silent) {
            if (c.rules[Rule.BARE.ordinal] && text.isBlank() && message.rich_message == null) return true
            if (c.letters > 0 && text.length < c.letters && message.rich_message == null) return true
            if (c.rules[Rule.ADS.ordinal] && AD.containsMatchIn(text)) return true
            if (c.only.isNotEmpty() && text.lowercase().let { low -> c.only.none { it in low } }) return true
        }
        if (c.kind != Kind.ALL && !fits(message, c.kind, silent)) return true
        if (c.rules[Rule.SEEN.ordinal] && Seen.before(dialog, key(message))) return true
        if (c.daily > 0) synchronized(this) {
            val day = days.getOrPut("$dialog:${message.date / 86400}") { HashSet() }
            if (key(message) !in day) { if (day.size >= c.daily) return true; day.add(key(message)) }
        }
        return c.rules[Rule.TWINS.ordinal] && !silent && twin(text, "$dialog:${key(message)}")
    }

    private fun fits(message: TLRPC.Message, kind: Kind, silent: Boolean): Boolean {
        val media = message.media
        val document = media?.document
        val video = document != null && MessageObject.isVideoDocument(document)
        val music = document != null && MessageObject.isMusicDocument(document)
        return when (kind) {
            Kind.ALL -> true
            Kind.PHOTOS -> media is TLRPC.TL_messageMediaPhoto
            Kind.VIDEOS -> video
            Kind.TEXTS -> !silent && (media == null || media is TLRPC.TL_messageMediaEmpty || media is TLRPC.TL_messageMediaWebPage)
            Kind.LONG -> silent || message.message.orEmpty().length > 900 || message.rich_message != null
            Kind.LINKS -> media is TLRPC.TL_messageMediaWebPage || message.entities.orEmpty().any { it is TLRPC.TL_messageEntityUrl || it is TLRPC.TL_messageEntityTextUrl }
            Kind.FILES -> document != null && !video && !music && !MessageObject.isGifDocument(document) && !MessageObject.isVoiceDocument(document)
            Kind.MUSIC -> music
        }
    }

    /** The same news from another channel: nearly the same words, whatever the marks, links and signature are. */
    private fun twin(text: String, key: String): Boolean {
        val print = print(text) ?: return false
        synchronized(this) {
            for ((other, one) in bodies) if (other != key && java.lang.Long.bitCount(one xor print) <= 6) return key !in bodies
            bodies[key] = print
            if (bodies.size > 400) bodies.remove(bodies.keys.first())
        }
        return false
    }

    /** 64 votes of all pairs of words; texts that differ in a few words differ in a few votes. Too short texts have none. */
    fun print(text: String): Long? {
        val words = WORD.findAll(text.lowercase().replace(LINK, " ")).map { it.value }.toList()
        if (words.size < 10) return null
        val votes = IntArray(64)
        for (i in 0 until words.size - 1) {
            var h = -0x340d631b7bdddcdbL
            for (letter in words[i]) h = (h xor letter.code.toLong()) * 0x100000001b3L
            for (letter in words[i + 1]) h = (h xor (letter.code.toLong() shl 7)) * 0x100000001b3L
            h = h xor (h ushr 29)
            for (bit in 0 until 64) votes[bit] += if (h ushr bit and 1L == 1L) 1 else -1
        }
        var out = 0L
        for (bit in 0 until 64) if (votes[bit] > 0) out = out or (1L shl bit)
        return out
    }

    private val WORD = Regex("[\\p{L}\\p{N}]{2,}")
    private val LINK = Regex("https?://\\S+|t\\.me/\\S+|@\\w+")

    // Order

    /** How well a post was received for its size: reactions, answers and forwards against views. */
    fun score(message: TLRPC.Message): Double {
        val views = message.views.coerceAtLeast(1).toDouble()
        val warm = reactions(message) + 3.0 * (message.replies?.replies ?: 0) + 4.0 * message.forwards
        return Math.log10(views + 10) + 12 * warm / (views + 200)
    }

    /** One page of news in the chosen order; the pictures of an album stay together. */
    @JvmStatic
    fun arrange(page: ArrayList<TLRPC.Message>): ArrayList<TLRPC.Message> {
        if (!on) return page
        page.forEach { PostFilter.hides(it) }
        val c = choice()
        if (c.order == Order.USUAL) return page
        val posts = LinkedHashMap<String, ArrayList<TLRPC.Message>>()
        for (one in page) posts.getOrPut("${MessageObject.getDialogId(one)}:${key(one)}") { ArrayList() }.add(one)
        val sorted = when (c.order) {
            Order.POPULAR -> posts.values.sortedByDescending { post -> post.maxOf(::score) }
            Order.LOVED -> posts.values.sortedByDescending { MessageObject.getDialogId(it[0]) in c.loved }
            else -> posts.values.sortedByDescending { post -> post.any { marks(it.message).isNotEmpty() } }
        }
        return sorted.flatMapTo(ArrayList(page.size)) { it }
    }

    private fun marks(text: String?): ArrayList<String> {
        val important = choice().important
        if (important.isEmpty() || text.isNullOrEmpty()) return ArrayList()
        val low = text.lowercase()
        return important.filterTo(ArrayList()) { it in low }
    }

    /** Important words are lit up in the post as the words of a search are. */
    @JvmStatic
    fun mark(message: MessageObject) {
        if (!on || message.highlightedWords != null) return
        marks(message.messageOwner?.message).takeIf { it.isNotEmpty() }?.let { message.highlightedWords = it }
    }

    // Looks

    var bigger: Int
        get() = ExtraConfig.int("news_bigger", 0).also { step = it }
        set(value) { step = value; ExtraConfig.put("news_bigger", value) }
    private var step = Int.MIN_VALUE

    @JvmStatic
    fun size(): Int = if (!on) SharedConfig.fontSize else SharedConfig.fontSize + (if (step == Int.MIN_VALUE) bigger else step)

    private var cut = 0
    var lines: Int
        get() { if (cut == 0) cut = ExtraConfig.int("news_lines", 10); return cut }
        set(value) { cut = value; ExtraConfig.put("news_lines", value) }

    @JvmStatic fun cutAt(): Int = if (on) lines else 10
    @JvmStatic fun plays(): Boolean = !view(View.STILL)
    @JvmStatic fun loadsAhead(): Boolean = !view(View.SAVING) || ApplicationLoader.isConnectedToWiFi()
    @JvmStatic fun renewsItself(): Boolean = !view(View.CALM)

    /** The exact time of today's posts, and the day with the time of the older ones; null to leave the usual words. */
    @JvmStatic
    fun date(date: Int): String? {
        if (!view(View.CLOCK)) return null
        val time = Date(date * 1000L)
        val today = Calendar.getInstance()
        val then = Calendar.getInstance().apply { this.time = time }
        val clock = LocaleController.getInstance().formatterDay.format(time)
        return if (today.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR) && today.get(Calendar.YEAR) == then.get(Calendar.YEAR)) clock else LocaleController.formatShortDate(date.toLong()) + ", " + clock
    }

    /** Beside the views: reactions, answers and how long the post takes to read. */
    @JvmStatic
    fun facts(message: TLRPC.Message, views: String?): String? {
        if (views == null || !on) return views
        val out = StringBuilder(views)
        if (view(View.COUNTS)) {
            reactions(message).takeIf { it > 0 }?.let { out.append("  ♥ ").append(LocaleController.formatShortNumber(it, null)) }
            (message.replies?.replies ?: 0).takeIf { it > 0 }?.let { out.append("  ✎ ").append(LocaleController.formatShortNumber(it, null)) }
        }
        if (view(View.READING)) minutes(message.message).takeIf { it > 1 }?.let { out.append("  ").append(formatString(R.string.NgramNewsMinutes, it)) }
        return out.toString()
    }

    /** The same line without its last count; null when only the views are left. */
    @JvmStatic
    fun fewer(facts: CharSequence): CharSequence? = facts.toString().lastIndexOf("  ").takeIf { it > 0 }?.let { facts.subSequence(0, it) }

    /** People read about 1100 letters a minute. */
    fun minutes(text: String?): Int = Math.round((text?.length ?: 0) / 1100f)

    // Posts for later

    class Post(val dialog: Long, val id: Int, val channel: String, val text: String, val link: String, val date: Int)

    fun later(): List<Post> = try {
        JSONArray(ExtraConfig.text("news_later", "[]")).let { all -> List(all.length()) { all.getJSONObject(it) }.map { Post(it.getLong("d"), it.getInt("i"), it.optString("c"), it.optString("t"), it.optString("l"), it.optInt("w")) } }
    } catch (e: JSONException) {
        emptyList()
    }

    fun keepLater(all: List<Post>) = ExtraConfig.put("news_later", JSONArray(all.takeLast(300).map { JSONObject().put("d", it.dialog).put("i", it.id).put("c", it.channel).put("t", it.text).put("l", it.link).put("w", it.date) }).toString())

    fun post(message: MessageObject, link: String): Post {
        val chat = MessagesController.getInstance(message.currentAccount).getChat(-message.dialogId)
        return Post(message.dialogId, message.id, chat?.title.orEmpty(), first(message.messageOwner?.message.orEmpty()), link, message.messageOwner?.date ?: 0)
    }

    /** The first sentence, which says what a piece of news is about. */
    fun first(text: String): String {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        val end = Regex("[.!?…](?=\\s)").findAll(clean).map { it.range.last + 1 }.firstOrNull { it > 40 } ?: clean.length
        return clean.take(end.coerceAtMost(220))
    }

    /** "Subscribe", "read on", "link in the description": such words say nothing about the news itself. */
    private val CALL = Regex("(?i)подпис|підпис|подпіс|subscri|follow|абонир|abonn|suscr|реклам|скидк|знижк|промокод|ссылк|посилан|переходи|читайте|подробн|докладн")

    /** Words to look for more about the same: names first, then the longest words near the beginning. */
    fun topic(text: String?): String {
        val clean = text.orEmpty().replace(LINK, " ").replace(Regex("[@#][\\p{L}\\p{N}_]+"), " ").take(600)
        val names = ArrayList<String>()
        val words = ArrayList<String>()
        for (sentence in clean.split(Regex("(?<=[.!?…])\\s+|\n"))) {
            if (CALL.containsMatchIn(sentence)) continue
            Regex("\\p{L}[\\p{L}-]{3,}").findAll(sentence).forEachIndexed { i, one ->
                val word = one.value
                if (words.any { it.equals(word, true) }) return@forEachIndexed
                words.add(word)
                // the first word of a sentence has a capital letter anyway
                if (i > 0 && word[0].isUpperCase() && !word.all(Char::isUpperCase)) names.add(word)
            }
        }
        val first = words.take(14)
        return (names + first.sortedByDescending { it.length - first.indexOf(it) * 0.5f }).distinct().take(2).sortedBy(words::indexOf).joinToString(" ")
    }

    /** Whether a post may be among the main ones: not an advertisement and not a word or two. */
    fun weighty(message: TLRPC.Message): Boolean {
        val text = message.message.orEmpty()
        return text.count { it.isLetter() } >= 12 && !AD.containsMatchIn(text)
    }

    // Posts that were on the screen and the time spent

    object Seen {
        private const val KEPT = 3000
        private var all: LinkedHashMap<Long, Int>? = null
        private var fresh = 0

        private fun map() = all ?: LinkedHashMap<Long, Int>().also { map ->
            ExtraConfig.text("news_seen").split(' ').forEach { one -> one.split(':').takeIf { it.size == 2 }?.let { map[it[0].toLongOrNull(36) ?: return@let] = it[1].toIntOrNull(36) ?: 0 } }
            all = map
        }

        private fun mix(dialog: Long, key: Long) = (dialog * 1000003L xor key) and Long.MAX_VALUE

        /** Not in this visit: a post does not leave while it is being read. */
        fun before(dialog: Long, key: Long): Boolean = synchronized(this) { map()[mix(dialog, key)]?.let { it < now() - 900 } == true }

        fun see(dialog: Long, key: Long): Boolean = synchronized(this) {
            val map = map()
            if (map.putIfAbsent(mix(dialog, key), now()) != null) return false
            if (map.size > KEPT) map.remove(map.keys.first())
            fresh++
            true
        }

        fun save() = synchronized(this) {
            if (fresh == 0) return
            fresh = 0
            ExtraConfig.put("news_seen", map().entries.joinToString(" ") { it.key.toString(36) + ":" + it.value.toString(36) })
        }
    }

    private fun today() = Calendar.getInstance().let { it.get(Calendar.YEAR) * 1000 + it.get(Calendar.DAY_OF_YEAR) }
    private var day = 0
    private var seconds = 0f
    private var posts = 0
    private var last = 0L
    private var told = 0

    private fun load() {
        if (day == today()) return
        day = today()
        val same = ExtraConfig.int("news_day", 0) == day
        seconds = if (same) ExtraConfig.int("news_seconds", 0).toFloat() else 0f
        posts = if (same) ExtraConfig.int("news_posts", 0) else 0
        told = if (same) ExtraConfig.int("news_told", 0) else 0
    }

    val spentToday: Int get() { load(); return (seconds / 60).toInt() }
    val readToday: Int get() { load(); return posts }

    /** A gentle word after so many minutes of news in a day; 0 for never. */
    var rest: Int get() = ExtraConfig.int("news_rest", 0); set(value) = ExtraConfig.put("news_rest", value)

    /** Called while the news are on the screen; returns the minutes spent when it is time to say so. */
    @JvmStatic
    fun tick(looking: Boolean): Int {
        val now = android.os.SystemClock.elapsedRealtime()
        val gone = now - last
        last = now
        if (!looking || !on || gone > 2000) return 0
        load()
        val before = (seconds / 15).toInt()
        seconds += gone / 1000f
        if ((seconds / 15).toInt() != before) save()
        val limit = rest
        val spent = (seconds / 60).toInt()
        if (limit <= 0 || spent < limit * (told + 1)) return 0
        told = spent / limit
        save()
        return spent
    }

    private fun save() {
        ExtraConfig.put("news_day", day)
        ExtraConfig.put("news_seconds", seconds.toInt())
        ExtraConfig.put("news_posts", posts)
        ExtraConfig.put("news_told", told)
        Seen.save()
    }

    @JvmStatic
    fun see(message: MessageObject?) {
        val owner = message?.messageOwner ?: return
        if (!on || message == lastSeen) return
        lastSeen = message
        load()
        if (Seen.see(message.dialogId, key(owner))) posts++
    }

    private var lastSeen: MessageObject? = null
}
