/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.unwrap

import org.ngram.look.menu
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.SendMessagesHelper
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.SerializedData
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.AlertsCreator
import org.telegram.ui.Components.BulletinFactory

/** What to do with a find: a card for everybody, an ordinary message, or a card on this phone only. */
internal object Sending {

    /** Several finds of one picture: the person says which of them. */
    fun choose(chat: ChatActivity, message: MessageObject, found: List<Found>, more: (() -> Unit)?) {
        if (found.isEmpty()) {
            if (more != null) more() else BulletinFactory.of(chat).createSimpleBulletin(R.raw.chats_infotip, getString(R.string.NgramConvertNothing)).show()
            return
        }
        if (found.size == 1 && (more == null || found[0].kind.shown)) return ways(chat, message, found[0])
        val rows = found.map { Triple(R.string.NgramConvert, Cards.icon(it.kind)) { ways(chat, message, it) } } +
            listOfNotNull(more?.let { Triple(R.string.NgramConvertAi, R.drawable.msg_bot, it) })
        chat.menu(getString(R.string.NgramCardAsk), rows, found.map(Cards::name))
    }

    /** [done] is set when the card is on the screen already and its texts are final. */
    fun ways(chat: ChatActivity, message: MessageObject, found: Found, done: Boolean = false) {
        val sends = chat.chatMode == ChatActivity.MODE_DEFAULT && chat.canSendMessage()
        val edits = message.isOut && message.canEditMessage(chat.currentChat) &&
            message.messageOwner.message.orEmpty().length < MessagesController.getInstance(chat.currentAccount).captionMaxLengthLimit
        fun ready(then: (Found) -> Unit) {
            if (done) return then(found)
            Finder(chat.currentAccount, chat.parentActivity ?: return).find(Unwrap.whole(found, message)) { media, first, second, third ->
                if (chat.parentActivity == null) return@find
                if (media == null) BulletinFactory.of(chat).createErrorBulletin(getString(R.string.NgramUnwrapNothing)).show() else then(Found(found.kind, first, second, third))
            }
        }
        val rows = listOfNotNull(
            if (edits) Triple(R.string.NgramCardShare, R.drawable.msg_contacts) {
                if (done) share(chat, message, found) else Unwrap.go(chat, message, found) { share(chat, message, it) }
            } else if (sends) Triple(R.string.NgramCardShare, R.drawable.msg_contacts) { ready { card(chat, message, it) } } else null,
            if (sends) Triple(R.string.NgramCardPlain, R.drawable.msg_send) { ready { plain(chat, message, it) } } else null,
            if (!done) Triple(R.string.NgramCardMine, R.drawable.msg_views) { Unwrap.go(chat, message, found, null) } else null
        )
        if (rows.size == 1 && !done) rows[0].third() else if (rows.isNotEmpty()) chat.menu(Cards.name(found), rows)
    }

    // the photo itself becomes a card for everybody

    private fun share(chat: ChatActivity, message: MessageObject, found: Found) {
        val old = message.messageOwner.message.orEmpty()
        val carried = Carried(found.kind, found.first, found.second, found.third, old.isEmpty())
        val room = MessagesController.getInstance(chat.currentAccount).captionMaxLengthLimit - 1
        val words = old.ifEmpty { Cards.words(found).take(room) }
        edit(chat, message, Carried.MARK + words, arrayListOf<TLRPC.MessageEntity>(link(carried)).apply { addAll(moved(chat, message.messageOwner.entities, 1)) }) {
            BulletinFactory.of(chat).createSimpleBulletin(R.raw.contact_check, getString(R.string.NgramCardShared)).show()
        }
    }

    /** The photo is a photo again for everybody, with the words that were under it before. */
    fun back(chat: ChatActivity, message: MessageObject) {
        val carried = Carried.of(Carried.mark(message) ?: return)
        val own = carried == null || carried.own
        edit(chat, message, if (own) "" else message.messageOwner.message.drop(1), if (own) ArrayList() else moved(chat, message.messageOwner.entities.drop(1), -1)) {}
    }

