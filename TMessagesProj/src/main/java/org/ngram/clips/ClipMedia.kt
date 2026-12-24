/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.MessageObject
import org.telegram.tgnet.TLRPC
import org.telegram.ui.Components.BackupImageView
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.VideoPlayer

/** One video or photo over its own blurred copy. */
@SuppressLint("ViewConstructor")
class ClipMedia(context: Context, private val account: Int) : FrameLayout(context) {

    private val backdrop = BackupImageView(context)
    private val shade = View(context)
    private val cover = BackupImageView(context)
    private val video = TextureView(context)

    var message: MessageObject? = null
        private set
    var player: VideoPlayer? = null
        private set
    var qualities: ArrayList<VideoPlayer.Quality>? = null
        private set
    private var mediaWidth = 0
    private var mediaHeight = 0
    private var speed = 1f

    /** Told when the video has come to its end and does not loop. */
    var ended: (() -> Unit)? = null

    init {
        addView(backdrop, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        shade.setBackgroundColor(0x73000000)
        addView(shade, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        addView(cover, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER))
        video.isOpaque = false
        addView(video, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER))
    }

    /** How high the picture stands on the screen: the rest is the backdrop. */
    val visibleHeight get() = cover.height.coerceAtMost(height)

    val isVideo get() = message?.isVideo == true

    fun bind(new: MessageObject) {
        if (message === new) return
        release()
        message = new
        val sizes: ArrayList<TLRPC.PhotoSize>?
        val full: ImageLocation?
        val small: ImageLocation?
        if (new.isVideo) {
            val document = new.document
            sizes = document.thumbs
            full = FileLoader.getClosestPhotoSizeWithSize(sizes, 640)?.let { ImageLocation.getForDocument(it, document) }
            small = FileLoader.getClosestPhotoSizeWithSize(sizes, 40)?.let { ImageLocation.getForDocument(it, document) }
            val attribute = document.attributes.firstOrNull { it.w > 0 && it.h > 0 }
            mediaWidth = attribute?.w ?: 0
            mediaHeight = attribute?.h ?: 0
        } else {
            sizes = new.photoThumbs
            val size = FileLoader.getClosestPhotoSizeWithSize(sizes, AndroidUtilities.getPhotoSize())
            full = size?.let { ImageLocation.getForObject(it, new.photoThumbsObject) }
            small = FileLoader.getClosestPhotoSizeWithSize(sizes, 40)?.let { ImageLocation.getForObject(it, new.photoThumbsObject) }
            mediaWidth = size?.w ?: 0
            mediaHeight = size?.h ?: 0
        }
        cover.setImage(full, null, small, "80_80_b", 0, new)
        cover.alpha = 1f
        if (ClipsConfig.backdrop) backdrop.setImage(small ?: full, "80_80_b2", null as ImageLocation?, null, 0, new) else backdrop.setImageDrawable(null)
        shade.visibility = if (ClipsConfig.backdrop) View.VISIBLE else View.GONE
        video.visibility = if (new.isVideo) View.VISIBLE else View.GONE
        requestLayout()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec)
        val height = MeasureSpec.getSize(heightSpec)
        if (mediaWidth > 0 && mediaHeight > 0 && width > 0 && height > 0) {
            val fit = minOf(width / mediaWidth.toFloat(), height / mediaHeight.toFloat())
            val fill = maxOf(width / mediaWidth.toFloat(), height / mediaHeight.toFloat())
            val used = when (ClipsConfig.fill) {
                1 -> fit
                2 -> fill
                // a narrow stripe is worse than a cut edge
                else -> if (fill / fit < 1.2f) fill else fit
            }
            for (view in arrayOf<View>(cover, video)) {
                view.layoutParams.width = (mediaWidth * used).toInt()
                view.layoutParams.height = (mediaHeight * used).toInt()
            }
        }
        super.onMeasure(widthSpec, heightSpec)
    }

    fun play(on: Boolean) {
        val clip = message ?: return
        if (!on) {
            player?.pause()
            return
        }
        player?.let {
            it.setMute(ClipsConfig.muted)
            it.setLooping(ended == null)
            it.play()
            return
        }
        val document = clip.takeIf { it.isVideo }?.document ?: return
        val new = VideoPlayer()
        player = new
        new.setTextureView(video)
        new.setLooping(ended == null)
        new.setMute(ClipsConfig.muted)
        new.setDelegate(object : VideoPlayer.VideoPlayerDelegate {
            override fun onStateChanged(playWhenReady: Boolean, playbackState: Int) {
                // 4 is the end
                if (playbackState == 4 && playWhenReady) ended?.invoke()
            }

            override fun onError(player: VideoPlayer, e: Exception) = FileLog.e(e)

            override fun onRenderedFirstFrame() {
                cover.animate().alpha(0f).setDuration(120).start()
            }

            override fun onVideoSizeChanged(width: Int, height: Int, unappliedRotationDegrees: Int, pixelWidthHeightRatio: Float) {
                if (width <= 0 || height <= 0 || width == mediaWidth && height == mediaHeight) return
                // the quality changes with the network while the shape stays
                if (mediaWidth > 0 && kotlin.math.abs(width / height.toFloat() - mediaWidth / mediaHeight.toFloat()) < .02f) return
                mediaWidth = width
                mediaHeight = height
                requestLayout()
            }
        })
        try {
            val reference = FileLoader.getInstance(account).getFileReference(clip)
            val all = VideoPlayer.getQualities(account, document, clip.messageOwner.media?.alt_documents, reference, false)
            qualities = all
            if (all.size > 1) new.preparePlayer(all, null) else new.preparePlayer(VideoPlayer.VideoUri.getUri(account, document, reference), "other")
            if (speed != 1f) new.setPlaybackSpeed(speed)
            new.setPlayWhenReady(true)
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }

    fun setSpeed(value: Float) {
        speed = value
        player?.setPlaybackSpeed(value)
    }

    fun release() {
        player?.releasePlayer(true)
        player = null
        qualities = null
        message = null
        cover.animate().cancel()
    }
}

