/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.content.Context
import android.view.ViewGroup
import org.ngram.admin.Board
import org.ngram.admin.ReadyBadge
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ChatActivity
import org.telegram.ui.LaunchActivity

/** Tells a person what the author has given them, once, with confetti. */
object Gifts {
    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_gifts", Context.MODE_PRIVATE) }

    /** What there is, by a key that does not change with the term, with its name. */
    private fun all(me: Long): Map<String, String> {
        val all = LinkedHashMap<String, String>()
        for (badge in Board.badges(me)) all["b" + (badge.kind ?: badge.emoji)] = badge.name ?: getString(R.string.NgramBadgeRow)
        val person = Board.person(me) ?: return all
        val now = System.currentTimeMillis() / 1000
        val look = person.look.alive(now)
        for (medal in look.medals) all["m" + medal.id] = medal.name
        for ((perk, value) in look.values) if (perk != Perk.HIDDEN) all["p" + perk.key] = getString(perk.title) + if (value.text == Looks.CHOOSE || value.text == "1") "" else ": " + Edits.words(perk, value.text)
        for ((name, until) in person.open) if (until == 0L || until > now) Feature.entries.find { it.name == name }?.let { all["f$name"] = getString(it.title) }
        return all
    }

    fun look() {
        val me = UserConfig.getInstance(UserConfig.selectedAccount).clientUserId
        if (me == 0L) return
        val now = all(me)
        val key = me.toString()
        val before = store.getStringSet(key, null)
        if (before == null) {
            // the first board after the installation is not news
            store.edit().putStringSet(key, now.keys.toSet()).apply()
            return
        }
        val new = now.filterKeys { it !in before }
        if (new.isEmpty()) {
            if (before != now.keys) store.edit().putStringSet(key, now.keys.toSet()).apply()
            return
        }
        if (!Features.on(Feature.LOOKS)) return
        val screen = LaunchActivity.getLastFragment() ?: return
        val activity = screen.parentActivity ?: return
        // not in the middle of a conversation: it waits for another screen
        if (screen is ChatActivity || screen.visibleDialog != null || screen.fragmentView == null) return
        store.edit().putStringSet(key, now.keys.toSet()).apply()
        val names = new.values.take(12).joinToString("\n") { "• $it" }
        val builder = AlertDialog.Builder(activity).setTitle(getString(R.string.NgramGiftTitle)).setMessage(getString(R.string.NgramGiftText) + "\n\n" + names)
            .setPositiveButton(getString(R.string.NgramGiftThanks), null)
        if (new.keys.any { it[0] == 'p' }) builder.setNegativeButton(getString(R.string.NgramLook)) { _, _ -> screen.presentFragment(LookActivity()) }
        new.keys.firstOrNull { it[0] == 'b' }?.drop(1)?.toLongOrNull()?.let(ReadyBadge::of)?.let { builder.setTopImage(it.drawable(), Palette.GOLD.top) }
        screen.showDialog(builder.create())
        Effect.CONFETTI.play(screen.fragmentView as? ViewGroup)
    }
}
