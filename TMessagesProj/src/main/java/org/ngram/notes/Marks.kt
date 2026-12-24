/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.notes

import android.graphics.Canvas
import android.graphics.RectF
import android.util.Base64
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLoader
import org.telegram.messenger.ImageReceiver
import org.telegram.messenger.MessageObject
import org.telegram.messenger.SendMessagesHelper
import org.telegram.tgnet.TLRPC
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Telegram has no field for a scratch card or for a reply to a part of a photo, so they travel as a link on an invisible
 * character at the beginning of the text. Other apps show an ordinary spoiler and an ordinary reply.
 */
object Marks {

    private const val SCRATCH = "https://github.com/Neizvestnyi22/Ngram#scratch="

    /** The format of the Visual Quote prototype for iOS, so that both understand each other. */
    private const val REGION = "https://example.com/visual-quote#"
    private const val INVISIBLE = "\u200B"

    class Info(@JvmField val cover: Int, @JvmField val region: RectF?)

    private class Pending(val account: Int, val dialog: Long, val message: Int, val region: RectF)

    private val NOTHING = Info(-1, null)
    private var pending: Pending? = null

    @JvmStatic
    fun of(message: MessageObject?): Info {
        val owner = message?.messageOwner ?: return NOTHING
        message.ngramMarks?.let { return it }
        var info = NOTHING
        val first = owner.entities?.firstOrNull { it is TLRPC.TL_messageEntityTextUrl && it.offset == 0 && it.length == 1 }
        val url = first?.url
        if (url != null && owner.message?.startsWith(INVISIBLE) == true) {
            if (url.startsWith(SCRATCH)) {
                info = Info(url.substring(SCRATCH.length).toIntOrNull()?.takeIf { it in 0..6 } ?: -1, null)
            } else if (url.startsWith(REGION)) {
                info = Info(-1, decode(url.substring(REGION.length)))
            }
        }
        message.ngramMarks = info
        return info
    }

    @JvmStatic
    fun cover(message: MessageObject?) = if (Features.on(Feature.SCRATCH)) of(message).cover else -1

    @JvmStatic
    fun region(message: MessageObject?) = if (Features.on(Feature.PHOTO_QUOTE)) of(message).region else null

    /** Such links are never previewed. */
    @JvmStatic
    fun isOurs(url: CharSequence?) = url != null && (url.startsWith(REGION) || url.startsWith("https://github.com/Neizvestnyi22/Ngram#"))

    private fun put(text: String?, entities: ArrayList<TLRPC.MessageEntity>?, url: String): Pair<String, ArrayList<TLRPC.MessageEntity>> {
        val list = ArrayList<TLRPC.MessageEntity>()
        val link = TLRPC.TL_messageEntityTextUrl()
        link.offset = 0
        link.length = 1
        link.url = url
        list.add(link)
        entities?.forEach {
            it.offset++
            list.add(it)
        }
        return INVISIBLE + text.orEmpty() to list
    }

    @JvmStatic
    fun scratch(info: SendMessagesHelper.SendingMediaInfo, cover: Int) {
        if (cover < 0 || !info.hasMediaSpoilers || info.isVideo) return
        val caption = info.caption?.takeIf { it.isNotBlank() } ?: org.ngram.photos.ScratchCard.NAMES[cover]
        val (text, entities) = put(caption, info.entities, SCRATCH + cover)
        info.caption = text
        info.entities = entities
    }

    @JvmStatic
    fun reply(account: Int, message: MessageObject, region: RectF) {
        pending = Pending(account, message.dialogId, message.id, region)
    }

    @JvmStatic
    fun forget() {
        pending = null
    }

    /** Every message goes through here before it is sent. */
    @JvmStatic
    fun onSend(account: Int, params: SendMessagesHelper.SendMessageParams) {
        if (params.retryMessageObject != null || params.message == null) return
        val quote = pending
        if (quote != null && quote.account == account && quote.dialog == params.peer && quote.message == params.replyToMsg?.id) {
            pending = null
            if (params.message.isNotBlank() && params.message.length < 4000) {
                val (text, entities) = put(params.message, params.entities, REGION + encode(quote.region))
                params.message = text
                params.entities = entities
            }
        }
        if (params.webPage == null && params.entities?.any { isOurs(it.url) } == true) params.searchLinks = false
    }

    private fun encode(region: RectF): String {
        val data = ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN)
        data.put("VQ1".toByteArray()).put(1)
        data.putFloat(region.centerX()).putFloat(region.centerY())
        data.putFloat(region.left).putFloat(region.top).putFloat(region.width()).putFloat(region.height())
        return Base64.encodeToString(data.array(), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    private fun decode(text: String): RectF? {
        val bytes = try {
            Base64.decode(text, Base64.URL_SAFE)
        } catch (e: IllegalArgumentException) {
            return null
        }
        if (bytes.size != 28 || String(bytes, 0, 3) != "VQ1") return null
        val data = ByteBuffer.wrap(bytes, 12, 16).order(ByteOrder.LITTLE_ENDIAN)
        val x = data.float
        val y = data.float
        val width = data.float
        val height = data.float
        if (!(x >= 0f && y >= 0f && width >= .02f && height >= .02f && x + width <= 1.001f && y + height <= 1.001f)) return null
        return RectF(x, y, minOf(1f, x + width), minOf(1f, y + height))
    }

    /** Shows only the chosen part in the header of a reply. */
    @JvmStatic
    fun draw(canvas: Canvas, image: ImageReceiver, message: MessageObject?): Boolean {
        val region = region(message) ?: return false
        val original = message?.replyMessageObject ?: return false
        if (!original.isPhoto || original.hasMediaSpoilers()) return false
        val size = FileLoader.getClosestPhotoSizeWithSize(original.photoThumbs, AndroidUtilities.getPhotoSize()) ?: return false
        if (size.w <= 0 || size.h <= 0) return false
        val left = image.imageX
        val top = image.imageY
        val side = image.imageWidth
        val height = image.imageHeight
        val scale = maxOf(side / (region.width() * size.w), height / (region.height() * size.h))
        val round = image.roundRadius.clone()
        canvas.save()
        canvas.clipRect(left, top, left + side, top + height)
        image.setRoundRadius(0)
        image.setImageCoords(left + side / 2f - region.centerX() * size.w * scale, top + height / 2f - region.centerY() * size.h * scale, size.w * scale, size.h * scale)
        image.draw(canvas)
        canvas.restore()
        image.setImageCoords(left, top, side, height)
        image.setRoundRadius(round)
        return true
    }
}
