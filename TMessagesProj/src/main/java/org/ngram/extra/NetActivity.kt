/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import org.ngram.core.NgramCore
import org.ngram.look.Field
import org.ngram.look.fields
import org.ngram.look.menu
import org.ngram.ui.Cards
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.AndroidUtilities.dpf2
import org.telegram.messenger.BuildConfig
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserObject
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.TextDetailCell
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.ProfileActivity

/** The connection, the address, sites and bots, and the phone. Outside services are asked only after a tap. */
class NetActivity : BasePreferencesActivity() {
    private var delay = 0L
    private var place: Net.Place? = null
    private var down = 0.0
    private var up = 0.0
    private var stop = true
    private var closed = false
    private var asking = false
    private var graph: Graph? = null

    override fun getTitle(): String = getString(R.string.FtNet)

    override fun onFragmentCreate(): Boolean {
        measureDelay()
        return super.onFragmentCreate()
    }

    override fun onFragmentDestroy() {
        closed = true
        stop = true
        super.onFragmentDestroy()
    }

    /** The best of a few short questions to the server of the account. */
    private fun measureDelay(left: Int = 4) {
        val began = SystemClock.elapsedRealtime()
        connectionsManager.sendRequest(TLRPC.TL_help_getNearestDc()) { answer, _ ->
            val ms = SystemClock.elapsedRealtime() - began
            AndroidUtilities.runOnUIThread {
                if (closed || answer == null) return@runOnUIThread
                delay = if (delay == 0L) ms else minOf(delay, ms)
                renew()
                if (left > 1) measureDelay(left - 1)
            }
        }
    }

    private fun renew() { listView?.adapter?.update(true) }
    private fun state() = getString(when (connectionsManager.connectionState) {
        ConnectionsManager.ConnectionStateConnected, ConnectionsManager.ConnectionStateUpdating -> R.string.NgramNetOnline
        ConnectionsManager.ConnectionStateWaitingForNetwork -> R.string.NgramNetOffline
        else -> R.string.Connecting
    })

    private fun speed(value: Double) = formatString(R.string.NgramNetMbit, String.format(Locale.getDefault(), if (value < 10) "%.1f" else "%.0f", value))

    private fun telegram() = listOfNotNull(
        R.string.NgramNetState to state(),
        (R.string.NgramNetDelay to formatString(R.string.NgramHoldMs, delay.toInt())).takeIf { delay > 0 },
        R.string.NgramNetServer to "DC " + connectionsManager.currentDatacenterId,
        R.string.NgramNetWay to Net.way(context),
        (R.string.NgramNetLocal to Net.local()).takeIf { it.second.isNotEmpty() },
    )

    private fun address() = place?.let { listOf(R.string.NgramNetAddress to it.address) + it.rows }.orEmpty()
    private fun speeds() = if (down == 0.0) emptyList() else listOfNotNull(R.string.NgramNetDown to speed(down), (R.string.NgramNetUp to speed(up)).takeIf { up > 0 })
    private fun phone() = Net.phone(context) + (R.string.NgramNetVersion to "Ngram " + BuildConfig.NGRAM_VERSION)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        shown.clear()
        fun rows(all: List<Pair<Int, String>>, long: Boolean = false) = all.forEach { (name, value) ->
            // what may be long stands under its name, so nothing of it is cut off
            items.add(if (long) TextDetailCell.Factory.of(ROW + shown.size, value, getString(name)) else UItem.asButton(ROW + shown.size, getString(name), value))
            shown.add(value)
        }
        items.add(UItem.asHeader("Telegram"))
        rows(telegram())
        items.add(UItem.asShadow(null))

        items.add(UItem.asHeader(getString(R.string.NgramNetSpeed)))
        if (down > 0 || !stop) {
            items.add(UItem.asCustom(graph ?: Graph(context).also { graph = it }))
            rows(speeds())
        }
        items.add(UItem.asButton(MEASURE, if (stop) R.drawable.msg_speed else R.drawable.msg_cancel, getString(if (stop) R.string.NgramNetMeasure else R.string.Stop)).accent())
        items.add(UItem.asShadow(getString(R.string.NgramNetSpeedInfo)))

        items.add(UItem.asHeader(getString(R.string.NgramNetAddress)))
        rows(address(), true)
        if (place == null) items.add(UItem.asButton(MINE, R.drawable.msg_location, getString(if (asking) R.string.Loading else R.string.NgramNetFind)).accent())
        items.add(UItem.asButton(OTHER, R.drawable.msg_search, getString(R.string.NgramNetOther)))
        items.add(UItem.asShadow(getString(R.string.NgramNetAddressInfo)))

