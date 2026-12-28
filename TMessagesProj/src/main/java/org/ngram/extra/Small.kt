/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.Field
import org.ngram.look.fields
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** Small switches, all off until the user turns them on. Asked while things are drawn, so the answers are kept in an array. */
enum class Small(val title: Int, private val part: Part) {
    SHOW_HIDDEN(R.string.NgramSmallHidden, Part.CHAT),
    SHOW_COVERED(R.string.NgramSmallCovered, Part.CHAT),
    NO_PREVIEWS(R.string.NgramSmallPreviews, Part.CHAT),
    HEAR_FIRST(R.string.NgramSmallHear, Part.CHAT),
    NO_GIFT_BUTTON(R.string.NgramSmallGift, Part.CHAT),
    NO_BOT_MENU(R.string.NgramSmallBotMenu, Part.CHAT),
    NO_GREETING(R.string.NgramSmallGreeting, Part.CHAT),
    NO_STAR(R.string.NgramSmallStar, Part.CHAT),
    NO_TODO(R.string.NgramSmallTodo, Part.CHAT),
    NO_BOOST(R.string.NgramSmallBoost, Part.MENU),
    NO_REPORT(R.string.NgramSmallReport, Part.MENU),
    NO_CLEAR(R.string.NgramSmallClear, Part.MENU),
    NO_WALLPAPER(R.string.NgramSmallWallpaper, Part.MENU),
    PLAIN_PROFILE(R.string.NgramSmallColours, Part.PROFILE),
    NO_PINNED_GIFTS(R.string.NgramSmallPinned, Part.PROFILE),
    NO_RATING(R.string.NgramSmallRating, Part.PROFILE),
    NO_MUSIC(R.string.NgramSmallMusic, Part.PROFILE),
    NO_BUSINESS(R.string.NgramSmallBusiness, Part.PROFILE),
    NO_BIRTHDAY(R.string.NgramSmallBirthday, Part.PROFILE),
    NO_CHANNEL(R.string.NgramSmallChannel, Part.PROFILE),
    NO_STATUS(R.string.NgramSmallStatus, Part.PROFILE),
    NO_THIRD_MARK(R.string.NgramSmallMark, Part.PROFILE),
    LOWERCASE(R.string.NgramSmallLowercase, Part.APP);

    private enum class Part(val title: Int) { CHAT(R.string.NgramSmallChat), MENU(R.string.NgramSmallMenu), PROFILE(R.string.NgramSmallProfile), APP(R.string.NgramSmallApp) }

    fun set(value: Boolean) {
        chosen[ordinal] = value
        ExtraConfig.put("small_$name", value)
    }

    companion object {
        private val chosen by lazy { BooleanArray(entries.size) { ExtraConfig.flag("small_${entries[it].name}", false) } }

        @JvmStatic
        fun on(one: Small) = chosen[one.ordinal] && Features.on(Feature.SMALL)

        internal fun fill(items: ArrayList<UItem>, screen: SmallActivity) {
            for (part in Part.entries) {
                items.add(UItem.asHeader(getString(part.title)))
                entries.filter { it.part == part }.forEach { items.add(screen.row(it, chosen[it.ordinal])) }
                items.add(UItem.asShadow(if (part == Part.APP) getString(R.string.NgramSmallAgain) else null))
            }
        }
    }
}

/** Asked for every text of the interface, so there is no more than one check while it is off. */
object SmallText {
    @JvmStatic
    fun hint(usual: String): String = if (Features.on(Feature.SMALL)) own.ifEmpty { usual } else usual

    private var kept: String? = null
    var own: String
        get() = kept ?: ExtraConfig.text("hint").also { kept = it }
        set(value) { kept = value; ExtraConfig.put("hint", value) }

    @JvmStatic
    fun shown(text: String?): String? = if (text == null || !Small.on(Small.LOWERCASE) || '%' in text || text.startsWith("http")) text else text.lowercase()

    /** The same for a text that values are still to be put into; a place for a value must stay as it is. */
    @JvmStatic
    fun pattern(text: String?): String? = if (text == null || !Small.on(Small.LOWERCASE) || CAPITAL_PLACE.containsMatchIn(text) || "http" in text) text else text.lowercase()

    private val CAPITAL_PLACE = Regex("%[^a-zA-Z%]*[A-Z]")
}

class SmallActivity : BasePreferencesActivity() {
    override fun getTitle(): String = getString(R.string.FtSmall)

    fun row(one: Small, on: Boolean): UItem = uCheck(1 + one.ordinal, getString(one.title), on, searchable = false)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        Small.fill(items, this)
        items.add(UItem.asButton(HINT, R.drawable.msg_edit, getString(R.string.NgramSmallHint), SmallText.own))
        items.add(UItem.asShadow(null))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id == HINT) return fields(getString(R.string.NgramSmallHint), "", listOf(Field(getString(R.string.TypeMessage), 40)), start = listOf(SmallText.own)) { (text) ->
            SmallText.own = text.trim()
            listView?.adapter?.update(true)
        }
        Small.entries.getOrNull(item.id - 1)?.let { one -> toggleBooleanSettingAndRefresh(item) { one.set(it) } }
    }

    private companion object {
        const val HINT = 1000
    }
}
