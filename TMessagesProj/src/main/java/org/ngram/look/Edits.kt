/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.app.DatePickerDialog
import android.graphics.drawable.Drawable
import org.ngram.admin.ReadyBadge
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.Components.BulletinFactory
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

/** Asks for the value of a [Perk] in the way that fits it, and tells it in words. The same for one's own look and for a gift. */
object Edits {

    fun words(perk: Perk, value: String?): String = when {
        value == null -> ""
        value == Looks.CHOOSE -> getString(R.string.NgramGiveChoice)
        else -> when (perk.kind) {
            Perk.Kind.TONE -> Palette.of(value)?.let { getString(it.title) }.orEmpty()
            Perk.Kind.FRAME -> Frame.of(value)?.words.orEmpty()
            Perk.Kind.DECOR -> Decor.of(value)?.let { getString(it.title) }.orEmpty()
            Perk.Kind.EFFECT -> Effect.of(value)?.let { getString(it.title) }.orEmpty()
            Perk.Kind.FLAG, Perk.Kind.PHOTO -> getString(R.string.NgramLookOn)
            Perk.Kind.SCENE -> Scene.of(value)?.let { getString(it.title) }.orEmpty()
            Perk.Kind.ZONE -> clock(value)
            Perk.Kind.EMOJI -> Pattern.words(value)
            Perk.Kind.PICK -> Perk.Option.of(value)?.let { getString(it.title) }.orEmpty()
            Perk.Kind.DAY -> day(value)?.let { (days, title) -> until(days, title) }.orEmpty()
            else -> value.replace('\n', ' ')
        }
    }

    /** What time it is there now. */
    fun clock(zone: String): String = DateFormat.getTimeInstance(DateFormat.SHORT, LocaleController.getInstance().currentLocale).apply { timeZone = TimeZone.getTimeZone(zone) }.format(Date())

    /** The days that are left, and what it is. */
    fun day(value: String): Pair<Int, String>? {
        val at = value.substringBefore('|').toLongOrNull() ?: return null
        val now = Calendar.getInstance().let { it.timeInMillis + it.timeZone.getOffset(it.timeInMillis) } / 86_400_000L
        return (at - now).toInt() to value.substringAfter('|', "")
    }

    fun until(days: Int, title: String) = when {
        days > 0 -> formatString(R.string.NgramLookDaysLeft, title, days)
        days == 0 -> formatString(R.string.NgramLookDayToday, title)
        else -> formatString(R.string.NgramLookDaysPast, title, -days)
    }

    fun palettes(none: Boolean) = nothing(none) + Palette.entries.map { PickSheet.Choice(getString(it.title), it.name) { Sample.tone(it) } }

    private fun nothing(there: Boolean) = if (!there) emptyList() else listOf(PickSheet.Choice(getString(R.string.NgramLookNone), "") { empty() })

    private fun empty(): Drawable = Sample {}

    /** The answer is null when it is taken away. A [Perk.PHOTO] is chosen by the screen itself. */
    fun ask(screen: BaseFragment, perk: Perk, now: String?, picture: (() -> Unit)? = null, done: (String?) -> Unit) {
        val activity = screen.parentActivity ?: return
        val title = getString(perk.title)
        val old = now.takeIf { it != Looks.CHOOSE }
        fun pick(all: List<PickSheet.Choice>, then: (String) -> Unit) = PickSheet(activity, screen.resourceProvider, title, all) { then(it[0].value as String) }.show()
        fun plain(all: List<PickSheet.Choice>) = pick(nothing(old != null) + all) { done(it.ifEmpty { null }) }
        when (perk.kind) {
            Perk.Kind.TONE -> pick(nothing(old != null) + PickSheet.Choice(getString(R.string.NgramToneOwn), "#") { Sample.wheel() } + palettes(false)) {
                if (it == "#") ToneSheet(screen, title, old, done).show() else done(it.ifEmpty { null })
            }
            Perk.Kind.SCENE -> plain(Scene.entries.map { PickSheet.Choice(getString(it.title), it.name) { it.sample() } })
            Perk.Kind.DECOR -> plain(Decor.entries.map { PickSheet.Choice(getString(it.title), it.name) { Sample.decor(it) } })
            Perk.Kind.EFFECT -> plain(Effect.entries.map { PickSheet.Choice(getString(it.title), it.name) { it.sample() } })
            Perk.Kind.FRAME -> FrameSheet(screen, old, picture, done).show()
            Perk.Kind.FLAG, Perk.Kind.PHOTO -> done(if (old == null) "1" else null)
            Perk.Kind.NUMBER -> screen.fields(title, null, listOf(Field("0", 7, needed = false, number = true)), start = listOf(old)) { (text) -> done(text.trimStart('0').ifEmpty { null }) }
            Perk.Kind.PICK -> plain(perk.options.map { one -> PickSheet.Choice(getString(one.title), one.name) { Sample.option(perk, one) } })
            Perk.Kind.EMOJI -> EmojiSheet(screen, title, old, done).show()
            Perk.Kind.ZONE -> done(if (old == null) TimeZone.getDefault().id else null)
            Perk.Kind.DAY -> screen.fields(title, getString(R.string.NgramLookDayAsk), listOf(Field(getString(R.string.NgramLookDayName), perk.longest, needed = false)), start = listOf(old?.substringAfter('|'))) { (name) ->
                if (name.isEmpty()) return@fields done(null)
                val calendar = Calendar.getInstance()
                DatePickerDialog(activity, { _, year, month, day ->
                    val at = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { clear(); set(year, month, day) }.timeInMillis / 86_400_000L
                    done("$at|$name")
                }, calendar[Calendar.YEAR], calendar[Calendar.MONTH], calendar[Calendar.DAY_OF_MONTH]).show()
            }
            Perk.Kind.TEXT, Perk.Kind.LINES, Perk.Kind.LINKS -> {
                val many = perk.longest > 100 || perk.kind != Perk.Kind.TEXT
                val hint = getString(if (perk.kind == Perk.Kind.LINKS) R.string.NgramLookLinksAsk else if (perk.kind == Perk.Kind.LINES) R.string.NgramLookAskAsk else perk.title)
                screen.fields(title, null, listOf(Field(hint, perk.longest, needed = false, lines = if (many) 5 else 1)), start = listOf(old)) { (text) ->
                    val lines = if (perk.kind == Perk.Kind.LINKS) text.lines().mapNotNull(::link) else listOf(text)
                    if (text.isNotEmpty() && lines.isEmpty()) BulletinFactory.of(screen).createErrorBulletin(getString(R.string.NgramAdminLinkWrong)).show()
                    else done(lines.joinToString("\n").ifEmpty { null })
                }
            }
        }
    }

    /** Whatever people write for an address, as an address; null when it is none. */
    fun link(text: String): String? {
        val words = text.trim()
        val url = when {
            words.isEmpty() -> return null
            words.startsWith("@") -> "https://t.me/" + words.drop(1)
            words.startsWith("https://") -> words
            words.startsWith("http://") -> "https://" + words.drop(7)
            else -> "https://$words"
        }
        return url.takeIf { it.matches(Regex("https://[^\\s/.]+(\\.[^\\s/.]+)+(/\\S*)?")) }
    }

    fun signs() = ReadyBadge.entries.map { PickSheet.Choice(it.words, it.number) { it.drawable() } }

    fun metals() = listOf(Palette.GOLD, Palette.SILVER, Palette.BRONZE, Palette.PLATINUM, Palette.RUBY, Palette.EMERALD).map { PickSheet.Choice(getString(it.title), it) { Sample.tone(it) } }
}
