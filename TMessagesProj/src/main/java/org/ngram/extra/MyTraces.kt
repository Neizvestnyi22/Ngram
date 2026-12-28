/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.menu
import org.ngram.look.sure
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ChatObject
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_update
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ChatActivity

/** Takes back what the user has left in a chat: their own reactions, or their own messages of a chosen kind. */
object MyTraces {
    private const val PAGE = 100
    private val DEPTHS = intArrayOf(500, 2000, 10_000, Int.MAX_VALUE)

    @JvmStatic
    fun on(chat: ChatActivity) = Features.on(Feature.MY_TRACES) && !DialogObject.isEncryptedDialog(chat.dialogId) && !chat.isThreadChat && chat.dialogId != UserConfig.getInstance(chat.currentAccount).clientUserId

    enum class Kind(val title: Int, val icon: Int, val filter: () -> TLRPC.MessagesFilter) {
        ALL(R.string.NgramTracesAll, R.drawable.msg_clear, { TLRPC.TL_inputMessagesFilterEmpty() }),
        MEDIA(R.string.NgramTracesMedia, R.drawable.msg_media, { TLRPC.TL_inputMessagesFilterPhotoVideo() }),
        FILES(R.string.NgramTracesFiles, R.drawable.msg_sendfile, { TLRPC.TL_inputMessagesFilterDocument() }),
        VOICE(R.string.NgramTracesVoice, R.drawable.msg_voicechat, { TLRPC.TL_inputMessagesFilterRoundVoice() }),
        LINKS(R.string.NgramTracesLinks, R.drawable.msg_link, { TLRPC.TL_inputMessagesFilterUrl() }),
    }

    @JvmStatic
    fun open(chat: ChatActivity) = chat.menu(
        getString(R.string.FtTraces),
        listOf<Triple<Int, Int, () -> Unit>>(Triple(R.string.NgramTracesReactions, R.drawable.msg_reactions) { depth(chat) { findReactions(chat, chat.dialogId, it) } }) +
            Kind.entries.map { kind -> Triple(kind.title, kind.icon) { age(chat, kind) } } +
            listOfNotNull(Triple(R.string.NgramTracesService, R.drawable.msg_info) { depth(chat) { findService(chat, chat.dialogId, it) } }.takeIf { mayClean(chat) }),
    )

    /** What Telegram writes itself can be deleted by those who may delete the messages of others. */
    private fun mayClean(chat: ChatActivity) = chat.currentChat.let { it == null || ChatObject.canUserDoAdminAction(it, ChatObject.ACTION_DELETE_MESSAGES) }

    private enum class Service(val title: Int) {
        PEOPLE(R.string.NgramServicePeople), PINS(R.string.NgramServicePins), POLLS(R.string.NgramServicePolls), CALLS(R.string.NgramServiceCalls), REST(R.string.NgramServiceRest)
    }

    private fun service(action: TLRPC.MessageAction?): Service? = when (action) {
        null, is TLRPC.TL_messageActionChannelCreate, is TLRPC.TL_messageActionChatCreate, is TLRPC.TL_messageActionChannelMigrateFrom, is TLRPC.TL_messageActionChatMigrateTo, is TLRPC.TL_messageActionTopicCreate -> null
        is TLRPC.TL_messageActionChatAddUser, is TLRPC.TL_messageActionChatDeleteUser, is TLRPC.TL_messageActionChatJoinedByLink, is TLRPC.TL_messageActionChatJoinedByRequest, is TLRPC.TL_messageActionContactSignUp -> Service.PEOPLE
        is TLRPC.TL_messageActionPinMessage -> Service.PINS
        is TLRPC.TL_messageActionPhoneCall, is TLRPC.TL_messageActionGroupCall, is TLRPC.TL_messageActionInviteToGroupCall, is TLRPC.TL_messageActionGroupCallScheduled -> Service.CALLS
        else -> action.javaClass.simpleName.let { if (it.contains("Poll") || it.contains("Todo")) Service.POLLS else Service.REST }
    }

