/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.extra.ServerWork.Companion.quietly
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ChatObject
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatPluralString
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserObject
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.ProfileActivity
import java.util.Locale

/** What Telegram knows about a chat but shows nowhere together: rules, files by kind, the first message, who joined when. */
class ChatCardActivity(private val chat: Long) : BasePreferencesActivity() {
    private val counts = LinkedHashMap<Int, Int>()
    private var first: TLRPC.Message? = null
    private var created = 0
    private var joined: List<Pair<Long, Int>> = emptyList()
    private var asked = false

    override fun getTitle(): String = getString(R.string.FtChatCard)

    override fun onFragmentCreate(): Boolean {
        if (chat < 0) messagesController.loadFullChat(-chat, 0, false) else messagesController.getUser(chat)?.let { messagesController.loadFullUser(it, classGuid, false) }
        quietly {
            val peer = messagesController.getInputPeer(chat)
            val filters = KINDS.map { it.second() }
            val found = runCatching { ask { TLRPC.TL_messages_getSearchCounters().apply { this.peer = peer; this.filters.addAll(filters) } } }.getOrNull()
            val list = (found as? org.telegram.tgnet.Vector<*>)?.objects.orEmpty().filterIsInstance<TLRPC.TL_messages_searchCounter>()
            val start = runCatching { ask { TLRPC.TL_messages_getHistory().apply { this.peer = peer; offset_id = 1; add_offset = -3; limit = 3 } } }.getOrNull() as? TLRPC.messages_Messages
            AndroidUtilities.runOnUIThread {
                for (one in list) KINDS.firstOrNull { it.second().javaClass == one.filter.javaClass }?.let { if (one.count > 0) counts[it.first] = one.count }
                val oldest = start?.messages.orEmpty().filter { it.id > 0 && it.date > 0 }.minByOrNull { it.id }
                created = oldest?.takeIf { it.id == 1 }?.date ?: 0
                first = oldest
                listView?.adapter?.update(true)
            }
        }
        return super.onFragmentCreate()
    }

    private fun line(items: ArrayList<UItem>, icon: Int, name: Int, value: CharSequence?) {
        if (!value.isNullOrEmpty()) items.add(UItem.asButton(COPY, icon, getString(name), value))
    }

