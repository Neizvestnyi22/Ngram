/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.chat

import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.EditTextCaption

/** Letters of other shapes for the chosen words. They are ordinary characters, so everybody sees them in any app. */
object TextStyles {
    private fun shift(upper: Int, lower: Int, digit: Int = 0, but: Map<Char, String> = emptyMap()): (String) -> String = { text ->
        buildString {
            for (c in text) when {
                c in but -> append(but[c])
                c in 'A'..'Z' && upper > 0 -> appendCodePoint(upper + (c - 'A'))
                c in 'a'..'z' && lower > 0 -> appendCodePoint(lower + (c - 'a'))
                c in '0'..'9' && digit > 0 -> appendCodePoint(digit + (c - '0'))
                else -> append(c)
            }
        }
    }

    private fun over(mark: Char): (String) -> String = { text -> buildString { for (c in text) { append(c); if (!c.isWhitespace() && !c.isHighSurrogate()) append(mark) } } }

    private const val PLAIN = "abcdefghijklmnopqrstuvwxyzабвгдеёжзийклмнопрстуфхцчшщъыьэюя?!.,"
    private const val TURNED = "ɐqɔpǝɟƃɥᴉɾʞlɯuodbɹsʇnʌʍxʎzɐƍʚɹɓǝǝжεиņʞvwноudɔɯʎфхǹҺmmqıqєoιʁ¿¡˙'"
    private const val SMALL = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ"

    private val STYLES: List<Pair<String, (String) -> String>> = listOf(
        "Bold" to shift(0x1D5D4, 0x1D5EE, 0x1D7EC),
        "Script" to shift(0x1D4D0, 0x1D4EA),
        "Gothic" to shift(0x1D56C, 0x1D586),
        "Double" to shift(0x1D538, 0x1D552, 0x1D7D8, mapOf('C' to "ℂ", 'H' to "ℍ", 'N' to "ℕ", 'P' to "ℙ", 'Q' to "ℚ", 'R' to "ℝ", 'Z' to "ℤ")),
        "Circle" to shift(0x24B6, 0x24D0),
        "Wide" to shift(0xFF21, 0xFF41, 0xFF10),
        "Small" to { text -> text.map { if (it.lowercaseChar() in 'a'..'z') SMALL[it.lowercaseChar() - 'a'] else it }.joinToString("") },
        "Turned" to { text -> text.lowercase().map { c -> PLAIN.indexOf(c).let { if (it < 0) c else TURNED[it] } }.reversed().joinToString("") },
        "Spaced" to { text -> text.toList().joinToString(" ") },
        "Waves" to { text -> text.mapIndexed { i, c -> if (i % 2 == 0) c.uppercaseChar() else c.lowercaseChar() }.joinToString("") },
        "Struck" to over('\u0336'),
        "Under" to over('\u0332'),
        "Dotted" to over('\u0324'),
        "Hearts" to { text -> "♡ $text ♡" },
        "Stars" to { text -> "✦ $text ✦" },
    )

    @JvmStatic
    fun on() = Features.on(Feature.TEXT_STYLES)

    @JvmStatic
    fun choose(field: EditTextCaption, resources: Theme.ResourcesProvider?) {
        val from = minOf(field.selectionStart, field.selectionEnd)
        val to = maxOf(field.selectionStart, field.selectionEnd)
        if (from < 0 || from == to) return
        val written = field.text ?: return
        val text = written.substring(from, to)
        val short = text.replace('\n', ' ').take(24)
        val shown = STYLES.map { it.second(text) to it.second(short) }.filter { it.first != text }
        AlertDialog.Builder(field.context, resources).setTitle(getString(R.string.FtTextStyles))
            .setItems(shown.map { it.second }.toTypedArray<CharSequence>()) { _, i ->
                if (to <= field.length()) {
                    written.replace(from, to, shown[i].first)
                    field.setSelection(from + shown[i].first.length)
                }
            }.show()
    }

    internal fun fits() = PLAIN.length == TURNED.length && SMALL.length == 26
}
