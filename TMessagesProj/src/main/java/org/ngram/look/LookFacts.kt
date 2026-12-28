/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.graphics.drawable.Drawable
import org.ngram.admin.Board
import org.ngram.admin.ReadyBadge
import org.ngram.admin.TermSheet
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.Components.AnimatedEmojiDrawable

/**
 * What stands in a profile, each thing with a name, and in two parts: what the author of Ngram has given and what the owner of
 * the profile says. A line without a name says nothing to somebody who sees it for the first time.
 */
internal object LookFacts {
    /** A badge or a medal: what it is called, what it is given for and until when. */
    class Prize(val icon: () -> Drawable?, val name: String, val kind: String, val words: String, val link: String?)

    class Fact(val perk: Perk, val label: String, val value: String)

    fun prizes(dialog: Long): List<Prize> = Board.badges(dialog).map { badge ->
        Prize(
            { ReadyBadge.of(badge.emoji)?.drawable() ?: AnimatedEmojiDrawable.make(UserConfig.selectedAccount, AnimatedEmojiDrawable.CACHE_TYPE_MESSAGES, badge.emoji) },
            badge.name ?: getString(R.string.NgramBadgeRow),
            listOfNotNull(getString(R.string.NgramShownBadge), badge.until.takeIf { it > 0 }?.let { formatString(R.string.NgramAdminUntil, TermSheet.moment(it)) }).joinToString(" · "),
            Board.told(badge, dialog), badge.link,
        )
    } + Looks.of(dialog)?.medals.orEmpty().filter { ReadyBadge.of(it.sign) != null }.map { medal ->
        Prize(
            { medal.drawable() }, medal.name,
            listOfNotNull(getString(R.string.NgramShownMedal), medal.at.takeIf { it > 0 }?.let(TermSheet::moment)).joinToString(" · "),
            medal.about.orEmpty(), null,
        )
    }

    /** The author may also give what people choose by themselves, a title for example. */
    private fun isGiven(dialog: Long, perk: Perk) = perk.given || Board.person(dialog)?.look?.get(perk).let { it != null && it != Looks.CHOOSE && it == Looks.value(dialog, perk) }

    fun given(dialog: Long) = all(dialog).filter { isGiven(dialog, it.perk) }

    fun own(dialog: Long) = all(dialog).filter { !isGiven(dialog, it.perk) }

    private fun all(dialog: Long): List<Fact> = Looks.of(dialog)?.let { look -> ORDER.mapNotNull { perk -> look[perk]?.let { fact(perk, it) } } }.orEmpty()

    private fun fact(perk: Perk, text: String): Fact? {
        val value = when (perk) {
            Perk.CHECKED -> "✓ " + getString(R.string.NgramShownChecked)
            Perk.NUMBER -> "№ $text"
            Perk.QUOTE -> "«$text»"
            Perk.DAY -> Edits.words(perk, text)
            Perk.ZONE -> Edits.clock(text)
            Perk.TAGS -> LookCell.tags(text).joinToString(" ") { "#$it" }
            Perk.LINKS, Perk.START, Perk.TEAM, Perk.ADS, Perk.SPARE -> text.lines().mapNotNull(Edits::link).joinToString("\n") { it.removePrefix("https://") }
            else -> text
        }
        val label = when (perk) {
            Perk.ZONE -> R.string.NgramShownTime
            Perk.LINKS -> R.string.NgramShownLinks
            else -> perk.title
        }
        return if (value.isBlank()) null else Fact(perk, getString(label), value)
    }

    private val ORDER = listOf(Perk.CHECKED, Perk.TITLE, Perk.LEVEL, Perk.POINTS, Perk.THANKS, Perk.NUMBER, Perk.STATUS, Perk.QUOTE, Perk.DAY, Perk.ZONE) + LookSheet.FACTS + LookSheet.LINKS + listOf(Perk.TAGS, Perk.LINKS)
}
