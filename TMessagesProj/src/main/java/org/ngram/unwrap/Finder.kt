/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.unwrap

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.location.Address
import android.location.Geocoder
import android.net.Uri
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.provider.Settings
import androidx.core.graphics.createBitmap
import org.telegram.PhoneFormat.PhoneFormat
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.ChatObject
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLoader
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.ImageReceiver
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.MessagesStorage
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.messenger.WebFile
import org.telegram.messenger.browser.Browser
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_account
import org.telegram.ui.Cells.ChatMessageCell
import org.telegram.ui.Components.BulletinFactory
import java.util.Locale

/** Makes the card for what was found. Only now, after the tap, is anything asked from the network. */
internal class Finder(private val account: Int, private val context: Context) {

    fun find(found: Found, done: (TLRPC.MessageMedia?, String, String, String) -> Unit) {
        when (found.kind) {
            Found.Kind.PHONE -> phone(found.first, found.second) { done(it, found.first, found.second.ifEmpty { it.name() }, "") }
            Found.Kind.POST -> if (found.second.isNotEmpty()) post(found.first, found.second.toInt()) { done(it, found.first, found.second, "") } else search(found.first, found.third, done)
            Found.Kind.PLACE -> place(found, done)
            else -> show(found) { done(it, found.first, found.second, found.third) }
        }
    }

    private fun TLRPC.MessageMedia?.name() = if (this == null || user_id == 0L) "" else listOf(first_name, last_name).filter { !it.isNullOrEmpty() }.joinToString(" ")

    /** The card of something that is known in full, such as what came inside a message. */
    fun show(found: Found, done: (TLRPC.MessageMedia?) -> Unit) {
        when (found.kind) {
            Found.Kind.POST -> post(found.first, found.second.toIntOrNull() ?: return done(null), done)
            Found.Kind.PROFILE -> preview("https://t.me/${found.first}", done)
            Found.Kind.PLACE -> {
                val (title, text) = Cards.texts(found)
                map(found.first.toDoubleOrNull() ?: return done(null), found.second.toDoubleOrNull() ?: return done(null)) { done(Cards.page(title, text, it, true)) }
            }
            else -> done(Cards.media(found))
        }
    }

    private fun <T : TLObject> ask(request: TLObject, type: Class<T>, then: (T?) -> Unit) {
        ConnectionsManager.getInstance(account).sendRequest(request) { response, _ ->
            AndroidUtilities.runOnUIThread { then(if (type.isInstance(response)) type.cast(response) else null) }
        }
    }

    // somebody

    private fun phone(number: String, name: String, then: (TLRPC.MessageMedia?) -> Unit) {
        ask(TLRPC.TL_contacts_resolvePhone().apply { phone = number.drop(1) }, TLRPC.TL_contacts_resolvedPeer::class.java) { answer ->
            val user = answer?.users?.firstOrNull { it.id == answer.peer?.user_id }
            if (answer != null) {
                MessagesController.getInstance(account).putUsers(answer.users, false)
                MessagesStorage.getInstance(account).putUsersAndChats(answer.users, answer.chats, true, true)
            }
            then(TLRPC.TL_messageMediaContact().apply {
                phone_number = number.drop(1)
                first_name = user?.first_name ?: name.ifEmpty { PhoneFormat.getInstance().format(number) }
                last_name = user?.last_name.orEmpty()
                vcard = ""
                user_id = user?.id ?: 0
            })
        }
    }

    // a post

    private fun post(name: String, id: Int, then: (TLRPC.MessageMedia?) -> Unit) = preview("https://t.me/$name/$id", then)

    private fun preview(link: String, then: (TLRPC.MessageMedia?) -> Unit) {
        ask(TL_account.getWebPagePreview().apply { message = link }, TL_account.webPagePreview::class.java) { answer ->
            if (answer != null) {
                MessagesController.getInstance(account).putUsers(answer.users, false)
                MessagesController.getInstance(account).putChats(answer.chats, false)
            }
            then(answer?.media?.takeIf { it is TLRPC.TL_messageMediaWebPage && it.webpage is TLRPC.TL_webPage })
        }
    }

