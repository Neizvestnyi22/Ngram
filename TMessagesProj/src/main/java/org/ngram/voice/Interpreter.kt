/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.edit
import com.exteragram.messenger.translator.TranslationProviders
import com.exteragram.messenger.translator.TranslatorUtils
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.tgnet.TLRPC
import org.telegram.ui.Dictation.DictationAsr
import org.telegram.ui.Dictation.DictationRecognizer
import java.util.Locale

/** The languages of a talk and how it is carried on. */
object SpeechConfig {
    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_speech", Context.MODE_PRIVATE) }

    var mine: String
        get() = store.getString("mine", null) ?: Locale.getDefault().language
        set(value) = store.edit { putString("mine", value) }

    var theirs: String
        get() = store.getString("theirs", null) ?: if (mine == "en") "es" else "en"
        set(value) = store.edit { putString("theirs", value) }

    var aloud: Boolean
        get() = store.getBoolean("aloud", true)
        set(value) = store.edit { putBoolean("aloud", value) }

    /** Turns to the other language by itself after an answer has been spoken. */
    var turns: Boolean
        get() = store.getBoolean("turns", false)
        set(value) = store.edit { putBoolean("turns", value) }

    var large: Boolean
        get() = store.getBoolean("large", false)
        set(value) = store.edit { putBoolean("large", value) }

    var rate: Float
        get() = store.getFloat("rate", 1f)
        set(value) = store.edit { putFloat("rate", value) }

    /** What the captions of videos are translated into; empty: they stay as they are spoken. */
    @JvmStatic
    var captions: String
        get() = store.getString("captions", "").orEmpty()
        set(value) = store.edit { putString("captions", value) }
}

/** A text from one language into another by the service that is chosen in the settings. Always answers on the main thread. */
object Words {
    @JvmStatic
    fun translate(text: String, from: String, to: String, done: (String?) -> Unit) {
        if (text.isBlank() || base(from) == base(to)) return done(text)
        var over = false
        fun end(result: String?) = AndroidUtilities.runOnUIThread {
            if (!over) {
                over = true
                done(result?.takeIf { it.isNotBlank() })
            }
        }
        val service = TranslationProviders.current().takeIf { it.isLanguageSupported(to) } ?: TranslationProviders.ALL.first()
        service.translate(text, from, to, object : TranslatorUtils.TranslateCallback {
            override fun onSuccess(translatedText: String?) = end(translatedText)
            override fun onSuccess(translated: TLRPC.TL_textWithEntities?) = end(translated?.text)
            override fun onFailed() = end(null)
        })
    }

    fun base(code: String) = code.substringBefore('-').substringBefore('_').lowercase(Locale.ROOT)
}

/** Hears one phrase. With tinyasr where its model for the language can be used, otherwise with what the phone has. */
class Ear(private val context: Context, private val account: Int, private val listener: Listener) {

    interface Listener {
        fun level(level: Float)
        fun text(text: String)
        fun done(text: String, failed: Boolean)
    }

    private var own: DictationRecognizer? = null
    private var system: SpeechRecognizer? = null
    private var last = ""
    private var over = false

    fun start(language: String): Boolean {
        over = false
        last = ""
        if (inside(language)) {
            val recognizer = DictationRecognizer(context, account, 0, false, object : DictationRecognizer.Listener {
                override fun onLevel(level: Float) = listener.level(level)
                override fun onText(full: String?) {
                    last = full.orEmpty()
                    listener.text(last)
                }

                override fun onStopped(full: String?, error: String?) = finish(full ?: last, error != null)
            })
            own = recognizer
            recognizer.setForceDownload(true)
            recognizer.start()
            recognizer.setLanguage(language)
            return true
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return false
        system = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onRmsChanged(db: Float) = listener.level(((db + 2f) / 12f).coerceIn(0f, 1f))
                override fun onPartialResults(results: Bundle?) = heard(results)
                override fun onResults(results: Bundle?) {
                    heard(results)
                    finish(last, false)
                }

                override fun onError(error: Int) = finish(last, last.isEmpty() && error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(type: Int, params: Bundle?) {}
            })
            startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            )
        }
        return true
    }

    private fun heard(results: Bundle?) {
        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
        if (text.isBlank()) return
        last = text
        listener.text(text)
    }

    fun stop() {
        own?.stop()
        system?.stopListening()
    }

    fun cancel() {
        over = true
        own?.cancel()
        system?.destroy()
        own = null
        system = null
    }

    private fun finish(text: String, failed: Boolean) {
        if (over) return
        over = true
        own = null
        system?.destroy()
        system = null
        listener.done(text.trim(), failed)
    }

    companion object {
        /** True when the speech in this language stays on the phone for certain. */
        fun inside(language: String) = DictationAsr.isUsable() && DictationAsr.modelOf(language) != null
    }
}

/** Says a text aloud with the voice of the phone. */
class Voice(context: Context) {
    private var ready = false
    private var waiting: (() -> Unit)? = null
    private var after: (() -> Unit)? = null
    private val speech = TextToSpeech(context.applicationContext) { status ->
        AndroidUtilities.runOnUIThread {
            ready = status == TextToSpeech.SUCCESS
            waiting?.let { if (ready) it() }
            waiting = null
        }
    }

    init {
        speech.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) = AndroidUtilities.runOnUIThread { after?.invoke(); after = null }

            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) = AndroidUtilities.runOnUIThread { after = null }
        })
    }

    /** False when the phone has no voice for the language. */
    fun say(text: String, language: String, then: (() -> Unit)? = null): Boolean {
        if (!ready) {
            waiting = { say(text, language, then) }
            return true
        }
        val locale = Locale.forLanguageTag(language)
        if (speech.isLanguageAvailable(locale) < TextToSpeech.LANG_AVAILABLE) return false
        speech.language = locale
        speech.setSpeechRate(SpeechConfig.rate)
        after = then
        speech.speak(text.take(TextToSpeech.getMaxSpeechInputLength() - 1), TextToSpeech.QUEUE_FLUSH, null, "ngram")
        return true
    }

    fun hush() {
        after = null
        waiting = null
        if (ready) speech.stop()
    }

    fun close() {
        hush()
        speech.shutdown()
    }
}
