/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.Manifest
import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import android.widget.EditText
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.json.JSONObject
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.Field
import org.ngram.look.fields
import org.ngram.look.menu
import org.telegram.messenger.AccountInstance
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.SendMessagesHelper
import org.telegram.messenger.UserConfig
import org.telegram.messenger.Utilities
import org.telegram.messenger.browser.Browser
import org.telegram.ui.ActionBar.ActionBarMenuItem
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.IconBackgroundColors
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.SettingsActivity
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** Songs whose authors have allowed to share them, from the open catalogue Openverse. */
object OpenMusic {
    class Song(val title: String, val author: String, val url: String, val page: String, val licence: String, val seconds: Int, val kind: String) {
        val file: String get() = clean(listOf(author, title).filter { it.isNotBlank() }.joinToString(" - ")) + "." + kind
        val station get() = Radio.Station(title, url, author)
        fun about() = listOf(author, if (seconds > 0) String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60) else "", licence).filter { it.isNotBlank() }.joinToString(" · ")
    }

    class Page(val songs: List<Song>, val more: Boolean)

    @JvmStatic
    fun on() = Features.on(Feature.OPEN_MUSIC)

    /** What a file system does not take, and names that would lead out of the folder. */
    fun clean(name: String): String = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim(' ', '.').take(90).ifEmpty { "music" }

    fun read(text: String): Page {
        val all = JSONObject(text)
        val list = all.getJSONArray("results")
        return Page((0 until list.length()).mapNotNull { i ->
            val one = list.getJSONObject(i)
            val url = one.optString("url")
            val licence = one.optString("license")
            if (!url.startsWith("https://") || licence.isEmpty()) return@mapNotNull null
            val kind = one.optString("filetype").lowercase().let { if (it.startsWith("mp3") || it.isEmpty() || it == "null") "mp3" else it.filter(Char::isLetterOrDigit).take(4) }
            val name = when (licence) {
                "cc0" -> "CC0"
                "pdm" -> "Public Domain"
                else -> "CC " + licence.uppercase()
            }
            Song(plain(one, "title"), plain(one, "creator"), url, one.optString("foreign_landing_url").takeIf { it.startsWith("http") }.orEmpty(), name, one.optInt("duration") / 1000, kind)
        }.filter { it.title.isNotEmpty() }.distinctBy { it.url }, all.optInt("page") < all.optInt("page_count"))
    }

    private fun plain(one: JSONObject, key: String) = if (one.isNull(key)) "" else one.optString(key).trim().take(120)

    fun find(words: String, page: Int, done: (Page?) -> Unit) = Utilities.externalNetworkQueue.postRunnable {
        val found = try {
            val link = URL("https://api.openverse.org/v1/audio/?category=music&page_size=20&page=$page&q=" + URLEncoder.encode(words, "UTF-8")).openConnection() as HttpURLConnection
            try {
                link.connectTimeout = 15000
                link.readTimeout = 15000
                link.setRequestProperty("User-Agent", "Ngram")
                read(link.inputStream.use { it.bufferedReader().readText() })
            } finally {
                link.disconnect()
            }
        } catch (e: Exception) {
            FileLog.e(e)
            null
        }
        AndroidUtilities.runOnUIThread { done(found) }
    }

    /** False when the phone has to be asked first; it asks by itself. */
    fun mayWrite(screen: BaseFragment): Boolean {
        if (Build.VERSION.SDK_INT >= 29) return true
        val activity = screen.parentActivity ?: return false
        if (activity.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) return true
        activity.requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 4)
        return false
    }

    /** The phone downloads by itself, with its own notice, also when Ngram is closed. */
    fun download(screen: BaseFragment, url: String, name: String) {
        if (!mayWrite(screen)) return
        try {
            val job = DownloadManager.Request(Uri.parse(url)).setTitle(name)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_MUSIC, "Ngram/$name")
            (ApplicationLoader.applicationContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(job)
            BulletinFactory.of(screen).createSimpleBulletin(R.raw.ic_download, getString(R.string.NgramMusicLoading)).show()
        } catch (e: Exception) {
            FileLog.e(e)
            BulletinFactory.of(screen).createErrorBulletin(getString(R.string.NgramMusicWrong)).show()
        }
    }

    /** Into Saved Messages, with the author and the licence under it, as the licence asks. */
    fun keep(screen: BaseFragment, song: Song) = ServerWork.start(screen, song.title) {
        val file = File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), song.file)
        val link = URL(song.url).openConnection() as HttpURLConnection
        try {
            link.connectTimeout = 15000
            link.readTimeout = 20000
            val size = link.contentLengthLong
            link.inputStream.use { from ->
                file.outputStream().use { to ->
                    val part = ByteArray(65536)
                    var got = 0L
                    while (true) {
                        check()
                        val n = from.read(part)
                        if (n < 0) break
                        to.write(part, 0, n)
                        got += n
                        if (got > 200L shl 20) throw java.io.IOException("too long")
                        say(if (size > 0) "${got * 100 / size}%" else AndroidUtilities.formatFileSize(got))
                    }
                }
            }
        } finally {
            link.disconnect()
        }
        val about = listOf(song.author, song.licence, song.page).filter { it.isNotBlank() }.joinToString(" · ")
        SendMessagesHelper.prepareSendingDocument(
            AccountInstance.getInstance(account), file.path, file.path, null, about, if (song.kind == "mp3") "audio/mpeg" else "audio/" + song.kind,
            UserConfig.getInstance(account).getClientUserId(), null, null, null, null, null, true, 0, null, null, false
        )
        getString(R.string.NgramMusicKept)
    }

    /** All songs of a list that Telegram itself lets save, into the folder Music/Ngram. */
    fun save(screen: BaseFragment, name: String, songs: List<Tunes.Song>) {
        if (!mayWrite(screen)) return
        ServerWork.start(screen, name) {
            val messages = Tunes.fetch(this, songs).filter { !it.messageOwner.noforwards && ChatCopy.may(account, it.dialogId) }
            var saved = 0
            messages.forEachIndexed { i, one ->
                say("${i + 1} / ${messages.size}")
                val file = load(one)
                if (file != null && write(file, one)) saved++
            }
            formatString(R.string.NgramMusicSaved, saved, songs.size)
        }
    }

    private fun ServerWork.load(message: MessageObject): File? {
        val loader = FileLoader.getInstance(account)
        val document = message.document ?: return null
        fun there() = listOf(loader.getPathToMessage(message.messageOwner), loader.getPathToAttach(document, true)).firstOrNull { it != null && it.exists() && it.length() >= document.size }
        there()?.let { return it }
        AndroidUtilities.runOnUIThread { loader.loadFile(document, message, FileLoader.PRIORITY_HIGH, 0) }
        // a song that does not move for three minutes is left out
        repeat(360) {
            rest(500)
            there()?.let { return it }
        }
        return null
    }

    private fun write(from: File, message: MessageObject): Boolean = try {
        val end = message.documentName?.substringAfterLast('.', "")?.filter(Char::isLetterOrDigit)?.take(4)?.ifEmpty { null } ?: "mp3"
        val name = clean(listOfNotNull(message.getMusicAuthor(false), message.getMusicTitle(false)).filter { it.isNotBlank() }.joinToString(" - ")) + "." + end
        if (Build.VERSION.SDK_INT >= 29) {
            val store = ApplicationLoader.applicationContext.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, name)
                put(MediaStore.Audio.Media.MIME_TYPE, message.mimeType?.takeIf { it.startsWith("audio/") } ?: "audio/mpeg")
                put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/Ngram")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val place = store.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: throw java.io.IOException(name)
            store.openOutputStream(place)!!.use { to -> from.inputStream().use { it.copyTo(to) } }
            store.update(place, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        } else {
            val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Ngram").apply { mkdirs() }
            from.copyTo(File(folder, name), true).let { AndroidUtilities.addMediaToGallery(it.path) }
        }
        true
    } catch (e: Exception) {
        FileLog.e(e)
        false
    }
}

