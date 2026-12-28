/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.glass

import android.graphics.Color
import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi
import kotlin.math.min
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dpf2
import org.telegram.messenger.R

/** The shader of liquid_glass_ios.agsl with the optics that the user has set. */
@RequiresApi(33)
class LiquidLens {

    @JvmField
    val shader = RuntimeShader(code)

    /** For a shape of this size on the screen; [scale] pixels of the picture are in a pixel of the screen, [power] is 0..1. */
    fun optics(width: Float, height: Float, scale: Float, power: Float) {
        val half = min(width, height) / 2f
        val depth = min(half * 0.62f, dpf2(20f))
        shader.setFloatUniform("optics", depth * scale, depth * IosStyle.bend * 0.28f * power * scale, IosStyle.rainbow * 0.03f, 1.03f)
        shader.setFloatUniform("light", maxOf(dpf2(1.2f) * scale, 1f), IosStyle.light * 0.09f * power, dpf2(8f) * scale, IosStyle.light * 0.012f * power)
    }

    fun shape(centerX: Float, centerY: Float, width: Float, height: Float, radius: Float, tint: Int) {
        shader.setFloatUniform("center", centerX, centerY)
        shader.setFloatUniform("size", width / 2f, height / 2f)
        shader.setFloatUniform("radius", radius, radius, radius, radius)
        val a = Color.alpha(tint) / 255f
        shader.setFloatUniform("foreground_color_premultiplied", Color.red(tint) / 255f * a, Color.green(tint) / 255f * a, Color.blue(tint) / 255f * a, a)
    }

    private companion object {
        val code: String by lazy { AndroidUtilities.readRes(R.raw.liquid_glass_ios) }
    }
}
