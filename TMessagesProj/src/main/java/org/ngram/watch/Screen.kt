/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.watch

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BackupImageView
import org.telegram.ui.Components.CombinedDrawable
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.VideoPlayer
import java.util.Locale

/** A player that the room leads. Times are in milliseconds. */
abstract class Screen(context: Context) : FrameLayout(context) {
    abstract val ready: Boolean
    abstract val position: Long
    abstract val duration: Long
    abstract val running: Boolean
    var failed = false
        protected set
    var changed: () -> Unit = {}

    /** Width to height, for whoever makes room for it. */
    open val shape: Float get() = 16 / 9f

    abstract fun play()
    abstract fun pause()
    abstract fun seek(to: Long)

    /** One step towards [want]; called four times a second while it plays. */
    abstract fun follow(want: Long, speed: Float)
    abstract fun release()

    /** From 0 to 1: quieter while a voice message is listened to, silent while one is recorded. */
    abstract fun volume(value: Float)

    /** The page is not seen: false when the player has to stop then. */
    open fun hide(): Boolean = true
    open fun show() {}
}

/** A video or a song from Telegram: it is read while it loads. */
@SuppressLint("ViewConstructor")
class FileScreen(context: Context, account: Int, message: MessageObject) : Screen(context) {
    private val player = VideoPlayer()
    private var state = 0
    private var ratio = 0f
    val video = message.isVideo
    val picture = TextureView(context)
    override val shape get() = if (ratio > 0) ratio else if (video) 16 / 9f else 1.5f
    private var jumped = 0L

    /** How long a jump takes on this phone: it goes that much further, to be there in time. */
    private var cost = 250L

