/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.Field
import org.ngram.look.fields
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Written words become a voice message with the voices of the phone itself: no key, no service, nothing leaves the phone. */
class SpeakActivity(private val chat: ChatActivity, private var text: String) : BasePreferencesActivity() {
    private var engine: TextToSpeech? = null
    private var ready: Boolean? = null
    private var voices: List<android.speech.tts.Voice> = emptyList()
    private var voice: android.speech.tts.Voice? = null
    private val wish = Sound.Wish(speed = ExtraConfig.int("speak_speed", 100) / 100f, pitch = ExtraConfig.int("speak_pitch", 0))

    override fun getTitle(): String = getString(R.string.FtSpeak)

    override fun onFragmentCreate(): Boolean {
        engine = TextToSpeech(ApplicationLoader.applicationContext) { status ->
            AndroidUtilities.runOnUIThread {
                val now = engine ?: return@runOnUIThread
                ready = status == TextToSpeech.SUCCESS
                if (ready == true) try {
                    val mine = Locale.getDefault().language
                    voices = now.voices.orEmpty().filter { !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }.sortedWith(compareBy({ it.locale.language != mine }, { it.locale.displayName }, { it.name }))
                    val kept = ExtraConfig.text("speak_voice")
                    voice = voices.firstOrNull { it.name == kept } ?: now.defaultVoice
                } catch (e: Exception) {
                    FileLog.e(e)
                }
                listView?.adapter?.update(true)
            }
        }
        return super.onFragmentCreate()
    }

    override fun onFragmentDestroy() {
        engine?.shutdown()
        engine = null
        super.onFragmentDestroy()
    }

    private fun name(one: android.speech.tts.Voice): String {
        val same = voices.filter { it.locale == one.locale }
        return one.locale.getDisplayName(Locale.getDefault()).replaceFirstChar { it.uppercase() } + if (same.size > 1) " ${same.indexOf(one) + 1}" else ""
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        if (ready != true) return run { items.add(UItem.asShadow(getString(if (ready == null) R.string.Loading else R.string.NgramSpeakNone))) }
        items.add(UItem.asButton(TEXT, R.drawable.msg_edit, getString(R.string.NgramSpeakText), text.replace('\n', ' ').let { if (it.length > 22) it.take(21).trimEnd() + "…" else it }))
        items.add(UItem.asButton(VOICE, R.drawable.msg_voice_unmuted, getString(R.string.NgramSpeakVoice), voice?.let(::name).orEmpty()))
        items.add(UItem.asShadow(null))
        items.add(UItem.asHeader(getString(R.string.NgramSoundSpeed)))
        items.add(UItem.asIntSlideView(0, 50, (wish.speed * 100).toInt(), 200, { "$it%" }) { wish.speed = it / 100f; ExtraConfig.put("speak_speed", it) })
        items.add(UItem.asHeader(getString(R.string.NgramSoundPitch)))
        items.add(UItem.asIntSlideView(0, -12, wish.pitch, 12, { if (it > 0) "+$it" else "$it" }) { wish.pitch = it; ExtraConfig.put("speak_pitch", it) })
        items.add(UItem.asShadow(getString(R.string.NgramSpeakInfo)))
        items.add(UItem.asButton(LISTEN, R.drawable.msg_played, getString(R.string.NgramSoundListen)))
        items.add(UItem.asButton(SEND, R.drawable.msg_send, getString(R.string.NgramSpeakSend)).accent())
        items.add(UItem.asShadow(null))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            TEXT -> ask()
            VOICE -> org.ngram.ui.Pick.one(context, resourceProvider, getString(R.string.NgramSpeakVoice), voices.map(::name), voices.indexOfFirst { it.name == voice?.name }) { i ->
                voice = voices[i]
                ExtraConfig.put("speak_voice", voices[i].name)
                listView?.adapter?.update(true)
            }?.show()
            LISTEN -> if (text.isBlank()) ask() else engine?.run {
                this@SpeakActivity.voice?.let { voice = it }
                setSpeechRate(wish.speed)
                setPitch(Math.pow(2.0, wish.pitch / 12.0).toFloat())
                speak(text.take(TextToSpeech.getMaxSpeechInputLength() - 1), TextToSpeech.QUEUE_FLUSH, null, "listen")
            }
            SEND -> if (text.isBlank()) ask() else send()
        }
    }

    private fun ask() = fields(getString(R.string.NgramSpeakText), "", listOf(Field(getString(R.string.NgramSpeakText), 3000, needed = true, lines = 6)), start = listOf(text)) { (words) ->
        text = words
        listView?.adapter?.update(true)
    }

    private fun send() {
        val now = engine ?: return
        val words = text.take(TextToSpeech.getMaxSpeechInputLength() - 1)
        val made = File(Sound.folder(), "speak_${System.currentTimeMillis()}.ogg")
        var long = 0.0
        ServerWork.start(this, getTitle(), {
            if (long > 0) {
                finishFragment()
                Sound.send(chat, made, long, true, "", "", ByteArray(0))
            }
        }, R.string.NgramSpeakWrong) {
            val raw = File(Sound.folder(), "speak.wav")
            val done = CountDownLatch(1)
            var fine = false
            now.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { fine = true; done.countDown() }
                @Deprecated("Deprecated in Java") override fun onError(id: String?) = done.countDown()
                override fun onError(id: String?, code: Int) = done.countDown()
            })
            now.stop()
            voice?.let { now.voice = it }
            // speed and height are changed afterwards by the same code as in the sound screen, so what was heard is what is sent
            now.setSpeechRate(1f)
            now.setPitch(1f)
            if (now.synthesizeToFile(words, Bundle(), raw, "file") != TextToSpeech.SUCCESS || !done.await(120, TimeUnit.SECONDS) || !fine) throw IllegalStateException("No speech")
            check()
            long = Sound.voice(raw, made, wish, 1f) { say("$it%") }
            raw.delete()
            null
        }
    }

    companion object {
        private const val TEXT = 1
        private const val VOICE = 2
        private const val LISTEN = 3
        private const val SEND = 4

        fun on() = Features.on(Feature.SPEAK)
    }
}
