/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.unwrap

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.Base64
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.content.edit
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.glass.Spring
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dpf2
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.DialogObject
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.tgnet.SerializedData
import org.telegram.tgnet.TLRPC
import org.telegram.ui.Cells.ChatMessageCell
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.LaunchActivity
import java.util.concurrent.Executors
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Turns a screenshot back into what it shows: a post, a wallet, a network, a contact or a place. Only the look on this phone
 * changes: the message itself stays a photo for everybody.
 */
object Unwrap {

    private class State {
        var asked = false
        var found: Found? = null
        var media: TLRPC.MessageMedia? = null
        var kind: Found.Kind? = null
        var first = ""
        var second = ""
        var third = ""
        var open = false
        var busy = false
        var since = 0L
        var opened = 0L

        /** What is shown instead of the photo, and the message that it was made of. */
        var card: MessageObject? = null
        var made: Any? = null
    }

    private const val PULSE = 750L
    private const val REVEAL = 520L
    private const val SEPARATOR = "\u001f"

    private val states = HashMap<String, State>()
    private val stores = HashMap<Int, SharedPreferences>()
    private val reading = Executors.newSingleThreadExecutor { Thread(it, "unwrap").apply { priority = Thread.MIN_PRIORITY } }

    private fun store(account: Int) = stores.getOrPut(account) { ApplicationLoader.applicationContext.getSharedPreferences("ngram_unwrap_$account", Context.MODE_PRIVATE) }
    private fun key(message: MessageObject) = "${message.dialogId}_${message.id}"

    private fun possible(message: MessageObject?): Boolean {
        if (message == null || message.id <= 0 || message.type != MessageObject.TYPE_PHOTO || message.ngramOriginal != null) return false
        if (!Features.on(Feature.UNWRAP) || message.groupId != 0L || message.isSponsored || message.isSending || message.hasMediaSpoilers()) return false
        if (DialogObject.isEncryptedDialog(message.dialogId) || message.messageOwner?.noforwards == true || message.isSecretMedia || message.isLivePhoto) return false
        return message.dialogId >= 0 || !MessagesController.getInstance(message.currentAccount).isChatNoForwards(-message.dialogId)
    }

    private fun state(message: MessageObject): State = message.ngramUnwrapped as? State ?: states.getOrPut(message.currentAccount.toString() + ":" + key(message)) {
        State().also { state -> store(message.currentAccount).getString(key(message), null)?.let { restore(state, it) } }
    }.also { message.ngramUnwrapped = it }

    // kept on the phone

    private fun save(message: MessageObject, state: State) {
        store(message.currentAccount).edit {
            val media = state.media
            if (!state.open || media == null) {
                remove(key(message))
                return@edit
            }
            val data = SerializedData(media.objectSize)
            media.serializeToStream(data)
            putString(key(message), listOf(state.kind!!.name, state.first, state.second, state.third, Base64.encodeToString(data.toByteArray(), Base64.NO_WRAP)).joinToString(SEPARATOR))
            data.cleanup()
        }
    }

    private fun restore(state: State, text: String) {
        val parts = text.split(SEPARATOR)
        if (parts.size != 5) return
        try {
            val data = SerializedData(Base64.decode(parts[4], Base64.NO_WRAP))
            state.media = TLRPC.MessageMedia.TLdeserialize(data, data.readInt32(true), true)
            data.cleanup()
            state.kind = Found.Kind.valueOf(parts[0])
            state.first = parts[1]
            state.second = parts[2]
            state.third = parts[3]
            state.open = state.media != null
        } catch (e: Exception) {
            FileLog.e(e)
            state.media = null
        }
    }

    // the message that is shown

    /** The card instead of the photo when it is unwrapped; otherwise the same message. */
    @JvmStatic
    fun shown(message: MessageObject?): MessageObject? {
        if (message == null || !possible(message)) return message
        val state = state(message)
        if (!state.open) return message
        if (state.card == null || state.made !== message || state.card?.messageOwner?.reactions !== message.messageOwner.reactions) {
            state.card = try {
                card(message, state.media ?: return message)
            } catch (e: Exception) {
                FileLog.e(e)
                state.open = false
                return message
            }
            state.made = message
        }
        return state.card
    }

    @JvmStatic
    fun original(message: MessageObject?): MessageObject? = message?.ngramOriginal ?: message

    @JvmStatic
    fun isCard(message: MessageObject?) = message?.ngramOriginal != null

