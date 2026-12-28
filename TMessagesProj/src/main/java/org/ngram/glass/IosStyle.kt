/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.glass

import android.animation.ValueAnimator
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import com.exteragram.messenger.centerTitle
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.LiteMode
import org.telegram.messenger.SharedConfig

/** The look and the feel of iOS: every part has a switch, and [on] turns them all off at once. */
object IosStyle {

    private val preferences: SharedPreferences by lazy {
        ApplicationLoader.applicationContext.getSharedPreferences("ngram_ios", Context.MODE_PRIVATE)
    }

    /** Grows with each change of the optics: the glass on the screen is made anew. */
    @JvmStatic
    @Volatile
    var version = 0
        private set

    var on by flag("on", true)

    // the glass; the sliders go from 0 to 10
    var glass by flag("glass", true)
    var bend by number("bend", 6)
    var rainbow by number("rainbow", 5)
    var frost by number("frost", 3)
    var light by number("light", 5)

    // the motion
    var motion by flag("motion", true)
    var strength by number("strength", 6)
    var drop by flag("drop", true)

    // the layout
    var titles by flag("titles", true)
    var chat by flag("chat", true)
    var field by flag("field", true)
    var compose by flag("compose", true)
    var switches by flag("switches", true)

    /** The lens needs shaders that work on what is drawn: Android 13. */
    @JvmField
    val canRefract = Build.VERSION.SDK_INT >= 33

    @JvmStatic fun refracts() = canRefract && on && glass
    /** The light on buttons that are not seen through. */
    @JvmStatic fun shines() = on && glass && light > 0
    @JvmStatic fun moves() = on && motion && strength > 0 && animated()
    @JvmStatic fun dropMoves() = on && drop && animated()
    /** The titles in the middle: here or in the settings of exteraGram. */
    @JvmStatic fun centered() = on && titles || centerTitle
    @JvmStatic fun chatHeader() = on && chat
    @JvmStatic fun roundField() = on && field
    @JvmStatic fun composeInHeader() = on && compose
    @JvmStatic fun iosSwitches() = on && switches

    /** The strength of the motion, 1 as in the original. */
    @JvmStatic fun force() = strength / 10f

    /** The blur of the glass in dp: 7 is what Telegram has. */
    @JvmStatic fun frostRadius() = if (refracts()) frost * 1.4f else 7f

    /** How many times smaller the picture behind the glass may be: as far as its blur hides that. Has to divide 10. */
    @JvmStatic
    fun glassDownsample(usual: Int, density: Float): Int {
        if (!refracts()) return usual
        val sigma = 0.57735f * frostRadius() * density + 0.5f
        return if (sigma >= 7f) usual else if (sigma >= 2.5f) 2 else 1
    }

    /** Whoever has turned the animations of the phone off does not want ours either. */
    private fun animated() = Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled()

    private const val GLASS = LiteMode.FLAG_LIQUID_GLASS or LiteMode.FLAG_CHAT_BLUR

    /** Whether the power saving of Telegram lets glass be drawn. */
    val allowed get() = LiteMode.isEnabled(LiteMode.FLAG_LIQUID_GLASS) && LiteMode.isEnabled(LiteMode.FLAG_CHAT_BLUR)

    fun allow() = LiteMode.toggleFlag(GLASS, true)

    /** Once, on phones that can take it: Telegram keeps the glass off on many of them. */
    @JvmStatic
    fun start() {
        if (!refracts() || preferences.getBoolean("started", false)) return
        preferences.edit().putBoolean("started", true).apply()
        if (SharedConfig.getDevicePerformanceClass() >= SharedConfig.PERFORMANCE_CLASS_AVERAGE) allow()
    }

    fun resetSliders() {
        bend = 6
        rainbow = 5
        frost = 3
        light = 5
        strength = 6
    }

    // read on every frame, so the value is kept here and not looked up
    private fun flag(key: String, default: Boolean) = Setting({ getBoolean(key, default) }, { putBoolean(key, it) })

    private fun number(key: String, default: Int) = Setting({ getInt(key, default) }, { putInt(key, it) })

    private class Setting<T : Any>(
        private val read: SharedPreferences.() -> T,
        private val write: SharedPreferences.Editor.(T) -> Unit,
    ) : ReadWriteProperty<IosStyle, T> {
        @Volatile
        private var kept: T? = null

        override fun getValue(thisRef: IosStyle, property: KProperty<*>): T =
            kept ?: thisRef.preferences.read().also { kept = it }

        override fun setValue(thisRef: IosStyle, property: KProperty<*>, value: T) {
            if (getValue(thisRef, property) == value) return
            kept = value
            thisRef.preferences.edit().apply { write(value) }.apply()
            version++
        }
    }
}
