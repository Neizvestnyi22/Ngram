/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import org.ngram.admin.Admin
import org.ngram.look.Club
import org.ngram.core.NgramCore
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.ChatObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.messenger.browser.Browser
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.Components.BulletinFactory

/** Reads the last posts of a public channel on the phone and tells what it is about. Nothing of them is kept or sent. */
object ChannelTopics {

    /** [topics] with their shares in percent, the main one first; [sure] in percent; [language] of most of the posts. */
    class Found(val topics: List<Pair<ClipsTopic, Int>>, val sure: Int, val language: String?)

    private val memory = HashMap<Long, Found>()

    fun find(account: Int, chat: TLRPC.Chat, done: (Found) -> Unit) {
        memory[chat.id]?.let {
            done(it)
            return
        }
        val controller = MessagesController.getInstance(account)
        var description = controller.getChatFull(chat.id)?.about
        var posts: List<String>? = null
        fun ready() {
            val about = description ?: return
            val all = posts ?: return
            Utilities.globalQueue.postRunnable {
                val found = read(chat.title.orEmpty(), about, all)
                AndroidUtilities.runOnUIThread {
                    // without the posts it may only have been the connection
                    if (all.isNotEmpty()) memory[chat.id] = found
                    done(found)
                }
            }
        }
        val connection = ConnectionsManager.getInstance(account)
        if (description == null) {
            val request = TLRPC.TL_channels_getFullChannel()
            request.channel = MessagesController.getInputChannel(chat)
            connection.sendRequest(request) { response, _ ->
                AndroidUtilities.runOnUIThread {
                    description = (response as? TLRPC.TL_messages_chatFull)?.full_chat?.about.orEmpty()
                    ready()
                }
            }
        }
        val request = TLRPC.TL_messages_getHistory()
        request.peer = MessagesController.getInputPeer(chat)
        request.limit = 80
        connection.sendRequest(request) { response, _ ->
            AndroidUtilities.runOnUIThread {
                posts = (response as? TLRPC.messages_Messages)?.messages.orEmpty().mapNotNull { it.message?.takeIf { text -> text.isNotBlank() } }
                ready()
            }
        }
    }

    fun read(title: String, description: String, posts: List<String>): Found {
        val numbers = NgramCore.channelTopics(title, description, posts.toTypedArray()) ?: return Found(emptyList(), 0, null)
        val topics = (1 until numbers.size step 2).mapNotNull { i -> ClipsTopic.at(numbers[i])?.let { it to numbers[i + 1] } }
        val language = (posts + description + title).mapNotNull(Clip::languageOf).filter { it.length == 2 }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        return Found(topics, numbers[0], language)
    }
}

/** The channels that this user recommends, or warns of, with their topics. The list is on the phone until the user sends it. */
object Advices {

    class Advice(val name: String, val title: String, val topics: List<ClipsTopic>, val language: String?, val good: Boolean = true, val sent: Boolean = false)

    private val preferences by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_advices", Context.MODE_PRIVATE) }

    var all: List<Advice>
        get() = try {
            val names = ClipsTopic.entries.associateBy { it.name }
            val saved = JSONArray(preferences.getString("all", null) ?: "[]")
            (0 until saved.length()).map { saved.getJSONObject(it) }.map { one ->
                Advice(one.getString("name"), one.optString("title"), one.optString("topics").split(' ').mapNotNull(names::get), one.optString("language").ifEmpty { null }, one.optBoolean("good", true), one.optBoolean("sent"))
            }
        } catch (e: Exception) {
            FileLog.e(e)
            emptyList()
        }
        private set(value) {
            val saved = JSONArray()
            for (one in value) saved.put(JSONObject().put("name", one.name).put("title", one.title).put("topics", one.topics.joinToString(" ") { it.name }).put("language", one.language.orEmpty()).put("good", one.good).put("sent", one.sent))
            preferences.edit().putString("all", saved.toString()).apply()
        }

    val waiting get() = all.filter { !it.sent }

    fun put(advice: Advice) {
        all = listOf(advice) + all.filter { !it.name.equals(advice.name, true) }.take(199)
    }

    fun remove(name: String) {
        all = all.filter { !it.name.equals(name, true) }
    }

    fun find(name: String) = all.firstOrNull { it.name.equals(name, true) }

