/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.net.Uri
import org.ngram.admin.Vault
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLoader
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.ImageReceiver
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.messenger.Utilities
import org.telegram.tgnet.TLRPC
import org.telegram.ui.Components.AnimatedEmojiDrawable
import org.telegram.ui.Components.AnimatedEmojiSpan
import com.exteragram.messenger.badges.BadgesController
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Emoji at equal distances round the picture. Each is drawn once, those of packs when they have come. */
internal class EmojiFrame(text: String) : Frame(text) {
    private val signs = Pattern.read(text.removePrefix("E."))
    private val pictures = arrayOfNulls<Bitmap>(signs.size)
    private val field = RectF()
    private val path = Path()
    private val measure = PathMeasure()
    private val at = FloatArray(2)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    override val words: String get() = Pattern.words(text.removePrefix("E."))
    override val room get() = .84f
    override val rim get() = FIELD

    init {
        signs.forEachIndexed { i, sign -> if (sign.id == 0L) pictures[i] = plain(sign.text) else pack(i, sign.id) }
    }

    private fun plain(words: String): Bitmap {
        val side = dp(SIDE)
        return Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also {
            val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = Paint.Align.CENTER
                textSize = side * .8f
            }
            Canvas(it).drawText(words, side / 2f, side * .79f, letters)
        }
    }

    private fun pack(i: Int, id: Long) = AndroidUtilities.runOnUIThread {
        val sign = AnimatedEmojiDrawable.make(UserConfig.selectedAccount, AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW_STATIC, id)
        val holder = object : AnimatedEmojiSpan.InvalidateHolder {
            override fun invalidate() {
                if (pictures[i] != null || sign.imageReceiver?.hasImageLoaded() != true) return
                val side = dp(SIDE)
                pictures[i] = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also {
                    sign.setBounds(0, 0, side, side)
                    sign.alpha = 255
                    sign.draw(Canvas(it))
                }
                AndroidUtilities.runOnUIThread { sign.removeView(this) }
                told()
            }
        }
        sign.addView(holder)
        holder.invalidate()
    }

    override fun draw(canvas: Canvas, x: Float, y: Float, size: Float, radius: Float, alpha: Float, turn: Float) {
        if (signs.isEmpty()) return
        val side = size * .185f
        edge(path, size * FIELD, radius * FIELD, side / 2)
        measure.setPath(path, true)
        // whole rounds of the chosen ones, about twelve in all
        val many = maxOf(1, 12 / signs.size) * signs.size
        paint.alpha = (255 * alpha).toInt()
        canvas.save()
        canvas.translate(x + size / 2, y + size / 2)
        for (i in 0 until many) {
            val picture = pictures[i % signs.size] ?: continue
            measure.getPosTan((i / many.toFloat() + turn / 360f) % 1f * measure.length, at, null)
            field.set(at[0] - side / 2, at[1] - side / 2, at[0] + side / 2, at[1] + side / 2)
            canvas.drawBitmap(picture, null, field, paint)
        }
        canvas.restore()
    }

    private companion object {
        const val SIDE = 30f
        const val FIELD = 1.1f
    }
}

private fun told() = AndroidUtilities.runOnUIThread { BadgesController.notifyBadgesChanged() }

/** A picture that the user has chosen. Where it is not see-through itself, its middle is left out. */
internal class PictureFrame(text: String) : Frame(text) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val field = RectF()
    private val outside = Path()
    private val inside = Path()

    override val words: String get() = getString(R.string.NgramFramePicture)
    override val room get() = .84f
    override val rim get() = 1.04f

    override fun draw(canvas: Canvas, x: Float, y: Float, size: Float, radius: Float, alpha: Float, turn: Float) {
        val picture = OwnFrame.picture(text.removePrefix("P.")) ?: return
        canvas.save()
        canvas.translate(x + size / 2, y + size / 2)
        val grown = if (picture.hasAlpha()) 1.12f else 1.04f
        canvas.scale(grown, grown)
        if (!picture.hasAlpha()) {
            edge(outside, size, radius, 0f)
            edge(inside, size, radius, size * .075f)
            outside.op(inside, Path.Op.DIFFERENCE)
            canvas.clipPath(outside)
        }
        if (turn != 0f && radius >= size / 2 - 1) canvas.rotate(turn)
        field.set(-size / 2, -size / 2, size / 2, size / 2)
        paint.alpha = (255 * alpha).toInt()
        canvas.drawBitmap(picture, null, field, paint)
        canvas.restore()
    }
}

/**
 * Pictures for frames. One's own is a file; the others see it as a photo in the open group. A photo in Telegram has no
 * see-through places, so they lie in its lower half in shades of grey.
 */
internal object OwnFrame {
    private const val SIDE = 320
    private const val MOST = 40

    private val folder get() = File(ApplicationLoader.applicationContext.filesDir, "ngram_frames").apply { mkdirs() }
    private val pictures = ConcurrentHashMap<String, Bitmap>()
    private val asked = ConcurrentHashMap<String, Long>()

    /** The name is a number of a message, or `my` and a moment for what has not been sent yet. Nothing else is a file here. */
    private fun file(name: String): File? = if (name.isNotEmpty() && name.length < 24 && name.all { it.isDigit() || it in "my" }) File(folder, name) else null

    /** As it is sent: the picture and its shades. */
    fun sent(name: String): File? = file(name)?.takeIf { it.exists() }

