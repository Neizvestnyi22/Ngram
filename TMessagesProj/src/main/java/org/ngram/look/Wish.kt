/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject
import org.ngram.admin.Admin
import org.ngram.admin.Board
import org.ngram.admin.ReadyBadge
import org.ngram.admin.Vault
import org.ngram.guard.Reports
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.Components.BulletinFactory

/**
 * What somebody asks the author of Ngram for. The letter is locked, so only the author can read it; when it has been
 * answered it goes from the group, and by that the one who has asked knows.
 */
internal object Wish {
    enum class Kind(val title: Int, val icon: Int) {
        LOOK(R.string.NgramWishLook, R.drawable.msg_theme), BADGE(R.string.NgramBadgeRow, R.drawable.msg_premium_badge),
        CHECKED(R.string.NgramWishChecked, R.drawable.msg_select), OTHER(R.string.NgramWishOther, R.drawable.msg_message)
    }

    class Letter(val id: Int, val from: Long, val name: String, val kind: Kind, val badge: ReadyBadge?, val words: String, val date: Int)

    private enum class State(val text: Int) { FREE(0), WAITS(R.string.NgramWishWaits), GIVEN(R.string.NgramWishGiven), REFUSED(R.string.NgramWishRefused), READ(R.string.NgramWishRead) }

    private const val MOST = 500
    private const val WEEK = 7 * 86_400_000L
    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_wishes", Context.MODE_PRIVATE) }

    /** Whether there is somebody to ask, and this is not the author. */
    fun there(account: Int) = Reports.there && !Admin.mine(account)

    fun write(kind: Kind, badge: ReadyBadge?, words: String): String =
        JSONObject().put("q", kind.name).put("w", words.trim().take(MOST)).apply { if (badge != null) put("b", badge.number) }.toString()

    fun read(entry: Club.Entry, text: String): Letter? = try {
        val one = JSONObject(text)
        Kind.entries.find { it.name == one.optString("q") }?.let { kind ->
            Letter(entry.id, entry.from, Reports.clean(entry.name, 100), kind, ReadyBadge.of(one.optLong("b")), Reports.clean(one.optString("w"), MOST), entry.date)
        }?.takeIf { it.kind != Kind.BADGE || it.badge != null }
    } catch (_: org.json.JSONException) {
        null
    }

    private fun key(account: Int, kind: Kind) = "${UserConfig.getInstance(account).clientUserId}_${kind.name}"

    private fun given(account: Int, kind: Kind, badge: Long): Boolean {
        val me = UserConfig.getInstance(account).clientUserId
        return when (kind) {
            Kind.LOOK -> Looks.may(me, Perk.SCENE)
            Kind.CHECKED -> Board.person(me)?.look?.get(Perk.CHECKED) != null
            Kind.BADGE -> badge != 0L && Board.badges(me).any { it.emoji == badge }
            Kind.OTHER -> false
        }
    }

    private fun state(account: Int, kind: Kind): State {
        val sent = store.getString(key(account, kind), null)?.split(' ')?.mapNotNull { it.toLongOrNull() }
        val badge = sent?.getOrNull(2) ?: 0
        return when {
            kind == Kind.LOOK && given(account, kind, 0) || sent != null && given(account, kind, badge) -> State.GIVEN
            sent == null || sent.size < 4 || System.currentTimeMillis() - sent[1] > 4 * WEEK -> State.FREE
            sent[3] == 0L -> State.WAITS
            else -> if (kind == Kind.OTHER) State.READ else State.REFUSED
        }
    }

    private fun keep(account: Int, kind: Kind, id: Long, at: Long, badge: Long, over: Boolean) = store.edit { putString(key(account, kind), "$id $at $badge ${if (over) 1 else 0}") }

    /** Letters that are not in the group any more have been answered. */
    private fun check(account: Int, done: () -> Unit) = Vault.queue.postRunnable {
        for (kind in Kind.entries) if (state(account, kind) == State.WAITS) try {
            val (id, at, badge) = store.getString(key(account, kind), "").orEmpty().split(' ').map { it.toLong() }
            if (id > 0 && Club.isGone(account, id.toInt())) keep(account, kind, id, at, badge, true)
        } catch (e: Exception) {
            org.telegram.messenger.FileLog.e(e)
        }
        AndroidUtilities.runOnUIThread(done)
    }

    /** What can be asked for, each with how it stands. */
    fun open(screen: BaseFragment) {
        val account = screen.currentAccount
        check(account) {
            if (screen.parentActivity == null) return@check
            screen.menu(
                getString(R.string.NgramWish), Kind.entries.map { kind -> { ask(screen, kind) }.let { Triple(kind.title, kind.icon, it) } },
                Kind.entries.map { kind -> getString(kind.title) + state(account, kind).let { if (it == State.FREE) "" else " · " + getString(it.text) } },
            )
        }
    }

    fun ask(screen: BaseFragment, kind: Kind) {
        val state = state(screen.currentAccount, kind)
        if (state == State.WAITS || state == State.GIVEN && kind == Kind.LOOK) {
            BulletinFactory.of(screen).createSimpleBulletin(R.raw.chats_infotip, getString(state.text)).show()
            return
        }
        if (kind != Kind.BADGE) return words(screen, kind, null)
        PickSheet(screen.parentActivity ?: return, screen.resourceProvider, getString(R.string.NgramBadgeRow), ReadyBadge.entries.map { PickSheet.Choice(it.words, it) { it.drawable() } }) { (one) ->
            words(screen, kind, one.value as ReadyBadge)
        }.show()
    }

    private fun words(screen: BaseFragment, kind: Kind, badge: ReadyBadge?) {
        val title = badge?.let { getString(kind.title) + " «" + it.words + "»" } ?: getString(kind.title)
        screen.fields(title, getString(R.string.NgramWishInfo), listOf(Field(getString(R.string.NgramWishWords), MOST, lines = 5))) { (text) ->
            screen.agreed {
                val account = screen.currentAccount
                var id = 0
                Reports.letter(account, write(kind, badge, text), { id = it }) { result ->
                    if (result == Club.Result.DONE) keep(account, kind, id.toLong(), System.currentTimeMillis(), badge?.number ?: 0, false)
                    if (screen.parentActivity == null) return@letter
                    if (result == Club.Result.DONE) BulletinFactory.of(screen).createSimpleBulletin(R.raw.done, getString(R.string.NgramWishSent)).show() else screen.told(result)
                }
            }
        }
    }
}
