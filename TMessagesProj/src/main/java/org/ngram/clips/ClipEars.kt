/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import org.ngram.core.NgramCore
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LiteMode
import org.telegram.messenger.LocaleController
import org.telegram.messenger.NotificationCenter
import org.telegram.ui.Dictation.DictationAsr
import org.telegram.ui.Stories.recorder.StoryCaptions
import java.io.File

/**
 * Tells what a video is about by its sound, when neither the words of the post nor the cover do. First the parts where
 * somebody speaks are found and music is told from speech (hearing.rs), then the speech is recognised by the engine of
 * Telegram's own dictation (tinyasr). All of it on the phone; nothing is sent anywhere. One video at a time; the ones that
 * are not on the phone yet are loaded over Wi-Fi only.
 */
class ClipEars(private val account: Int, private val heard: (Clip) -> Unit) : NotificationCenter.NotificationCenterDelegate {

    private val waiting = ArrayDeque<Clip>()
    private var now: Clip? = null
    private var file: String? = null
    private var stop: Runnable? = null
    private val watchdog = Runnable { finish(null) }

    fun listen(clip: Clip) {
        if (!words && !ClipsConfig.tunes || LiteMode.isPowerSaverApplied()) return
        val message = clip.messages.first()
        // a topic told by the other posts of the channel is good enough: no video is loaded to make it surer
        if (clip.topic != null || !message.isVideo || clip.file == 0L) return
        val known = memory[clip.file]
        if (known != null && (known.words || !words)) {
            tell(clip, known)
            return
        }
        waiting.addLast(clip)
        while (waiting.size > MOST) waiting.removeFirst()
        if (now == null) next()
    }

    fun forget() {
        waiting.clear()
        release()
    }

    private fun release() {
        AndroidUtilities.cancelRunOnUIThread(watchdog)
        stop?.run()
        stop = null
        now = null
        if (file != null) {
            file = null
            NotificationCenter.getInstance(account).removeObserver(this, NotificationCenter.fileLoaded)
            NotificationCenter.getInstance(account).removeObserver(this, NotificationCenter.fileLoadFailed)
        }
    }

    private fun next() {
        while (true) {
            val clip = waiting.removeFirstOrNull() ?: return
            val message = clip.messages.first()
            val document = message.document ?: continue
            val path = FileLoader.getInstance(account).getPathToMessage(message.messageOwner)
            if (path != null && path.exists()) {
                now = clip
                AndroidUtilities.runOnUIThread(watchdog, 60_000)
                recognise(clip, path)
                return
            }
            if (document.size > LARGEST || !ApplicationLoader.isConnectedToWiFi()) continue
            now = clip
            file = FileLoader.getAttachFileName(document)
            AndroidUtilities.runOnUIThread(watchdog, 60_000)
            NotificationCenter.getInstance(account).addObserver(this, NotificationCenter.fileLoaded)
            NotificationCenter.getInstance(account).addObserver(this, NotificationCenter.fileLoadFailed)
            // what is being watched goes first
            ClipFiles.ahead(account, message)
            FileLoader.getInstance(account).loadFile(document, message, FileLoader.PRIORITY_LOW, 0)
            return
        }
    }

    override fun didReceivedNotification(id: Int, account: Int, vararg args: Any?) {
        val clip = now ?: return
        if (file == null || args.firstOrNull() != file) return
        if (id == NotificationCenter.fileLoaded) (args.getOrNull(1) as? File)?.let { recognise(clip, it) } ?: finish(null) else finish(null)
    }

    private fun recognise(clip: Clip, path: File) {
        var cancelled = false
        stop = Runnable { cancelled = true }
        Thread({
            val sound = try {
                StoryCaptions.decodeAudio(path, if (DictationAsr.isHighPerformance()) 120_000L else 60_000L)
            } catch (e: Throwable) {
                // no sound, or a format the phone does not know
                FileLog.e(e)
                null
            }
            val heard = if (sound == null || cancelled) null else NgramCore.hear(sound, (if (DictationAsr.isHighPerformance()) 40 else 25) * 16000)
            val route = if (heard == null || heard.voices.isEmpty() || cancelled || !words) null else DictationAsr.detectRoute(heard.voices)
            AndroidUtilities.runOnUIThread {
                if (cancelled) return@runOnUIThread
                // the models of other languages are not downloaded for this
                if (heard == null || route == null || !DictationAsr.isDownloaded(route.model)) {
                    finish("", heard?.music == true)
                    return@runOnUIThread
                }
                stop = DictationAsr.transcribe(heard.voices, route) { text, _, done ->
                    // it may be clear before the end
                    if (now === clip && (done || text != null && text.length > 80 && NgramCore.heardTopic(text) >= 0)) finish(text)
                }
            }
        }, "ClipEars").start()
    }

    /** Null: it could not be listened to; empty: nobody speaks. */
    private fun finish(text: String?, music: Boolean = false) {
        val clip = now
        release()
        if (clip != null && text != null) {
            val sound = Sound(text, music, words)
            memory[clip.file] = sound
            tell(clip, sound)
            // the words themselves are not written down
            FileLog.d("Clips: the sound of ${clip.channel}/${clip.id}: music $music, letters ${text.length}, topic ${clip.topic}")
        }
        if (now == null) next()
    }

    private fun tell(clip: Clip, sound: Sound) {
        // music plays behind many videos: it tells something only when nothing else does
        if (sound.music && ClipsConfig.tunes && clip.topic == null && (clip.text?.length ?: 0) < WORDY) {
            clip.topic = ClipsTopic.MUSIC
            heard(clip)
        }
        val text = sound.text
        if (text.isBlank()) return
        clip.speech = text
        val topic = ClipsTopic.at(NgramCore.heardTopic(text)) ?: return
        clip.topic = topic
        clip.guessed = false
        heard(clip)
    }

    /** @param words the speech was listened to and not only the music */
    private class Sound(val text: String, val music: Boolean, val words: Boolean)

    companion object {
        private val words get() = ClipsConfig.ears && DictationAsr.isSupported()

        private const val MOST = 10

        /** A post with so many letters says itself what it is about, even if it is not clear to us. */
        private const val WORDY = 60
        private const val LARGEST = 20L * 1024 * 1024

        private val memory = object : LinkedHashMap<Long, Sound>(64, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Sound>) = size > 200
        }

        /** The model for the language of the app; Russian, Ukrainian and English are one model. */
        fun route(): DictationAsr.Route? = DictationAsr.route(listOf(LocaleController.getInstance().currentLocale.language))
    }
}
