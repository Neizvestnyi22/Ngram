/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MediaController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.SharedConfig
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BackupImageView
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.ScaleStateListAnimator
import org.telegram.ui.Components.VideoPlayer
import org.telegram.ui.PhotoViewer
import java.lang.ref.WeakReference

/** The photos, videos, round videos and voice messages of one post. */
@SuppressLint("ViewConstructor")
internal class WallPieces(context: Context, private val provider: Theme.ResourcesProvider?) : LinearLayout(context) {
    private var shown: Any? = null

    /** Photos or videos are in it, and they say how wide the bubble is. */
    var isPicture = false
        private set

    init {
        orientation = VERTICAL
        clipChildren = false
    }

    /** [out] is in a bubble of one's own, and [bare] stands without a bubble. */
    fun set(media: List<MessageObject>, out: Boolean, bare: Boolean) {
        visibility = if (media.isEmpty()) GONE else VISIBLE
        val now = Triple(media.map { it.id }, out, bare)
        if (now == shown) return
        shown = now
        removeAllViews()
        val kinds = media.groupBy { Pieces.kind(it.messageOwner) }
        val pictures = kinds[Pieces.Kind.PHOTO].orEmpty() + kinds[Pieces.Kind.VIDEO].orEmpty()
        isPicture = pictures.isNotEmpty()
        if (pictures.isNotEmpty()) addView(Mosaic(context, pictures.sortedBy { it.id }, provider), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
        for (one in kinds[Pieces.Kind.ROUND].orEmpty()) addView(RoundPiece(context, one), LayoutHelper.createLinear(200, 200, Gravity.CENTER_HORIZONTAL, 0, 2, 0, 2))
        for (one in kinds[Pieces.Kind.VOICE].orEmpty()) addView(VoicePiece(context, one, provider, out), LayoutHelper.createLinear(236, 50, 6f, 2f, 8f, 0f))
    }
}

private fun time(seconds: Double) = AndroidUtilities.formatShortDuration(seconds.toInt().coerceAtLeast(0))

/** Up to six pictures: a large one alone, more of them in rows. */
@SuppressLint("ViewConstructor")
private class Mosaic(context: Context, private val media: List<MessageObject>, provider: Theme.ResourcesProvider?) : ViewGroup(context) {
    private val rows = when (media.size) {
        1 -> listOf(1)
        2 -> listOf(2)
        3 -> listOf(1, 2)
        4 -> listOf(2, 2)
        5 -> listOf(2, 3)
        else -> listOf(3, 3)
    }

    init {
        for (one in media.take(Pieces.MOST)) addView(Picture(context, one, provider).apply { setOnClickListener { open(one) } })
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val whole = MeasureSpec.getSize(widthSpec)
        var high = 0
        var at = 0
        var wide = whole
        for ((row, count) in rows.withIndex()) {
            var w = (whole - GAP * (count - 1)) / count
            var h = if (count == 1) w * 3 / 5 else w
            if (media.size == 1) {
                val shape = (getChildAt(0) as Picture).shape
                h = (w / shape).toInt().coerceIn(dp(96f), dp(340f))
                w = (h * shape).toInt().coerceIn(minOf(dp(200f), whole), whole)
                wide = w
            }
            if (row > 0) high += GAP
            repeat(count) { getChildAt(at++).measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)) }
            high += h
        }
        setMeasuredDimension(wide, high)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        var top = 0
        var at = 0
        for (count in rows) {
            var left = 0
            var high = 0
            repeat(count) {
                val one = getChildAt(at++)
                one.layout(left, top, left + one.measuredWidth, top + one.measuredHeight)
                left += one.measuredWidth + GAP
                high = one.measuredHeight
            }
            top += high + GAP
        }
    }

    private fun open(one: MessageObject) {
        RoundPiece.stop()
        val activity = AndroidUtilities.findActivity(context) ?: return
        val viewer = PhotoViewer.getInstance()
        viewer.setParentActivity(activity)
        viewer.openPhoto(ArrayList(media), media.indexOf(one), one.dialogId, 0, 0, object : PhotoViewer.EmptyPhotoViewerProvider() {
            override fun getPlaceForPhoto(message: MessageObject?, location: TLRPC.FileLocation?, index: Int, preview: Boolean, closing: Boolean): PhotoViewer.PlaceProviderObject? {
                val view = (0 until childCount).map { getChildAt(it) as Picture }.firstOrNull { it.message.id == message?.id && it.isAttachedToWindow } ?: return null
                val place = IntArray(2).also(view.image::getLocationInWindow)
                return PhotoViewer.PlaceProviderObject().apply {
                    viewX = place[0]
                    viewY = place[1]
                    parentView = this@Mosaic
                    imageReceiver = view.image.imageReceiver
                    thumb = imageReceiver.bitmapSafe
                    radius = imageReceiver.getRoundRadius(true)
                }
            }
        })
    }

    private companion object {
        val GAP get() = dp(3f)
    }
}

