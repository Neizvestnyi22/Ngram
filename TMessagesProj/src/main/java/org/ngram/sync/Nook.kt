/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.sync

import android.util.Base64
import org.json.JSONObject
import org.ngram.admin.Vault
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.MessagesStorage
import org.telegram.messenger.NotificationsController
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.tgnet.TLRPC
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * A private channel of the user's own account with a copy of the settings. Nobody else is in it, and there is nothing to
 * sign in to: every phone with the same Telegram account finds it by the word in its first message.
 */
internal object Nook {
    private const val MARK = "ngram-sync"
    private const val WORD = "#ngramsync"
    private const val MOST = 3_000_000

    fun place(id: Long) = Vault.Place("", id, MARK)

    /** Should two phones have made one each, both take the older. */
    fun find(account: Int): Long? {
        val found = Vault.ask(account, TLRPC.TL_messages_searchGlobal().apply {
            broadcasts_only = true
            q = WORD
            filter = TLRPC.TL_inputMessagesFilterEmpty()
            offset_peer = TLRPC.TL_inputPeerEmpty()
            limit = 50
        }) as? TLRPC.messages_Messages ?: return null
        val begun = found.messages.filter { it.message.orEmpty().startsWith(WORD) }.mapNotNull { it.peer_id?.channel_id }.toSet()
        val own = found.chats.filter { it.id in begun && mine(it) }
        if (own.isEmpty()) return null
        MessagesStorage.getInstance(account).putUsersAndChats(found.users, ArrayList(own), true, true)
        AndroidUtilities.runOnUIThread { MessagesController.getInstance(account).putChats(ArrayList(own), false) }
        return own.minOf { it.id }
    }

    /** Made by this very account, and closed. */
    private fun mine(chat: TLRPC.Chat) = chat.creator && !chat.left && !chat.megagroup && chat.username.isNullOrEmpty() && chat.usernames.isNullOrEmpty()

    fun create(account: Int): Long {
        val place = Vault.create(account, null, "Ngram · " + getString(R.string.NgramSync), getString(R.string.NgramSyncChannelAbout))
        val sent = Vault.ask(account, TLRPC.TL_messages_sendMessage().apply {
            peer = Vault.peer(account, place)
            message = WORD + "\n" + getString(R.string.NgramSyncChannelAbout)
            random_id = Utilities.random.nextLong()
            no_webpage = true
            silent = true
        })
        if (sent is TLRPC.Updates) MessagesController.getInstance(account).processUpdates(sent, false)
        AndroidUtilities.runOnUIThread { NotificationsController.getInstance(account).setDialogNotificationsSettings(-place.id, 0, NotificationsController.SETTING_MUTE_FOREVER) }
        return place.id
    }

    fun delete(account: Int, id: Long) {
        val chat = MessagesController.getInstance(account).getChat(id) ?: MessagesStorage.getInstance(account).getChatSync(id) ?: return
        if (!mine(chat)) return
        val done = Vault.ask(account, TLRPC.TL_channels_deleteChannel().apply { channel = Vault.channel(account, place(id)) })
        if (done is TLRPC.Updates) Vault.apply(account, done)
    }

    // the text of a copy: packed, and closed when there is a password

    fun pack(text: String, key: Envelope.Key?): JSONObject {
        val packed = zip(text)
        return if (key == null) JSONObject().put("z", packed) else JSONObject().put("e", Envelope.close(packed, key))
    }

    fun isClosed(copy: JSONObject) = copy.has("e")

    /** Null when the password is wrong or missing. */
    fun unpack(copy: JSONObject, key: Envelope.Key?): String? {
        if (!isClosed(copy)) return unzip(copy.getString("z"))
        return key?.let { Envelope.open(copy.getString("e"), it) }?.let(::unzip)
    }

    fun zip(text: String): String {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(text.toByteArray()) }
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    fun unzip(text: String): String = GZIPInputStream(ByteArrayInputStream(Base64.decode(text, Base64.NO_WRAP))).use { input ->
        val out = ByteArrayOutputStream()
        val part = ByteArray(16_384)
        while (true) {
            val read = input.read(part)
            if (read < 0) break
            out.write(part, 0, read)
            if (out.size() > MOST) throw IOException("The copy is too long")
        }
        String(out.toByteArray())
    }
}