/** The search in the open catalogue: listen, download, keep. */
class OpenMusicActivity : BasePreferencesActivity() {
    private var words = ""
    private var songs: List<OpenMusic.Song> = emptyList()
    private var page = 0
    private var more = false
    private var busy = false
    private var wrong = false
    private val changed: () -> Unit = { listView?.adapter?.update(true) }
    private val later = Runnable { look(1) }

    override fun getTitle(): String = getString(R.string.FtOpenMusic)

    override fun createView(context: Context): View = super.createView(context).also {
        actionBar.createMenu().addItem(SEARCH, R.drawable.outline_header_search).setIsSearchField(true)
            .setActionBarMenuItemSearchListener(object : ActionBarMenuItem.ActionBarMenuItemSearchListener() {
                override fun onSearchCollapse() = type("")
                override fun onTextChanged(editText: EditText) = type(editText.text.toString().trim())
            }).setSearchFieldHint(getString(R.string.Search))
    }

    override fun onFragmentCreate(): Boolean {
        Radio.listen(changed)
        return super.onFragmentCreate()
    }

    override fun onFragmentDestroy() {
        Radio.forget(changed)
        AndroidUtilities.cancelRunOnUIThread(later)
        super.onFragmentDestroy()
    }

    /** One request for a finished word and not for every letter. */
    private fun type(text: String) {
        if (text == words) return
        words = text
        songs = emptyList()
        wrong = false
        AndroidUtilities.cancelRunOnUIThread(later)
        if (text.length > 1) AndroidUtilities.runOnUIThread(later, 600)
        changed()
    }

