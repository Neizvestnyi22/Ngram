/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.UpdateAppearance
import androidx.core.graphics.ColorUtils
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import java.util.concurrent.ConcurrentHashMap

/**
 * Sets of colours for names, frames, backgrounds and badges. The names are written on the board and never change. Colours of
 * one's own are a set too, its name is the colours themselves: `#FF8A1F-22A6F2`.
 */
class Palette private constructor(val name: String, val title: Int, val colors: IntArray) {
    override fun equals(other: Any?) = other is Palette && other.name == name
    override fun hashCode() = name.hashCode()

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
        val middle = this.colors[this.colors.size / 2 - if (this.colors.size == 2) 1 else 0]
        MessagesController.PeerColor.ngram(rich(bottom, 5.2), rich(middle, 3.4), rich(bottom, 9.0))
    }

    /** The same colours, dark enough for white words. */
    val deep: IntArray by lazy {
        val last = (this.colors.size - 1).coerceAtLeast(1)
        IntArray(this.colors.size) { rich(this.colors[it], 3.3 + 1.7 * it / last) }
    }

    /** The colours of a name, moved towards white on a dark ground and towards black on a light one, until they can be read there. */
    fun readable(words: Int): IntArray = if (isLight(words)) light else dark

    /** For the large white name on the coloured top of a profile: nearly white, or it would be lost there. */
    val pale: IntArray by lazy { IntArray(this.colors.size) { ColorUtils.blendARGB(light[it], Color.WHITE, .6f) } }

    private val light by lazy { IntArray(this.colors.size) { reach(this.colors[it], Color.WHITE) } }
    private val dark by lazy { IntArray(this.colors.size) { reach(this.colors[it], Color.BLACK) } }

    private fun reach(color: Int, end: Int): Int {
        var now = color
        var part = 0f
        while (part < .9f) {
            val seen = ColorUtils.calculateLuminance(now)
            if (if (end == Color.WHITE) seen >= .5 else seen <= .4) break
            part += .05f
            now = ColorUtils.blendARGB(color, end, part)
        }
        return now
    }

    /**
     * As dark as white words need, and still a colour: only the lightness goes down. A yellow would turn to mud, so on its way
     * down it goes towards orange, as gold does in a shadow.
     */
    private fun rich(color: Int, contrast: Double): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        val hue = hsl[0]
        val light = hsl[2]
        // greys stay grey
        if (hsl[1] > .12f) hsl[1] = (hsl[1] * 1.04f + .04f).coerceAtMost(.9f)
        var now = color or (0xFF shl 24)
        while (hsl[2] > .06f && ColorUtils.calculateContrast(Color.WHITE, now) < contrast) {
            hsl[2] -= .012f
            if (hue in 36f..72f) hsl[0] = hue - (hue - 28f) * ((light - hsl[2]) / light).coerceIn(0f, 1f) * .8f
            now = ColorUtils.HSLToColor(hsl)
        }
        return now
    }

    class Ink(palette: Palette) : CharacterStyle(), UpdateAppearance {
        private val light by lazy { shader(palette.light) }
        private val dark by lazy { shader(palette.dark) }
        private val pale by lazy { shader(palette.pale) }

        private fun shader(colors: IntArray) = LinearGradient(0f, 0f, AndroidUtilities.dp(120f).toFloat(), 0f, colors, null, Shader.TileMode.MIRROR)

        override fun updateDrawState(paint: TextPaint) {
            paint.shader = if (isTop(paint)) pale else if (isLight(paint.color)) light else dark
        }
    }

    companion object {
        /** Whether words of this colour stand on a dark ground. */
        fun isLight(words: Int) = ColorUtils.calculateLuminance(words or (0xFF shl 24)) > .5

        /** The names in lists are smaller, and those on a plain ground are not quite white. */
        fun isTop(paint: TextPaint) = paint.textSize >= AndroidUtilities.dpf2(18f) && ColorUtils.calculateLuminance(paint.color or (0xFF shl 24)) > .97

        private val list = ArrayList<Palette>()
        val entries: List<Palette> get() = list

        private fun made(name: String, title: Int, vararg colors: Long) = Palette(name, title, IntArray(colors.size) { colors[it].toInt() }).also(list::add)

        val GOLD = made("GOLD", R.string.NgramToneGold, 0xFFFFC83D, 0xFFFF8A1F)
        val SUNSET = made("SUNSET", R.string.NgramToneSunset, 0xFFFF9A5A, 0xFFE8456B)
        val EMERALD = made("EMERALD", R.string.NgramToneEmerald, 0xFF45D6A8, 0xFF0F9A74)
        val SKY = made("SKY", R.string.NgramToneSky, 0xFF3FC1FF, 0xFF1C7FF0)
        val OCEAN = made("OCEAN", R.string.NgramToneOcean, 0xFF6F9BFF, 0xFF3552E0)
        val TEAL = made("TEAL", R.string.NgramToneTeal, 0xFF4FD8E0, 0xFF138FA8)
        val RUBY = made("RUBY", R.string.NgramToneRuby, 0xFFFF6B6B, 0xFFD42A4C)
        val PURPLE = made("PURPLE", R.string.NgramTonePurple, 0xFFB07BFF, 0xFF6A3DE8)
        val PINK = made("PINK", R.string.NgramTonePink, 0xFFFF86C8, 0xFFE0368E)
        val NIGHT = made("NIGHT", R.string.NgramToneNight, 0xFF6B6FD8, 0xFF2B2F7A)
        val STEEL = made("STEEL", R.string.NgramToneSteel, 0xFF8FA3B8, 0xFF4C6076)
        val ICE = made("ICE", R.string.NgramToneIce, 0xFF9BE4FF, 0xFF5AA0F2)
        val SILVER = made("SILVER", R.string.NgramToneSilver, 0xFFE3E9F0, 0xFF93A1B0)
        val BRONZE = made("BRONZE", R.string.NgramToneBronze, 0xFFE8A878, 0xFF9A5A33)
        val PLATINUM = made("PLATINUM", R.string.NgramTonePlatinum, 0xFFCFF2F0, 0xFF7FA6C9)
        val RAINBOW = made("RAINBOW", R.string.NgramToneRainbow, 0xFFFF5F6D, 0xFFFFB23F, 0xFF4CD07D, 0xFF3FA9F5, 0xFFA56BFF)
        val FIRE = made("FIRE", R.string.NgramToneFire, 0xFFFFD23F, 0xFFFF7A1A, 0xFFD9201A)
        val NEON = made("NEON", R.string.NgramToneNeon, 0xFF2BFFC6, 0xFF1FA2FF, 0xFFE84CFF)
        val FOREST = made("FOREST", R.string.NgramToneForest, 0xFF9BDB4D, 0xFF2F7D32)
        val CANDY = made("CANDY", R.string.NgramToneCandy, 0xFFFF9CEE, 0xFFB28DFF, 0xFF6EB5FF)
        val LAVENDER = made("LAVENDER", R.string.NgramToneLavender, 0xFFCBB7FF, 0xFF8A6FE0)
        val MINT = made("MINT", R.string.NgramToneMint, 0xFFA8F0D0, 0xFF3FB08A)
        val PEACH = made("PEACH", R.string.NgramTonePeach, 0xFFFFC9A3, 0xFFE98A62)
        val CORAL = made("CORAL", R.string.NgramToneCoral, 0xFFFF9A8B, 0xFFE85A4F)
        val LIME = made("LIME", R.string.NgramToneLime, 0xFFD4F04A, 0xFF7DB512)
        val LEMON = made("LEMON", R.string.NgramToneLemon, 0xFFFFF07A, 0xFFD9A800)
        val CHERRY = made("CHERRY", R.string.NgramToneCherry, 0xFFFF5C7A, 0xFF9E1235)
        val WINE = made("WINE", R.string.NgramToneWine, 0xFFB23A5E, 0xFF5A1230)
        val PLUM = made("PLUM", R.string.NgramTonePlum, 0xFFC06AD0, 0xFF6A2A7E)
        val INDIGO = made("INDIGO", R.string.NgramToneIndigo, 0xFF7A7CFF, 0xFF352FB0)
        val TURQUOISE = made("TURQUOISE", R.string.NgramToneTurquoise, 0xFF5EEAD4, 0xFF0E8F8A)
        val OLIVE = made("OLIVE", R.string.NgramToneOlive, 0xFFC2C468, 0xFF6E7228)
        val CHOCOLATE = made("CHOCOLATE", R.string.NgramToneChocolate, 0xFFB98563, 0xFF5B3520)
        val COFFEE = made("COFFEE", R.string.NgramToneCoffee, 0xFFD8BE9E, 0xFF8A6A4C)
        val SAND = made("SAND", R.string.NgramToneSand, 0xFFF0DFB4, 0xFFBF9C5E)
        val GRAPHITE = made("GRAPHITE", R.string.NgramToneGraphite, 0xFF9AA0A8, 0xFF3A3F47)
        val COAL = made("COAL", R.string.NgramToneCoal, 0xFF6A6D75, 0xFF15171B)
        val PEARL = made("PEARL", R.string.NgramTonePearl, 0xFFF6EEF0, 0xFFB9A3B4)
        val AURORA = made("AURORA", R.string.NgramToneAurora, 0xFF5BF0B0, 0xFF3FB6E8, 0xFF7A5CF0)
        val COSMOS = made("COSMOS", R.string.NgramToneCosmos, 0xFFE07AD8, 0xFF6A4BE0, 0xFF1B1A5E)
        val TROPIC = made("TROPIC", R.string.NgramToneTropic, 0xFFFFE066, 0xFFFF7F6B, 0xFF1FB5A8)
        val DAWN = made("DAWN", R.string.NgramToneDawn, 0xFFFFD9A0, 0xFFF59AB5, 0xFF7E8BE8)
        val AUTUMN = made("AUTUMN", R.string.NgramToneAutumn, 0xFFF7B733, 0xFFE0592A, 0xFF8A2D2D)
        val SPRING = made("SPRING", R.string.NgramToneSpring, 0xFFFFB7D5, 0xFFC5E98B, 0xFF58C08A)
        val AMBER = made("AMBER", R.string.NgramToneAmber, 0xFFFFCF5C, 0xFFC46A00)
        val LILAC = made("LILAC", R.string.NgramToneLilac, 0xFFE2B8F5, 0xFF9A5FC7)
        val MAGENTA = made("MAGENTA", R.string.NgramToneMagenta, 0xFFFF6AD5, 0xFFC41E8E)
        val AZURE = made("AZURE", R.string.NgramToneAzure, 0xFF7FD7FF, 0xFF2A8FD6)
        val SAPPHIRE = made("SAPPHIRE", R.string.NgramToneSapphire, 0xFF4F7DFF, 0xFF122C9E)
        val JADE = made("JADE", R.string.NgramToneJade, 0xFF6FDCB0, 0xFF1E7A5C)
        val MOSS = made("MOSS", R.string.NgramToneMoss, 0xFFA3B86C, 0xFF4B5E2A)
        val BRICK = made("BRICK", R.string.NgramToneBrick, 0xFFE08265, 0xFF8C3B25)
        val CARAMEL = made("CARAMEL", R.string.NgramToneCaramel, 0xFFF2B880, 0xFFA8642A)
        val CREAM = made("CREAM", R.string.NgramToneCream, 0xFFFFF3D6, 0xFFD9B98A)
        val STORM = made("STORM", R.string.NgramToneStorm, 0xFF8795B5, 0xFF3B4566, 0xFF1B2138)
        val MIDNIGHT = made("MIDNIGHT", R.string.NgramToneMidnight, 0xFF3E4C8A, 0xFF0E1330)
        val GRAPE = made("GRAPE", R.string.NgramToneGrape, 0xFF9A6BD9, 0xFF4A2A7A)
        val BERRY = made("BERRY", R.string.NgramToneBerry, 0xFFF26CA7, 0xFF8A1F5C, 0xFF3F1340)
        val PEACOCK = made("PEACOCK", R.string.NgramTonePeacock, 0xFF2FD6C3, 0xFF1F7FB8, 0xFF3A2F8F)
        val CITRUS = made("CITRUS", R.string.NgramToneCitrus, 0xFFFFF066, 0xFFFFB02E, 0xFFFF6A3D)
        val LAGOON = made("LAGOON", R.string.NgramToneLagoon, 0xFF9CF5E1, 0xFF39BFD1, 0xFF1D5FA8)
        val SAKURA = made("SAKURA", R.string.NgramToneSakura, 0xFFFFE3EC, 0xFFFFA9C6, 0xFFC96A97)
        val TWILIGHT = made("TWILIGHT", R.string.NgramToneTwilight, 0xFFFFB08A, 0xFFB0609E, 0xFF3B3A80)
        val VOLCANO = made("VOLCANO", R.string.NgramToneVolcano, 0xFFFF8A3D, 0xFFB3261E, 0xFF2A0E12)
        val ICEBERG = made("ICEBERG", R.string.NgramToneIceberg, 0xFFE8FBFF, 0xFF9AD4EC, 0xFF4C7FB8)
        val NEBULA = made("NEBULA", R.string.NgramToneNebula, 0xFFFF8AC9, 0xFF8A5CF0, 0xFF2AA8E0)
        val FLAMINGO = made("FLAMINGO", R.string.NgramToneFlamingo, 0xFFFFB8A8, 0xFFFF6F91)
        val OPAL = made("OPAL", R.string.NgramToneOpal, 0xFFCFF7E8, 0xFFC7D4FF, 0xFFF2C9F0)

        private val byName = list.associateBy { it.name }
        private val own = ConcurrentHashMap<String, Palette>()

        fun of(name: String?): Palette? {
            if (name == null || !name.startsWith("#")) return byName[name]
            own[name]?.let { return it }
            val colors = read(name)
            if (colors.isEmpty()) return null
            // the names come from other people: the table does not grow without an end
            if (own.size > 300) own.clear()
            return Palette(name, R.string.NgramToneOwn, (if (colors.size == 1) colors + colors else colors).toIntArray()).also { own[name] = it }
        }

        /** How many colours of one's own go together. */
        const val MOST = 4

        fun read(name: String?): List<Int> =
            if (name?.startsWith("#") != true) emptyList() else name.drop(1).split('-').take(MOST).mapNotNull { one -> one.takeIf { it.length == 6 && it.all { c -> c in '0'..'9' || c in 'A'..'F' || c in 'a'..'f' } }?.toIntOrNull(16)?.or(0xFF shl 24) }

        fun write(colors: List<Int>) = colors.take(MOST).joinToString("-", "#") { "%06X".format(java.util.Locale.ROOT, it and 0xFFFFFF) }

        /** Behind a photo: grey, since the photo has colours of its own. */
        val PHOTO: MessagesController.PeerColor by lazy { MessagesController.PeerColor.ngram(0xFF20242C.toInt(), 0xFF2C323D.toInt(), 0xFF11141A.toInt()) }
    }
}