@SuppressLint("ViewConstructor")
private class Picture(context: Context, val message: MessageObject, provider: Theme.ResourcesProvider?) : FrameLayout(context) {
    val image = BackupImageView(context)

    /** Its width to its height. */
    val shape: Float

    init {
        val size = FileLoader.getClosestPhotoSizeWithSize(message.photoThumbs, AndroidUtilities.getPhotoSize())
        val video = message.document?.attributes?.firstOrNull { it.w > 0 && it.h > 0 }
        val w = video?.w ?: size?.w ?: 1
        val h = video?.h ?: size?.h ?: 1
        shape = if (w > 0 && h > 0) (w / h.toFloat()).coerceIn(.5f, 2.6f) else 1f
        val corner = dp((SharedConfig.bubbleRadius - 3).coerceIn(2, 16).toFloat())
        background = Theme.createRoundRectDrawable(corner, 0x1F808080)
        image.setRoundRadius(corner)
        val small = FileLoader.getClosestPhotoSizeWithSize(message.photoThumbs, 50)?.takeIf { it !== size }
        if (size != null) image.setImage(
            ImageLocation.getForObject(size, message.photoThumbsObject), "360_360", small?.let { ImageLocation.getForObject(it, message.photoThumbsObject) }, "40_40_b", 0, message,
        )
        addView(image, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        contentDescription = getString(if (message.isVideo) R.string.AttachVideo else R.string.AttachPhoto)
        if (message.isVideo) {
            addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER
                setImageResource(R.drawable.msg_round_play_m)
                background = Theme.createCircleDrawable(dp(44f), 0x73000000)
            }, LayoutHelper.createFrame(44, 44, Gravity.CENTER))
            addView(TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
                setTextColor(-1)
                text = time(message.duration)
                setPadding(dp(7f), dp(2f), dp(7f), dp(2f))
                background = Theme.createRoundRectDrawable(dp(9f), 0x73000000)
            }, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.TOP or Gravity.LEFT, 6f, 6f, 0f, 0f))
        }
    }
}