    init {
        player.allowMultipleInstances = true
        if (video) {
            addView(picture, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, android.view.Gravity.CENTER))
            player.setTextureView(picture)
        } else addView(Sleeve(context, account, message), LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        player.setDelegate(object : VideoPlayer.VideoPlayerDelegate {
            override fun onStateChanged(playWhenReady: Boolean, playbackState: Int) {
                state = playbackState
                changed()
            }

            override fun onError(player: VideoPlayer, e: Exception) {
                FileLog.e(e)
                failed = true
                changed()
            }

            override fun onRenderedFirstFrame() {}

            override fun onVideoSizeChanged(width: Int, height: Int, unappliedRotationDegrees: Int, pixelWidthHeightRatio: Float) {
                if (width <= 0 || height <= 0) return
                ratio = width * pixelWidthHeightRatio / height
                requestLayout()
                changed()
            }
        })
        try {
            player.preparePlayer(VideoPlayer.VideoUri.getUri(account, message.document, FileLoader.getInstance(account).getFileReference(message)), "other")
            player.setPlayWhenReady(false)
        } catch (e: Exception) {
            FileLog.e(e)
            failed = true
        }
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        super.onMeasure(widthSpec, heightSpec)
        if (!video || ratio <= 0 || measuredHeight == 0) return
        // a pixel lost in rounding would show as a thin black frame
        var wide = minOf(measuredWidth, (measuredHeight * ratio).toInt())
        if (measuredWidth - wide <= 3) wide = measuredWidth
        var tall = (wide / ratio).toInt()
        if (kotlin.math.abs(measuredHeight - tall) <= 3) tall = measuredHeight
        picture.measure(MeasureSpec.makeMeasureSpec(wide, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(tall, MeasureSpec.EXACTLY))
    }

    override val ready get() = state == 3 || state == 4
    override val position get() = player.currentPosition.coerceAtLeast(0)
    override val duration get() = player.duration.coerceAtLeast(0)
    override val running get() = player.isPlaying
    override fun play() = player.play()
    override fun pause() {
        player.pause()
        player.setPlaybackSpeed(1f)
    }

    override fun seek(to: Long) = player.seekTo(to)

    override fun follow(want: Long, speed: Float) {
        if (!ready) return
        val now = SystemClock.elapsedRealtime()
        val drift = position - want
        if (jumped != 0L) {
            // the first look after a jump shows by how much the guess was wrong
            if (now - jumped < 500) return
            cost = (cost - drift / 2).coerceIn(0, 3000)
            jumped = 0
        }
        when (val step = Pace.step(drift, speed)) {
            is Pace.Speed -> if (kotlin.math.abs(player.playbackSpeed - step.value) > .002f) player.setPlaybackSpeed(step.value)
            Pace.Jump -> {
                jumped = now
                player.setPlaybackSpeed(speed)
                player.seekTo((want + (cost * speed).toLong()).coerceIn(0, maxOf(0, duration)))
            }
        }
    }

    override fun volume(value: Float) = player.setVolume(value)
    override fun release() = player.releasePlayer(true)

    /** What is seen now, to stand in the other place until the first frame comes there. */
    fun frame(): Bitmap? = try { if (video && picture.isAvailable) picture.bitmap else null } catch (e: Throwable) { FileLog.e(e); null }

    /** The picture goes on in the floating window and comes back from it. */
    fun away(target: TextureView) = draw(target)
    fun home() = draw(picture)

    private fun draw(into: TextureView) {
        if (!video) return
        player.setTextureView(null)
        player.setTextureView(into)
        // a paused film draws nothing by itself
        if (!running) player.seekTo(position)
    }
}

/** What stands for a song where a film would have its picture: the cover and the name. */
@SuppressLint("ViewConstructor")
private class Sleeve(context: Context, account: Int, message: MessageObject) : FrameLayout(context) {
    init {
        setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite))
        val thumb = message.document?.let { FileLoader.getClosestPhotoSizeWithSize(it.thumbs, 320) }
        val cover = BackupImageView(context)
        cover.setRoundRadius(dp(12f))
        val note = CombinedDrawable(Theme.createRoundRectDrawable(dp(12f), Theme.getColor(Theme.key_featuredStickers_addButton)), context.getDrawable(R.drawable.files_music)?.mutate()?.apply { setTint(Theme.getColor(Theme.key_featuredStickers_buttonText)) }).apply { setIconSize(dp(28f), dp(28f)) }
        if (thumb == null) cover.setImageDrawable(note) else cover.setImage(ImageLocation.getForDocument(thumb, message.document), "160_160", note, message)
        addView(cover, LayoutHelper.createFrame(64, 64f, Gravity.CENTER, 0f, 0f, 0f, 26f))
        addView(TextView(context).apply {
            text = listOf(message.getMusicTitle(false), message.getMusicAuthor(false)).filter { !it.isNullOrBlank() }.joinToString("\n")
            setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText))
            textSize = 13f
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.CENTER, 12f, 50f, 12f, 0f))
    }
}

/** YouTube in its own player, by the rules of its service: it is seen while it plays, and nothing covers it. */
@SuppressLint("ViewConstructor", "SetJavaScriptEnabled")
class TubeScreen(context: Context, private val id: String) : Screen(context) {
    private val page = WebView(context)
    private var state = -1
    private var time = 0L
    private var timeAt = 0L
    private var long = 0L
    private var rate = 1f
    private var burst = 0L
    private var jumped = 0L

    private inner class Bridge {
        @JavascriptInterface
        fun tell(state: Int, time: Double, long: Double, rate: Double) = AndroidUtilities.runOnUIThread {
            if (!time.isFinite() || !long.isFinite()) return@runOnUIThread
            val fresh = (time * 1000).toLong()
            // the page repeats the old time until it knows a newer one
            if (fresh != this@TubeScreen.time || state != this@TubeScreen.state) {
                this@TubeScreen.time = fresh
                timeAt = SystemClock.elapsedRealtime()
            }
            this@TubeScreen.long = (long * 1000).toLong()
            this@TubeScreen.rate = rate.toFloat()
            if (state != this@TubeScreen.state) {
                this@TubeScreen.state = state
                changed()
            }
        }

        @JavascriptInterface
        fun wrong(code: Int) = AndroidUtilities.runOnUIThread {
            FileLog.e("youtube $code")
            failed = true
            changed()
        }
    }

