/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaPlayer
import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.core.NgramCore
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.Field
import org.ngram.look.fields
import org.ngram.ui.named
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ChatObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLoader
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MediaController
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.io.ByteArrayOutputStream
import java.io.File

/** One place for all that is done with sound: a part of it, its speed and colour, names and cover; out comes a voice message or a track. */
class SoundActivity(private val source: File, private val chat: ChatActivity?, name: String = "", by: String = "") : BasePreferencesActivity() {
    private enum class Mood(val title: Int, val speed: Float, val pitch: Int, val bass: Int, val treble: Int, val room: Int, val around: Boolean) {
        PLAIN(R.string.NgramSoundPlain, 1f, 0, 0, 0, 0, false),
        SLOWED(R.string.NgramSoundSlowed, .85f, -3, 3, 0, 45, false),
        NIGHTCORE(R.string.NgramSoundNightcore, 1.25f, 4, 0, 2, 0, false),
        BASS(R.string.NgramSoundBass, 1f, 0, 9, 0, 0, false),
        HALL(R.string.NgramSoundHall, 1f, 0, 0, 0, 70, false),
        AROUND(R.string.NgramSoundAround, 1f, 0, 2, 0, 20, true),
        CLEAR(R.string.NgramSoundClear, 1f, 0, -6, 5, 0, false),
    }

    private val wish = Sound.Wish()
    private var title = name
    private var performer = by
    private var words = ""
    private var cover = ByteArray(0)
    private var learnt: Sound.Learnt? = null
    private var length = 0L
    private var wrong = false
    private var wave: WaveRange? = null
    private var player: MediaPlayer? = null
    private var closed = false

    override fun getTitle(): String = getString(R.string.FtSound)

    override fun onFragmentCreate(): Boolean {
        Utilities.globalQueue.postRunnable {
            try {
                val about = Sound.about(source)
                val found = Sound.learn(source, 90) { !closed }
                AndroidUtilities.runOnUIThread {
                    if (closed) return@runOnUIThread
                    if (title.isEmpty()) title = about.title.ifEmpty { source.nameWithoutExtension }
                    if (performer.isEmpty()) performer = about.performer
                    cover = about.cover
                    learnt = found
                    length = maxOf(about.length, found.length).coerceAtLeast(1)
                    wish.from = 0
                    wish.to = length
                    listView?.adapter?.update(true)
                }
            } catch (e: Exception) {
                if (e !is Sound.Stopped) FileLog.e(e)
                AndroidUtilities.runOnUIThread { wrong = true; listView?.adapter?.update(true) }
            }
        }
        return super.onFragmentCreate()
    }

