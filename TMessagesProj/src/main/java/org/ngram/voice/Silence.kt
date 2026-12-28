/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.voice

import android.content.Context
import android.view.View
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MediaController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.ActionBarMenuItem
import org.telegram.ui.ActionBar.ActionBarMenuSubItem
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.LayoutHelper

/** Long pauses of voice and video messages are left out by the player itself. */
object Silence {
    /** Shorter pauses are the breath of the speech. */
    const val SHORTEST_US = 600_000L

    /** What is left of a pause, so that sentences do not run into each other. */
    const val LEFT_US = 150_000L
    const val LEVEL: Short = 900

    private val preferences by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_voice", Context.MODE_PRIVATE) }

    var chosen: Boolean
        get() = preferences.getBoolean("skip_silence", false)
        set(value) = preferences.edit().putBoolean("skip_silence", value).apply()

    @JvmStatic
    fun on() = Features.on(Feature.SKIP_SILENCE) && chosen

    /** The line in the menu of the speed; music has no pauses to skip. */
    class Item(menu: ActionBarMenuItem, resources: Theme.ResourcesProvider?) {
        private val cell = ActionBarMenuSubItem(menu.context, 2, false, false, resources).apply {
            setTextAndIcon(getString(R.string.FtSkipSilence), R.drawable.msg_mute_period)
            minimumWidth = dp(196f)
            setOnClickListener {
                chosen = !chosen
                setChecked(chosen)
                MediaController.getInstance().applySkipSilence()
            }
        }
        private val gap = menu.lazilyAddColoredGap()
        private val item = menu.lazilyAddView(cell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48))

        fun update(music: Boolean) {
            val seen = if (!music && Features.on(Feature.SKIP_SILENCE)) View.VISIBLE else View.GONE
            gap.setVisibility(seen)
            item.setVisibility(seen)
            cell.setChecked(chosen)
        }
    }
}