    private fun card(message: MessageObject, media: TLRPC.MessageMedia): MessageObject {
        val from = message.messageOwner
        val data = SerializedData(from.objectSize)
        from.serializeToStream(data)
        val again = SerializedData(data.toByteArray())
        val copy = TLRPC.Message.TLdeserialize(again, again.readInt32(true), true)
        data.cleanup()
        again.cleanup()
        copy.dialog_id = from.dialog_id
        copy.out = from.out
        copy.unread = from.unread
        copy.media = media
        copy.flags = copy.flags or 512
        copy.message = from.message.orEmpty()
        copy.reactions = from.reactions
        copy.send_state = from.send_state
        copy.reply_to = TLRPC.TL_messageReplyHeader().apply {
            flags = 16
            reply_to_msg_id = message.id
        }
        copy.flags = copy.flags or 8
        return MessageObject(message.currentAccount, copy, message, true, true).apply {
            ngramOriginal = message
            stableId = message.stableId
            replyMessageObject = message
        }
    }

    // the badge

    private val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB3202226.toInt() }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = -1
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val round = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = -1
        typeface = AndroidUtilities.bold()
    }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Path()
    private val sign = Path()
    private var pressed: ChatMessageCell? = null

    private const val RADIUS = 31f

    private fun badge(cell: ChatMessageCell, into: RectF): Boolean {
        val photo = cell.photoImage
        if (photo.imageWidth < dpf2(110f) || photo.imageHeight < dpf2(110f)) return false
        val r = dpf2(RADIUS)
        // over the corner, but never out of the cell
        val x = minOf(photo.imageX2 - dpf2(20f), cell.measuredWidth - r - dpf2(4f))
        val y = maxOf(photo.imageY + dpf2(22f), r + dpf2(2f))
        into.set(x - r, y - r, x + r, y + r)
        return true
    }

    private val place = RectF()

    @JvmStatic
    fun draw(canvas: Canvas, cell: ChatMessageCell) {
        val message = cell.messageObject
        if (!possible(message)) return
        val state = state(message)
        if (!state.asked) ask(cell, message, state)
        val found = state.found ?: return
        if (state.busy) {
            pulse(canvas, cell, found, state)
            cell.invalidate()
            return
        }
        if (!badge(cell, place)) return
        canvas.save()
        val scale = if (pressed === cell) .93f else 1f
        canvas.scale(scale, scale, place.centerX(), place.centerY())
        canvas.drawOval(place, dark)
        val r = place.width() / 2f
        val text = getString(R.string.NgramUnwrapBadge)
        ring.rewind()
        val inner = r - dpf2(11.5f)
        ring.addArc(place.centerX() - inner, place.centerY() - inner, place.centerX() + inner, place.centerY() + inner, -90f, 359.9f)
        // the text goes all the way round, whatever its length is
        val length = (2 * Math.PI * inner).toFloat()
        round.textSize = dpf2(8f)
        round.letterSpacing = 0f
        val full = "$text · "
        val own = round.measureText(full)
        if (own > length) round.textSize *= length / own else round.letterSpacing = (length - own) / full.length / round.textSize
        canvas.drawTextOnPath(full, ring, 0f, 0f, round)
        icon(canvas, place.centerX(), place.centerY(), dpf2(9f))
        canvas.restore()
    }

    /** The corners of a viewfinder tied with a bow. */
    private fun icon(canvas: Canvas, x: Float, y: Float, s: Float) {
        line.strokeWidth = dpf2(1.6f)
        sign.rewind()
        val leg = s * .55f
        for (i in 0..3) {
            val dx = if (i % 2 == 0) -1f else 1f
            val dy = if (i < 2) -1f else 1f
            sign.moveTo(x + dx * s, y + dy * (s - leg))
            sign.lineTo(x + dx * s, y + dy * s)
            sign.lineTo(x + dx * (s - leg), y + dy * s)
        }
        val b = s * .5f
        sign.moveTo(x, y)
        sign.cubicTo(x - b * 1.4f, y - b * 1.3f, x - b * 1.6f, y + b * .5f, x, y)
        sign.cubicTo(x + b * 1.4f, y - b * 1.3f, x + b * 1.6f, y + b * .5f, x, y)
        sign.lineTo(x - b * .6f, y + b)
        sign.moveTo(x, y)
        sign.lineTo(x + b * .6f, y + b)
        canvas.drawPath(sign, line)
    }

    /** Shows what has been read while the rest is being asked for. */
    private fun pulse(canvas: Canvas, cell: ChatMessageCell, found: Found, state: State) {
        val photo = cell.photoImage
        val time = (SystemClock.elapsedRealtime() - state.since) / PULSE.toFloat()
        val light = .5f + .5f * sin((time * 2 * Math.PI - Math.PI / 2)).toFloat()
        val gap = dpf2(4f) + dpf2(3f) * light
        place.set(
            photo.imageX + found.place.left * photo.imageWidth - gap, photo.imageY + found.place.top * photo.imageHeight - gap,
            photo.imageX + found.place.right * photo.imageWidth + gap, photo.imageY + found.place.bottom * photo.imageHeight + gap
        )
        place.intersect(photo.imageX, photo.imageY, photo.imageX2, photo.imageY2)
        glow.color = 0x3340A7E3
        glow.alpha = (40 + 60 * light).toInt()
        canvas.drawRoundRect(place, dpf2(8f), dpf2(8f), glow)
        line.strokeWidth = dpf2(2f)
        line.alpha = (130 + 125 * light).toInt()
        canvas.drawRoundRect(place, dpf2(8f), dpf2(8f), line)
        line.alpha = 255
    }

    /** Reads the photo once it is there, one at a time and in the background. */
    private fun ask(cell: ChatMessageCell, message: MessageObject, state: State) {
        if (!cell.photoImage.hasNotThumb()) return
        state.asked = true
        val size = FileLoader.getClosestPhotoSizeWithSize(message.photoThumbs, AndroidUtilities.getPhotoSize()) ?: return
        val file = FileLoader.getInstance(message.currentAccount).getPathToAttach(size)
        val sent = message.messageOwner.attachPath?.takeIf { it.isNotEmpty() }?.let { java.io.File(it) }
        reading.execute {
            val from = if (file?.exists() == true) file else sent?.takeIf { it.exists() && it.length() < 30 shl 20 }
            val found = try {
                from?.let { Reader.read(it) }
            } catch (e: Throwable) {
                FileLog.e(e)
                null
            } ?: return@execute
            AndroidUtilities.runOnUIThread {
                state.found = found
                if (cell.messageObject === message) cell.invalidate()
            }
        }
    }

    @JvmStatic
    fun touch(cell: ChatMessageCell, event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            val message = cell.messageObject
            if (!possible(message)) return false
            val state = state(message)
            if (state.found == null || state.busy || !badge(cell, place)) return false
            if (hypot(event.x - place.centerX(), event.y - place.centerY()) > place.width() / 2f) return false
            pressed = cell
            cell.invalidate()
            return true
        }
        if (pressed !== cell) return false
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            pressed = null
            cell.invalidate()
            if (action == MotionEvent.ACTION_UP) unwrap(cell)
        }
        return true
    }

    // there and back

    private fun unwrap(cell: ChatMessageCell) {
        val chat = LaunchActivity.getLastFragment() as? ChatActivity ?: return
        if (chat.actionBar?.isActionModeShowed == true) return
        val message = cell.messageObject
        val state = state(message)
        val found = state.found ?: return
        cell.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        state.busy = true
        state.since = SystemClock.elapsedRealtime()
        cell.invalidate()
        Finder(message.currentAccount, chat.context).find(found) { media, first, second, third ->
            val left = PULSE - (SystemClock.elapsedRealtime() - state.since)
            AndroidUtilities.runOnUIThread({
                state.busy = false
                cell.invalidate()
                if (media == null) {
                    BulletinFactory.of(chat).createErrorBulletin(getString(R.string.NgramUnwrapNothing)).show()
                    return@runOnUIThread
                }
                state.kind = found.kind
                state.first = first
                state.second = second
                state.third = third
                state.media = media
                state.card = null
                state.open = true
                state.opened = SystemClock.elapsedRealtime()
                save(message, state)
                fly(chat, cell, message, true)
            }, maxOf(0L, left))
        }
    }

    /** A tap on the header of a card: the photo comes back. */
    @JvmStatic
    fun fold(chat: ChatActivity, cell: ChatMessageCell): Boolean {
        val message = cell.messageObject?.ngramOriginal ?: return false
        val state = state(message)
        state.open = false
        state.card = null
        save(message, state)
        fly(chat, cell, message, false)
        return true
    }

    private fun fly(chat: ChatActivity, cell: ChatMessageCell, message: MessageObject, open: Boolean) {
        val content = chat.fragmentView as? ViewGroup
        val image = if (open) cell.photoImage else cell.replyImageReceiver
        val bitmap = image?.bitmap
        val from = if (content != null && bitmap != null && !bitmap.isRecycled) on(content, cell, image.imageX, image.imageY, image.imageX2, image.imageY2) else null
        chat.updateNgramRow(message)
        if (from == null || !org.telegram.messenger.SharedConfig.animationsEnabled()) return
        content!!.addView(Flight(content, bitmap!!, from) {
            // the cell may be another one after the refresh
            val now = chat.findNgramCell(message.id) ?: return@Flight null
            val to = if (open) now.replyImageReceiver else now.photoImage
            if (to == null || to.imageWidth < 1 || (now.messageObject?.ngramOriginal != null) != open) null else on(content, now, to.imageX, to.imageY, to.imageX2, to.imageY2)
        }, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun on(content: View, cell: View, left: Float, top: Float, right: Float, bottom: Float): RectF {
        val a = IntArray(2)
        val b = IntArray(2)
        content.getLocationInWindow(a)
        cell.getLocationInWindow(b)
        return RectF(left, top, right, bottom).apply { offset((b[0] - a[0]).toFloat(), (b[1] - a[1]).toFloat()) }
    }

    /** The photo on its way into the header or out of it. */
    private class Flight(private val content: ViewGroup, private val bitmap: Bitmap, private val from: RectF, private val goal: () -> RectF?) : View(content.context) {
        private val way = Spring(210f, 25f)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val matrix = Matrix()
        private val shape = RectF()
        private val source = android.graphics.BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        private var to: RectF? = null
        private var last = 0L
        private val begun = SystemClock.elapsedRealtime()

        init {
            way.target = 1f
        }

        override fun onDraw(canvas: Canvas) {
            val now = System.nanoTime()
            val time = if (last == 0L) 0f else (now - last) / 1e9f
            last = now
            goal()?.let { to = it }
            val end = to
            val late = SystemClock.elapsedRealtime() - begun
            if (end != null) way.step(time)
            if (bitmap.isRecycled || late > 1200 || end == null && late > 300 || way.still && end != null) {
                post { content.removeView(this) }
                return
            }
            val t = way.value
            val goalRect = end ?: from
            shape.set(
                AndroidUtilities.lerp(from.left, goalRect.left, t), AndroidUtilities.lerp(from.top, goalRect.top, t),
                AndroidUtilities.lerp(from.right, goalRect.right, t), AndroidUtilities.lerp(from.bottom, goalRect.bottom, t)
            )
            if (shape.width() < 1 || shape.height() < 1) return
            val scale = maxOf(shape.width() / bitmap.width, shape.height() / bitmap.height)
            matrix.setScale(scale, scale)
            matrix.postTranslate(shape.centerX() - bitmap.width * scale / 2f, shape.centerY() - bitmap.height * scale / 2f)
            source.setLocalMatrix(matrix)
            paint.shader = source
            val small = minOf(shape.width(), shape.height())
            val radius = minOf(dpf2(14f), small / 2f, dpf2(3f) + small * .06f)
            canvas.drawRoundRect(shape, radius, radius, paint)
            postInvalidateOnAnimation()
        }
    }

    // the card

    @JvmStatic
    fun buttonText(message: MessageObject?): CharSequence? {
        val from = message?.ngramOriginal ?: return null
        val state = state(from)
        return when (state.kind) {
            Found.Kind.WIFI -> getString(R.string.NgramUnwrapJoin)
            Found.Kind.TON -> getString(R.string.NgramUnwrapWallet)
            Found.Kind.PLACE -> getString(R.string.NgramUnwrapMap)
            else -> null
        }
    }

    @JvmStatic
    fun press(cell: ChatMessageCell): Boolean {
        val from = cell.messageObject?.ngramOriginal ?: return false
        val state = state(from)
        return Finder.open(cell, state.kind ?: return false, state.first, state.second, state.third)
    }

    private val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }

    /** The content comes from the top under a soft edge. False when nothing has to be covered; otherwise [drawn] has to follow. */
    @JvmStatic
    fun reveal(canvas: Canvas, cell: ChatMessageCell): Boolean {
        val from = cell.messageObject?.ngramOriginal ?: return false
        if (progress(from) >= 1f) return false
        canvas.saveLayer(0f, 0f, cell.measuredWidth.toFloat(), cell.measuredHeight.toFloat(), null)
        return true
    }

    @JvmStatic
    fun drawn(canvas: Canvas, cell: ChatMessageCell) {
        val height = cell.measuredHeight.toFloat()
        val soft = dpf2(48f)
        val edge = progress(cell.messageObject.ngramOriginal ?: return canvas.restore()) * (height + soft)
        mask.shader = LinearGradient(0f, edge - soft, 0f, edge, 0xFF000000.toInt(), 0, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, cell.measuredWidth.toFloat(), height, mask)
        canvas.restore()
        cell.invalidate()
    }

    private fun progress(message: MessageObject): Float {
        val opened = state(message).opened
        if (opened == 0L) return 1f
        val t = ((SystemClock.elapsedRealtime() - opened) / REVEAL.toFloat()).coerceIn(0f, 1f)
        return 1f - (1f - t) * (1f - t)
    }
}
