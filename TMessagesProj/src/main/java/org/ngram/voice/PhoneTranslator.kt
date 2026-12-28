/*
 * This is the source code of Ngram for Android, a fork of exteraGram.
 * It is licensed under GNU GPL v. 3 or later, see LICENSE.
 */
package org.ngram.voice

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import org.telegram.messenger.FileLog

/** Translates on the phone itself: the words of a call never leave it. A language is downloaded once. Used on the main thread. */
object PhoneTranslator {
    val languages: List<String> by lazy { TranslateLanguage.getAllLanguages() }

    /** The pair that is being used and whether its languages are here already. */
    private class Pair(val name: String, val translator: Translator) {
        var ready = false
    }

    private var pair: Pair? = null
    private val identifier by lazy { LanguageIdentification.getClient() }

    /** [last] is the language of the words before: a few words alone say little. The answer names the language it was. */
    fun translate(text: String, last: String?, to: String, loading: () -> Unit, done: (words: String?, from: String?) -> Unit) = try {
        identifier.identifyLanguage(text).addOnCompleteListener { found ->
            val code = if (found.isSuccessful) found.result?.let(Words::base) else null
            val from = code?.takeIf { it in languages && (last == null || text.length >= SURE) } ?: last
            when {
                from == null -> done(text, null)
                from == to -> done(text, from)
                else -> run(from, to, text, loading) { done(it, from) }
            }
        }
        Unit
    } catch (e: Exception) {
        FileLog.e(e)
        done(null, last)
    }

    private fun run(from: String, to: String, text: String, loading: () -> Unit, done: (String?) -> Unit) {
        val name = "$from>$to"
        val now = pair?.takeIf { it.name == name } ?: run {
            pair?.translator?.close()
            Pair(name, Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build())).also { pair = it }
        }
        fun go() {
            if (pair !== now) return done(null)
            now.translator.translate(text).addOnCompleteListener { done(if (it.isSuccessful) it.result else null) }
        }
        if (now.ready) return go()
        loading()
        now.translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).addOnCompleteListener {
            now.ready = it.isSuccessful
            if (it.isSuccessful) go() else done(null)
        }
    }

    fun close() {
        pair?.translator?.close()
        pair = null
    }

    /** Below this many letters a language is only guessed. */
    private const val SURE = 24
}