    private fun look(from: Int) {
        val asked = words
        busy = true
        changed()
        OpenMusic.find(asked, from) { found ->
            if (asked != words) return@find
            busy = false
            wrong = found == null
            if (found != null) {
                songs = if (from == 1) found.songs else (songs + found.songs).distinctBy { it.url }
                page = from
                more = found.more
            }
            changed()
        }
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val now = Radio.now
        if (now != null) {
            items.add(UItem.asButton(STOP, R.drawable.msg_cancel, formatString(if (Radio.ready) R.string.NgramRadioPlays else R.string.NgramRadioWaits, now.name)).accent())
            items.add(UItem.asShadow(null))
        }
        if (words.isEmpty()) {
            items.add(UItem.asHeader(getString(R.string.NgramMusicStyles)))
            STYLES.forEachIndexed { i, (name, _) -> items.add(UItem.asButton(STYLE + i, R.drawable.msg_filled_data_music, getString(name))) }
            items.add(UItem.asShadow(getString(R.string.FtOpenMusicInfo)))
            items.add(UItem.asButton(LINK, R.drawable.msg_link, getString(R.string.NgramMusicLink)))
            items.add(UItem.asShadow(getString(R.string.NgramMusicLinkInfo)))
            return
        }
        songs.forEachIndexed { i, song ->
            val plays = now?.url == song.url
            val color = if (plays) IconBackgroundColors.GREEN else IconBackgroundColors.BLUE
            items.add(SettingsActivity.SettingCell.Factory.of(SONG + i, color.top, color.bottom, if (plays) R.drawable.msg_round_pause_m else R.drawable.msg_played, song.title, song.about()))
        }
        if (more && !busy) items.add(UItem.asButton(MORE, R.drawable.msg_add, getString(R.string.NgramMusicMore)).accent())
        items.add(UItem.asShadow(when {
            busy -> getString(R.string.Loading)
            wrong -> getString(R.string.NgramSyncNoNetwork)
            songs.isEmpty() && words.length > 1 -> getString(R.string.NoResult)
            else -> getString(R.string.NgramMusicLicence)
        }))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when {
            item.id == STOP -> Radio.stop()
            item.id == MORE -> look(page + 1)
            item.id == LINK -> fields(getString(R.string.NgramMusicLink), getString(R.string.NgramMusicLinkInfo), listOf(Field("https://…/song.mp3", 600))) { (link) -> link(link.trim()) }
            item.id >= SONG -> songs.getOrNull(item.id - SONG)?.let(::choose)
            item.id >= STYLE -> { type(STYLES[item.id - STYLE].second); AndroidUtilities.cancelRunOnUIThread(later); look(1) }
        }
    }

    private fun choose(song: OpenMusic.Song) {
        val plays = Radio.now?.url == song.url
        menu(song.title, listOfNotNull(
            if (plays) Triple(R.string.Stop, R.drawable.msg_round_pause_m) { Radio.stop() } else Triple(R.string.NgramMusicListen, R.drawable.msg_played) { Radio.play(song.station) { BulletinFactory.of(this).createErrorBulletin(getString(R.string.NgramRadioWrong)).show() } },
            Triple(R.string.NgramMusicLoad, R.drawable.msg_download) { OpenMusic.download(this, song.url, song.file) },
            Triple(R.string.NgramMusicKeep, R.drawable.msg_saved) { OpenMusic.keep(this, song) },
            Triple(R.string.NgramMusicPage, R.drawable.msg_openin) { Browser.openUrl(context, song.page); Unit }.takeIf { song.page.isNotEmpty() },
        ))
    }

    /** Only a straight link to a file: pages of services that forbid downloading are not taken apart. */
    private fun link(text: String) {
        val uri = Uri.parse(text)
        val name = uri.lastPathSegment.orEmpty()
        if (uri.scheme != "https" || uri.host.isNullOrEmpty() || name.substringAfterLast('.', "").lowercase() !in KINDS) {
            BulletinFactory.of(this).createErrorBulletin(getString(R.string.NgramMusicLinkWrong)).show()
            return
        }
        OpenMusic.download(this, text, OpenMusic.clean(name.substringBeforeLast('.')) + "." + name.substringAfterLast('.').lowercase())
    }

    override fun onBackPressed(invoked: Boolean): Boolean {
        if (words.isEmpty() || actionBar.isSearchFieldVisible) return super.onBackPressed(invoked)
        if (invoked) type("")
        return false
    }

    private companion object {
        val KINDS = setOf("mp3", "m4a", "ogg", "opus", "flac", "wav", "aac")
        val STYLES = listOf(
            R.string.NgramStyleRock to "rock", R.string.NgramStylePop to "pop", R.string.NgramStyleElectronic to "electronic",
            R.string.NgramStyleHipHop to "hip hop", R.string.NgramStyleClassical to "classical", R.string.NgramStyleJazz to "jazz",
            R.string.NgramStyleCalm to "ambient", R.string.NgramStyleFilm to "cinematic", R.string.NgramStyleFolk to "folk",
        )
        const val SEARCH = 1
        const val STOP = 2
        const val MORE = 3
        const val LINK = 4
        const val STYLE = 10
        const val SONG = 100
    }
}