    private fun yes(on: Boolean) = getString(if (on) R.string.NgramYes else R.string.NgramNo)
    private fun number(count: Int) = LocaleController.formatNumber(count.toLong(), ' ')

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asHeader(DialogObject.getName(messagesController.getUserOrChat(chat))))
        if (chat < 0) group(items) else person(items)
        items.add(UItem.asShadow(getString(R.string.NgramCardCopy)))
        if (counts.isNotEmpty()) {
            items.add(UItem.asHeader(getString(R.string.NgramCardFiles)))
            for ((name, count) in counts) line(items, KIND_ICONS[name] ?: R.drawable.msg_sendfile, name, number(count))
            items.add(UItem.asShadow(null))
        }
        first?.let {
            items.add(UItem.asButton(FIRST, R.drawable.msg_calendar2, getString(R.string.NgramCardFirst), GiftDates.date(it.date)).accent())
            items.add(UItem.asShadow(null))
        }
        if (chat < 0) {
            items.add(UItem.asButton(JOINED, R.drawable.msg_contacts, getString(R.string.NgramCardJoined), if (joined.isEmpty()) "" else joined.size.toString()).accent())
            joined.forEachIndexed { i, (id, date) ->
                items.add(UItem.asFilterChat(true, id).apply { this.id = PERSON + i; subtext = GiftDates.date(date) })
            }
            items.add(UItem.asShadow(getString(R.string.NgramCardJoinedInfo)))
        }
    }

    private fun person(items: ArrayList<UItem>) {
        val user = messagesController.getUser(chat) ?: return
        val full = messagesController.getUserFull(chat)
        line(items, R.drawable.msg_info, R.string.NgramCardId, user.id.toString())
        line(items, R.drawable.msg_mention, R.string.Username, UserObject.getPublicUsername(user)?.let { "@$it" })
        line(items, R.drawable.msg_language, R.string.NgramCardLanguage, user.lang_code?.takeIf { it.isNotEmpty() }?.let { Locale.forLanguageTag(it).displayName })
        line(items, R.drawable.msg_satellite, R.string.Datacenter, user.photo?.dc_id?.takeIf { it > 0 }?.let { "DC$it" })
        full?.profile_photo?.let { photo(items, it) }
        val settings = full?.settings
        line(items, R.drawable.msg_calendar2, R.string.NgramCardAccount, settings?.registration_month)
        line(items, R.drawable.msg_calls, R.string.NgramCardCountry, settings?.phone_country?.takeIf { it.isNotEmpty() }?.let { Locale("", it).displayCountry })
        if (full != null) {
            line(items, R.drawable.msg_groups, R.string.NgramCardCommon, full.common_chats_count.takeIf { it > 0 }?.toString())
            line(items, R.drawable.msg_gift_premium, R.string.NgramCardGifts, full.stargifts_count.takeIf { it > 0 }?.toString())
            line(items, R.drawable.msg_calls, R.string.NgramCardCalls, yes(full.phone_calls_available && !full.phone_calls_private))
            line(items, R.drawable.msg_voice_unmuted, R.string.NgramCardVoices, yes(!full.voice_messages_forbidden))
            line(items, R.drawable.msg_autodelete, R.string.NgramCardTimer, full.ttl_period.takeIf { it > 0 }?.let { LocaleController.formatTTLString(it) })
        }
    }

    private fun photo(items: ArrayList<UItem>, photo: TLRPC.Photo) {
        line(items, R.drawable.msg_photos, R.string.NgramCardPhoto, photo.date.takeIf { it > 0 }?.let { GiftDates.date(it) })
    }

    private fun group(items: ArrayList<UItem>) {
        val one = messagesController.getChat(-chat) ?: return
        val full = messagesController.getChatFull(-chat)
        val channel = ChatObject.isChannelAndNotMegaGroup(one)
        line(items, R.drawable.msg_info, R.string.NgramCardId, if (ChatObject.isChannel(one)) "-100${one.id}" else "-${one.id}")
        line(items, R.drawable.msg_channel, R.string.NgramCardKind, getString(when {
            channel -> if (ChatObject.isPublic(one)) R.string.ChannelPublic else R.string.ChannelPrivate
            else -> if (ChatObject.isPublic(one)) R.string.MegaPublic else R.string.MegaPrivate
        }))
        line(items, R.drawable.msg_mention, R.string.Username, ChatObject.getPublicUsername(one)?.let { "@$it" })
        line(items, R.drawable.msg_calendar2, R.string.NgramCardCreated, created.takeIf { it > 0 }?.let { GiftDates.date(it) })
        if (!ChatObject.isNotInChat(one)) line(items, R.drawable.msg_addcontact, R.string.NgramCardEntered, one.date.takeIf { it > 0 }?.let { GiftDates.date(it) })
        line(items, R.drawable.msg_satellite, R.string.Datacenter, one.photo?.dc_id?.takeIf { it > 0 }?.let { "DC$it" })
        full?.chat_photo?.let { photo(items, it) }
        line(items, R.drawable.msg_forward, R.string.NgramCardCopying, yes(!one.noforwards))
        if (!channel) line(items, R.drawable.msg_requests, R.string.NgramCardByRequest, yes(one.join_request))
        if (full == null) return
        line(items, R.drawable.msg_contacts, R.string.NgramCardMembers, number(full.participants_count).takeIf { full.participants_count > 0 })
        line(items, R.drawable.msg_groups, R.string.NgramCardOnline, number(full.online_count).takeIf { full.online_count > 0 })
        line(items, R.drawable.msg_admins, R.string.NgramCardAdmins, full.admins_count.takeIf { it > 0 }?.toString())
        line(items, R.drawable.msg_permissions, R.string.NgramCardLimited, full.banned_count.takeIf { it > 0 }?.toString())
        line(items, R.drawable.msg_block2, R.string.NgramCardRemoved, full.kicked_count.takeIf { it > 0 }?.toString())
        line(items, R.drawable.msg_mute_period, R.string.Slowmode, full.slowmode_seconds.takeIf { it > 0 }?.let { formatPluralString("Seconds", it) })
        line(items, R.drawable.msg_autodelete, R.string.NgramCardTimer, full.ttl_period.takeIf { it > 0 }?.let { LocaleController.formatTTLString(it) })
        line(items, R.drawable.msg_view_file, R.string.NgramCardOld, yes(!full.hidden_prehistory).takeIf { !channel })
        line(items, R.drawable.msg_secret, R.string.NgramCardHidden, yes(!full.participants_hidden).takeIf { !channel })
        line(items, R.drawable.msg_gift_premium, R.string.NgramCardGifts, full.stargifts_count.takeIf { it > 0 }?.toString())
        full.linked_chat_id.takeIf { it != 0L }?.let { linked ->
            items.add(UItem.asButton(LINKED, R.drawable.msg_discussion, getString(R.string.NgramCardLinked), messagesController.getChat(linked)?.title.orEmpty()).accent())
        }
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when {
            item.id == COPY -> if (AndroidUtilities.addToClipboard(item.textValue ?: return)) BulletinFactory.of(this).createCopyBulletin(getString(R.string.TextCopied)).show()
            item.id == FIRST -> first?.let { presentFragment(ChatActivity.of(chat, it.id)) }
            item.id == LINKED -> messagesController.getChatFull(-chat)?.linked_chat_id?.let { presentFragment(ProfileActivity.of(-it)) }
            item.id == JOINED -> if (!asked) load()
            item.id >= PERSON -> joined.getOrNull(item.id - PERSON)?.let { presentFragment(ProfileActivity.of(it.first)) }
        }
    }

    private fun load() {
        asked = true
        ServerWork.start(this, getString(R.string.NgramCardJoined), wrong = R.string.NgramCardNoMembers) {
            val one = messagesController.getChat(-chat)
            val all = ArrayList<Pair<Long, Int>>()
            if (ChatObject.isChannel(one)) {
                val input = messagesController.getInputChannel(-chat)
                while (all.size < MOST) {
                    val page = ask { TLRPC.TL_channels_getParticipants().apply { channel = input; filter = TLRPC.TL_channelParticipantsRecent(); offset = all.size; limit = 200 } } as? TLRPC.TL_channels_channelParticipants ?: break
                    if (page.participants.isEmpty()) break
                    AndroidUtilities.runOnUIThread { messagesController.putUsers(page.users, false); messagesController.putChats(page.chats, false) }
                    page.participants.mapTo(all) { (it.peer?.let(org.telegram.messenger.MessageObject::getPeerId) ?: it.user_id) to it.date }
                    say(formatString(R.string.NgramNumbersRead, all.size))
                    if (all.size >= page.count) break
                    rest(300)
                }
            } else {
                val full = messagesController.getChatFull(-chat) ?: (ask { TLRPC.TL_messages_getFullChat().apply { chat_id = -chat } } as? TLRPC.TL_messages_chatFull)?.full_chat
                full?.participants?.participants?.mapTo(all) { it.user_id to it.date }
            }
            AndroidUtilities.runOnUIThread {
                joined = all.filter { it.second > 0 }.sortedByDescending { it.second }.take(300)
                listView?.adapter?.update(true)
            }
            if (all.isEmpty()) getString(R.string.NgramCardNoMembers) else null
        }
    }

    companion object {
        private const val COPY = 1
        private const val FIRST = 2
        private const val LINKED = 3
        private const val JOINED = 4
        private const val PERSON = 1000
        private const val MOST = 1000

        private val KINDS: List<Pair<Int, () -> TLRPC.MessagesFilter>> = listOf(
            R.string.NgramNumbersPhotos to { TLRPC.TL_inputMessagesFilterPhotos() }, R.string.NgramNumbersVideos to { TLRPC.TL_inputMessagesFilterVideo() },
            R.string.NgramNumbersFiles to { TLRPC.TL_inputMessagesFilterDocument() }, R.string.NgramCardUrls to { TLRPC.TL_inputMessagesFilterUrl() },
            R.string.NgramNumbersMusic to { TLRPC.TL_inputMessagesFilterMusic() }, R.string.NgramNumbersVoices to { TLRPC.TL_inputMessagesFilterVoice() },
            R.string.NgramNumbersRounds to { TLRPC.TL_inputMessagesFilterRoundVideo() }, R.string.NgramNumbersGifs to { TLRPC.TL_inputMessagesFilterGif() },
        )
        private val KIND_ICONS = mapOf(
            R.string.NgramNumbersPhotos to R.drawable.msg_photos, R.string.NgramNumbersVideos to R.drawable.msg_video, R.string.NgramCardUrls to R.drawable.msg_link,
            R.string.NgramNumbersMusic to R.drawable.msg_filled_data_music, R.string.NgramNumbersVoices to R.drawable.msg_voice_unmuted, R.string.NgramNumbersRounds to R.drawable.msg_videocall, R.string.NgramNumbersGifs to R.drawable.msg_gif,
        )

        fun on() = Features.on(Feature.CHAT_CARD)
    }
}
