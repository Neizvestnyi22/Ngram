/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.feed

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.look.menu
import org.ngram.ui.named
import org.ngram.extra.ReadAloud
import org.ngram.extra.Reader
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.messenger.browser.Browser
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** Everything about the news that can be chosen in Ngram. */
class NewsTuneActivity : BasePreferencesActivity() {
    private val before = PostFilter.version

    override fun getTitle(): String = getString(R.string.NgramNewsTune)

    override fun onFragmentDestroy() {
        super.onFragmentDestroy()
        if (PostFilter.version != before) com.exteragram.messenger.feed.FeedController.getInstance(currentAccount).onPostFilterChanged()
    }

    private fun some(value: Int, unit: Int) = if (value == 0) getString(R.string.NgramNewsAny) else formatString(unit, value)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asHeader(formatString(R.string.NgramNewsToday, News.readToday, News.spentToday)))
        if (messagesController.newsFeedAllowed()) items.add(UItem.asButton(JOIN, R.drawable.msg_addbot, getString(R.string.NgramJoinWhere), getString(JoinWhere.titles[JoinWhere.first])))
        items.add(UItem.asButton(LATER, R.drawable.msg_saved, getString(R.string.NgramNewsLater), "${News.later().size}"))
        items.add(UItem.asButton(REST, R.drawable.msg_recent, getString(R.string.NgramNewsRest), some(News.rest, R.string.NgramMinutes)))
        items.add(UItem.asShadow(getString(R.string.NgramNewsRestInfo)))
        items.add(UItem.asHeader(getString(R.string.NgramNewsWhat)))
        items.add(UItem.asButton(KIND, R.drawable.msg_media, getString(R.string.NgramCardKind), getString(News.kind.title)))
        items.add(UItem.asButton(ORDER, R.drawable.msg_list, getString(R.string.NgramNewsOrder), getString(News.order.title)))
        items.add(UItem.asButton(WORDS, R.drawable.msg_block2, getString(R.string.NgramClipsBlocked), "${PostFilter.words.size}"))
        items.add(UItem.asButton(ONLY, R.drawable.msg_search, getString(R.string.NgramNewsOnly), "${News.only.size}"))
        items.add(UItem.asButton(IMPORTANT, R.drawable.msg_fave, getString(R.string.NgramNewsImportant), "${News.important.size}"))
        items.add(UItem.asShadow(getString(R.string.NgramNewsWordsInfo)))
        items.add(UItem.asHeader(getString(R.string.NgramNewsHide)))
        items.add(uCheck(REPOSTS, getString(R.string.NgramPostNoReposts), PostFilter.hideReposts, searchable = false))
        items.add(uCheck(TEXT_ONLY, getString(R.string.NgramPostNoText), PostFilter.hideTextOnly, searchable = false))
        News.Rule.entries.forEach { items.add(uCheck(RULE + it.ordinal, getString(it.title), News.rule(it), searchable = false)) }
        items.add(UItem.asButton(LETTERS, R.drawable.msg_edit, getString(R.string.NgramNewsShorter), some(News.letters, R.string.NgramNewsLetters)))
        items.add(UItem.asButton(DAILY, R.drawable.msg_channel, getString(R.string.NgramNewsDaily), some(News.daily, R.string.NgramNewsPosts)))
        items.add(UItem.asButton(HOURS, R.drawable.msg_calendar2, getString(R.string.NgramNewsOlder), some(News.hours, R.string.NgramNewsHoursShort)))
        items.add(UItem.asButton(POPULAR, R.drawable.msg_stats, getString(R.string.NgramNewsViews), some(News.popular, R.string.NgramNewsViewsShort)))
        items.add(UItem.asShadow(getString(R.string.NgramPostFilterInfo)))
        channels(items, News.loved().toList(), LOVED, R.string.NgramNewsLovedList) { null }
        channels(items, News.away().keys.toList(), AWAY, R.string.NgramNewsAwayList) { id -> News.away()[id]?.let { if (it == News.FOREVER) getString(R.string.NgramNewsForever) else LocaleController.formatDateTime(it.toLong(), true) } }
        items.add(UItem.asHeader(getString(R.string.NgramNewsLooks)))
        items.add(UItem.asIntSlideView(1, -4, News.bigger, 8, { if (it > 0) "+$it" else "$it" }) { News.bigger = it }.named { formatString(R.string.NgramNewsTextSize, it) })
        items.add(UItem.asButton(LINES, R.drawable.msg_list, getString(R.string.NgramNewsLines), if (News.lines > 500) getString(R.string.NgramNewsWhole) else "${News.lines}"))
        News.View.entries.forEach { items.add(uCheck(VIEW + it.ordinal, getString(it.title), News.view(it), searchable = false)) }
        items.add(UItem.asShadow(null))
    }

    private fun channels(items: ArrayList<UItem>, all: List<Long>, first: Int, title: Int, about: (Long) -> CharSequence?) {
        if (all.isEmpty()) return
        items.add(UItem.asHeader(getString(title)))
        all.forEachIndexed { i, id -> items.add(UItem.asFilterChat(true, id).apply { this.id = first + i; subtext = about(id) ?: getString(R.string.NgramNewsTapToTake) }) }
        items.add(UItem.asShadow(getString(R.string.NgramNewsTapToTake)))
    }

    private fun renew() { listView?.adapter?.update(true) }

    /** What the row [item] says on its right is the present choice. */
    private fun choose(item: UItem, title: Int, names: List<String>, done: (Int) -> Unit) {
        org.ngram.ui.Pick.one(context, resourceProvider, getString(title), names, names.indexOf(item.textValue?.toString())) {
            done(it)
            renew()
        }?.show()
    }

    private fun number(item: UItem, title: Int, unit: Int, values: IntArray, done: (Int) -> Unit) = choose(item, title, values.map { some(it, unit) }) { done(values[it]) }

    private fun words(title: Int, now: List<String>, done: (List<String>) -> Unit) = org.ngram.ui.WordsDialog.show(this, getString(title), now.joinToString(", ")) { done(org.ngram.clips.ClipsConfig.split(it)); renew() }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            JOIN -> choose(item, R.string.NgramJoinWhere, JoinWhere.titles.map(::getString)) { JoinWhere.first = it }
            LATER -> presentFragment(NewsLaterActivity())
            REST -> number(item, R.string.NgramNewsRest, R.string.NgramMinutes, intArrayOf(0, 10, 15, 20, 30, 45, 60, 90)) { News.rest = it }
            KIND -> choose(item, R.string.NgramCardKind, News.Kind.entries.map { getString(it.title) }) { News.kind = News.Kind.entries[it] }
            ORDER -> choose(item, R.string.NgramNewsOrder, News.Order.entries.map { getString(it.title) }) { News.order = News.Order.entries[it] }
            WORDS -> words(R.string.NgramClipsBlocked, PostFilter.words) { PostFilter.words = it }
            ONLY -> words(R.string.NgramNewsOnly, News.only) { News.only = it }
            IMPORTANT -> words(R.string.NgramNewsImportant, News.important) { News.important = it }
            REPOSTS -> toggleBooleanSettingAndRefresh(item) { PostFilter.hideReposts = it }
            TEXT_ONLY -> toggleBooleanSettingAndRefresh(item) { PostFilter.hideTextOnly = it }
            LETTERS -> number(item, R.string.NgramNewsShorter, R.string.NgramNewsLetters, intArrayOf(0, 30, 60, 100, 200, 400, 800)) { News.letters = it }
            DAILY -> number(item, R.string.NgramNewsDaily, R.string.NgramNewsPosts, intArrayOf(0, 1, 2, 3, 5, 10, 20)) { News.daily = it }
            HOURS -> number(item, R.string.NgramNewsOlder, R.string.NgramNewsHoursShort, intArrayOf(0, 3, 6, 12, 24, 48, 72, 168)) { News.hours = it }
            POPULAR -> number(item, R.string.NgramNewsViews, R.string.NgramNewsViewsShort, intArrayOf(0, 100, 500, 1000, 5000, 10000, 50000, 100000)) { News.popular = it }
            LINES -> LINE.let { all -> choose(item, R.string.NgramNewsLines, all.map { if (it > 500) getString(R.string.NgramNewsWhole) else "$it" }) { News.lines = all[it] } }
            in RULE until RULE + News.Rule.entries.size -> toggleBooleanSettingAndRefresh(item) { on -> News.setRule(News.Rule.entries[item.id - RULE], on) }
            in VIEW until VIEW + News.View.entries.size -> toggleBooleanSettingAndRefresh(item) { on -> News.setView(News.View.entries[item.id - VIEW], on) }
            in LOVED until AWAY -> { News.loved().toList().getOrNull(item.id - LOVED)?.let { News.love(it, false) }; renew() }
            in AWAY until AWAY + 100000 -> { News.away().keys.toList().getOrNull(item.id - AWAY)?.let { News.send(it, 0) }; renew() }
        }
    }

    private companion object {
        val LINE = intArrayOf(3, 5, 10, 20, 40, 1000)
        const val LATER = 1
        const val REST = 2
        const val KIND = 3
        const val ORDER = 4
        const val WORDS = 5
        const val ONLY = 6
        const val IMPORTANT = 7
        const val REPOSTS = 8
        const val TEXT_ONLY = 9
        const val LETTERS = 10
        const val DAILY = 11
        const val HOURS = 12
        const val POPULAR = 13
        const val LINES = 14
        const val JOIN = 15
        const val RULE = 100
        const val VIEW = 200
        const val LOVED = 100000
        const val AWAY = 200000
    }
}