/** A round video: it plays in its place, with sound, after a touch. One at a time. */
@SuppressLint("ViewConstructor")
internal class RoundPiece(context: Context, private val message: MessageObject) : FrameLayout(context) {
    private val inside = FrameLayout(context)
    private val image = BackupImageView(context)
    private var picture: TextureView? = null
    private var player: VideoPlayer? = null
    private val sign = ImageView(context)
    private val clock = TextView(context)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(3f).toFloat(); strokeCap = Paint.Cap.ROUND; color = -1 }
    private val rect = RectF()

    init {
        inside.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
        }
        inside.clipToOutline = true
        inside.setBackgroundColor(0x33808080)
        val document = message.document
        FileLoader.getClosestPhotoSizeWithSize(document?.thumbs, 320)?.let { image.setImage(ImageLocation.getForDocument(it, document), "200_200", null as ImageLocation?, null, 0, message) }
        inside.addView(image, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        addView(inside, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        sign.scaleType = ImageView.ScaleType.CENTER
        sign.setImageResource(R.drawable.msg_round_play_m)
        sign.background = Theme.createCircleDrawable(dp(48f), 0x73000000)
        addView(sign, LayoutHelper.createFrame(48, 48, Gravity.CENTER))
        clock.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
        clock.setTextColor(-1)
        clock.setPadding(dp(7f), dp(2f), dp(7f), dp(2f))
        clock.background = Theme.createRoundRectDrawable(dp(9f), 0x73000000)
        clock.text = time(message.duration)
        addView(clock, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0f, 0f, 0f, 14f))
        contentDescription = getString(R.string.AttachRound)
        setOnClickListener { touch() }
    }

    private fun touch() {
        val playing = player
        if (playing == null) start()
        else if (playing.isPlaying) playing.pause()
        else {
            quiet()
            playing.play()
        }
        sign()
    }

    private fun sign() {
        sign.animate().alpha(if (player?.isPlaying == true || player?.playWhenReady == true) 0f else 1f).setDuration(120).start()
        invalidate()
    }

    /** Two sounds at once cannot be understood. */
    private fun quiet() {
        val music = MediaController.getInstance()
        music.playingMessageObject?.takeIf { !music.isMessagePaused }?.let(music::pauseMessage)
    }

    private fun start() {
        stop()
        quiet()
        now = WeakReference(this)
        val video = TextureView(context).also { picture = it }
        video.isOpaque = false
        inside.addView(video, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        val new = VideoPlayer().also { player = it }
        new.setTextureView(video)
        new.setDelegate(object : VideoPlayer.VideoPlayerDelegate {
            override fun onStateChanged(playWhenReady: Boolean, playbackState: Int) {
                // 4 is the end
                if (playbackState == 4) post { release() } else sign()
            }

            override fun onError(player: VideoPlayer, e: Exception) {
                FileLog.e(e)
                post { release() }
            }

            override fun onVideoSizeChanged(width: Int, height: Int, unappliedRotationDegrees: Int, pixelWidthHeightRatio: Float) {}
            override fun onRenderedFirstFrame() {}
        })
        try {
            val loader = FileLoader.getInstance(message.currentAccount)
            new.preparePlayer(VideoPlayer.VideoUri.getUri(message.currentAccount, message.document, loader.getFileReference(message)), "other")
            new.setPlayWhenReady(true)
        } catch (e: Exception) {
            FileLog.e(e)
            release()
        }
    }

    private fun release() {
        player?.releasePlayer(true)
        player = null
        picture?.let(inside::removeView)
        picture = null
        clock.text = time(message.duration)
        if (now?.get() === this) now = null
        sign()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val playing = player ?: return
        val whole = playing.duration
        if (whole > 0) {
            val edge = dp(4f).toFloat()
            rect.set(edge, edge, width - edge, height - edge)
            canvas.drawArc(rect, -90f, 360f * (playing.currentPosition / whole.toFloat()).coerceIn(0f, 1f), false, ring)
            time((whole - playing.currentPosition) / 1000.0).let { if (clock.text.toString() != it) clock.text = it }
        }
        if (playing.isPlaying) postInvalidateOnAnimation()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        if (player != null) release()
    }

    companion object {
        private var now: WeakReference<RoundPiece>? = null

        fun stop() {
            now?.get()?.release()
        }
    }
}

/** A voice message: a button, its wave under a finger that seeks, and the time. */
@SuppressLint("ViewConstructor")
internal class VoicePiece(context: Context, private val message: MessageObject, provider: Theme.ResourcesProvider?, out: Boolean = false) : LinearLayout(context), NotificationCenter.NotificationCenterDelegate {
    private val button = ImageView(context)
    private val clock = TextView(context)
    private val idle = Theme.getColor(if (out) Theme.key_chat_outVoiceSeekbar else Theme.key_chat_inVoiceSeekbar, provider)
    private val gone = Theme.getColor(if (out) Theme.key_chat_outVoiceSeekbarFill else Theme.key_chat_inVoiceSeekbarFill, provider)
    private val wave = Wave(context)
    private val packed = message.document?.attributes?.firstNotNullOfOrNull { (it as? TLRPC.TL_documentAttributeAudio)?.waveform }

