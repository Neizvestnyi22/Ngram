/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.admin.TermSheet
import org.ngram.look.menu
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** Everything that waits for its hour, with the chat it belongs to. */
class LaterActivity : BasePreferencesActivity() {
    private var rows: List<Later.Job> = emptyList()

    override fun getTitle(): String = getString(R.string.NgramLater)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val owner = UserConfig.getInstance(currentAccount).getClientUserId()
        rows = Later.all().filter { it.owner == owner }.sortedBy { it.at }
        for (kind in Later.Kind.entries) {
            val same = rows.withIndex().filter { it.value.kind == kind }
            if (same.isEmpty()) continue
            items.add(UItem.asHeader(getString(kind.title)))
            for ((i, job) in same) items.add(UItem.asFilterChat(true, job.dialog).apply {
                id = JOB + i
                subtext = listOf(if (job.at == 0L) "" else TermSheet.moment(job.at), job.text.replace('\n', ' ')).filter { it.isNotEmpty() }.joinToString(" · ")
            })
            items.add(UItem.asShadow(null))
        }
        items.add(UItem.asShadow(getString(if (rows.isEmpty()) R.string.NgramLaterEmpty else R.string.NgramLaterInfo)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        val job = rows.getOrNull(item.id - JOB) ?: return
        menu(getString(job.kind.title), listOf(
            Triple(R.string.NgramLaterNow, R.drawable.msg_send) { Later.carryOut(currentAccount, job); listView.adapter.update(true) },
            Triple(R.string.NgramLaterChat, R.drawable.msg_msgbubble3) { presentFragment(ChatActivity.of(job.dialog)); Unit },
            Triple(R.string.NgramLaterCancel, R.drawable.msg_cancel) { Later.drop(job); listView.adapter.update(true) },
        ))
    }

    private companion object {
        const val JOB = 100
    }
}