    private fun edit(chat: ChatActivity, message: MessageObject, text: String, entities: ArrayList<TLRPC.MessageEntity>, done: () -> Unit) {
        val controller = MessagesController.getInstance(chat.currentAccount)
        val request = TLRPC.TL_messages_editMessage().apply {
            id = message.id
            peer = controller.getInputPeer(message.dialogId)
            this.message = text
            this.entities = entities
            no_webpage = true
            flags = flags or 2048 or 8
        }
        ConnectionsManager.getInstance(chat.currentAccount).sendRequest(request) { answer, error ->
            if (answer is TLRPC.Updates) controller.processUpdates(answer, false)
            AndroidUtilities.runOnUIThread {
                if (chat.parentActivity == null) return@runOnUIThread
                if (error == null) done() else AlertsCreator.processError(chat.currentAccount, error, chat, request)
            }
        }
    }

    private fun link(carried: Carried) = TLRPC.TL_messageEntityTextUrl().apply {
        offset = 0
        length = Carried.MARK.length
        url = carried.link()
    }

    private fun moved(chat: ChatActivity, entities: List<TLRPC.MessageEntity>?, by: Int): ArrayList<TLRPC.MessageEntity> = entities.orEmpty().mapNotNullTo(ArrayList()) { from ->
        if (from is TLRPC.TL_messageEntityMentionName) return@mapNotNullTo TLRPC.TL_inputMessageEntityMentionName().apply {
            offset = from.offset + by
            length = from.length
            user_id = MessagesController.getInstance(chat.currentAccount).getInputUser(from.user_id)
        }
        val data = SerializedData(from.objectSize)
        from.serializeToStream(data)
        val again = SerializedData(data.toByteArray())
        TLRPC.MessageEntity.TLdeserialize(again, again.readInt32(true), true)?.apply { offset += by }.also {
            data.cleanup()
            again.cleanup()
        }
    }

    // a message of its own

    private fun card(chat: ChatActivity, message: MessageObject, found: Found) {
        val room = MessagesController.getInstance(chat.currentAccount).maxMessageLength - 1
        val carried = Carried(found.kind, found.first, found.second, found.third, true)
        text(chat, message, Carried.MARK + Cards.words(found).take(room), arrayListOf<TLRPC.MessageEntity>(link(carried)), false)
    }

    private fun plain(chat: ChatActivity, message: MessageObject, found: Found) {
        when (found.kind) {
            Found.Kind.PLACE -> {
                val venue = TLRPC.TL_messageMediaVenue().apply {
                    geo = TLRPC.TL_geoPoint().apply {
                        lat = found.first.toDouble()
                        _long = found.second.toDouble()
                    }
                    title = found.third.substringBefore('\n')
                    address = found.third.substringAfter('\n', "").replace('\n', ' ')
                    provider = ""
                    venue_id = ""
                    venue_type = ""
                }
                send(chat) { SendMessagesHelper.SendMessageParams.of(venue, chat.dialogId, message, chat.threadMessage, null, null, true, 0, 0) }
            }
            Found.Kind.PHONE -> {
                val user = TLRPC.TL_user().apply {
                    phone = found.first.drop(1)
                    first_name = found.second.ifEmpty { found.first }
                    last_name = ""
                }
                send(chat) { SendMessagesHelper.SendMessageParams.of(user, chat.dialogId, message, chat.threadMessage, null, null, true, 0, 0) }
            }
            else -> text(chat, message, Cards.words(found).take(MessagesController.getInstance(chat.currentAccount).maxMessageLength), null, true)
        }
    }

    private fun text(chat: ChatActivity, message: MessageObject, text: String, entities: ArrayList<TLRPC.MessageEntity>?, links: Boolean) =
        send(chat) { SendMessagesHelper.SendMessageParams.of(text, chat.dialogId, message, chat.threadMessage, null, links, entities, null, null, true, 0, 0, null, false) }

    private fun send(chat: ChatActivity, params: () -> SendMessagesHelper.SendMessageParams) {
        AlertsCreator.ensurePaidMessageConfirmation(chat.currentAccount, chat.dialogId, 1) { stars ->
            SendMessagesHelper.getInstance(chat.currentAccount).sendMessage(params().apply { payStars = stars })
            AndroidUtilities.runOnUIThread { if (chat.parentActivity != null) chat.scrollToLastMessage(true, false) }
        }
    }

    /** For the invented chats of a test build. */
    fun demo(): String {
        val found = Found(Found.Kind.EVENT, "1924965000000", "Winter Jazz Night", "Cafe Luna")
        return Carried.MARK + Cards.words(found) + "\u0000" + Carried(found.kind, found.first, found.second, found.third, true).link()
    }
}