    override fun onFragmentDestroy() {
        closed = true
        stop()
        super.onFragmentDestroy()
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val known = learnt
        if (known == null) {
            items.add(UItem.asShadow(getString(if (wrong) R.string.NgramSoundWrong else R.string.NgramSoundLoading)))
            return
        }
        items.add(UItem.asHeader(getString(R.string.NgramSoundPart)))
        items.add(UItem.asCustom(wave ?: WaveRange(context, length) { from, to -> wish.from = from; wish.to = to; stop() }.also { wave = it; it.set(known.wave, wish.from, wish.to) }))
        items.add(UItem.asButton(TRIM, R.drawable.msg_photo_crop, getString(R.string.NgramSoundTrim)))
        items.add(UItem.asButton(LISTEN, if (player == null) R.drawable.msg_played else R.drawable.msg_round_pause_m, getString(if (player == null) R.string.NgramSoundListen else R.string.NgramSoundStop)).accent())
        items.add(UItem.asShadow(null))
        items.add(UItem.asButton(MOOD, R.drawable.msg_customize, getString(R.string.NgramSoundMood), getString(Mood.entries.firstOrNull(::same)?.title ?: R.string.NgramSoundOwn)))
        slider(items, R.string.NgramSoundSpeed, 50, (wish.speed * 100).toInt(), 200, { "×" + it / 100f }) { wish.speed = it / 100f }
        slider(items, R.string.NgramSoundPitch, -12, wish.pitch, 12, ::signed) { wish.pitch = it }
        slider(items, R.string.NgramSoundLow, -12, wish.bass, 12, ::signed) { wish.bass = it }
        slider(items, R.string.NgramSoundHigh, -12, wish.treble, 12, ::signed) { wish.treble = it }
        slider(items, R.string.NgramSoundRoom, 0, wish.room, 100, { "$it%" }) { wish.room = it }
        items.add(UItem.asShadow(null))
        items.add(uCheck(AROUND, getString(R.string.NgramSoundTurn), wish.around, searchable = false))
        items.add(uCheck(EVEN, getString(R.string.NgramSoundEven), wish.even, searchable = false))
        items.add(UItem.asShadow(null))
        items.add(UItem.asHeader(getString(R.string.NgramSoundNames)))
        items.add(UItem.asButton(NAMES, R.drawable.msg_edit, title.ifEmpty { getString(R.string.NgramSoundTitle) }, performer))
        items.add(UItem.asButton(COVER, R.drawable.msg_photos, getString(R.string.NgramSoundCover), getString(if (cover.isEmpty()) R.string.NgramSoundNone else R.string.NgramSoundThere)))
        items.add(UItem.asShadow(getString(R.string.NgramSoundNamesInfo)))
        val current = chat?.currentChat
        if (chat != null && chat.canSendMessage()) {
            if (current == null || ChatObject.canSendVoice(current)) items.add(UItem.asButton(VOICE, R.drawable.msg_voice_unmuted, getString(R.string.NgramSoundVoice)).accent())
            if (current == null || ChatObject.canSendMusic(current)) items.add(UItem.asButton(TRACK, R.drawable.msg_filled_data_music, getString(R.string.NgramSoundTrack)).accent())
        }
        items.add(UItem.asButton(SAVE, R.drawable.msg_download, getString(R.string.NgramSoundSave)).accent())
        items.add(UItem.asShadow(null))
    }

    private fun ChatActivity.canSendMessage() = currentChat == null || ChatObject.canSendMessages(currentChat) || ChatObject.canSendVoice(currentChat) || ChatObject.canSendMusic(currentChat)

    private fun signed(it: Int): CharSequence = if (it > 0) "+$it" else it.toString()

    private fun slider(items: ArrayList<UItem>, name: Int, low: Int, now: Int, high: Int, show: (Int) -> CharSequence, set: (Int) -> Unit) {
        items.add(UItem.asIntSlideView(0, low, now, high, { show(it) }) { set(it); stop() }.named { getString(name) + ": " + it })
    }

