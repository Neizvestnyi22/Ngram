/*
 * This is the source code of Ngram for Android, a fork of exteraGram.
 * It is licensed under GNU GPL v. 3 or later, see LICENSE.
 */
package org.ngram.voice

import android.content.Context
import androidx.core.content.edit
import com.exteragram.messenger.translator.TranslationProviders
import com.exteragram.messenger.translator.TranslatorUtils
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.tgnet.TLRPC
import java.util.Locale

/** What the speech of videos, clips and calls is translated into. */
object SpeechConfig {
    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_speech", Context.MODE_PRIVATE) }

    /** For videos, stories and clips; empty: the captions stay as they are spoken. */
    @JvmStatic
    var captions: String
        get() = store.getString("captions", "").orEmpty()
        set(value) = store.edit { putString("captions", value) }.also { remember(value) }

    /** For calls, in the same way. */
    @JvmStatic
    var calls: String
        get() = store.getString("calls", "").orEmpty()
        set(value) = store.edit { putString("calls", value) }.also { remember(value) }

    /** What people spoke in the videos where the user had to tell it, the newest first. */
    var spoken: List<String>
        get() = store.getString("spoken", "").orEmpty().split(',').filter { it.isNotEmpty() }
        set(value) = store.edit { putString("spoken", value.distinct().take(4).joinToString(",")) }

    /** The languages that were chosen last, the newest first: they are offered before the others. */
    val recent: List<String> get() = store.getString("recent", "").orEmpty().split(',').filter { it.isNotEmpty() }

    private fun remember(code: String) {
        if (code.isNotEmpty()) store.edit { putString("recent", (listOf(code) + (recent - code)).take(3).joinToString(",")) }
    }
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
