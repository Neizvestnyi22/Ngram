/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.PowerManager
import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.Field
import org.ngram.look.fields
import org.ngram.look.menu
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MediaController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.messenger.Utilities
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** Own lists of music that is already in Telegram. A list keeps only where each song stands, nothing is copied. */
object Tunes {
    class Song(val dialog: Long, val id: Int, val title: String)
    class Shelf(val name: String, val songs: List<Song>)

    private fun key(account: Int) = "tunes_" + UserConfig.getInstance(account).getClientUserId()

    fun all(account: Int): List<Shelf> = try {
        JSONArray(ExtraConfig.text(key(account), "[]")).let { list ->
            List(list.length()) { i ->
                val one = list.getJSONObject(i)
                val songs = one.getJSONArray("s")
                Shelf(one.getString("n"), List(songs.length()) { n -> songs.getJSONArray(n).let { Song(it.getLong(0), it.getInt(1), it.optString(2)) } })
            }
        }
    } catch (e: JSONException) {
        emptyList()
    }

    fun keep(account: Int, all: List<Shelf>) = ExtraConfig.put(key(account), JSONArray(all.map { shelf ->
        JSONObject().put("n", shelf.name).put("s", JSONArray(shelf.songs.map { JSONArray(listOf(it.dialog, it.id, it.title)) }))
    }).toString())

    private fun song(message: MessageObject) = Song(message.dialogId, message.id, listOfNotNull(message.getMusicAuthor(false), message.getMusicTitle(false)).filter { it.isNotBlank() }.joinToString(" – "))

    /** The messages behind the songs, in the order of the list; those that are gone are left out. */
    fun fetch(work: ServerWork, songs: List<Song>): List<MessageObject> {
        val account = work.account
        val controller = MessagesController.getInstance(account)
        val got = HashMap<Pair<Long, Int>, MessageObject>()
        for ((dialog, some) in songs.groupBy { it.dialog }) {
            val ids = ArrayList(some.map { it.id })
            val page = runCatching {
                work.ask {
                    if (controller.getChat(-dialog)?.let { org.telegram.messenger.ChatObject.isChannel(it) } == true)
                        TLRPC.TL_channels_getMessages().apply { channel = controller.getInputChannel(-dialog); id = ids }
                    else TLRPC.TL_messages_getMessages().apply { id = ids }
                }
            }.getOrNull() as? TLRPC.messages_Messages ?: continue
            AndroidUtilities.runOnUIThread { controller.putUsers(page.users, false); controller.putChats(page.chats, false) }
            for (one in page.messages) MessageObject(account, one, false, false).let { if (it.isMusic) got[dialog to it.id] = it }
        }
        return songs.mapNotNull { got[it.dialog to it.id] }
    }

    @JvmStatic
    fun on(message: MessageObject?) = message != null && message.id > 0 && message.isMusic && Features.on(Feature.MUSIC)

    @JvmStatic
    fun add(screen: BaseFragment, message: MessageObject) {
        val account = screen.currentAccount
        val song = song(message)
        fun put(name: String) {
            val old = all(account)
            val shelf = old.firstOrNull { it.name == name } ?: Shelf(name, emptyList())
            val new = Shelf(name, shelf.songs.filterNot { it.dialog == song.dialog && it.id == song.id } + song)
            keep(account, if (shelf in old) old.map { if (it === shelf) new else it } else old + new)
            BulletinFactory.of(screen).createSimpleBulletin(R.raw.contact_check, formatString(R.string.NgramTunesAdded, name)).show()
        }
        val shelves = all(account)
        val choices = ArrayList<Triple<Int, Int, () -> Unit>>()
        shelves.forEach { shelf -> choices.add(Triple(R.string.FtMusic, R.drawable.msg_filled_data_music) { put(shelf.name) }) }
        choices.add(Triple(R.string.NgramTunesNew, R.drawable.msg_add) {
            screen.fields(getString(R.string.NgramTunesNew), "", listOf(Field(getString(R.string.NgramTunesName), 40, needed = true))) { (name) -> put(name.trim()) }
        })
        screen.menu(getString(R.string.NgramTunesAdd), choices, shelves.map { it.name } + getString(R.string.NgramTunesNew))
    }
}

/** Radio from the open directory Radio Browser. It plays while Ngram is alive. */
object Radio {
    class Station(val name: String, val url: String, val about: String)