        items.add(UItem.asHeader(getString(R.string.NgramNetChecks)))
        items.add(UItem.asButton(SITE, R.drawable.msg_link, getString(R.string.NgramNetSite)))
        items.add(UItem.asButton(BOT, R.drawable.msg_bots, getString(R.string.NgramNetBot)))
        items.add(UItem.asButton(LINK, R.drawable.msg_clear, getString(R.string.NgramNetLink)))
        items.add(UItem.asShadow(null))

        items.add(UItem.asHeader(getString(R.string.NgramNetPhone)))
        rows(phone(), true)
        items.add(UItem.asShadow(getString(R.string.NgramNetCopyInfo)))
        items.add(UItem.asButton(SHARE, R.drawable.msg_share, getString(R.string.ShareFile)).accent())
        items.add(UItem.asShadow(null))
    }

    private val shown = ArrayList<String>()

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            MEASURE -> if (stop) measure() else stop = true
            MINE -> if (!asking) find("") { place = it }
            OTHER -> fields(getString(R.string.NgramNetOther), getString(R.string.NgramNetAddressInfo), listOf(Field("1.1.1.1", 100))) { (text) ->
                find(text.trim()) { found -> tell(found.address, found.rows.joinToString("\n") { getString(it.first) + ": " + it.second }) }
            }
            SITE -> fields(getString(R.string.NgramNetSite), null, listOf(Field("example.com", 300))) { (text) -> site(text.trim()) }
            BOT -> fields(getString(R.string.NgramNetBot), null, listOf(Field("@BotFather", 64))) { (text) -> bot(text.trim().removePrefix("https://").removePrefix("t.me/").removePrefix("@")) }
            LINK -> fields(getString(R.string.NgramNetLink), null, listOf(Field("https://", 2000, lines = 3))) { (text) -> clean(text.trim()) }
            SHARE -> menu(getString(R.string.ShareFile), listOf(
                Triple(R.string.NgramNetAsPicture, R.drawable.msg_photos) { Cards.share(this, card(), "ngram_network") },
                Triple(R.string.NgramNetAsText, R.drawable.msg_message) { Cards.share(this, words()) },
            ))
            else -> shown.getOrNull(item.id - ROW)?.let {
                AndroidUtilities.addToClipboard(it)
                BulletinFactory.of(this).createCopyBulletin(getString(R.string.TextCopied)).show()
            }
        }
    }

    private fun tell(title: String, text: String) {
        AlertDialog.Builder(context, resourceProvider).setTitle(title).setMessage(text).setPositiveButton(getString(R.string.OK), null)
            .setNeutralButton(getString(R.string.Copy)) { _, _ -> AndroidUtilities.addToClipboard(title + "\n" + text) }.show()
    }

    private fun wrong(text: Int) {
        BulletinFactory.of(this).createErrorBulletin(getString(text)).show()
    }

    /** [work] runs aside; [done] gets its answer, null when it did not come. */
    private fun <T> aside(work: () -> T, done: (T?) -> Unit) {
        thread(name = "ngram-net") {
            val answer = try {
                work()
            } catch (e: Exception) {
                FileLog.e(e)
                null
            }
            AndroidUtilities.runOnUIThread { if (!closed) done(answer) }
        }
    }

    private fun find(address: String, done: (Net.Place) -> Unit) {
        asking = address.isEmpty()
        renew()
        aside({ Net.place(address) }) {
            asking = false
            if (it == null) wrong(R.string.NgramNetNotFound) else done(it)
            renew()
        }
    }

    private fun site(address: String) = aside({ Net.site(address) }) {
        if (it == null) return@aside wrong(R.string.NgramNetSiteNot)
        tell(android.net.Uri.parse(it.end).host ?: address, listOfNotNull(
            formatString(R.string.NgramNetSiteWorks, it.code, it.ms.toInt()),
            formatString(R.string.NgramNetSiteTo, it.end).takeIf { _ -> it.end.trimEnd('/') != (if ("://" in address) address else "https://$address").trimEnd('/') },
            if (it.until > 0) formatString(R.string.NgramNetSiteCert, DateFormat.getDateInstance(DateFormat.LONG).format(Date(it.until))) else null,
        ).joinToString("\n\n"))
    }

    private fun bot(name: String) {
        if (name.isEmpty()) return
        connectionsManager.sendRequest(TLRPC.TL_contacts_resolveUsername().apply { username = name }) { answer, error ->
            AndroidUtilities.runOnUIThread {
                if (closed) return@runOnUIThread
                val found = answer as? TLRPC.TL_contacts_resolvedPeer
                if (found == null && error != null && error.text?.startsWith("USERNAME_") != true) return@runOnUIThread wrong(R.string.NgramNetOffline)
                val user = found?.users?.firstOrNull() ?: return@runOnUIThread wrong(R.string.NgramNetBotNot)
                if (!user.bot) return@runOnUIThread wrong(R.string.NgramNetBotPerson)
                messagesController.putUsers(found.users, false)
                val people = if (user.bot_active_users > 0) "\n" + formatString(R.string.NgramNetBotPeople, LocaleController.formatNumber(user.bot_active_users.toLong(), ' ')) else ""
                AlertDialog.Builder(context, resourceProvider).setTitle(UserObject.getUserName(user)).setMessage(getString(R.string.NgramNetBotThere) + people)
                    .setPositiveButton(getString(R.string.Open)) { _, _ -> presentFragment(ProfileActivity.of(user.id)) }.setNegativeButton(getString(R.string.Close), null).show()
            }
        }
    }

    private fun clean(address: String) {
        val link = NgramCore.link(if ("://" in address) address else "https://$address") ?: return wrong(R.string.NgramNetNotFound)
        AndroidUtilities.addToClipboard(link.clean)
        BulletinFactory.of(this).createCopyBulletin(getString(R.string.NgramNetLinkDone)).show()
    }

    private fun measure() {
        stop = false
        down = 0.0
        up = 0.0
        graph?.clear()
        renew()
        val stopped = { stop }
        aside({
            val got = Net.down(stopped) { graph(it, false) }
            AndroidUtilities.runOnUIThread { down = got; if (!closed) renew() }
            if (stop) 0.0 else Net.up(stopped) { graph(it, true) }
        }) {
            stop = true
            if (it == null && down == 0.0) wrong(R.string.NgramNetOffline) else up = it ?: 0.0
            renew()
        }
    }

    private fun graph(value: Double, second: Boolean) = AndroidUtilities.runOnUIThread { if (!closed) graph?.add(value.toFloat(), second) }

    private fun words() = listOf("Telegram" to telegram(), getString(R.string.NgramNetSpeed) to speeds(), getString(R.string.NgramNetAddress) to address().drop(1), getString(R.string.NgramNetPhone) to phone())
        .filter { it.second.isNotEmpty() }.joinToString("\n\n") { (title, rows) -> title + "\n" + rows.joinToString("\n") { getString(it.first) + ": " + it.second } }

    /** Without the address: the picture is made to be shown to others. */
    private fun card() = Cards.draw(1500) {
        write(getString(R.string.FtNet), 58f, 150f, true)
        write(DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT).format(Date()), 34f, 205f, false, 180)
        var y = 330f
        if (down > 0) {
            write("↓ " + speed(down), 76f, y, true, wide = 460f)
            if (up > 0) write("↑ " + speed(up), 76f, y, true, x = 560f, wide = 460f)
            y += 110f
        }
        for ((name, value) in telegram().filter { it.first != R.string.NgramNetLocal } + address().filter { it.first == R.string.NgramNetCountry || it.first == R.string.NgramNetProvider } + phone()) {
            write(getString(name), 34f, y, false, 180, wide = 330f)
            write(value, 36f, y, true, x = 430f, wide = 570f)
            y += 72f
        }
    }

    /** The speed as it goes: loading and then giving away. */
    private class Graph(context: Context) : View(context) {
        private val lines = arrayOf(ArrayList<Float>(), ArrayList<Float>())
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dpf2(2.5f); strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()

        fun clear() { lines.forEach { it.clear() }; invalidate() }
        fun add(value: Float, second: Boolean) { lines[if (second) 1 else 0].add(value); invalidate() }

        override fun onMeasure(width: Int, height: Int) = setMeasuredDimension(MeasureSpec.getSize(width), dp(96f))

        override fun onDraw(canvas: Canvas) {
            val most = maxOf(1f, lines.maxOf { it.maxOrNull() ?: 0f })
            val wide = width - dpf2(42f)
            val high = height - dpf2(24f)
            lines.forEachIndexed { which, line ->
                if (line.size < 2) return@forEachIndexed
                val colour = Theme.getColor(if (which == 0) Theme.key_featuredStickers_addButton else Theme.key_statisticChartLine_green)
                val step = wide / 40f
                path.rewind()
                line.takeLast(41).forEachIndexed { i, value -> if (i == 0) path.moveTo(dpf2(21f), y(value, most, high)) else path.lineTo(dpf2(21f) + step * i, y(value, most, high)) }
                paint.color = colour
                canvas.drawPath(path, paint)
                path.lineTo(dpf2(21f) + step * (minOf(41, line.size) - 1), dpf2(12f) + high)
                path.lineTo(dpf2(21f), dpf2(12f) + high)
                fill.color = Theme.multAlpha(colour, .12f)
                canvas.drawPath(path, fill)
            }
        }

        private fun y(value: Float, most: Float, high: Float) = dpf2(12f) + high * (1 - value / most)
    }

    companion object {
        private const val MEASURE = 1
        private const val MINE = 2
        private const val OTHER = 3
        private const val SITE = 4
        private const val BOT = 5
        private const val LINK = 6
        private const val SHARE = 7
        private const val ROW = 100
    }
}