    init {
        gravity = Gravity.CENTER_VERTICAL
        button.scaleType = ImageView.ScaleType.CENTER
        button.background = Theme.createCircleDrawable(dp(44f), Theme.getColor(if (out) Theme.key_chat_outLoader else Theme.key_chat_inLoader, provider))
        button.setColorFilter(Theme.getColor(if (out) Theme.key_chat_outMediaIcon else Theme.key_chat_inMediaIcon, provider))
        ScaleStateListAnimator.apply(button)
        button.setOnClickListener { touch() }
        addView(button, LayoutHelper.createLinear(44, 44, 0f, 0f, 10f, 0f))
        clock.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
        clock.setTextColor(Theme.getColor(if (out) Theme.key_chat_outAudioDurationText else Theme.key_chat_inAudioDurationText, provider))
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(wave, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 24))
            addView(clock, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0f, 2f, 0f, 0f))
        }, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f))
        renew()
    }

    private val music get() = MediaController.getInstance()
    private val mine get() = music.isPlayingMessage(message)

    private fun touch() {
        RoundPiece.stop()
        if (mine && !music.isMessagePaused) music.pauseMessage(message) else music.playMessage(message)
        renew()
    }

    private fun renew() {
        val runs = mine && !music.isMessagePaused
        button.setImageResource(if (runs) R.drawable.msg_round_pause_m else R.drawable.msg_round_play_m)
        button.contentDescription = getString(if (runs) R.string.AccActionPause else R.string.AccActionPlay)
        clock.text = time(if (mine && message.audioProgressSec > 0) message.audioProgressSec.toDouble() else message.duration)
        wave.invalidate()
    }

    private val events = intArrayOf(
        NotificationCenter.messagePlayingProgressDidChanged, NotificationCenter.messagePlayingDidReset, NotificationCenter.messagePlayingPlayStateChanged, NotificationCenter.messagePlayingDidStart,
    )

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        for (one in events) NotificationCenter.getInstance(message.currentAccount).addObserver(this, one)
        renew()
    }

    override fun onDetachedFromWindow() {
        for (one in events) NotificationCenter.getInstance(message.currentAccount).removeObserver(this, one)
        super.onDetachedFromWindow()
    }

    override fun didReceivedNotification(id: Int, account: Int, vararg args: Any?) = renew()

    private inner class Wave(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var bars = FloatArray(0)
        private var held = -1f

        override fun onSizeChanged(w: Int, h: Int, was: Int, before: Int) {
            bars = Pieces.wave(packed, w / dp(4f))
        }

        override fun onDraw(canvas: Canvas) {
            val part = if (held >= 0) held else if (mine) message.audioProgress else 0f
            val thick = dp(2.5f).toFloat()
            val step = width / bars.size.coerceAtLeast(1).toFloat()
            for ((i, bar) in bars.withIndex()) {
                val high = maxOf(thick, bar * (height - dp(4f)))
                paint.color = if (i / bars.size.toFloat() < part) gone else idle
                canvas.drawRoundRect(i * step, (height - high) / 2, i * step + thick, (height + high) / 2, thick / 2, thick / 2, paint)
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            // before it plays there is nothing to seek in
            if (!mine) return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    parent.requestDisallowInterceptTouchEvent(true)
                    held = (event.x / width).coerceIn(0f, 1f)
                }
                MotionEvent.ACTION_UP -> {
                    music.seekToProgress(message, held.coerceIn(0f, .99f))
                    held = -1f
                }
                MotionEvent.ACTION_CANCEL -> held = -1f
            }
            invalidate()
            return true
        }
    }
}