    private var player: MediaPlayer? = null
    var now: Station? = null
        private set
    var ready = false
        private set
    private val listeners = HashSet<() -> Unit>()

    fun listen(one: () -> Unit) { listeners.add(one) }
    fun forget(one: () -> Unit) { listeners.remove(one) }
    private fun changed() = listeners.toList().forEach { it() }

    fun stop() {
        player?.release()
        player = null
        now = null
        ready = false
        changed()
    }

    fun play(station: Station, failed: () -> Unit) {
        stop()
        MediaController.getInstance().cleanupPlayer(true, true)
        now = station
        val one = MediaPlayer()
        player = one
        try {
            one.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            one.setWakeMode(ApplicationLoader.applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            one.setDataSource(station.url)
            one.setOnPreparedListener { if (player === it) { it.start(); ready = true; changed() } }
            one.setOnErrorListener { it, _, _ -> if (player === it) { stop(); failed() }; true }
            one.setOnCompletionListener { if (player === it) stop() }
            one.prepareAsync()
        } catch (e: Exception) {
            FileLog.e(e)
            stop()
            failed()
        }
        changed()
    }

    fun find(words: String, done: (List<Station>?) -> Unit) = Utilities.globalQueue.postRunnable {
        val found = try {
            val what = if (words.isBlank()) "countrycode=" + Locale.getDefault().country else "name=" + URLEncoder.encode(words.trim(), "UTF-8")
            val connection = URL("https://de1.api.radio-browser.info/json/stations/search?limit=60&hidebroken=true&is_https=true&order=clickcount&reverse=true&$what").openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                val list = JSONArray(connection.inputStream.use { it.bufferedReader().readText() })
                List(list.length()) { list.getJSONObject(it) }.map { one ->
                    val url = one.optString("url_resolved").ifEmpty { one.optString("url") }
                    Station(one.optString("name").trim().take(80), url, listOf(one.optString("country"), one.optString("tags").split(',').take(2).joinToString(), one.optInt("bitrate").takeIf { it > 0 }?.let { "$it kbps" }.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "))
                }.filter { it.name.isNotEmpty() && it.url.startsWith("https://") }.distinctBy { it.url }
            } finally {
                connection.disconnect()
            }
        } catch (e: Exception) {
            FileLog.e(e)
            null
        }
        AndroidUtilities.runOnUIThread { done(found) }
    }
}

class MusicActivity : BasePreferencesActivity() {
    private var open: String? = null
    private var stations: List<Radio.Station>? = null
    private var asked = false
    private var words = ""
    private val changed: () -> Unit = { listView?.adapter?.update(true) }

    override fun getTitle(): String = getString(R.string.FtMusic)

    override fun onFragmentCreate(): Boolean {
        Radio.listen(changed)
        return super.onFragmentCreate()
    }

    override fun onFragmentDestroy() {
        Radio.forget(changed)
        super.onFragmentDestroy()
    }

    private fun kept(): List<Radio.Station> = ExtraConfig.text("radio").lines().mapNotNull { line -> line.split('\t').takeIf { it.size == 3 }?.let { Radio.Station(it[0], it[1], it[2]) } }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val shelves = Tunes.all(currentAccount)
        if (OpenMusic.on()) items.add(UItem.asButton(OPEN, R.drawable.msg_download, getString(R.string.FtOpenMusic)))
        items.add(UItem.asButton(EVERYWHERE, R.drawable.msg_search, getString(R.string.NgramTunesEverywhere)))
        items.add(UItem.asShadow(null))
        items.add(UItem.asHeader(getString(R.string.NgramTunesLists)))
        shelves.forEachIndexed { i, shelf ->
            items.add(UItem.asButton(SHELF + i, R.drawable.msg_filled_data_music, shelf.name, "${shelf.songs.size}"))
            if (shelf.name == open) {
                shelf.songs.forEachIndexed { n, song -> items.add(UItem.asButton(SONG + n, R.drawable.msg_played, song.title)) }
                if (OpenMusic.on() && shelf.songs.isNotEmpty()) items.add(UItem.asButton(SAVE, R.drawable.msg_download, getString(R.string.NgramTunesSave)).accent())
                items.add(UItem.asButton(REMOVE, R.drawable.msg_delete, getString(R.string.NgramTunesRemove)).red())
            }
        }
        items.add(UItem.asShadow(getString(R.string.NgramTunesInfo)))
        items.add(UItem.asHeader(getString(R.string.NgramRadio)))
        Radio.now?.let { items.add(UItem.asButton(STOP, R.drawable.msg_cancel, formatString(if (Radio.ready) R.string.NgramRadioPlays else R.string.NgramRadioWaits, it.name)).accent()) }
        items.add(UItem.asButton(FIND, R.drawable.msg_search, getString(R.string.NgramRadioFind), words))
        kept().forEachIndexed { i, one -> items.add(UItem.asButton(KEPT + i, R.drawable.msg_fave, one.name, one.about.substringBefore(" · "))) }
        stations?.forEachIndexed { i, one -> items.add(UItem.asButton(STATION + i, R.drawable.msg_played, one.name, one.about.substringBefore(" · "))) }
        items.add(UItem.asShadow(getString(if (asked && stations == null) R.string.NgramSyncNoNetwork else R.string.NgramRadioInfo)))
    }

    private fun play(station: Radio.Station) = Radio.play(station) { BulletinFactory.of(this).createErrorBulletin(getString(R.string.NgramRadioWrong)).show() }

    private fun find() = Radio.find(words) { stations = it; asked = true; changed() }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        val shelves = Tunes.all(currentAccount)
        when {
            item.id == EVERYWHERE -> presentFragment(FindActivity(0).music())
            item.id == OPEN -> presentFragment(OpenMusicActivity())
            item.id == SAVE -> shelves.firstOrNull { it.name == open }?.let { OpenMusic.save(this, it.name, it.songs) }
            item.id == STOP -> Radio.stop()
            item.id == FIND -> fields(getString(R.string.NgramRadioFind), getString(R.string.NgramRadioFindInfo), listOf(Field(getString(R.string.NgramRadioFind), 60)), start = listOf(words)) { (text) -> words = text; find() }
            item.id == REMOVE -> { Tunes.keep(currentAccount, shelves.filter { it.name != open }); open = null; changed() }
            item.id >= STATION -> stations?.getOrNull(item.id - STATION)?.let(::play)
            item.id >= KEPT -> kept().getOrNull(item.id - KEPT)?.let(::play)
            item.id >= SONG -> shelves.firstOrNull { it.name == open }?.let { play(it, item.id - SONG) }
            item.id >= SHELF -> { val name = shelves.getOrNull(item.id - SHELF)?.name; open = if (open == name) null else name; changed() }
        }
    }

