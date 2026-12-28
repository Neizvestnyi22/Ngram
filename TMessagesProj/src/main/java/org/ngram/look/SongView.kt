package org.ngram.look

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import org.ngram.watch.Clock
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.ImageReceiver
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.CombinedDrawable

/** The song somebody listens to: the cover, a line that moves, and the time that has gone and that is in all. */
class SongView(context: Context, private val provider: Theme.ResourcesProvider?) : View(context) {
    private val head = pen(13f, Theme.key_windowBackgroundWhiteBlueHeader, true)
    private val name = pen(15f, Theme.key_windowBackgroundWhiteBlackText, true)
    private val small = pen(13f, Theme.key_windowBackgroundWhiteGrayText2, false)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val cover = ImageReceiver(this).apply { setRoundRadius(dp(8f)) }
    private var song: Listening.Song? = null
    private var dialog = 0L
    private val tick = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) return
            set(dialog)
            val now = song ?: return
            // the digits change together with the song, not a moment later
            val left = 1000 - now.at(Clock.now()) % 1000
            postDelayed(this, if (now.beat.plays) (left / now.beat.speed).toLong().coerceIn(20, 1000) else 1000)
        }
    }

    private fun pen(size: Float, color: Int, bold: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(size).toFloat()
        this.color = Theme.getColor(color, provider)
        if (bold) typeface = AndroidUtilities.bold()
    }

    fun set(dialog: Long) {
        this.dialog = dialog
        val new = Listening.of(dialog)
        if (new?.title != song?.title || new?.author != song?.author) {
            val note = CombinedDrawable(
                Theme.createRoundRectDrawable(dp(8f), Theme.multAlpha(head.color, .14f)),
                context.getDrawable(R.drawable.msg_filled_data_music)?.mutate()?.apply { setTint(head.color) },
            ).apply { setIconSize(dp(24f), dp(24f)); setCustomSize(dp(52f), dp(52f)) }
            // the same search for covers that the player of Telegram uses
            val words = if (new == null) null else java.net.URLEncoder.encode((new.author + " " + new.title).trim(), "UTF-8")
            if (words == null) cover.setImageBitmap(note)
            else cover.setImage(ImageLocation.getForPath("athumb://itunes.apple.com/search?term=$words&entity=song&limit=4"), "104_104", note, null, null, 0)
        }
        song = new
        visibility = if (new == null) GONE else VISIBLE
        contentDescription = new?.let { getString(R.string.NgramListens) + ": " + it.author + " " + it.title }
        invalidate()
    }

    override fun onMeasure(width: Int, height: Int) = setMeasuredDimension(MeasureSpec.getSize(width), dp(92f))

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        cover.onAttachedToWindow()
        removeCallbacks(tick)
        tick.run()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cover.onDetachedFromWindow()
        removeCallbacks(tick)
    }

    override fun onDraw(canvas: Canvas) {
        val song = song ?: return
        val now = song.at(Clock.now())
        val rtl = LocaleController.isRTL
        val side = dp(21f).toFloat()
        val size = dp(52f).toFloat()
        val left = if (rtl) side else side + size + dp(12f)
        val right = if (rtl) width - side - size - dp(12f) else width - side
        cover.setImageCoords(if (rtl) width - side - size else side, dp(26f).toFloat(), size, size)
        cover.draw(canvas)
        fun words(text: String, paint: TextPaint, y: Float, from: Float = left, to: Float = right) {
            val cut = TextUtils.ellipsize(text, paint, to - from, TextUtils.TruncateAt.END).toString()
            canvas.drawText(cut, if (rtl) to - paint.measureText(cut) else from, y, paint)
        }
        words(getString(if (song.beat.plays) R.string.NgramListens else R.string.NgramListenPause), head, dp(16f).toFloat(), side, width - side)
        words(song.title, name, dp(38f).toFloat())
        if (song.author.isNotEmpty()) words(song.author, small, dp(56f).toFloat())
        val y = dp(68f).toFloat()
        val half = dp(1.5f).toFloat()
        rect.set(left, y - half, right, y + half)
        line.color = Theme.multAlpha(head.color, .2f)
        canvas.drawRoundRect(rect, half, half, line)
        rect.right = left + (right - left) * (now.toFloat() / song.duration)
        line.color = head.color
        canvas.drawRoundRect(rect, half, half, line)
        val gone = AndroidUtilities.formatShortDuration((now / 1000).toInt())
        val whole = AndroidUtilities.formatShortDuration((song.duration / 1000).toInt())
        canvas.drawText(gone, left, dp(86f).toFloat(), small)
        canvas.drawText(whole, right - small.measureText(whole), dp(86f).toFloat(), small)
    }
}