    private fun plain(text: String) = text.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)

    /** The channel is found by its title, the post by some words from it. */
    private fun search(title: String, words: String, done: (TLRPC.MessageMedia?, String, String, String) -> Unit) {
        val none = { done(null, "", "", "") }
        ask(TLRPC.TL_contacts_search().apply { q = title; limit = 20 }, TLRPC.TL_contacts_found::class.java) { answer ->
            val controller = MessagesController.getInstance(account)
            answer?.let {
                controller.putUsers(it.users, false)
                controller.putChats(it.chats, false)
            }
            val chat = answer?.chats?.firstOrNull { ChatObject.isChannelAndNotMegaGroup(it) && plain(it.title.orEmpty()) == plain(title) }
            val name = chat?.let { ChatObject.getPublicUsername(it) }
            if (chat == null || name == null) return@ask none()
            // the ends of a line are read worst of all
            val middle = words.split(' ').filter { it.length > 2 }.let { if (it.size > 4) it.subList(1, it.size - 1) else it }.take(6).joinToString(" ")
            ask(TLRPC.TL_messages_search().apply {
                peer = controller.getInputPeer(-chat.id)
                q = middle
                filter = TLRPC.TL_inputMessagesFilterEmpty()
                limit = 5
            }, TLRPC.messages_Messages::class.java) { found ->
                val at = found?.messages?.firstOrNull { plain(words).take(24) in plain(it.message.orEmpty()) } ?: found?.messages?.firstOrNull()
                if (at == null) none() else post(name, at.id) { done(it, name, at.id.toString(), "") }
            }
        }
    }

    // a place

    private fun place(found: Found, done: (TLRPC.MessageMedia?, String, String, String) -> Unit) {
        Utilities.globalQueue.postRunnable {
            val point = found.first.split(',').takeIf { it.size == 2 }?.map { it.trim().toDoubleOrNull() }?.takeIf { it.all { side -> side != null } }
            val address = if (Geocoder.isPresent()) look(found, point?.get(0), point?.get(1)) else null
            val lat = point?.get(0) ?: address?.latitude
            val lon = point?.get(1) ?: address?.longitude
            AndroidUtilities.runOnUIThread {
                if (lat == null || lon == null) return@runOnUIThread done(null, "", "", "")
                val street = listOfNotNull(address?.thoroughfare, address?.subThoroughfare).joinToString(" ").ifEmpty { if (point == null) found.first else "" }
                val city = listOfNotNull(address?.locality ?: address?.subAdminArea, address?.countryName).joinToString(", ")
                val name = found.second.ifEmpty { street.ifEmpty { city.ifEmpty { String.format(Locale.US, "%.5f, %.5f", lat, lon) } } }
                val under = listOf(street, city).filter { it.isNotEmpty() && it != name }.joinToString("\n")
                map(lat, lon) { done(Cards.page(name, under, it, true), lat.toString(), lon.toString(), if (under.isEmpty()) name else "$name\n$under") }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun look(found: Found, lat: Double?, lon: Double?): Address? = try {
        val geocoder = Geocoder(context, Locale.getDefault())
        (if (lat != null && lon != null) geocoder.getFromLocation(lat, lon, 1) else geocoder.getFromLocationName(found.first, 1))?.firstOrNull()
    } catch (e: Exception) {
        FileLog.e(e)
        null
    }

    /** Telegram draws the picture of the map; without it the card has only the texts. */
    private fun map(lat: Double, lon: Double, then: (TLRPC.Photo?) -> Unit) {
        var over = false
        var receiver: ImageReceiver? = null
        val finish = { bitmap: Bitmap? ->
            if (!over) {
                over = true
                val photo = bitmap?.let { keep(it) }
                receiver?.onDetachedFromWindow()
                then(photo)
            }
        }
        AndroidUtilities.runOnUIThread({ finish(null) }, 6000)
        ask(TLRPC.TL_messages_uploadMedia().apply {
            peer = TLRPC.TL_inputPeerSelf()
            media = TLRPC.TL_inputMediaGeoPoint().apply {
                geo_point = TLRPC.TL_inputGeoPoint().apply { this.lat = lat; _long = lon }
            }
        }, TLRPC.MessageMedia::class.java) { answer ->
            val geo = answer?.geo ?: return@ask finish(null)
            receiver = ImageReceiver().apply {
                setDelegate { image, set, thumb, _ -> if (set && !thumb) image.bitmap?.let { finish(it) } }
                onAttachedToWindow()
                setImage(ImageLocation.getForWebFile(WebFile.createWithGeoPoint(geo, 600, 340, 15, 2)), null, null, null, null, 0)
            }
        }
    }

    private fun keep(map: Bitmap): TLRPC.Photo? {
        val copy = createBitmap(map.width, map.height)
        val canvas = Canvas(copy)
        canvas.drawBitmap(map, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        val pin = ApplicationLoader.applicationContext.getDrawable(R.drawable.map_pin2)
        if (pin != null) {
            // the point of the pin stands on the place
            val height = map.height * .3f
            val width = height * pin.intrinsicWidth / pin.intrinsicHeight
            pin.setBounds((map.width / 2f - width / 2f).toInt(), (map.height / 2f - height).toInt(), (map.width / 2f + width / 2f).toInt(), map.height / 2)
            pin.draw(canvas)
        }
        val size = ImageLoader.scaleAndSaveImage(copy, 1200f, 1200f, 87, false, 101, 101)
        copy.recycle()
        return TLRPC.TL_photo().apply {
            date = ConnectionsManager.getInstance(account).currentTime
            file_reference = ByteArray(0)
            sizes.add(size ?: return null)
        }
    }

    companion object {

        /** The button of the card. */
        fun open(cell: ChatMessageCell, kind: Found.Kind, first: String, second: String, given: String): Boolean {
            val context = cell.context
            val third = given.substringBefore('\n')
            if (Cards.press(context, Found(kind, first, second, given))) return true
            when (kind) {
                Found.Kind.TON -> {
                    // the wallet shows everything once more before anything is sent
                    val amount = second.toBigDecimalOrNull()?.movePointRight(9)?.toBigInteger()?.takeIf { it.signum() > 0 }
                    Browser.openUrl(context, "ton://transfer/$first" + if (amount == null) "" else "?amount=$amount")
                }
                Found.Kind.LINK -> org.telegram.ui.Components.AlertsCreator.showOpenUrlAlert(org.telegram.ui.LaunchActivity.getLastFragment() ?: return false, first, true, true)
                Found.Kind.PLACE -> try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$first,$second?q=$first,$second(" + Uri.encode(third) + ")")))
                } catch (_: Exception) {
                    Browser.openUrl(context, "https://www.openstreetmap.org/?mlat=$first&mlon=$second#map=16/$first/$second")
                }
                Found.Kind.WIFI -> join(context, first, second, third)
                else -> return false
            }
            return true
        }

        /** The phone itself asks whether to join. */
        private fun join(context: Context, name: String, password: String, protection: String) {
            if (password.isNotEmpty() && AndroidUtilities.addToClipboard(password)) {
                BulletinFactory.global()?.createSimpleBulletin(R.raw.copy, getString(R.string.NgramUnwrapCopied))?.show()
            }
            val intent = if (Build.VERSION.SDK_INT >= 30 && protection != "WEP") {
                val network = WifiNetworkSuggestion.Builder().setSsid(name)
                try {
                    if (password.isNotEmpty()) if (protection == "SAE") network.setWpa3Passphrase(password) else network.setWpa2Passphrase(password)
                    Intent(Settings.ACTION_WIFI_ADD_NETWORKS).putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(network.build()))
                } catch (_: IllegalArgumentException) {
                    Intent(Settings.ACTION_WIFI_SETTINGS)
                }
            } else {
                Intent(Settings.ACTION_WIFI_SETTINGS)
            }
            try {
                context.startActivity(intent)
            } catch (e: Exception) {
                FileLog.e(e)
            }
        }
    }
}
