package org.ngram.look

import org.json.JSONArray
import org.json.JSONObject
import org.ngram.admin.Vault
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.watch.Beat
import org.ngram.watch.Clock
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.DialogObject
import org.telegram.messenger.MediaController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.BaseFragment
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * What somebody listens to, to the second. Not the seconds are sent but the moment when the song began, by a clock that all phones
 * share: each one counts on by itself, and only a new song, a pause or a jump has to be told.
 */
object Listening {
    class Song(val title: String, val author: String, val duration: Long, val beat: Beat) {
        fun at(now: Long) = beat.position(now).coerceIn(0, maxOf(duration, 0))

        fun write(): String = JSONObject().put("t", title).put("a", author).put("d", duration).put("b", JSONArray(beat.list())).toString()

        /** The song is over, and nobody has said that there is another one: the app may have been closed. */
        fun gone(now: Long) = if (beat.plays) beat.position(now) > duration + 20_000 else now - beat.at > 20 * 60_000

        fun same(other: Song?, now: Long) = other != null && title == other.title && author == other.author && beat.plays == other.beat.plays &&
            beat.speed == other.beat.speed && abs(beat.position(now) - other.beat.position(now)) < 1500
    }

    fun read(text: String, now: Long): Song? = try {
        val one = JSONObject(text)
        val list = one.getJSONArray("b")
        val beat = Beat.of(List(list.length()) { list.getLong(it) }, now)
        val title = one.optString("t").replace('\n', ' ').trim().take(120)
        val duration = one.optLong("d")
        if (beat == null || title.isEmpty() || duration !in 1..48L * 3600_000) null else Song(title, one.optString("a").replace('\n', ' ').trim().take(120), duration, beat)
    } catch (_: org.json.JSONException) {
        null
    }

    // one's own

    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_listening", 0) }

    /** It is told only when the switch is on and the person is in the open group: both are their own steps. */
    fun shares(account: Int) = Features.on(Feature.LISTENING) && Club.there && Club.joined(account)

    /** What plays on this phone. Songs of secret chats stay secret. */
    fun mine(): Song? {
        val player = MediaController.getInstance()
        val message = player.playingMessageObject?.takeIf { it.isMusic && !DialogObject.isEncryptedDialog(it.dialogId) } ?: return null
        val title = message.getMusicTitle(false)?.trim()
        val duration = (message.duration * 1000).toLong()
        if (title.isNullOrEmpty() || duration <= 0) return null
        val pos = if (message.audioProgressMs > 0) message.audioProgressMs.toLong() else (message.audioProgress * duration).toLong()
        val speed = player.getPlaybackSpeed(true).takeIf { it in .5f..2f } ?: 1f
        return Song(title, message.getMusicAuthor(false).orEmpty().trim(), duration, Beat(0, Clock.now(), pos, speed, !player.isMessagePaused))
    }

    private var told: Song? = null
    private var toldBy = -1
    private var sentAt = 0L
    private var busy = false
    private val tell = Runnable { tell() }

    private fun soon(wait: Long = 1200) {
        AndroidUtilities.cancelRunOnUIThread(tell)
        AndroidUtilities.runOnUIThread(tell, maxOf(wait, GAP - (System.currentTimeMillis() - sentAt)))
    }

    private fun tell() {
        val account = MediaController.getInstance().playingMessageObject?.currentAccount ?: toldBy
        if (account < 0 || !shares(account) && told == null) return
        if (busy) return soon()
        Clock.tune {
            val song = if (shares(account)) mine() else null
            val old = told
            if (song == null && old == null || song != null && song.same(old, Clock.now())) return@tune
            busy = true
            sentAt = System.currentTimeMillis()
            val key = "id_" + UserConfig.getInstance(account).clientUserId
            Vault.queue.postRunnable {
                val done = Looks.attempt {
                    val id = store.getInt(key, 0).takeIf { it != 0 } ?: Club.song(account, UserConfig.getInstance(account).clientUserId)?.id ?: 0
                    store.edit().putInt(key, Club.sing(account, id, song?.write() ?: "{}")).apply()
                } != null
                AndroidUtilities.runOnUIThread {
                    busy = false
                    if (done) {
                        told = song
                        toldBy = account
                    }
                }
            }
        }
    }

    private var started = false

    fun start() {
        if (started) return
        started = true
        val observer = NotificationCenter.NotificationCenterDelegate { _, _, _ -> if (Features.on(Feature.LISTENING) || told != null) soon() }
        for (account in 0 until UserConfig.MAX_ACCOUNT_COUNT) for (event in intArrayOf(
            NotificationCenter.messagePlayingDidStart, NotificationCenter.messagePlayingPlayStateChanged,
            NotificationCenter.messagePlayingDidSeek, NotificationCenter.messagePlayingDidReset,
        )) NotificationCenter.getInstance(account).addObserver(observer, event)
    }

    /** The switch was turned: what stands in the group goes with it. */
    fun switched() = soon(0)

    // that of others

    private class Known(val id: Int, val song: Song?)

    private val known = ConcurrentHashMap<Long, Known>()

    private fun isMe(dialog: Long) = (0 until UserConfig.MAX_ACCOUNT_COUNT).any { UserConfig.getInstance(it).clientUserId == dialog }

    fun of(dialog: Long): Song? = when {
        dialog <= 0 -> null
        isMe(dialog) -> if (Features.on(Feature.LISTENING)) mine() else null
        See.none || !See.SONG.on || dialog in See.plain -> null
        else -> known[dialog]?.song?.takeIf { !it.gone(Clock.now()) }
    }

    /** While the profile is on the screen; [renew] runs when a song appears or goes. */
    fun follow(screen: BaseFragment, dialog: Long, renew: Runnable) {
        if (dialog <= 0 || !Club.there) return
        val account = screen.currentAccount
        var there = of(dialog) != null
        fun check() {
            if ((of(dialog) != null) != there) {
                there = !there
                renew.run()
            }
        }
        val again = object : Runnable {
            override fun run() {
                if (screen.fragmentView?.isAttachedToWindow != true) return
                if (isMe(dialog)) {
                    check()
                    AndroidUtilities.runOnUIThread(this, 2000)
                    return
                }
                Vault.queue.postRunnable {
                    Looks.attempt {
                        val old = known[dialog]
                        val message = if (old != null && old.id != 0) Club.songAgain(account, old.id, dialog) ?: Club.song(account, dialog) else Club.song(account, dialog)
                        known[dialog] = Known(message?.id ?: 0, message?.let { read(it.text, Clock.now()) })
                    }
                    AndroidUtilities.runOnUIThread {
                        check()
                        // who has never shown a song is not asked about again and again
                        AndroidUtilities.runOnUIThread(this, if (known[dialog]?.id ?: 0 != 0) 7000 else 60_000)
                    }
                }
            }
        }
        Clock.tune { again.run() }
    }

    private const val GAP = 4000L
}
