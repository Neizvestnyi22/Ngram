/*

 This is the source code of exteraGram for Android.

 We do not and cannot prevent the use of our code,
 but be respectful and credit the original author.

 Copyright @exteraGram, 2022-2026

 Licensed under the GNU GPL v. 3 or later, with the additional terms
 in ADDITIONAL_TERMS.md at the root of the repository.

*/

package com.exteragram.messenger.preferences

import org.ngram.update.NgramUpdater
import org.ngram.features.FeaturesActivity
import org.ngram.features.Features
import org.ngram.features.Feature
import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.View
import com.exteragram.messenger.plugins.PluginsController
import com.exteragram.messenger.plugins.ui.PluginsActivity
import com.exteragram.messenger.preferences.appearance.AppearancePreferencesActivity
import com.exteragram.messenger.preferences.chats.ChatsPreferencesActivity
import com.exteragram.messenger.preferences.components.HeaderSettingsCell
import com.exteragram.messenger.useSystemIconShape
import com.exteragram.messenger.utils.addIf
import com.exteragram.messenger.utils.system.VibratorUtils
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.BuildVars
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.browser.Browser
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.LaunchActivity
import java.util.ArrayList

class MainPreferencesActivity : BasePreferencesActivity() {

    enum class PreferenceItem {
        HEADER_CELL,
        FEATURES,
        LOOK,
        CLUB,
        COMMON_WALL,
        FONTS,
        IOS_STYLE,
        SYNC,
        GENERAL_CATEGORY,
        APPEARANCE_CATEGORY,
        CHATS_CATEGORY,
        PLUGINS_CATEGORY,
        OTHER_CATEGORY,
        OFFICIAL_LINKS,
        AUTHOR,
        SOURCE_CODE,
        BASED_ON;

        val id: Int = ordinal + 1
    }

    private lateinit var headerSettingsCell: HeaderSettingsCell

    override fun getTitle(): String = getString(R.string.Preferences)
    override fun needHideTitle(): Boolean = true

    override fun createView(context: Context): View {
        headerSettingsCell = HeaderSettingsCell(context)
        fragmentView = super.createView(context)
        if (parentLayout?.isRightLayout == true) actionBar.setBackButtonImage(R.drawable.ic_ab_close)
        return fragmentView
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asCustomShadow(headerSettingsCell, 198).setId(PreferenceItem.HEADER_CELL.id))

        items.add(uButton(PreferenceItem.FEATURES, getString(R.string.NgramFeatures), R.drawable.msg_customize, linkAlias = "features"))
        items.addIf(Features.on(Feature.LOOKS), uButton(PreferenceItem.LOOK, getString(R.string.NgramLook), R.drawable.menu_premium_effects, linkAlias = "look"))
        items.addIf(org.ngram.look.Club.there, uButton(PreferenceItem.CLUB, getString(R.string.NgramClub), R.drawable.msg_groups, linkAlias = "club"))
        items.addIf(org.ngram.look.Wall.isOpen(org.ngram.look.Wall.COMMON), uButton(PreferenceItem.COMMON_WALL, getString(R.string.NgramCommon), R.drawable.msg_message, linkAlias = "commonWall"))
        items.addIf(Features.on(Feature.FONTS), uButton(PreferenceItem.FONTS, getString(R.string.FtFonts), R.drawable.msg_photo_text_framed, linkAlias = "fonts"))
        items.add(uButton(PreferenceItem.IOS_STYLE, getString(R.string.NgramIos), R.drawable.msg_theme, linkAlias = "iosStyle"))
        items.add(uButton(PreferenceItem.SYNC, getString(R.string.NgramSync), R.drawable.msg_retry, linkAlias = "sync"))
        items.add(UItem.asShadow(getString(R.string.NgramFeaturesInfo)))

