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

    override fun getTitle(): String = getString(if (chat > 0) R.string.NgramAboutPerson else if (ChatObject.isChannelAndNotMegaGroup(messagesController.getChat(-chat))) R.string.NgramAboutChannel else R.string.NgramAboutGroup)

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
                if (fragmentView != null) listView?.adapter?.update(true)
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

    /** Every row that is shown, so that all can be copied at once. */
    private fun part(items: ArrayList<UItem>, title: Int, fill: () -> Unit) {
        val before = items.size
        fill()
        if (items.size == before) return
        items.add(before, UItem.asHeader(getString(title)))
        items.add(UItem.asShadow(null))
    }

    private fun person(items: ArrayList<UItem>) {
        val user = messagesController.getUser(chat) ?: return
        val full = messagesController.getUserFull(chat)
        val settings = full?.settings
        line(items, R.drawable.msg_info, R.string.NgramCardId, user.id.toString())
        line(items, R.drawable.msg_mention, R.string.Username, UserObject.getPublicUsername(user)?.let { "@$it" })
        val more = user.usernames.orEmpty().mapNotNull { it.username }.filter { it.isNotEmpty() && it != UserObject.getPublicUsername(user) }
        line(items, R.drawable.msg_mention, R.string.NgramCardNames, more.joinToString { "@$it" })
        line(items, R.drawable.msg_calendar2, R.string.NgramCardAccount, settings?.registration_month)
        line(items, R.drawable.msg_calls, R.string.NgramCardCountry, settings?.phone_country?.takeIf { it.isNotEmpty() }?.let { Locale("", it).displayCountry })
        line(items, R.drawable.msg_language, R.string.NgramCardLanguage, user.lang_code?.takeIf { it.isNotEmpty() }?.let { Locale.forLanguageTag(it).displayName })
        line(items, R.drawable.msg_satellite, R.string.Datacenter, user.photo?.dc_id?.takeIf { it > 0 }?.let { "DC$it" })
        val signs = listOfNotNull(
            R.string.NgramCardPremium.takeIf { user.premium }, R.string.NgramCardVerified.takeIf { user.verified }, R.string.NgramCardScam.takeIf { user.scam }, R.string.NgramCardFake.takeIf { user.fake },
            R.string.NgramCardMutual.takeIf { user.mutual_contact }, R.string.NgramCardContact.takeIf { user.contact && !user.mutual_contact }, R.string.NgramCardBlocked.takeIf { full?.blocked == true },
        )
        line(items, R.drawable.msg_premium_badge, R.string.NgramCardSigns, signs.joinToString { getString(it) })
        line(items, R.drawable.msg_report, R.string.NgramCardReason, user.restriction_reason.orEmpty().mapNotNull { it.text }.distinct().joinToString())
        items.add(UItem.asShadow(null))
        part(items, R.string.NgramCardLife) {
            if (!user.bot) line(items, R.drawable.msg_recent, R.string.NgramCardSeen, LocaleController.formatUserStatus(currentAccount, user))
            full?.birthday?.let { day ->
                val one = Birthdays.from(user.id, day) ?: return@let
                val next = one.next(java.time.LocalDate.now())
                line(items, R.drawable.msg_calendar2, R.string.NgramCardBirthday, listOfNotNull("%02d.%02d".format(day.day, day.month) + if (day.year > 0) ".${day.year}" else "", if (day.year > 0) formatPluralString("Years", next.year - day.year - if (next == java.time.LocalDate.now()) 0 else 1) else null).joinToString(" · "))
            }
            line(items, R.drawable.msg_edit, R.string.NgramCardRenamed, settings?.name_change_date?.takeIf { it > 0 }?.let { GiftDates.date(it) })
            line(items, R.drawable.msg_photos, R.string.NgramCardRephoto, settings?.photo_change_date?.takeIf { it > 0 }?.let { GiftDates.date(it) })
            full?.profile_photo?.let { photo(items, it) }
            line(items, R.drawable.msg_gift_premium, R.string.NgramCardGifts, full?.stargifts_count?.takeIf { it > 0 }?.toString())
            line(items, R.drawable.msg_stats, R.string.NgramCardRating, full?.stars_rating?.takeIf { it.level > 0 }?.let { "${it.level} · ⭐ " + LocaleController.formatNumber(it.stars, ' ') })
        }
        if (full != null) part(items, R.string.NgramCardAllows) {
            if (!user.bot) {
                val price = full.send_paid_messages_stars
                line(items, R.drawable.msg_msgbubble3, R.string.NgramCardWrites, if (price > 0) "⭐ $price" else getString(if (full.contact_require_premium) R.string.NgramCardPremiumOnly else R.string.LastSeenEverybody))
                line(items, R.drawable.msg_calls, R.string.NgramCardCalls, yes(full.phone_calls_available && !full.phone_calls_private))
                line(items, R.drawable.msg_videocall, R.string.NgramCardVideoCalls, yes(full.video_calls_available && !full.phone_calls_private))
                line(items, R.drawable.msg_voice_unmuted, R.string.NgramCardVoices, yes(!full.voice_messages_forbidden))
                line(items, R.drawable.msg_markread, R.string.NgramCardReadTime, yes(!full.read_dates_private))
            }
            line(items, R.drawable.msg_autodelete, R.string.NgramCardTimer, full.ttl_period.takeIf { it > 0 }?.let { LocaleController.formatTTLString(it) })
        }
        if (user.bot) part(items, R.string.NgramCardBot) {
            line(items, R.drawable.msg_contacts, R.string.NgramCardBotUsers, user.bot_active_users.takeIf { it > 0 }?.let(::number))
            line(items, R.drawable.msg_groups, R.string.NgramCardBotGroups, yes(!user.bot_nochats))
            line(items, R.drawable.msg_views, R.string.NgramCardBotReads, yes(user.bot_chat_history))
            line(items, R.drawable.msg_search, R.string.NgramCardBotInline, yes(!user.bot_inline_placeholder.isNullOrEmpty()))
            line(items, R.drawable.msg_list, R.string.NgramCardBotCommands, full?.bot_info?.commands?.size?.takeIf { it > 0 }?.toString())
        }
        full?.personal_channel_id?.takeIf { it != 0L }?.let { items.add(UItem.asButton(OWN_CHANNEL, R.drawable.msg_channel, getString(R.string.NgramCardChannel), messagesController.getChat(it)?.title.orEmpty()).accent()) }
        full?.common_chats_count?.takeIf { it > 0 }?.let { items.add(UItem.asButton(COMMON, R.drawable.msg_groups, getString(R.string.NgramCardCommon), it.toString()).accent()) }
        common.forEachIndexed { i, one -> items.add(UItem.asFilterChat(true, -one.id).apply { id = SHARED + i }) }
        if (Birthdays.on() && !user.bot && !UserObject.isUserSelf(user) && Birthdays.from(user.id, full?.birthday) != null && Birthdays.all(currentAccount).none { it.user == user.id }) items.add(UItem.asButton(BIRTHDAY, R.drawable.msg_calendar2, getString(R.string.NgramCardKeepBirthday)).accent())
        items.add(UItem.asButton(ALL, R.drawable.msg_copy, getString(R.string.NgramCardAll)).accent())
    }

    private var common: List<TLRPC.Chat> = emptyList()

    /** The groups that both are in, newest first as Telegram gives them. */
    private fun loadCommon() {
        val user = messagesController.getInputUser(chat)
        quietly {
            val found = runCatching { ask { TLRPC.TL_messages_getCommonChats().apply { user_id = user; limit = 100 } } }.getOrNull() as? TLRPC.messages_Chats ?: return@quietly
            AndroidUtilities.runOnUIThread {
                messagesController.putChats(found.chats, false)
                common = found.chats.toList()
                if (fragmentView != null) listView?.adapter?.update(true)
            }
        }
    }

    private fun copyAll() {
        val rows = ArrayList<UItem>().also { if (chat > 0) person(it) else group(it) }
        val text = DialogObject.getName(messagesController.getUserOrChat(chat)) + "\n" + rows.filter { it.id == COPY }.joinToString("\n") { "${it.text}: ${it.textValue}" }
        if (AndroidUtilities.addToClipboard(text)) BulletinFactory.of(this).createCopyBulletin(getString(R.string.TextCopied)).show()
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
        val signs = listOfNotNull(R.string.NgramCardVerified.takeIf { one.verified }, R.string.NgramCardScam.takeIf { one.scam }, R.string.NgramCardFake.takeIf { one.fake }, R.string.NgramCardForum.takeIf { one.forum }, R.string.NgramCardSigned.takeIf { one.signatures })
        line(items, R.drawable.msg_premium_badge, R.string.NgramCardSigns, signs.joinToString { getString(it) })
        line(items, R.drawable.msg_mention, R.string.NgramCardNames, one.usernames.orEmpty().mapNotNull { it.username }.filter { it.isNotEmpty() && it != ChatObject.getPublicUsername(one) }.joinToString { "@$it" })
        line(items, R.drawable.msg_report, R.string.NgramCardReason, one.restriction_reason.orEmpty().mapNotNull { it.text }.distinct().joinToString())
        line(items, R.drawable.msg_stats, R.string.NgramCardLevel, one.level.takeIf { it > 0 }?.toString())
        line(items, R.drawable.msg_msgbubble3, R.string.NgramCardWrites, one.send_paid_messages_stars.takeIf { it > 0 }?.let { "⭐ $it" })
        items.add(UItem.asButton(ALL, R.drawable.msg_copy, getString(R.string.NgramCardAll)).accent())
        if (full == null) return
        line(items, R.drawable.msg_reactions, R.string.NgramCardReactions, getString(if (full.available_reactions == null || full.available_reactions is TLRPC.TL_chatReactionsNone) R.string.NgramCardReactionsNone else if (full.available_reactions is TLRPC.TL_chatReactionsAll) R.string.NgramCardReactionsAll else R.string.NgramCardReactionsSome))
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
            item.id == ALL -> copyAll()
            item.id == COMMON -> if (common.isEmpty()) loadCommon()
            item.id == OWN_CHANNEL -> messagesController.getUserFull(chat)?.personal_channel_id?.let { presentFragment(ProfileActivity.of(-it)) }
            item.id == BIRTHDAY -> {
                Birthdays.from(chat, messagesController.getUserFull(chat)?.birthday)?.let { Birthdays.put(currentAccount, listOf(it)) }
                if (fragmentView != null) listView?.adapter?.update(true)
                BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(R.string.NgramCardBirthdayKept)).show()
            }
            item.id in SHARED until SHARED + 100 -> common.getOrNull(item.id - SHARED)?.let { presentFragment(ChatActivity.of(-it.id)) }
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
                if (fragmentView != null) listView?.adapter?.update(true)
            }
            if (all.isEmpty()) getString(R.string.NgramCardNoMembers) else null
        }
    }

    companion object {
        private const val COPY = 1
        private const val FIRST = 2
        private const val LINKED = 3
        private const val JOINED = 4
        private const val ALL = 5
        private const val COMMON = 6
        private const val OWN_CHANNEL = 7
        private const val BIRTHDAY = 8
        private const val SHARED = 100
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
