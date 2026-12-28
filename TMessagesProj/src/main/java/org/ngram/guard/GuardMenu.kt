/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.guard

import org.ngram.admin.Admin
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.Club
import org.ngram.look.Field
import org.ngram.look.agreed
import org.ngram.look.fields
import org.ngram.look.menu
import org.ngram.look.sure
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.ReportBottomSheet

/** What can be done about a person, a bot, a channel or a group: opened from the menu of a profile and from a warning. */
object GuardMenu {
    @JvmStatic
    fun offered(account: Int, dialog: Long) = dialog != 0L && Features.on(Feature.GUARD) && !DialogObject.isEncryptedDialog(dialog) && !Guard.isSafe(dialog)

    private fun name(screen: BaseFragment, dialog: Long) = MessagesController.getInstance(screen.currentAccount).getUserOrChat(dialog)?.let { DialogObject.getName(it) } ?: dialog.toString()

    @JvmStatic
    fun open(screen: BaseFragment, dialog: Long) {
        val account = screen.currentAccount
        val mark = Guard.mark(dialog)
        val away = Guard.isAway(account, dialog)
        val choices = ArrayList<Triple<Int, Int, () -> Unit>>()
        if (mark != null) choices.add(Triple(R.string.NgramGuardWhy, R.drawable.msg_info) { why(screen, dialog, mark) })
        if (Reports.there) {
            choices.add(Triple(R.string.NgramGuardReport, R.drawable.msg_report) { report(screen, dialog) })
            if (mark != null) choices.add(Triple(R.string.NgramGuardMistake, R.drawable.msg_retry) { words(screen, dialog, Guard.Kind.MISTAKE) })
        }
        choices.add(Triple(R.string.NgramGuardTelegram, R.drawable.msg_report_other) { telegram(screen, dialog) })
        choices.add(if (away) Triple(R.string.NgramGuardBack, R.drawable.msg_cancel) { put(screen, dialog, false) } else Triple(R.string.NgramGuardAway, R.drawable.msg_block) { put(screen, dialog, true) })
        if (dialog > 0 && !away) {
            val quiet = Guard.isQuiet(account, dialog)
            choices.add(Triple(if (quiet) R.string.NgramGuardLoud else R.string.NgramGuardQuiet, if (quiet) R.drawable.msg_unmute else R.drawable.msg_mute) {
                Guard.setQuiet(account, dialog, !quiet)
                org.telegram.ui.Components.BulletinFactory.of(screen).createSimpleBulletin(R.raw.info, getString(if (quiet) R.string.NgramGuardLoudDone else R.string.NgramGuardQuietDone)).show()
            })
        }
        if (Admin.mine(account) && Admin.ready) choices.add(Triple(R.string.NgramGuardAdmin, R.drawable.msg_settings) { screen.presentFragment(org.ngram.look.PersonActivity(dialog)) })
        screen.menu(name(screen, dialog), choices)
    }

    private fun why(screen: BaseFragment, dialog: Long, mark: Guard.Mark) {
        val until = if (mark.until > 0) "\n\n" + org.telegram.messenger.LocaleController.formatString(R.string.NgramAdminUntil, org.ngram.admin.TermSheet.moment(mark.until)) else ""
        screen.showDialog(AlertDialog.Builder(screen.parentActivity ?: return).setTitle(mark.title).setMessage(name(screen, dialog) + "\n\n" + mark.words + until + "\n\n" + getString(R.string.NgramGuardFrom)).setPositiveButton(getString(R.string.OK), null).create())
    }

    fun telegram(screen: BaseFragment, dialog: Long) {
        ReportBottomSheet.openChat(screen.currentAccount, screen.parentActivity ?: return, BulletinFactory.of(screen), dialog)
    }

    fun put(screen: BaseFragment, dialog: Long, away: Boolean) {
        val account = screen.currentAccount
        if (!away) {
            Guard.setAway(account, dialog, false)
            BulletinFactory.of(screen).createSimpleBulletin(R.raw.done, getString(R.string.NgramGuardBackDone)).show()
            return
        }
        screen.sure(getString(R.string.NgramGuardAway), name(screen, dialog) + "\n\n" + getString(R.string.NgramGuardAwaySure), getString(R.string.NgramGuardAway)) {
            Guard.setAway(account, dialog, true)
            BulletinFactory.of(screen).createSimpleBulletin(R.raw.done, getString(R.string.NgramGuardAwayDone), getString(R.string.Undo)) { Guard.setAway(account, dialog, false) }.show()
        }
    }

    fun report(screen: BaseFragment, dialog: Long) {
        when (Reports.refusal(screen.currentAccount, dialog)) {
            Reports.Refusal.ALREADY -> return wrong(screen, R.string.NgramGuardAlready)
            Reports.Refusal.TOO_MANY -> return wrong(screen, R.string.NgramGuardTooMany)
            null -> {}
        }
        screen.menu(getString(R.string.NgramGuardReport), Guard.Kind.reasons.map { kind -> Triple(kind.title, R.drawable.msg_report) { words(screen, dialog, kind) } })
    }

    fun words(screen: BaseFragment, dialog: Long, kind: Guard.Kind) {
        val account = screen.currentAccount
        when (Reports.refusal(account, dialog)) {
            Reports.Refusal.ALREADY -> return wrong(screen, R.string.NgramGuardAlready)
            Reports.Refusal.TOO_MANY -> return wrong(screen, R.string.NgramGuardTooMany)
            null -> {}
        }
        screen.fields(getString(kind.title), getString(R.string.NgramGuardReportInfo), listOf(Field(getString(R.string.NgramGuardReportWords), Guard.MOST_WORDS, needed = kind == Guard.Kind.OTHER || kind == Guard.Kind.MISTAKE, lines = 6))) { (text) ->
            screen.agreed {
                Reports.send(account, dialog, kind, text) { result ->
                    if (screen.parentActivity == null) return@send
                    when (result) {
                        Club.Result.DONE, Club.Result.ALREADY -> {
                            val factory = BulletinFactory.of(screen)
                            if (kind == Guard.Kind.MISTAKE) factory.createSimpleBulletin(R.raw.done, getString(R.string.NgramGuardSent)).show()
                            else factory.createSimpleBulletin(R.raw.done, getString(R.string.NgramGuardSent), getString(R.string.NgramGuardSentMore), getString(R.string.NgramGuardTelegramShort)) { telegram(screen, dialog) }.show()
                        }
                        Club.Result.NO_NETWORK -> wrong(screen, R.string.NgramSyncNoNetwork)
                        Club.Result.REFUSED -> wrong(screen, R.string.NgramSyncFailed)
                    }
                }
            }
        }
    }

    private fun wrong(screen: BaseFragment, text: Int) {
        BulletinFactory.of(screen).createErrorBulletin(getString(text)).show()
    }
}