    private fun findService(fragment: BaseFragment, dialog: Long, depth: Int) = ServerWork.start(fragment, getString(R.string.NgramTracesService)) {
        val peer = MessagesController.getInstance(account).getInputPeer(dialog)
        val found = LinkedHashMap<Service, ArrayList<Int>>()
        var seen = 0
        var before = 0
        while (seen < depth) {
            val page = ask { TLRPC.TL_messages_getHistory().apply { this.peer = peer; limit = PAGE; offset_id = before } } as TLRPC.messages_Messages
            if (page.messages.isEmpty()) break
            for (message in page.messages) if (message is TLRPC.TL_messageService) service(message.action)?.let { found.getOrPut(it) { ArrayList() }.add(message.id) }
            seen += page.messages.size
            before = page.messages.last().id
            say(formatString(R.string.NgramTracesSearching, seen, found.values.sumOf { it.size }))
            if (page.messages.size < PAGE || before <= 1) break
        }
        if (found.isEmpty()) return@start getString(R.string.NgramTracesNothing)
        val choices = listOf(getString(R.string.NgramServiceAll) to found.values.flatten()) + found.map { (kind, ids) -> getString(kind.title) to ids }
        AndroidUtilities.runOnUIThread {
            AlertDialog.Builder(fragment.parentActivity ?: return@runOnUIThread).setTitle(getString(R.string.NgramTracesService))
                .setItems(choices.map { (name, ids) -> name + ": " + ids.size }.toTypedArray<CharSequence>()) { _, i ->
                    val (name, ids) = choices[i]
                    AndroidUtilities.runOnUIThread {
                        fragment.sure(name, formatString(R.string.NgramTracesFoundMessages, ids.size), getString(R.string.Delete)) { deleteMessages(fragment, dialog, R.string.NgramTracesService, ids) }
                    }
                }.setNegativeButton(getString(R.string.Cancel), null).show()
        }
        null
    }

    private fun depth(chat: ChatActivity, chosen: (Int) -> Unit) = AndroidUtilities.runOnUIThread {
        AlertDialog.Builder(chat.parentActivity ?: return@runOnUIThread).setTitle(getString(R.string.NgramTracesDepth))
            .setItems(DEPTHS.map { if (it == Int.MAX_VALUE) getString(R.string.NgramTracesWhole) else formatString(R.string.NgramTracesLast, it) }.toTypedArray<CharSequence>()) { _, i -> chosen(DEPTHS[i]) }
            .setNegativeButton(getString(R.string.Cancel), null).show()
    }

    private fun mine(message: TLRPC.Message) = message.reactions?.results.orEmpty().any { it.chosen && it.reaction !is TLRPC.TL_reactionPaid }

    private fun findReactions(fragment: BaseFragment, dialog: Long, depth: Int) = ServerWork.start(fragment, getString(R.string.NgramTracesReactions)) {
        val peer = MessagesController.getInstance(account).getInputPeer(dialog)
        val found = ArrayList<Int>()
        var seen = 0
        var before = 0
        while (seen < depth) {
            val page = ask { TLRPC.TL_messages_getHistory().apply { this.peer = peer; limit = PAGE; offset_id = before } } as TLRPC.messages_Messages
            if (page.messages.isEmpty()) break
            // in short answers the server does not say which of the reactions are one's own
            val unclear = page.messages.filter { it.reactions != null && it.reactions.min && it.reactions.results.isNotEmpty() }.map { it.id }
            page.messages.filter { it.reactions?.min != true && mine(it) }.mapTo(found) { it.id }
            if (unclear.isNotEmpty()) {
                val updates = ask { TLRPC.TL_messages_getMessagesReactions().apply { this.peer = peer; id.addAll(unclear) } } as TLRPC.Updates
                for (update in updates.updates) if (update is TL_update.TL_updateMessageReactions && update.reactions?.results.orEmpty().any { it.chosen && it.reaction !is TLRPC.TL_reactionPaid }) found.add(update.msg_id)
            }
            seen += page.messages.size
            before = page.messages.last().id
            say(formatString(R.string.NgramTracesSearching, seen, found.size))
            if (page.messages.size < PAGE || before <= 1) break
        }
        val all = found.distinct()
        if (all.isEmpty()) return@start getString(R.string.NgramTracesNothing)
        AndroidUtilities.runOnUIThread {
            fragment.sure(getString(R.string.NgramTracesReactions), formatString(R.string.NgramTracesFoundReactions, all.size), getString(R.string.Remove)) { removeReactions(fragment, dialog, all) }
        }
        null
    }

