/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.unwrap

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.net.Uri
import android.provider.CalendarContract
import androidx.core.graphics.createBitmap
import org.telegram.PhoneFormat.PhoneFormat
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLoader
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.browser.Browser
import org.telegram.tgnet.TLRPC
import org.telegram.ui.Components.BulletinFactory
import java.util.Date

/** How each kind of find looks: its sign, its words and what its button does. */
internal object Cards {

    fun icon(kind: Found.Kind): Int = when (kind) {
        Found.Kind.POST -> R.drawable.msg_channel
        Found.Kind.PROFILE -> R.drawable.msg_mention
        Found.Kind.TON, Found.Kind.COIN -> R.drawable.menu_wallet
        Found.Kind.WIFI -> R.drawable.ngram_wifi
        Found.Kind.PHONE -> R.drawable.msg_calls
        Found.Kind.PLACE -> R.drawable.msg_location
        Found.Kind.LINK -> R.drawable.msg_link2
        Found.Kind.MAIL -> R.drawable.ngram_mail
        Found.Kind.EVENT -> R.drawable.msg_calendar2
        Found.Kind.PARCEL -> R.drawable.msg_payment_delivery
        Found.Kind.CODE -> R.drawable.menu_tag_filter
        Found.Kind.BILL -> R.drawable.msg_payment_card
        Found.Kind.PRODUCT -> R.drawable.msg_search
        Found.Kind.TEXT -> R.drawable.msg_photo_text_regular
    }

    private fun color(kind: Found.Kind): Int = when (kind) {
        Found.Kind.WIFI, Found.Kind.LINK -> 0xFF3A8FD6
        Found.Kind.TON, Found.Kind.PROFILE -> 0xFF2F9FC4
        Found.Kind.COIN, Found.Kind.PARCEL -> 0xFFC98232
        Found.Kind.EVENT -> 0xFFD0604F
        Found.Kind.MAIL, Found.Kind.CODE -> 0xFF7B6BC9
        Found.Kind.BILL, Found.Kind.PRODUCT -> 0xFF4C9A62
        else -> 0xFF6B7A88
    }.toInt()

    /** The title of a card and the lines under it. */
    fun texts(found: Found): Pair<String, String> = when (found.kind) {
        Found.Kind.TON -> getString(R.string.NgramUnwrapTon) + (if (found.second.isEmpty()) "" else " · ${found.second} TON") to short(found.first)
        Found.Kind.COIN -> formatString(R.string.NgramCardWallet, found.second) to short(found.first)
        Found.Kind.WIFI -> found.first to if (found.second.isEmpty()) getString(R.string.NgramUnwrapOpenNetwork) else formatString(R.string.NgramUnwrapPassword, found.second)
        Found.Kind.LINK -> Uri.parse(found.first).host.orEmpty().removePrefix("www.") to if (found.first.length > 160) found.first.take(160) + "…" else found.first
        Found.Kind.MAIL -> getString(R.string.NgramCardMail) to found.first
        Found.Kind.EVENT -> found.second.ifEmpty { getString(R.string.NgramCardEvent) } to listOf(date(found.first), found.third).filter { it.isNotEmpty() }.joinToString("\n")
        Found.Kind.PARCEL -> getString(R.string.NgramCardParcel) to found.first
        Found.Kind.CODE -> getString(R.string.NgramCardCode) to found.first
        Found.Kind.BILL -> getString(R.string.NgramCardBill) to found.first
        Found.Kind.PRODUCT -> getString(R.string.NgramCardProduct) to found.first
        Found.Kind.TEXT -> getString(R.string.NgramCardText) to found.first
        Found.Kind.PHONE -> found.second.ifEmpty { getString(R.string.NgramCardPhone) } to PhoneFormat.getInstance().format(found.first)
        Found.Kind.PLACE -> if (found.first.toDoubleOrNull() != null) found.third.substringBefore('\n') to found.third.substringAfter('\n', "") else found.second.ifEmpty { getString(R.string.NgramCardPlace) } to found.first
        Found.Kind.POST -> getString(R.string.NgramCardPost) to if (found.second.isEmpty()) found.first else "t.me/${found.first}/${found.second}"
        Found.Kind.PROFILE -> "Telegram" to "@${found.first}"
    }

    /** One line for a list. */
    fun name(found: Found): String = texts(found).let { (title, text) -> listOf(title, text.replace('\n', ' ')).filter { it.isNotBlank() }.joinToString(" · ") }.let { if (it.length > 44) it.take(42).trimEnd() + "…" else it }

    /** The same in plain words, for those who have no Ngram. */
    fun words(found: Found): String = when (found.kind) {
        Found.Kind.TEXT -> found.first
        Found.Kind.LINK -> found.first
        Found.Kind.POST -> "https://t.me/${found.first}/${found.second}"
        Found.Kind.PROFILE -> "https://t.me/${found.first}"
        Found.Kind.TON -> texts(found).first + "\n" + found.first
        Found.Kind.COIN -> texts(found).first + "\n" + found.first
        else -> texts(found).let { (title, text) -> if (text.isEmpty()) title else "$title\n$text" }
    }