    fun picture(name: String): Bitmap? {
        pictures[name]?.let { return it }
        val now = System.currentTimeMillis()
        if (now - (asked[name] ?: 0) < 60_000) return null
        asked[name] = now
        if (pictures.size > MOST) {
            pictures.clear()
            asked.clear()
            asked[name] = now
        }
        val file = file(name) ?: return null
        Utilities.globalQueue.postRunnable {
            if (file.exists()) show(name, file) else name.toIntOrNull()?.let { load(it, file) }
        }
        return null
    }

    private fun show(name: String, file: File) {
        val whole = Looks.attempt { BitmapFactory.decodeFile(file.path) } ?: return
        pictures[name] = joined(whole) ?: return
        told()
    }

    private fun load(id: Int, file: File) = Vault.queue.postRunnable {
        Looks.attempt {
            val account = UserConfig.selectedAccount
            val message = Club.message(account, id)?.takeIf { it.message.orEmpty().startsWith(Club.Tag.FRAME.word) } ?: return@attempt
            val photo = message.media?.photo as? TLRPC.TL_photo ?: return@attempt
            val size = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, 1280) ?: return@attempt
            AndroidUtilities.runOnUIThread { fetch(ImageLocation.getForPhoto(size, photo), size.size.toLong(), message, id.toString(), file) }
        }
    }

    private val receivers = HashMap<String, ImageReceiver>()

    private fun fetch(place: ImageLocation, long: Long, message: TLRPC.Message, name: String, file: File) {
        val receiver = ImageReceiver()
        receivers[name] = receiver
        receiver.setDelegate { it, set, thumb, _ ->
            val whole = it.bitmap
            if (!set || thumb || whole == null || receivers.remove(name) == null) return@setDelegate
            val copy = whole.copy(Bitmap.Config.ARGB_8888, false)
            it.onDetachedFromWindow()
            Utilities.globalQueue.postRunnable {
                Looks.attempt { file.outputStream().use { out -> copy.compress(Bitmap.CompressFormat.JPEG, 92, out) } }
                show(name, file)
            }
        }
        receiver.onAttachedToWindow()
        receiver.setImage(place, null, null, null, null, long, "jpg", message, 1)
    }

    /** Joins the halves again. */
    private fun joined(whole: Bitmap): Bitmap? {
        val wide = whole.width
        val high = whole.height / 2
        if (wide < 8 || high < 8 || wide > 1280) return null
        val colors = IntArray(wide * high)
        val shades = IntArray(wide * high)
        whole.getPixels(colors, 0, wide, 0, 0, wide, high)
        whole.getPixels(shades, 0, wide, 0, high, wide, high)
        var clear = false
        for (i in colors.indices) {
            // what the photo has blurred a little is made certain again
            val alpha = shades[i].and(255).let { if (it < 14) 0 else if (it > 238) 255 else it }
            if (alpha < 250) clear = true
            colors[i] = colors[i] and 0xFFFFFF or (alpha shl 24)
        }
        return Bitmap.createBitmap(colors, wide, high, Bitmap.Config.ARGB_8888).also { it.setHasAlpha(clear) }
    }

    /** Takes a picture from the phone; [done] gets the name for a frame, or null. */
    fun take(uri: Uri, done: (String?) -> Unit) = Utilities.globalQueue.postRunnable {
        val name = try {
            ImageLoader.loadBitmap(null, uri, SIDE * 2f, SIDE * 2f, true)?.let { source ->
                "my" + System.currentTimeMillis() / 1000 to halves(source)
            }?.let { (name, whole) ->
                file(name)!!.outputStream().use { whole.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                pictures[name] = joined(whole)!!
                name
            }
        } catch (e: Exception) {
            FileLog.e(e)
            null
        }
        AndroidUtilities.runOnUIThread { done(name) }
    }

    private fun halves(source: Bitmap): Bitmap {
        val square = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        val scale = SIDE / minOf(source.width, source.height).toFloat()
        val wide = source.width * scale
        val high = source.height * scale
        Canvas(square).drawBitmap(source, null, RectF((SIDE - wide) / 2, (SIDE - high) / 2, (SIDE + wide) / 2, (SIDE + high) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        val pixels = IntArray(SIDE * SIDE)
        square.getPixels(pixels, 0, SIDE, 0, 0, SIDE, SIDE)
        // see-through places take the usual colour of the picture, or a dark line would appear at its edges
        val seen = pixels.filter { it ushr 24 > 200 }.ifEmpty { listOf(Color.GRAY) }
        val usual = Color.rgb(seen.sumOf { Color.red(it).toLong() }.div(seen.size).toInt(), seen.sumOf { Color.green(it).toLong() }.div(seen.size).toInt(), seen.sumOf { Color.blue(it).toLong() }.div(seen.size).toInt())
        val whole = IntArray(SIDE * SIDE * 2)
        for (i in pixels.indices) {
            val alpha = pixels[i] ushr 24
            whole[i] = if (alpha < 8) usual else pixels[i] or (0xFF shl 24)
            whole[i + pixels.size] = Color.rgb(alpha, alpha, alpha)
        }
        return Bitmap.createBitmap(whole, SIDE, SIDE * 2, Bitmap.Config.ARGB_8888)
    }

    /** After it was sent the file goes under the number of its message, so that it is not loaded back. */
    fun renamed(name: String, id: Int) {
        val old = file(name) ?: return
        old.copyTo(File(folder, id.toString()), true)
        pictures[name]?.let { pictures[id.toString()] = it }
    }
}
