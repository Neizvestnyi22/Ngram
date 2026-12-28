/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.Field
import org.ngram.look.fields
import org.telegram.messenger.DialogObject
import org.telegram.messenger.DownloadController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.TLRPC
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** Files that load by themselves, chosen for one chat apart from the common settings. */
object AutoLoad {
    const val USUAL = 0
    const val ALWAYS = 1
    const val NEVER = 2
    val KINDS = intArrayOf(DownloadController.AUTODOWNLOAD_TYPE_PHOTO, DownloadController.AUTODOWNLOAD_TYPE_VIDEO, DownloadController.AUTODOWNLOAD_TYPE_DOCUMENT, DownloadController.AUTODOWNLOAD_TYPE_AUDIO)
    private val kept = java.util.concurrent.ConcurrentHashMap<String, IntArray>()

    fun on() = Features.on(Feature.AUTO_LOAD)

    private fun key(account: Int, dialog: Long) = "load_${UserConfig.getInstance(account).getClientUserId()}_$dialog"

    fun of(account: Int, dialog: Long): IntArray = kept.getOrPut(key(account, dialog)) {
        val saved = ExtraConfig.text(key(account, dialog))
        IntArray(KINDS.size) { i -> (saved.getOrNull(i)?.digitToIntOrNull() ?: USUAL).coerceIn(USUAL, NEVER) }
    }

    fun set(account: Int, dialog: Long, rules: IntArray) {
        kept[key(account, dialog)] = rules
        ExtraConfig.put(key(account, dialog), if (rules.all { it == USUAL }) null else rules.joinToString(""))
    }

    /** The largest file that loads by itself where a chat says "always", in megabytes. */
    var limit: Int
        get() = ExtraConfig.int("load_limit", 50)
        set(value) = ExtraConfig.put("load_limit", value)

    /** -1: nothing is said for this chat; 0: does not load; 1: loads. */
    @JvmStatic
    fun rule(account: Int, message: TLRPC.Message?, type: Int): Int {
        if (message == null || !on()) return -1
        val kind = KINDS.indexOf(type)
        if (kind < 0) return -1
        return when (of(account, MessageObject.getDialogId(message))[kind]) {
            ALWAYS -> if (type == DownloadController.AUTODOWNLOAD_TYPE_PHOTO || MessageObject.getMessageSize(message) <= limit * 1024L * 1024L) 1 else -1
            NEVER -> 0
            else -> -1
        }
    }
}

class AutoLoadActivity(private val dialog: Long) : BasePreferencesActivity() {
    override fun getTitle(): String = getString(R.string.FtAutoLoad)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val rules = AutoLoad.of(currentAccount, dialog)
        items.add(UItem.asHeader(DialogObject.getName(messagesController.getUserOrChat(dialog))))
        for (i in rules.indices) items.add(UItem.asButton(KIND + i, ICONS[i], getString(NAMES[i]), getString(CHOICES[rules[i]])))
        items.add(UItem.asShadow(getString(R.string.NgramLoadInfo)))
        items.add(UItem.asButton(LIMIT, R.drawable.msg_data, getString(R.string.NgramLoadLimit), formatString(R.string.NgramMegabytes, AutoLoad.limit)))
        items.add(UItem.asShadow(getString(R.string.NgramLoadLimitInfo)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id == LIMIT) return fields(getString(R.string.NgramLoadLimit), getString(R.string.NgramLoadLimitInfo), listOf(Field("1 – 2000", 4, number = true)), start = listOf(AutoLoad.limit.toString())) { (text) ->
            AutoLoad.limit = (text.toIntOrNull() ?: 50).coerceIn(1, 2000)
            listView?.adapter?.update(true)
        }
        val kind = item.id - KIND
        if (kind !in NAMES.indices) return
        org.ngram.ui.Pick.one(context, resourceProvider, getString(NAMES[kind]), CHOICES.map { getString(it) }, AutoLoad.of(currentAccount, dialog)[kind]) { i ->
            AutoLoad.set(currentAccount, dialog, AutoLoad.of(currentAccount, dialog).clone().also { it[kind] = i })
            listView?.adapter?.update(true)
        }?.show()
    }

    private companion object {
        const val LIMIT = 1
        const val KIND = 10
        val NAMES = intArrayOf(R.string.NgramNumbersPhotos, R.string.NgramNumbersVideos, R.string.NgramNumbersFiles, R.string.NgramNumbersVoices)
        val ICONS = intArrayOf(R.drawable.msg_photos, R.drawable.msg_video, R.drawable.msg_sendfile, R.drawable.msg_voice_unmuted)
        val CHOICES = intArrayOf(R.string.NgramLoadUsual, R.string.NgramLoadAlways, R.string.NgramLoadNever)
    }
}
