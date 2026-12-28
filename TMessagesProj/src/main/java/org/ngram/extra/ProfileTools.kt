/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.view.ViewConfiguration
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.menu
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserObject
import org.telegram.ui.ActionBar.BaseFragment

/** How long a finger has to stay in a list before the menu opens. */
object Hold {
    const val USUAL = 0
    private var kept = -1

    var wait: Int
        get() { if (kept < 0) kept = ExtraConfig.int("hold", USUAL); return kept }
        set(value) { kept = value; ExtraConfig.put("hold", value) }

    @JvmStatic
    fun time(): Long = if (wait > 0 && Features.on(Feature.HOLD_TIME)) wait.toLong() else ViewConfiguration.getLongPressTimeout().toLong()
}

/** Colours of the balance card; the cards of collectible gifts keep their own. */
object CardLook {
    class Look(val title: Int, val dark: Int, val light: Int)

    val ALL = listOf(
        Look(R.string.NgramCardUsual, 0, 0), Look(R.string.NgramCardGraphite, 0xff1c1f26.toInt(), 0xff3a404d.toInt()), Look(R.string.NgramCardGold, 0xff9a6a12.toInt(), 0xffd9a93a.toInt()),
        Look(R.string.NgramCardEmerald, 0xff0b6b4a.toInt(), 0xff1fa777.toInt()), Look(R.string.NgramCardRuby, 0xff8f1235.toInt(), 0xffd13a5e.toInt()), Look(R.string.NgramCardViolet, 0xff4a249e.toInt(), 0xff8453e0.toInt()),
        Look(R.string.NgramCardSunset, 0xffb0441c.toInt(), 0xfff08a3c.toInt()), Look(R.string.NgramCardIce, 0xff4d7f96.toInt(), 0xff9cc9da.toInt()),
    )
    private var kept = -1

    var chosen: Int
        get() { if (kept < 0) kept = ExtraConfig.int("card_look", 0).coerceIn(ALL.indices); return kept }
        set(value) { kept = value; ExtraConfig.put("card_look", value) }

    private fun look() = if (chosen > 0 && Features.on(Feature.CARD_LOOK)) ALL[chosen] else null

    @JvmStatic fun dark(usual: Int) = look()?.dark ?: usual
    @JvmStatic fun light(usual: Int) = look()?.light ?: usual
}

/** What Ngram can tell about a profile, in one place of its menu. */
object ProfileTools {
    private fun choices(screen: BaseFragment, dialog: Long): List<Triple<Int, Int, () -> Unit>> {
        val account = screen.currentAccount
        val me = screen.userConfig.getClientUserId()
        val user = if (dialog > 0) screen.messagesController.getUser(dialog) else null
        val person = user != null && !UserObject.isBot(user) && !UserObject.isDeleted(user)
        return listOfNotNull(
            Triple(if (dialog > 0) R.string.NgramAboutPerson else R.string.NgramAboutChat, R.drawable.msg_info) { screen.presentFragment(ChatCardActivity(dialog)); Unit }.takeIf { ChatCardActivity.on() && account >= 0 },
            Triple(R.string.NgramLookPlace, R.drawable.msg_customize) { screen.presentFragment(org.ngram.look.LookActivity(dialog)); Unit }
                .takeIf { Features.on(Feature.LOOKS) && org.ngram.look.LookPlacesActivity.may(account, dialog) },
            Triple(R.string.NgramWall, R.drawable.msg_message) { screen.presentFragment(org.ngram.look.WallActivity(dialog)); Unit }.takeIf { org.ngram.look.Wall.isOpen(dialog) },
            (dialog in org.ngram.look.See.plain).let { hidden ->
                Triple(if (hidden) R.string.NgramSeeAgain else R.string.NgramSeeHide, if (hidden) R.drawable.msg_customize else R.drawable.msg_archive_hide) { org.ngram.look.See.plain(dialog, !hidden) }
                    .takeIf { Features.on(Feature.LOOKS) && dialog != me && (hidden || org.ngram.look.Looks.of(dialog) != null) }
            },
            Triple(R.string.FtMarks, R.drawable.msg_fave) { Marks.choose(screen, dialog) }.takeIf { Marks.on(dialog) },
            Triple(R.string.FtDonors, R.drawable.msg_gift_premium) { screen.presentFragment(DonorsActivity(dialog)); Unit }.takeIf { DonorsActivity.on() && (person || dialog < 0) },
            Triple(R.string.NgramDuelMe, R.drawable.msg_stats) { Duel.start(screen, me, dialog) }.takeIf { Duel.on() && person && dialog != me },
        )
    }

    @JvmStatic
    fun on(screen: BaseFragment, dialog: Long) = dialog != 0L && !DialogObject.isEncryptedDialog(dialog) && choices(screen, dialog).isNotEmpty()

    @JvmStatic
    fun open(screen: BaseFragment, dialog: Long) = org.telegram.messenger.AndroidUtilities.runOnUIThread({ screen.menu(getString(R.string.NgramProfileTools), choices(screen, dialog)) }, 120)
}