private fun open(screen: BaseFragment, post: News.Post) {
    val args = android.os.Bundle()
    args.putLong("chat_id", -post.dialog)
    args.putInt("message_id", post.id)
    if (screen.messagesController.getChat(-post.dialog) == null) Browser.openUrl(screen.parentActivity ?: return, post.link)
    else if (screen.messagesController.checkCanOpenChat(args, screen)) screen.presentFragment(ChatActivity(args))
}

/** Posts put aside to be read when there is time; kept on this phone, nothing is sent to anybody. */
class NewsLaterActivity : BasePreferencesActivity() {
    override fun getTitle(): String = getString(R.string.NgramNewsLater)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val all = News.later().reversed()
        all.forEachIndexed { i, one ->
            items.add(UItem.asFilterChat(true, one.dialog).apply { id = 1 + i; subtext = one.text.ifEmpty { one.link } })
        }
        items.add(UItem.asShadow(getString(if (all.isEmpty()) R.string.NgramNewsLaterNone else R.string.NgramNewsLaterInfo)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        News.later().reversed().getOrNull(item.id - 1)?.let { open(this, it) }
    }

    override fun onLongClick(item: UItem, view: View, position: Int, x: Float, y: Float): Boolean {
        val all = News.later().reversed()
        val one = all.getOrNull(item.id - 1) ?: return false
        News.keepLater(all.filter { it !== one }.reversed())
        listView?.adapter?.update(true)
        return true
    }
}

/** The main things of the posts that are loaded: the best received ones, each said once, a sentence for each. */
class NewsDigestActivity(posts: List<MessageObject>, link: (MessageObject) -> String) : BasePreferencesActivity() {
    private val main: List<News.Post>

