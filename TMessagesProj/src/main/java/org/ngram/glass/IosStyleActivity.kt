/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.glass

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.ui.named
import org.telegram.messenger.LocaleController.getString
import org.ngram.look.Field
import org.ngram.look.fields
import org.ngram.look.sure
import org.telegram.messenger.R
import org.telegram.messenger.browser.Browser
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** The look of iOS: the glass, the motion and the layout, each with a switch of its own. */
class IosStyleActivity : BasePreferencesActivity() {

    private enum class Row { ON, GLASS, ALLOW, MOTION, DROP, TITLES, CHAT, FIELD, COMPOSE, SWITCHES, RESET, CREDITS }

    private val preview by lazy { GlassPreview(context) }
    private val presets by lazy { PresetRow(context, ::use, ::save, ::ask) }

    private fun use(one: Preset) {
        if (IosStyle.motion != one.motion) rebuild = true
        one.apply()
        renew()
    }

    private fun renew() {
        presets.renew()
        listView.adapter.update(true)
        preview.invalidate()
    }

    private fun save() = fields(getString(R.string.NgramPresetSave), getString(R.string.NgramPresetSaveInfo), listOf(Field(getString(R.string.NgramPresetName), 24))) { (name) ->
        Preset.save(name)
        renew()
    }

    private fun ask(one: Preset) = sure(one.name, getString(R.string.NgramPresetForget), getString(R.string.Delete)) {
        Preset.forget(one)
        renew()
    }

    /** The other screens are built anew only when it is known that something in them has moved. */
    private var rebuild = false

    override fun getTitle(): String = getString(R.string.NgramIos)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        fun check(row: Row, title: Int, on: Boolean, info: Int = 0) =
            items.add(uCheck(row, getString(title), on, if (info != 0) getString(info) else null, searchable = false))

        items.add(UItem.asCustom(PREVIEW, preview))
        items.add(UItem.asShadow(null))
        check(Row.ON, R.string.NgramIosOn, IosStyle.on, R.string.NgramIosOnInfo)
        items.add(UItem.asShadow(null))
        if (IosStyle.on) {
            items.add(UItem.asHeader(getString(R.string.NgramPresets)))
            items.add(UItem.asCustom(PRESETS, presets))
            items.add(UItem.asShadow(getString(R.string.NgramPresetsInfo)))
            items.add(UItem.asHeader(getString(R.string.NgramIosGlass)))
            if (IosStyle.canRefract) {
                check(Row.GLASS, R.string.NgramIosRefract, IosStyle.glass, R.string.NgramIosRefractInfo)
                if (IosStyle.glass) {
                    if (!IosStyle.allowed) items.add(uButton(Row.ALLOW, getString(R.string.NgramIosAllow), R.drawable.msg_settings, searchable = false))
                    slider(items, R.string.NgramIosBend, IosStyle.bend) { IosStyle.bend = it }
                    slider(items, R.string.NgramIosRainbow, IosStyle.rainbow) { IosStyle.rainbow = it }
                    slider(items, R.string.NgramIosFrost, IosStyle.frost) { IosStyle.frost = it }
                    slider(items, R.string.NgramIosLight, IosStyle.light) { IosStyle.light = it }
                }
                items.add(UItem.asShadow(getString(if (IosStyle.glass && !IosStyle.allowed) R.string.NgramIosAllowInfo else R.string.NgramIosGlassInfo)))
            } else {
                items.add(UItem.asShadow(getString(R.string.NgramIosOldAndroid)))
            }

            items.add(UItem.asHeader(getString(R.string.NgramIosMotion)))
            check(Row.MOTION, R.string.NgramIosSprings, IosStyle.motion, R.string.NgramIosPressInfo)
            if (IosStyle.motion) slider(items, R.string.NgramIosStrength, IosStyle.strength) { IosStyle.strength = it }
            check(Row.DROP, R.string.NgramIosDrop, IosStyle.drop, R.string.NgramIosDropInfo)
            items.add(UItem.asShadow(null))

            items.add(UItem.asHeader(getString(R.string.NgramIosLayout)))
            check(Row.TITLES, R.string.NgramIosTitles, IosStyle.titles)
            check(Row.CHAT, R.string.NgramIosChat, IosStyle.chat, R.string.NgramIosChatInfo)
            check(Row.FIELD, R.string.NgramIosField, IosStyle.field, R.string.NgramIosFieldInfo)
            check(Row.COMPOSE, R.string.NgramIosCompose, IosStyle.compose, R.string.NgramIosComposeInfo)
            check(Row.SWITCHES, R.string.NgramIosSwitches, IosStyle.switches)
            items.add(UItem.asShadow(getString(R.string.NgramIosLayoutInfo)))
            items.add(uButton(Row.RESET, getString(R.string.NgramIosReset), R.drawable.msg_reset, searchable = false))
        }
        items.add(uButton(Row.CREDITS, getString(R.string.NgramIosCredits), R.drawable.msg_info, searchable = false))
        items.add(UItem.asShadow(getString(R.string.NgramIosCreditsInfo)))
    }

    private fun slider(items: ArrayList<UItem>, title: Int, value: Int, change: (Int) -> Unit) {
        val show = { number: Int -> if (number == 0) getString(R.string.NgramClipsOff) else number.toString() }
        val item = UItem.asIntSlideView(1, 0, value, 10, { show(it) }) {
            change(it)
            presets.renew()
            preview.invalidate()
        }
        items.add(item.named { "${getString(title)}: $it" })
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (Row.entries.getOrNull(item.id - 1)) {
            Row.ON -> layout(item) { IosStyle.on = it }
            Row.GLASS -> toggleBooleanSettingAndRefresh(item) { IosStyle.glass = it }
            Row.ALLOW -> {
                IosStyle.allow()
                listView.adapter.update(true)
            }
            Row.MOTION -> layout(item) { IosStyle.motion = it }
            Row.DROP -> toggleBooleanSettingAndRefresh(item) { IosStyle.drop = it }
            Row.TITLES -> layout(item) { IosStyle.titles = it }
            Row.CHAT -> layout(item) { IosStyle.chat = it }
            Row.FIELD -> layout(item) { IosStyle.field = it }
            Row.COMPOSE -> layout(item) { IosStyle.compose = it }
            Row.SWITCHES -> layout(item) { IosStyle.switches = it }
            Row.RESET -> {
                IosStyle.resetSliders()
                listView.adapter.update(true)
            }
            Row.CREDITS -> Browser.openUrl(parentActivity, "https://github.com/0kzh/glisse")
            null -> {}
        }
        presets.renew()
        preview.invalidate()
    }

    private fun layout(item: UItem, change: (Boolean) -> Unit) {
        toggleBooleanSettingAndRefresh(item) { change(it) }
        rebuild = true
    }

    override fun onPause() {
        super.onPause()
        rebuildIfNeeded()
    }

    override fun onFragmentDestroy() {
        rebuildIfNeeded()
        super.onFragmentDestroy()
    }

    private fun rebuildIfNeeded() {
        if (!rebuild) return
        rebuild = false
        parentLayout?.rebuildAllFragmentViews(false, false)
    }

    private companion object {
        const val PREVIEW = 1000
        const val PRESETS = 1001
    }
}
