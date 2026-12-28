/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.UpdateAppearance
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R

/** Sets of colours for names, frames, backgrounds and badges. The names are written on the board and never change. */
enum class Palette(val title: Int, vararg colors: Long) {
    GOLD(R.string.NgramToneGold, 0xFFFFC83D, 0xFFFF8A1F),
    SUNSET(R.string.NgramToneSunset, 0xFFFF9A5A, 0xFFE8456B),
    EMERALD(R.string.NgramToneEmerald, 0xFF45D6A8, 0xFF0F9A74),
    SKY(R.string.NgramToneSky, 0xFF3FC1FF, 0xFF1C7FF0),
    OCEAN(R.string.NgramToneOcean, 0xFF6F9BFF, 0xFF3552E0),
    TEAL(R.string.NgramToneTeal, 0xFF4FD8E0, 0xFF138FA8),
    RUBY(R.string.NgramToneRuby, 0xFFFF6B6B, 0xFFD42A4C),
    PURPLE(R.string.NgramTonePurple, 0xFFB07BFF, 0xFF6A3DE8),
    PINK(R.string.NgramTonePink, 0xFFFF86C8, 0xFFE0368E),
    NIGHT(R.string.NgramToneNight, 0xFF6B6FD8, 0xFF2B2F7A),
    STEEL(R.string.NgramToneSteel, 0xFF8FA3B8, 0xFF4C6076),
    ICE(R.string.NgramToneIce, 0xFF9BE4FF, 0xFF5AA0F2),
    SILVER(R.string.NgramToneSilver, 0xFFE3E9F0, 0xFF93A1B0),
    BRONZE(R.string.NgramToneBronze, 0xFFE8A878, 0xFF9A5A33),
    PLATINUM(R.string.NgramTonePlatinum, 0xFFCFF2F0, 0xFF7FA6C9),
    RAINBOW(R.string.NgramToneRainbow, 0xFFFF5F6D, 0xFFFFB23F, 0xFF4CD07D, 0xFF3FA9F5, 0xFFA56BFF),
    FIRE(R.string.NgramToneFire, 0xFFFFD23F, 0xFFFF7A1A, 0xFFD9201A),
    NEON(R.string.NgramToneNeon, 0xFF2BFFC6, 0xFF1FA2FF, 0xFFE84CFF),
    FOREST(R.string.NgramToneForest, 0xFF9BDB4D, 0xFF2F7D32),
    CANDY(R.string.NgramToneCandy, 0xFFFF9CEE, 0xFFB28DFF, 0xFF6EB5FF);

    val colors = IntArray(colors.size) { colors[it].toInt() }
    val top get() = colors.first()
    val bottom get() = colors.last()

    /** Colours that go round and meet themselves. */
    val round: IntArray get() = colors + colors.reversedArray().drop(1)

    fun line(width: Float, height: Float = 0f): Shader = LinearGradient(0f, 0f, width, height, colors, null, Shader.TileMode.MIRROR)

    fun sweep(): Shader = SweepGradient(0f, 0f, round, null)

    /** One object for a set of colours, so that equal texts stay equal. */
    val span by lazy { Ink(this) }

    /** The colours of a whole profile, in the way of Telegram; the text on them is white. */
    val profile: MessagesController.PeerColor by lazy {
        MessagesController.PeerColor.ngram(dim(bottom, .74f), dim(this.colors[this.colors.size / 2 - if (this.colors.size == 2) 1 else 0], .86f), dim(bottom, .5f))
    }

    private fun dim(color: Int, by: Float): Int {
        fun part(shift: Int) = ((color shr shift and 255) * by).toInt() shl shift
        return 0xFF shl 24 or part(16) or part(8) or part(0)
    }

    class Ink(palette: Palette) : CharacterStyle(), UpdateAppearance {
        private val shader = palette.line(AndroidUtilities.dp(120f).toFloat())

        override fun updateDrawState(paint: TextPaint) {
            paint.shader = shader
        }
    }

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name }

        /** Behind a photo: grey, since the photo has colours of its own. */
        val PHOTO: MessagesController.PeerColor by lazy { MessagesController.PeerColor.ngram(0xFF20242C.toInt(), 0xFF2C323D.toInt(), 0xFF11141A.toInt()) }
    }
}