    init {
        page.settings.javaScriptEnabled = true
        page.settings.domStorageEnabled = true
        page.settings.mediaPlaybackRequiresUserGesture = false
        page.settings.allowFileAccess = false
        page.settings.allowContentAccess = false
        page.setBackgroundColor(0xff000000.toInt())
        page.webViewClient = object : WebViewClient() {
            // links of the player open outside, the page itself stays
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                if (request.hasGesture()) org.telegram.messenger.browser.Browser.openUrl(context, request.url)
                return true
            }
        }
        page.addJavascriptInterface(Bridge(), "ngram")
        addView(page, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        page.loadDataWithBaseURL(ORIGIN, PAGE.replace("%ID%", id), "text/html", "utf-8", null)
    }

    private fun run(code: String) = page.evaluateJavascript("window.p&&p.playVideo&&(function(){$code})()", null)
    private fun number(value: Double) = String.format(Locale.ROOT, "%.3f", value)

    override val ready get() = state in 0..2 || state == 5
    override val running get() = state == 1
    override val position get() = if (running) time + ((SystemClock.elapsedRealtime() - timeAt).coerceIn(0, 1000) * rate).toLong() else time
    override val duration get() = long
    override fun play() { run("p.playVideo()") }
    override fun pause() { run("p.pauseVideo()") }
    override fun seek(to: Long) {
        time = to
        timeAt = SystemClock.elapsedRealtime()
        run("p.seekTo(${number(to / 1000.0)},true)")
    }

    override fun follow(want: Long, speed: Float) {
        if (state != 1) return
        val now = SystemClock.elapsedRealtime()
        if (now < burst || now - jumped < 1500) return
        val drift = position - want
        if (kotlin.math.abs(drift) > 2 * Pace.JUMP) {
            jumped = now
            return seek((want + 400).coerceAtLeast(0))
        }
        val wait = Pace.burst(drift)
        val step = if (wait == 0L) speed else if (drift > 0) speed - .25f else speed + .25f
        burst = now + wait
        if (kotlin.math.abs(rate - step) > .01f) run("p.setPlaybackRate(${number(step.toDouble())})")
    }

    override fun volume(value: Float) { run("p.setVolume(${(value * 100).toInt()})") }
    override fun hide(): Boolean {
        page.onPause()
        return false
    }

    override fun show() = page.onResume()

    override fun release() {
        (page.parent as? ViewGroup)?.removeView(page)
        page.loadUrl("about:blank")
        page.destroy()
    }

    companion object {
        /** The player asks who shows it; the name of the app stands for the address, as its rules say. */
        private const val ORIGIN = "https://org.ngram.messenger"
        private const val PAGE = """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="referrer" content="strict-origin-when-cross-origin">
<style>html,body,#v{margin:0;width:100%;height:100%;background:#000;overflow:hidden;border:0}</style></head><body><div id="v"></div><script>
var p,s=-1;function t(){try{ngram.tell(s,p.getCurrentTime()||0,p.getDuration()||0,p.getPlaybackRate()||1)}catch(e){}}
function onYouTubeIframeAPIReady(){p=new YT.Player('v',{width:'100%',height:'100%',videoId:'%ID%',playerVars:{playsinline:1,rel:0,controls:0,disablekb:1,origin:'https://org.ngram.messenger'},events:{onReady:function(){s=5;t();setInterval(t,100)},onStateChange:function(e){s=e.data;t()},onError:function(e){ngram.wrong(e.data)}}})}
</script><script src="https://www.youtube.com/iframe_api"></script></body></html>"""
        private val ID = Regex("(?:youtu\\.be/|youtube\\.com/(?:watch\\?(?:[^\\s#]*&)?v=|shorts/|live/|embed/))([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])")
        private val PLAIN = Regex("[A-Za-z0-9_-]{11}")

        fun id(text: CharSequence?): String? = text?.let { ID.find(it)?.groupValues?.get(1) }
        fun fits(id: String) = PLAIN.matches(id)
    }
}