    /** The user sees what goes out and to where. Until there is a group, a page of GitHub is filled in, and the user sends it there. */
    fun send(fragment: BaseFragment, done: () -> Unit = {}) {
        if (Offers.there(fragment.currentAccount)) return tell(fragment, done)
        val out = waiting.ifEmpty { all }.take(Picks.MOST)
        val activity = fragment.parentActivity ?: return
        if (out.isEmpty()) {
            BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info, getString(R.string.NgramClipsRecommendChoose)).show()
            return
        }
        AlertDialog.Builder(activity, fragment.resourceProvider)
            .setTitle(getString(R.string.NgramClipsRecommend))
            .setMessage(AndroidUtilities.replaceTags(formatString(R.string.NgramClipsRecommendSure, out.size)))
            .setPositiveButton(getString(R.string.Continue)) { _, _ ->
                val page = Uri.parse("https://github.com/${Admin.REPO}/issues/new").buildUpon().appendQueryParameter("title", "[feed] ${out.size}").appendQueryParameter("body", Picks.letter(out)).build()
                Browser.openUrl(activity, page, false)
                val names = out.map { it.name }.toSet()
                all = all.map { if (it.name in names) Advice(it.name, it.title, it.topics, it.language, it.good, true) else it }
                done()
            }
            .setNegativeButton(getString(R.string.Cancel), null)
            .show()
    }

    /** Through Telegram to the author of Ngram, locked: nothing else has to be signed in to. */
    private fun tell(fragment: BaseFragment, done: () -> Unit) {
        val activity = fragment.parentActivity ?: return
        val account = fragment.currentAccount
        val out = waiting.ifEmpty { all }.take(Picks.MOST_ALL)
        if (out.isEmpty()) {
            BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info, getString(R.string.NgramClipsRecommendChoose)).show()
            return
        }
        AlertDialog.Builder(activity, fragment.resourceProvider)
            .setTitle(getString(R.string.NgramClipsRecommend))
            .setMessage(AndroidUtilities.replaceTags(formatString(R.string.NgramClipsAdviceSure, out.size)))
            .setPositiveButton(getString(R.string.Send)) { _, _ ->
                Offers.send(account, Picks.lines(out)) { result ->
                    if (result == Club.Result.DONE) {
                        val names = out.map { it.name }.toSet()
                        all = all.map { if (it.name in names) Advice(it.name, it.title, it.topics, it.language, it.good, true) else it }
                        done()
                    }
                    if (fragment.parentActivity == null) return@send
                    val factory = BulletinFactory.of(fragment)
                    if (result == Club.Result.DONE) factory.createSimpleBulletin(R.raw.done, getString(R.string.NgramClipsAdviceDone)).show()
                    else factory.createErrorBulletin(getString(R.string.NgramClipsAdviceFailed)).show()
                }
            }
            .setNegativeButton(getString(R.string.Cancel), null)
            .show()
    }

    fun can(chat: TLRPC.Chat?) = chat != null && ChatObject.isChannelAndNotMegaGroup(chat) && ChatObject.isPublic(chat) && !chat.scam && !chat.fake

    /** Of any public channel, whether the user follows it or not: what is it about? */
    @JvmStatic
    @JvmOverloads
    fun ask(fragment: BaseFragment, chat: TLRPC.Chat?, done: Runnable? = null) {
        val activity = fragment.parentActivity ?: return
        if (chat == null || !can(chat)) {
            BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info, getString(R.string.NgramRecommendPrivate)).show()
            return
        }
        val name = ChatObject.getPublicUsername(chat)
        val old = find(name)
        var language = old?.language
        val sheet = TopicSheet(activity, fragment.resourceProvider, chat.title.orEmpty(), old?.topics.orEmpty(), getString(R.string.NgramRecommendSend)) { topics, now ->
            put(Advice(name, chat.title.orEmpty(), topics, language ?: Clip.languageOf(chat.title.orEmpty())?.takeIf { it.length == 2 }))
            done?.run()
            if (now) send(fragment) { done?.run() }
            else BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check, getString(R.string.NgramRecommendAdded), getString(R.string.NgramRecommendList)) { fragment.presentFragment(ClipsRecommendActivity()) }.show()
        }
        sheet.looking()
        sheet.show()
        ChannelTopics.find(fragment.currentAccount, chat) { found ->
            language = found.language ?: language
            if (sheet.isShowing) sheet.propose(found)
        }
    }

    /** From the feed of Telegram and from a profile. */
    @JvmStatic
    fun ask(fragment: BaseFragment, dialog: Long) = ask(fragment, fragment.messagesController.getChat(-dialog))

    @JvmStatic
    fun offered(account: Int, dialog: Long) = org.ngram.features.Features.on(org.ngram.features.Feature.CLIPS) && can(MessagesController.getInstance(account).getChat(-dialog))
}
