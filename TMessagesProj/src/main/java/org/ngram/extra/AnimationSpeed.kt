/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.animation.ValueAnimator
import android.os.Build
import android.provider.Settings
import org.lsposed.hiddenapibypass.HiddenApiBypass
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog

/** All the animations of the app faster or slower. The scale chosen in Android's own settings stays in force. */
object AnimationSpeed {
    /** In percent; the last one stands for “at once”. */
    val CHOICES = intArrayOf(50, 75, 100, 125, 150, 175, 200, 300, AT_ONCE)
    const val AT_ONCE = 10_000

    /** Telegram's own smooth numbers do not go through Android's animator: they multiply the passed time by this. */
    @JvmField
    @Volatile
    var factor = 1f
    private var applied = 1f

    var percent: Int
        get() = ExtraConfig.int("animation_speed", 100)
        set(value) {
            ExtraConfig.put("animation_speed", value)
            apply()
        }

    /** At the start, when the app comes to the front (Android sets its own scale then) and after a change. */
    @JvmStatic
    fun apply() {
        val wanted = if (Features.on(Feature.ANIMATION_SPEED)) percent.coerceIn(25, AT_ONCE) / 100f else 1f
        factor = wanted
        if (wanted == 1f && applied == 1f) return
        try {
            val system = Settings.Global.getFloat(ApplicationLoader.applicationContext.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            if (Build.VERSION.SDK_INT >= 28) HiddenApiBypass.addHiddenApiExemptions("Landroid/animation/ValueAnimator;")
            ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, system / wanted)
            applied = wanted
        } catch (e: Throwable) {
            FileLog.e(e)
        }
    }
}
