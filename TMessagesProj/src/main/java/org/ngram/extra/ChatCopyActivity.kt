/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import java.io.File
import org.ngram.look.Field
import org.ngram.look.fields
import org.ngram.ui.Cards
import org.ngram.ui.Pick
import org.telegram.messenger.AccountInstance
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MediaController
import org.telegram.messenger.R
import org.telegram.messenger.SendMessagesHelper
import org.telegram.messenger.UserConfig
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** How a chat is saved; [dialog] 0 is for all chats at once. */
class ChatCopyActivity(private val dialog: Long) : BasePreferencesActivity() {
    constructor() : this(0L)

    private enum class Kind(val title: Int, val usual: Boolean) {
        PEOPLE(R.string.NotificationsPrivateChats, true), GROUPS(R.string.NotificationsGroups, true), CHANNELS(R.string.NotificationsChannels, false);

        var on: Boolean
            get() = ExtraConfig.flag("copy_kind_$name", usual)
            set(value) = ExtraConfig.put("copy_kind_$name", value)
    }

    override fun getTitle(): String = getString(if (dialog == 0L) R.string.NgramCopyAll else R.string.FtChatCopy)

    private fun depth(it: Int) = if (it == Int.MAX_VALUE) getString(R.string.NgramTracesWhole) else formatString(R.string.NgramTracesLast, it)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        if (dialog != 0L) items.add(UItem.asHeader(DialogObject.getName(messagesController.getUserOrChat(dialog))))
        items.add(UItem.asButton(FORMAT, R.drawable.msg_customize, getString(R.string.NgramCopyFormat), if (ChatCopy.page) "HTML" else "TXT"))
        items.add(UItem.asButton(DEPTH, R.drawable.msg_message, getString(R.string.NgramCopyDepth), depth(ChatCopy.depth)))
        items.add(UItem.asButton(WHERE, R.drawable.msg_download, getString(R.string.NgramCopyWhere), getString(WHERES[where])))
        items.add(UItem.asShadow(null))
        if (dialog == 0L) {
            items.add(UItem.asHeader(getString(R.string.NgramCopyChats)))
            Kind.entries.forEach { items.add(uCheck(KIND + it.ordinal, getString(it.title), it.on, searchable = false)) }
            items.add(UItem.asShadow(null))
        }
        items.add(UItem.asHeader(getString(R.string.NgramCopyWhat)))
        ChatCopy.Part.entries.filter { ChatCopy.page || it != ChatCopy.Part.FACES }.forEach { items.add(uCheck(PART + it.ordinal, getString(it.title), it.on, searchable = false)) }
        items.add(UItem.asButton(LIMIT, R.drawable.msg_data, getString(R.string.NgramLoadLimit), formatString(R.string.NgramMegabytes, ChatCopy.limit)))
        items.add(UItem.asShadow(getString(R.string.NgramCopyInfo)))
        items.add(UItem.asButton(GO, R.drawable.msg_download, getString(R.string.Save)).accent())
        items.add(UItem.asShadow(null))
    }

    private fun renew() { listView?.adapter?.update(true) }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            FORMAT -> Pick.one(context, resourceProvider, getString(R.string.NgramCopyFormat), listOf("HTML", "TXT"), if (ChatCopy.page) 0 else 1, listOf(getString(R.string.NgramCopyPage), getString(R.string.NgramCopyText))) { ChatCopy.page = it == 0; renew() }?.show()
            DEPTH -> Pick.one(context, resourceProvider, getString(R.string.NgramCopyDepth), ChatCopy.DEPTHS.map(::depth), ChatCopy.DEPTHS.indexOf(ChatCopy.depth)) { ChatCopy.depth = ChatCopy.DEPTHS[it]; renew() }?.show()
            WHERE -> Pick.one(context, resourceProvider, getString(R.string.NgramCopyWhere), WHERES.map { getString(it) }, where) { where = it; renew() }?.show()
            LIMIT -> fields(getString(R.string.NgramLoadLimit), null, listOf(Field("1 – 2000", 4, number = true)), start = listOf(ChatCopy.limit.toString())) { (text) ->
                ChatCopy.limit = (text.toIntOrNull() ?: 20).coerceIn(1, 2000)
                renew()
            }
            GO -> go()
            in KIND until PART -> toggleBooleanSettingAndRefresh(item) { Kind.entries[item.id - KIND].on = it }
            in PART until PART + 20 -> toggleBooleanSettingAndRefresh(item) { ChatCopy.Part.entries[item.id - PART].on = it }
        }
    }

    private fun chats(job: ServerWork): List<Long> {
        if (dialog != 0L) return listOf(dialog)
        return AllChats.read(job).filter { one ->
            val kind = if (one.user != null) Kind.PEOPLE else if (org.telegram.messenger.ChatObject.isChannelAndNotMegaGroup(one.chat)) Kind.CHANNELS else Kind.GROUPS
            kind.on && one.chat?.noforwards != true && ChatCopy.may(currentAccount, one.id)
        }.map { it.id }
    }

    private fun go() {
        var file: File? = null
        var count = 0
        ServerWork.start(this, getTitle(), { file?.let(::hand) }, R.string.NgramCopyWrong) {
            try {
                val chats = chats(this)
                if (chats.isEmpty()) return@start getString(R.string.NgramTracesNothing)
                val copy = ChatCopy(this, chats)
                val made = copy.run()
                count = copy.count
                if (count == 0) return@start getString(R.string.NgramTracesNothing)
                file = made
                formatString(R.string.NgramCopyDone, count)
            } catch (e: ChatCopy.NoSpace) {
                getString(R.string.NgramCopySpace)
            }
        }
    }

    private fun hand(file: File) {
        val mime = when (file.extension) { "zip" -> "application/zip"; "html" -> "text/html"; else -> "text/plain" }
        when (where) {
            0 -> MediaController.saveFile(file.path, parentActivity, 2, file.name, mime) { BulletinFactory.of(this).createDownloadBulletin(BulletinFactory.FileType.UNKNOWN, resourceProvider).show() }
            1 -> SendMessagesHelper.prepareSendingDocument(AccountInstance.getInstance(currentAccount), file.path, file.path, null, null, mime, UserConfig.getInstance(currentAccount).clientUserId, null, null, null, null, null, true, 0, null, null, false)
            else -> Cards.share(this, file, mime)
        }
    }

    private companion object {
        val WHERES = intArrayOf(R.string.NgramCopyDownloads, R.string.SavedMessages, R.string.ShareFile)
        var where: Int
            get() = ExtraConfig.int("copy_where", 0).coerceIn(0, 2)
            set(value) = ExtraConfig.put("copy_where", value)
        const val FORMAT = 1
        const val DEPTH = 2
        const val WHERE = 3
        const val LIMIT = 4
        const val GO = 5
        const val KIND = 20
        const val PART = 40
    }
}