    private fun same(it: Mood) = it.speed == wish.speed && it.pitch == wish.pitch && it.bass == wish.bass && it.treble == wish.treble && it.room == wish.room && it.around == wish.around

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        val known = learnt ?: return
        when (item.id) {
            TRIM -> {
                wish.from = known.from.coerceIn(0, length)
                wish.to = known.to.coerceIn(wish.from + 1, length)
                wave?.set(known.wave, wish.from, wish.to)
                stop()
            }
            LISTEN -> if (player != null) stop() else listen()
            MOOD -> org.ngram.ui.Pick.one(context, resourceProvider, getString(R.string.NgramSoundMood), Mood.entries.map { getString(it.title) }, Mood.entries.indexOfFirst(::same)) { i ->
                val it = Mood.entries[i]
                wish.speed = it.speed
                wish.pitch = it.pitch
                wish.bass = it.bass
                wish.treble = it.treble
                wish.room = it.room
                wish.around = it.around
                stop()
                listView.adapter.update(true)
            }?.show()
            AROUND -> { wish.around = !wish.around; stop() }
            EVEN -> { wish.even = !wish.even; stop() }
            NAMES -> fields(getString(R.string.NgramSoundNames), null, listOf(Field(getString(R.string.NgramSoundTitle), 120), Field(getString(R.string.NgramSoundPerformer), 120, needed = false), Field(getString(R.string.NgramSoundWords), 4000, needed = false, lines = 5)), start = listOf(title, performer, words)) {
                title = it[0]
                performer = it[1]
                words = it[2]
                listView.adapter.update(true)
            }
            COVER -> try {
                startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), PICTURE)
            } catch (e: android.content.ActivityNotFoundException) {
                FileLog.e(e)
            }
            VOICE -> make(true) { file, seconds -> Sound.send(chat!!, file, seconds, true, title, performer, cover); finishFragment() }
            TRACK -> make(false) { file, seconds -> Sound.send(chat!!, file, seconds, false, title, performer, cover); finishFragment() }
            SAVE -> make(false) { file, _ ->
                MediaController.saveFile(file.path, parentActivity, 3, file.name, "audio/mp4") {
                    BulletinFactory.of(this).createDownloadBulletin(BulletinFactory.FileType.AUDIO, resourceProvider).show()
                }
            }
        }
        listView.adapter.update(true)
    }

    override fun onActivityResultFragment(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data
        if (requestCode != PICTURE || resultCode != Activity.RESULT_OK || uri == null) return
        Utilities.globalQueue.postRunnable {
            val out = ByteArrayOutputStream()
            try {
                ImageLoader.loadBitmap(null, uri, 800f, 800f, true)?.compress(Bitmap.CompressFormat.JPEG, 85, out)
            } catch (e: Exception) {
                FileLog.e(e)
            }
            AndroidUtilities.runOnUIThread {
                if (out.size() > 0) cover = out.toByteArray()
                listView?.adapter?.update(true)
            }
        }
    }

    private fun make(voice: Boolean, done: (File, Double) -> Unit) {
        stop()
        val name = title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").trim().take(80).ifEmpty { "Ngram" }
        var file: File? = null
        var seconds = 0.0
        ServerWork.start(this, getString(R.string.FtSound), { file?.let { done(it, seconds) } }, R.string.NgramReshapeWrong) {
            val target = File(Sound.folder(), if (voice) "voice_${System.currentTimeMillis()}.ogg" else "$name.m4a")
            val progress = { part: Int -> check(); say(formatString(R.string.NgramSoundWork, part)) }
            // names alone do not need the sound to be packed again
            val whole = !voice && wish.plain && wish.from == 0L && wish.to == length && source.extension.lowercase() in arrayOf("mp3", "m4a")
            if (whole) {
                val same = File(target.parentFile, name + "." + source.extension.lowercase())
                if (NgramCore.tag(source.path, same.path, title, performer, words, cover)) {
                    file = same
                    seconds = length / 1000.0
                    return@start null
                }
            }
            seconds = if (voice) Sound.voice(source, target, wish, learnt!!.gain, progress) else Sound.music(source, target, wish, learnt!!.gain, progress)
            if (!voice) {
                val named = File(target.path + ".tmp")
                if (NgramCore.tag(target.path, named.path, title, performer, words, cover)) named.renameTo(target) else named.delete()
            }
            file = target
            null
        }
    }

    private fun listen() {
        var file: File? = null
        ServerWork.start(this, getString(R.string.NgramSoundListen), { file?.let(::play) }, R.string.NgramReshapeWrong) {
            val target = File(Sound.folder(), "preview.ogg")
            // half a minute is enough to hear how it sounds
            val part = Sound.Wish(wish.from, minOf(wish.to, wish.from + 30_000), wish.speed, wish.pitch, wish.bass, wish.treble, wish.room, wish.around, wish.even)
            if (wish.around) Sound.music(source, target, part, learnt!!.gain) { check(); say(formatString(R.string.NgramSoundWork, it)) }
            else Sound.voice(source, target, part, learnt!!.gain) { check(); say(formatString(R.string.NgramSoundWork, it)) }
            file = target
            null
        }
    }

    private fun play(file: File) {
        if (closed) return
        try {
            player = MediaPlayer().apply {
                setDataSource(file.path)
                setOnCompletionListener { stop() }
                prepare()
                start()
            }
        } catch (e: Exception) {
            FileLog.e(e)
            stop()
        }
        listView?.adapter?.update(true)
    }

    private fun stop() {
        val old = player ?: return
        player = null
        old.release()
        if (!closed) listView?.adapter?.update(true)
    }

    companion object {
        private const val TRIM = 1
        private const val LISTEN = 2
        private const val MOOD = 3
        private const val AROUND = 4
        private const val EVEN = 5
        private const val NAMES = 6
        private const val COVER = 7
        private const val VOICE = 8
        private const val TRACK = 9
        private const val SAVE = 10
        private const val PICTURE = 4311

        @JvmStatic
        fun on() = Features.on(Feature.SOUND) && NgramCore.available
    }
}