    init {
        val good = posts.filter { it.messageOwner != null && News.weighty(it.messageOwner) }
        val fresh = good.filter { it.messageOwner.date > System.currentTimeMillis() / 1000 - 86400 }
        val prints = ArrayList<Long>()
        main = fresh.ifEmpty { good }.sortedByDescending { News.score(it.messageOwner) }.filter { one ->
            val print = News.print(one.messageOwner.message) ?: return@filter true
            prints.none { java.lang.Long.bitCount(it xor print) <= 6 }.also { if (it) prints.add(print) }
        }.take(20).map { News.post(it, link(it)) }
    }

    override fun getTitle(): String = getString(R.string.NgramNewsDigest)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        if (main.isNotEmpty()) {
            items.add(UItem.asButton(SPEAK, R.drawable.msg_voice_speaker, getString(if (NewsVoice.speaking) R.string.NgramNewsStop else R.string.NgramNewsListen)).accent())
            items.add(UItem.asShadow(null))
        }
        main.forEachIndexed { i, one -> items.add(UItem.asFilterChat(true, one.dialog).apply { id = ONE + i; subtext = one.text }) }
        items.add(UItem.asShadow(getString(if (main.isEmpty()) R.string.NgramNewsDigestNone else R.string.NgramNewsDigestInfo)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id == SPEAK) {
            if (NewsVoice.speaking) NewsVoice.stop() else NewsVoice.speak(this, main.map { it.channel + ". " + it.text })
            listView?.adapter?.update(true)
        } else main.getOrNull(item.id - ONE)?.let { open(this, it) }
    }

    override fun onFragmentDestroy() {
        NewsVoice.stop()
        super.onFragmentDestroy()
    }

    private companion object {
        const val SPEAK = 1
        const val ONE = 100
    }
}

/** Reads posts aloud with the voices of the phone. */
object NewsVoice {
    private var posts: Iterator<String>? = null
    val speaking get() = posts != null

    fun stop() {
        if (posts == null) return
        posts = null
        Reader.stop()
    }

    fun speak(screen: BaseFragment, posts: List<String>) {
        ReadAloud.close()
        val texts = posts.map { ReadAloud.words(it, emptyList()) }.filter { it.isNotEmpty() }.take(40).iterator()
        if (!texts.hasNext()) return
        Reader.start({
            stop()
            BulletinFactory.of(screen).createErrorBulletin(getString(R.string.NgramSpeakNone)).show()
        }, { if (Reader.open && !Reader.speaking && !Reader.paused && !texts.hasNext()) stop() }, { if (texts.hasNext()) texts.next() else null })
        this.posts = texts
    }
}

/** What else can be done with a post of the news. */
object NewsMore {
    interface Host {
        fun link(message: MessageObject): String
        fun loaded(): List<MessageObject>
        fun find(words: String)
        fun readAll()
        fun renew()
    }