    /** A long press keeps a station or lets it go, and takes a song out of its list. */
    override fun onLongClick(item: UItem, view: View, position: Int, x: Float, y: Float): Boolean {
        val shelves = Tunes.all(currentAccount)
        when {
            item.id >= STATION -> stations?.getOrNull(item.id - STATION)?.let { one -> keep(kept().filter { it.url != one.url } + one) }
            item.id >= KEPT -> keep(kept().filterIndexed { i, _ -> i != item.id - KEPT })
            item.id >= SONG && open != null -> Tunes.keep(currentAccount, shelves.map { shelf -> if (shelf.name == open) Tunes.Shelf(shelf.name, shelf.songs.filterIndexed { i, _ -> i != item.id - SONG }) else shelf })
            else -> return false
        }
        changed()
        return true
    }

    private fun keep(all: List<Radio.Station>) = ExtraConfig.put("radio", all.joinToString("\n") { one -> listOf(one.name, one.url, one.about).joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') } })

    private fun play(shelf: Tunes.Shelf, from: Int) {
        val list = ArrayList<MessageObject>()
        ServerWork.start(this, shelf.name, {
            val first = shelf.songs.getOrNull(from)
            val start = list.firstOrNull { it.id == first?.id && it.dialogId == first.dialog } ?: list.firstOrNull()
            if (start == null) BulletinFactory.of(this).createErrorBulletin(getString(R.string.NgramTunesGone)).show()
            else { Radio.stop(); MediaController.getInstance().setPlaylist(list, start, 0) }
        }) {
            list.addAll(Tunes.fetch(this, shelf.songs))
            null
        }
    }

    private companion object {
        const val EVERYWHERE = 1
        const val STOP = 2
        const val FIND = 3
        const val REMOVE = 4
        const val OPEN = 5
        const val SAVE = 6
        const val SHELF = 100
        const val SONG = 1000
        const val KEPT = 100000
        const val STATION = 200000
    }
}
