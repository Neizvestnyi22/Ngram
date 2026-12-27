/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.util.Locale

/** The languages that posts with words may be in. None chosen: any. */
class ClipsLanguagesActivity : BasePreferencesActivity() {

    override fun getTitle(): String = getString(R.string.NgramClipsLanguages)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val chosen = ClipsConfig.languages
        ALL.forEachIndexed { i, code -> items.add(UItem.asCheck(i + 1, name(code)).setChecked(code in chosen)) }
        items.add(UItem.asShadow(getString(R.string.NgramClipsLanguagesInfo)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        val code = ALL.getOrNull(item.id - 1) ?: return
        toggleBooleanSettingAndRefresh(item) { on -> ClipsConfig.languages = if (on) ClipsConfig.languages + code else ClipsConfig.languages - code }
    }

    companion object {
        /** The ones with their own letters are told apart exactly, the others by the letters that only they have. */
        val ALL = listOf("ru", "uk", "en", "be", "sr", "de", "es", "pt", "pl", "tr", "it", "fr", "ar", "fa", "he", "hi", "ko", "ja", "zh")
        private val LATIN = setOf("en", "de", "es", "pt", "pl", "tr", "it", "fr")

        fun name(code: String): String = Locale(code).let { it.getDisplayLanguage(it).replaceFirstChar(Char::uppercase) }

        /** Null is a post without words or too short to tell. */
        fun fits(language: String?): Boolean {
            val chosen = ClipsConfig.languages
            return chosen.isEmpty() || language == null || language in chosen || language == "latin" && chosen.any { it in LATIN }
        }
    }
}