/** A thin line of the video's progress; grows under a finger that seeks. */
@SuppressLint("ViewConstructor")
class SeekLine(context: Context, private val seeking: (Boolean) -> Unit) : View(context) {

    var player: VideoPlayer? = null
        set(value) {
            field = value
            invalidate()
        }
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val text = android.text.TextPaint(android.text.TextPaint.ANTI_ALIAS_FLAG).apply {
        color = -1
        textSize = AndroidUtilities.dp(20f).toFloat()
        typeface = AndroidUtilities.bold()
        textAlign = android.graphics.Paint.Align.CENTER
        setShadowLayer(AndroidUtilities.dp(3f).toFloat(), 0f, 0f, 0x80000000.toInt())
    }
    private var dragging = false
    private var grown = 0f
    private var at = 0f

    override fun onDraw(canvas: android.graphics.Canvas) {
        val video = player ?: return
        val duration = video.duration
        if (duration <= 0) {
            postInvalidateDelayed(200)
            return
        }
        val part = if (dragging) at else (video.currentPosition / duration.toFloat()).coerceIn(0f, 1f)
        val target = if (dragging) 1f else 0f
        if (grown != target) grown = if (target > grown) minOf(1f, grown + .15f) else maxOf(0f, grown - .1f)
        val thick = AndroidUtilities.dp(2f) + AndroidUtilities.dp(5f) * grown
        val y = height - AndroidUtilities.dp(7f) - thick / 2f
        val left = AndroidUtilities.dp(12f).toFloat()
        val right = width - left
        paint.color = 0x4DFFFFFF
        canvas.drawRoundRect(left, y - thick / 2, right, y + thick / 2, thick, thick, paint)
        paint.color = if (dragging) -1 else 0xD9FFFFFF.toInt()
        val x = left + (right - left) * part
        canvas.drawRoundRect(left, y - thick / 2, x, y + thick / 2, thick, thick, paint)
        if (grown > 0) {
            canvas.drawCircle(x, y, AndroidUtilities.dp(8f) * grown, paint)
            text.alpha = (255 * grown).toInt()
            canvas.drawText(
                AndroidUtilities.formatShortDuration((part * duration / 1000).toInt()) + " / " + AndroidUtilities.formatShortDuration((duration / 1000).toInt()),
                width / 2f, y - AndroidUtilities.dp(22f), text,
            )
        }
        if (dragging || grown > 0) invalidate() else if (video.isPlaying) postInvalidateDelayed(if (duration < 60_000) 33 else 100)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val video = player ?: return false
        if (video.duration <= 0) return false
        val side = AndroidUtilities.dp(12f)
        at = ((event.x - side) / (width - side * 2f)).coerceIn(0f, 1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (event.y < height - AndroidUtilities.dp(26f)) return false
                parent.requestDisallowInterceptTouchEvent(true)
                dragging = true
                seeking(true)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (event.actionMasked == MotionEvent.ACTION_UP) video.seekTo((at * video.duration).toLong())
                dragging = false
                seeking(false)
            }
        }
        invalidate()
        return true
    }
}
