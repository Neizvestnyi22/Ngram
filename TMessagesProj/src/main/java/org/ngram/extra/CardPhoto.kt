/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.ColorFilter
import android.graphics.drawable.Drawable
import android.net.Uri
import android.text.TextPaint
import android.view.View
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLoader
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.ui.ActionBar.Theme
import java.io.File

/** The user's own picture on the balance card. It stays on the phone. */
object CardPhoto {
    private val file get() = File(ApplicationLoader.getFilesDirFixed(), "ngram_card.jpg")
    private var kept: Bitmap? = null
    private var asked = false

    private val picture = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val from = Rect()
    private val to = RectF()

    var on: Boolean
        get() = ExtraConfig.flag("card_photo", false)
        private set(value) = ExtraConfig.put("card_photo", value)

    val there get() = on && Features.on(Feature.CARD_LOOK)

    /** Null while it is being read; [ready] is called when it can be drawn. */
    private fun bitmap(ready: () -> Unit): Bitmap? {
        kept?.let { return it }
        if (!asked) {
            asked = true
            Utilities.globalQueue.postRunnable {
                val read = try {
                    BitmapFactory.decodeFile(file.path)
                } catch (e: OutOfMemoryError) {
                    FileLog.e(e)
                    null
                }
                AndroidUtilities.runOnUIThread {
                    kept = read
                    if (read != null) ready()
                }
            }
        }
        return null
    }

    /** Fills the middle of [width] by [height]; the letters and numbers over it are white, so it is made a little darker. */
    @JvmStatic
    fun draw(canvas: Canvas, width: Float, height: Float, turned: Float, alpha: Int, view: Runnable): Boolean {
        if (!there) return false
        val bitmap = bitmap { view.run() } ?: return false
        canvas.save()
        canvas.rotate(-turned, width / 2, height / 2)
        val scale = maxOf(width / bitmap.width, height / bitmap.height)
        val wide = (width / scale).toInt()
        val high = (height / scale).toInt()
        from.set((bitmap.width - wide) / 2, (bitmap.height - high) / 2, (bitmap.width + wide) / 2, (bitmap.height + high) / 2)
        to.set(0f, 0f, width, height)
        picture.alpha = alpha
        canvas.drawBitmap(bitmap, from, to, picture)
        canvas.restore()
        canvas.drawColor(0x40000000)
        return true
    }

    fun set(uri: Uri, done: (Boolean) -> Unit) = Utilities.globalQueue.postRunnable {
        val read = try {
            ImageLoader.loadBitmap(null, uri, 1000f, 1000f, true)?.also { bitmap -> file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) } }
        } catch (e: Exception) {
            FileLog.e(e)
            null
        }
        AndroidUtilities.runOnUIThread {
            if (read != null) {
                kept = read
                asked = true
                on = true
            }
            done(read != null)
        }
    }

    fun clear() {
        on = false
        kept = null
        asked = false
        file.delete()
    }

    /** A small card with what it would look like. */
    class Sample(private val look: CardLook.Look?, private val photo: Boolean = false) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private val rect = RectF()

        override fun draw(canvas: Canvas) {
            val wide = bounds.width().toFloat()
            val high = minOf(bounds.height().toFloat(), wide * .63f)
            canvas.save()
            canvas.translate(bounds.left.toFloat(), bounds.top + (bounds.height() - high) / 2)
            rect.set(0f, 0f, wide, high)
            path.rewind()
            path.addRoundRect(rect, high * .14f, high * .14f, Path.Direction.CW)
            canvas.clipPath(path)
            if (!photo || !draw(canvas, wide, high, 0f, 255) { invalidateSelf() }) {
                val dark = look?.dark?.takeIf { it != 0 } ?: 0xff2368d5.toInt()
                val light = look?.light?.takeIf { it != 0 } ?: 0xff278ff7.toInt()
                paint.shader = LinearGradient(0f, 0f, wide, high, light, dark, Shader.TileMode.CLAMP)
                canvas.drawRect(rect, paint)
            }
            canvas.restore()
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(filter: ColorFilter?) {}

        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** The card as it is chosen now, in the middle of a row. */
    class Preview(context: Context) : View(context) {
        private val words = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xffffffff.toInt() }
        private var card = Sample(null)

        fun renew() {
            card = Sample(CardLook.ALL[CardLook.chosen], on).also { it.callback = this }
            invalidate()
        }

        override fun verifyDrawable(who: Drawable) = who === card || super.verifyDrawable(who)

        override fun onMeasure(width: Int, height: Int) = setMeasuredDimension(MeasureSpec.getSize(width), dp(172f))

        override fun onDraw(canvas: Canvas) {
            val wide = minOf(dp(228f), width - dp(40f))
            val high = (wide * .63f).toInt()
            val left = (width - wide) / 2
            val top = (height - high) / 2
            card.setBounds(left, top, left + wide, top + high)
            card.draw(canvas)
            words.typeface = AndroidUtilities.bold()
            words.textSize = dp(26f).toFloat()
            canvas.drawText("1 250", left + dp(18f).toFloat(), top + high - dp(38f).toFloat(), words)
            words.typeface = null
            words.textSize = dp(13f).toFloat()
            canvas.drawText(getString(R.string.NgramCardBalance), left + dp(18f).toFloat(), top + high - dp(17f).toFloat(), words)
        }
    }
}

/** What falls over the list of chats, on a piece of it. */
class SkyPreview(context: Context, private val provider: Theme.ResourcesProvider?) : View(context) {
    private val painter = Sky.Painter(true)
    override fun onMeasure(width: Int, height: Int) = setMeasuredDimension(MeasureSpec.getSize(width), dp(132f))
    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Theme.getColor(Theme.key_actionBarDefault, provider))
        painter.draw(this, canvas)
    }
}