    private fun short(address: String) = address.take(6) + "…" + address.takeLast(6)

    private fun date(time: String) = time.toLongOrNull()?.let {
        LocaleController.getInstance().formatterYearMax.format(Date(it)) + ", " + LocaleController.getInstance().formatterDay.format(Date(it))
    }.orEmpty()

    /** The card, when nothing has to be asked from the network for it. */
    fun media(found: Found): TLRPC.MessageMedia? = when (found.kind) {
        Found.Kind.POST, Found.Kind.PROFILE, Found.Kind.PLACE -> null
        Found.Kind.PHONE -> TLRPC.TL_messageMediaContact().apply {
            phone_number = found.first.drop(1)
            first_name = found.second.ifEmpty { PhoneFormat.getInstance().format(found.first) }
            last_name = ""
            vcard = ""
        }
        else -> texts(found).let { (title, text) -> page(title, text, sign(found.kind), false) }
    }

    fun page(title: String, text: String, picture: TLRPC.Photo?, large: Boolean) = TLRPC.TL_messageMediaWebPage().apply {
        force_large_media = picture != null && large
        force_small_media = picture != null && !large
        webpage = TLRPC.TL_webPage().apply {
            url = "https://telegram.org"
            display_url = ""
            type = "ngram_card"
            this.title = title
            description = text
            flags = 1 or 4 or 8
            if (picture != null) {
                photo = picture
                has_large_media = large
                flags = flags or 16
            }
        }
    }

    private val signs = HashMap<Found.Kind, TLRPC.Photo?>()

    /** A white sign on a plain colour, drawn once for each kind. */
    private fun sign(kind: Found.Kind): TLRPC.Photo? = signs.getOrPut(kind) {
        val side = 192
        val bitmap = createBitmap(side, side)
        val canvas = Canvas(bitmap)
        canvas.drawColor(color(kind))
        ApplicationLoader.applicationContext.getDrawable(icon(kind))?.mutate()?.apply {
            colorFilter = PorterDuffColorFilter(-1, PorterDuff.Mode.SRC_IN)
            val half = 52
            setBounds(side / 2 - half, side / 2 - half, side / 2 + half, side / 2 + half)
            draw(canvas)
        }
        val size = ImageLoader.scaleAndSaveImage(bitmap, side.toFloat(), side.toFloat(), 95, false, 101, 101)
        bitmap.recycle()
        size?.let {
            TLRPC.TL_photo().apply {
                date = (System.currentTimeMillis() / 1000).toInt()
                file_reference = ByteArray(0)
                sizes.add(it)
            }
        }
    }

    fun button(kind: Found.Kind?): CharSequence? = when (kind) {
        Found.Kind.WIFI -> R.string.NgramUnwrapJoin
        Found.Kind.TON -> R.string.NgramUnwrapWallet
        Found.Kind.PLACE -> R.string.NgramUnwrapMap
        Found.Kind.LINK -> R.string.NgramUnwrapLink
        Found.Kind.MAIL -> R.string.NgramCardWrite
        Found.Kind.EVENT -> R.string.NgramCardCalendar
        Found.Kind.PARCEL -> R.string.NgramCardTrack
        Found.Kind.PRODUCT -> R.string.NgramCardSearch
        Found.Kind.COIN, Found.Kind.CODE, Found.Kind.BILL, Found.Kind.TEXT -> R.string.NgramFoundCopy
        else -> null
    }?.let(::getString)

    /** The buttons that are the same for all phones; false when this kind is opened elsewhere. */
    fun press(context: Context, found: Found): Boolean {
        when (found.kind) {
            Found.Kind.COIN, Found.Kind.CODE, Found.Kind.BILL, Found.Kind.TEXT ->
                if (AndroidUtilities.addToClipboard(found.first)) BulletinFactory.global()?.createCopyBulletin(getString(R.string.TextCopied))?.show()
            Found.Kind.MAIL -> start(context, Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(found.first, "@"))))
            Found.Kind.EVENT -> {
                val from = found.first.toLongOrNull() ?: return false
                start(context, Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, from).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, from + 3_600_000)
                    .putExtra(CalendarContract.Events.TITLE, found.second).putExtra(CalendarContract.Events.EVENT_LOCATION, found.third))
            }
            Found.Kind.PARCEL -> Browser.openUrl(context, "https://t.17track.net/en#nums=" + found.first)
            Found.Kind.PRODUCT -> Browser.openUrl(context, "https://www.google.com/search?q=" + found.first)
            else -> return false
        }
        return true
    }

    private fun start(context: Context, intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            FileLog.e(e)
            BulletinFactory.global()?.createErrorBulletin(getString(R.string.NgramCardNoApp))?.show()
        }
    }
}