    /** [message] is null when it is opened for the whole screen. */
    @JvmStatic
    fun open(screen: BaseFragment, message: MessageObject?, added: Boolean, host: Host) {
        if (!News.on) { screen.presentFragment(PostFilterActivity()); return }
        val dialog = message?.dialogId ?: 0
        val text = message?.messageOwner?.message.orEmpty()
        fun told(icon: Int, words: String) { BulletinFactory.of(screen).createSimpleBulletin(icon, words).show() }
        fun away(seconds: Int) {
            News.send(dialog, if (seconds == 0) News.FOREVER else (System.currentTimeMillis() / 1000).toInt() + seconds)
            host.renew()
            told(R.raw.ic_ban, getString(R.string.NgramNewsAwayDone))
        }
        val loved = dialog in News.loved()
        val free = message != null && !message.messageOwner.noforwards && !screen.messagesController.isPeerNoForwards(dialog)
        val choices = listOfNotNull<Triple<Int, Int, () -> Unit>>(
            Triple(R.string.NgramNewsLaterAdd, R.drawable.msg_saved) { News.keepLater(News.later().filterNot { it.dialog == dialog && it.id == message!!.id } + News.post(message!!, host.link(message))); told(R.raw.saved_messages, getString(R.string.NgramNewsLaterDone)) }.takeIf { message != null },
            (if (NewsVoice.speaking) Triple(R.string.NgramNewsStop, R.drawable.msg_cancel) { NewsVoice.stop() } else Triple(R.string.NgramNewsListenHere, R.drawable.msg_voice_speaker) {
                val all = host.loaded()
                NewsVoice.speak(screen, all.drop(all.indexOf(message).coerceAtLeast(0)).map { (screen.messagesController.getChat(-it.dialogId)?.title?.plus(". ")).orEmpty() + it.messageOwner?.message.orEmpty() })
                told(R.raw.chats_infotip, getString(R.string.NgramNewsListening))
            }),
            Triple(R.string.NgramNewsDigest, R.drawable.msg_list) { screen.presentFragment(NewsDigestActivity(host.loaded(), host::link)); Unit },
            Triple(R.string.NgramNewsSimilar, R.drawable.msg_search) { host.find(News.topic(text)) }.takeIf { News.topic(text).isNotEmpty() && message != null },
            Triple(R.string.Copy, R.drawable.msg_copy) { AndroidUtilities.addToClipboard(text); told(R.raw.copy, getString(R.string.TextCopied)) }.takeIf { free && text.isNotEmpty() },
            Triple(R.string.FtPostFile, R.drawable.msg_download) { org.ngram.extra.PostFile.save(screen, message!!) }.takeIf { message != null && org.ngram.extra.PostFile.on(message) },
            Triple(if (loved) R.string.NgramNewsUnlove else R.string.NgramNewsLove, if (loved) R.drawable.msg_unfave else R.drawable.msg_fave) { News.love(dialog, !loved); told(R.raw.contact_check, getString(if (loved) R.string.NgramNewsUnloveDone else R.string.NgramNewsLoveDone)) }.takeIf { message != null },
            Triple(R.string.NgramNewsAwayDay, R.drawable.msg_recent) { away(86400) }.takeIf { message != null },
            Triple(R.string.NgramNewsAwayWeek, R.drawable.msg_calendar2) { away(7 * 86400) }.takeIf { message != null },
            Triple(R.string.NgramNewsAwayAlways, R.drawable.msg_block2) { away(0) }.takeIf { message != null },
            Triple(R.string.NgramNewsReadAll, R.drawable.msg_markread) { host.readAll() }.takeIf { added },
            Triple(R.string.NgramNewsLater, R.drawable.msg_archive) { screen.presentFragment(NewsLaterActivity()); Unit }.takeIf { News.later().isNotEmpty() },
            Triple(R.string.NgramNewsTune, R.drawable.msg_settings) { screen.presentFragment(NewsTuneActivity()); Unit },
        )
        AndroidUtilities.runOnUIThread({ screen.menu(getString(R.string.NgramNewsMore), choices) }, 220)
    }

    @JvmStatic
    fun rest(screen: BaseFragment, minutes: Int) = BulletinFactory.of(screen).createSimpleBulletin(R.raw.chats_infotip, formatString(R.string.NgramNewsRestNow, minutes)).show()
}