        items.add(UItem.asHeader(getString(R.string.Categories)))
        items.add(uButton(PreferenceItem.GENERAL_CATEGORY, getString(R.string.General), R.drawable.msg_media, linkAlias = "general"))
        items.add(uButton(PreferenceItem.APPEARANCE_CATEGORY, getString(R.string.Appearance), R.drawable.msg_theme, linkAlias = "appearance"))
        items.add(uButton(PreferenceItem.CHATS_CATEGORY, getString(R.string.SearchAllChatsShort), R.drawable.msg_discussion, linkAlias = "chats"))
        items.addIf(PluginsController.isPluginEngineSupported() && Features.on(Feature.PLUGINS), uButton(PreferenceItem.PLUGINS_CATEGORY, getString(R.string.Plugins), R.drawable.msg_plugins, linkAlias = "plugins"))
        items.add(uButton(PreferenceItem.OTHER_CATEGORY, getString(R.string.LocalOther), R.drawable.msg_fave, linkAlias = "other"))
        items.add(UItem.asShadow())

        items.add(UItem.asHeader(getString(R.string.Links)))
        items.add(uButton(PreferenceItem.OFFICIAL_LINKS, getString(R.string.NgramLinks), R.drawable.msg_link2, linkAlias = "officialLinks"))
        items.add(uButton(PreferenceItem.AUTHOR, getString(R.string.NgramAuthor), R.drawable.msg_openprofile, "@" + org.ngram.admin.Links.AUTHOR.substringAfterLast('/'), linkAlias = "author"))
        items.add(uButton(PreferenceItem.SOURCE_CODE, getString(R.string.SourceCode), R.drawable.msg_link, "Ngram", linkAlias = "sourceCode"))
        items.add(uButton(PreferenceItem.BASED_ON, getString(R.string.NgramBasedOn), R.drawable.msg_info, "GitHub", showDivider = false, linkAlias = "basedOn"))
        items.add(UItem.asShadow())
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id <= 0 || item.id > PreferenceItem.entries.size) return
        val clickedItem = PreferenceItem.entries[item.id - 1]
        when (clickedItem) {
            PreferenceItem.HEADER_CELL -> if (!BuildVars.PM_BUILD) (parentActivity as? LaunchActivity)?.checkAppUpdate(true)
            PreferenceItem.GENERAL_CATEGORY -> presentFragment(GeneralPreferencesActivity())
            PreferenceItem.APPEARANCE_CATEGORY -> presentFragment(AppearancePreferencesActivity())
            PreferenceItem.CHATS_CATEGORY -> presentFragment(ChatsPreferencesActivity())
            PreferenceItem.PLUGINS_CATEGORY -> presentFragment(PluginsActivity())
            PreferenceItem.OTHER_CATEGORY -> presentFragment(OtherPreferencesActivity())
            PreferenceItem.FEATURES -> presentFragment(FeaturesActivity())
            PreferenceItem.LOOK -> presentFragment(org.ngram.look.LookActivity())
            PreferenceItem.CLUB -> presentFragment(org.ngram.look.ClubActivity())
            PreferenceItem.COMMON_WALL -> presentFragment(org.ngram.look.WallActivity(org.ngram.look.Wall.COMMON))
            PreferenceItem.OFFICIAL_LINKS -> presentFragment(org.ngram.admin.LinksActivity())
            PreferenceItem.AUTHOR -> Browser.openUrl(parentActivity, org.ngram.admin.Links.AUTHOR)
            PreferenceItem.FONTS -> presentFragment(org.ngram.fonts.FontsActivity())
            PreferenceItem.IOS_STYLE -> presentFragment(org.ngram.glass.IosStyleActivity())
            PreferenceItem.SYNC -> presentFragment(org.ngram.sync.SyncActivity())
            PreferenceItem.SOURCE_CODE -> Browser.openUrl(parentActivity, NgramUpdater.REPO_URL)
            PreferenceItem.BASED_ON -> Browser.openUrl(parentActivity, NgramUpdater.BASE_URL)
        }
    }

    override fun onLongClick(item: UItem, view: View, position: Int, x: Float, y: Float): Boolean {
        if (item.id <= 0 || item.id > PreferenceItem.entries.size) return false
        val clickedItem = PreferenceItem.entries[item.id - 1]
        if (clickedItem == PreferenceItem.HEADER_CELL) {
            useSystemIconShape = !useSystemIconShape
            view.performHapticFeedback(VibratorUtils.getType(HapticFeedbackConstants.KEYBOARD_TAP), HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING)
            view.invalidate()
            return true
        }
        return super.onLongClick(item, view, position, x, y)
    }

    override fun getListTopPadding(topInset: Int): Int =
        topInset + ActionBar.getCurrentActionBarHeight() - AndroidUtilities.dp(20f)
}
