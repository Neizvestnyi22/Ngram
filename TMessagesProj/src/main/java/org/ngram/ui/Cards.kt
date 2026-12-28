/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import androidx.core.graphics.ColorUtils
import java.io.File
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme

/** Pictures with numbers in the colours of the theme, and giving files to other apps. */
object Cards {
    const val WIDE = 1080

    class Pen(val canvas: Canvas) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }

        fun write(what: String, size: Float, y: Float, bold: Boolean, alpha: Int = 255, x: Float = 80f, wide: Float = WIDE - 160f) {
            text.textSize = size
            text.typeface = if (bold) AndroidUtilities.bold() else null
            text.alpha = alpha
            canvas.drawText(TextUtils.ellipsize(what, text, wide, TextUtils.TruncateAt.END).toString(), x, y, text)
        }
    }

    fun draw(high: Int, fill: Pen.() -> Unit): Bitmap {
        val out = Bitmap.createBitmap(WIDE, high, Bitmap.Config.ARGB_8888)
        val accent = Theme.getColor(Theme.key_featuredStickers_addButton) or (0xFF shl 24)
        Pen(Canvas(out)).run {
            paint.shader = LinearGradient(0f, 0f, WIDE.toFloat(), high.toFloat(), ColorUtils.blendARGB(accent, 0xFFFFFFFF.toInt(), .12f), ColorUtils.blendARGB(accent, 0xFF101030.toInt(), .62f), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, WIDE.toFloat(), high.toFloat(), paint)
            paint.shader = null
            paint.color = 0xFFFFFFFF.toInt()
            fill()
            write("Ngram", 40f, high - 60f, true, 200)
        }
        return out
    }

    fun share(fragment: BaseFragment, card: Bitmap, name: String) {
        val file = File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), "$name.png")
        try {
            file.outputStream().use { card.compress(Bitmap.CompressFormat.PNG, 100, it) }
            share(fragment, file, "image/png")
        } catch (e: java.io.IOException) {
            FileLog.e(e)
        } finally {
            card.recycle()
        }
    }

    fun share(fragment: BaseFragment, file: File, mime: String) = start(fragment, Intent(Intent.ACTION_SEND).setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(ApplicationLoader.applicationContext, ApplicationLoader.getApplicationId() + ".provider", file)))

    fun share(fragment: BaseFragment, text: String) = start(fragment, Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text))

    private fun start(fragment: BaseFragment, what: Intent) {
        try {
            fragment.parentActivity?.startActivity(Intent.createChooser(what, getString(R.string.ShareFile)))
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }
}