    private fun removeReactions(fragment: BaseFragment, dialog: Long, ids: List<Int>) = ServerWork.start(fragment, getString(R.string.NgramTracesReactions)) {
        val controller = MessagesController.getInstance(account)
        val peer = controller.getInputPeer(dialog)
        var done = 0
        var refused = 0
        // the server answers with a wait when it is too fast; until then the pace stays quick
        for (id in ids) {
            try {
                val updates = ask { TLRPC.TL_messages_sendReaction().apply { this.peer = peer; msg_id = id } }
                if (updates is TLRPC.Updates) controller.processUpdates(updates, false)
                done++
            } catch (e: org.ngram.admin.Vault.Refused) {
                refused++
            }
            say(formatString(R.string.NgramTracesRemoving, done + refused, ids.size))
            rest(450)
        }
        result(done, refused)
    }

    private fun result(done: Int, refused: Int) = if (refused == 0) formatString(R.string.NgramTracesDone, done) else formatString(R.string.NgramTracesDonePart, done, refused)

    private fun age(chat: ChatActivity, kind: Kind) = AndroidUtilities.runOnUIThread {
        val days = intArrayOf(0, 1, 7, 30, 365)
        AlertDialog.Builder(chat.parentActivity ?: return@runOnUIThread).setTitle(getString(R.string.NgramTracesOlder))
            .setItems(days.map { if (it == 0) getString(R.string.NgramTracesAnyAge) else formatString(R.string.NgramTracesDays, it) }.toTypedArray<CharSequence>()) { _, i -> findMessages(chat, chat.dialogId, kind, days[i]) }
            .setNegativeButton(getString(R.string.Cancel), null).show()
    }

    private fun findMessages(fragment: BaseFragment, dialog: Long, kind: Kind, days: Int) = ServerWork.start(fragment, getString(kind.title)) {
        val peer = MessagesController.getInstance(account).getInputPeer(dialog)
        val found = LinkedHashSet<Int>()
        var before = 0
        while (true) {
            val page = ask {
                TLRPC.TL_messages_search().apply {
                    this.peer = peer
                    q = ""
                    filter = kind.filter()
                    from_id = TLRPC.TL_inputPeerSelf()
                    flags = flags or 1
                    limit = PAGE
                    offset_id = before
                    if (days > 0) max_date = (System.currentTimeMillis() / 1000).toInt() - days * 86_400
                }
            } as TLRPC.messages_Messages
            if (page.messages.isEmpty()) break
            page.messages.filter { it !is TLRPC.TL_messageService && it !is TLRPC.TL_messageEmpty && MessageObject.getPeerId(it.from_id) == UserConfig.getInstance(account).clientUserId || it.out && it !is TLRPC.TL_messageService }.mapTo(found) { it.id }
            before = page.messages.last().id
            say(formatString(R.string.NgramTracesFoundSoFar, found.size))
            if (page.messages.size < PAGE) break
            rest(200)
        }
        if (found.isEmpty()) return@start getString(R.string.NgramTracesNothing)
        AndroidUtilities.runOnUIThread {
            fragment.sure(getString(kind.title), formatString(R.string.NgramTracesFoundMessages, found.size), getString(R.string.Delete)) { deleteMessages(fragment, dialog, kind.title, found.toList()) }
        }
        null
    }

    private fun deleteMessages(fragment: BaseFragment, dialog: Long, title: Int, ids: List<Int>) = ServerWork.start(fragment, getString(title)) {
        val controller = MessagesController.getInstance(account)
        var done = 0
        for (part in ids.chunked(PAGE)) {
            check()
            // Telegram's own way: it also takes them off the phone, and waits by itself when the server asks to
            AndroidUtilities.runOnUIThread { controller.deleteMessages(ArrayList(part), null, null, dialog, 0, true, 0) }
            done += part.size
            say(formatString(R.string.NgramTracesRemoving, done, ids.size))
            rest(700)
        }
        result(done, 0)
    }
}
