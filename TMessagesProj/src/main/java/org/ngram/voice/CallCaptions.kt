/*
 * This is the source code of Ngram for Android, a fork of exteraGram.
 * It is licensed under GNU GPL v. 3 or later, see LICENSE.
 */
package org.ngram.voice

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.graphics.ColorUtils
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.voip.VoIPService
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.ScaleStateListAnimator
import org.telegram.ui.Components.voip.LiveCaptionsView
import org.telegram.ui.DarkBlueThemeResourcesProvider
import org.telegram.ui.Dictation.LiveCaptions
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer

/**
 * What the other side of a private call says, as text and in another language: a button in the corner of the call and the
 * lines above its buttons. The speech is recognized and translated on the phone and is kept nowhere.
 */
class CallCaptions(private val context: Context, private val account: Int, private val user: Long, private val screen: FrameLayout, private val back: View, private val buttons: View) :
    LiveCaptions.Listener, ViewTreeObserver.OnPreDrawListener {

    private val view = LiveCaptionsView(context)
    private val button = ImageView(context)
    private val words = LiveWords({ note(R.string.NgramCallsLoading, false) }) { _, id, text, ended ->
        note(0, true)
        view.setCaption(account, user, id, text, ended)
    }
    private val captions = LiveCaptions(this, CallEar)
    private var talking = false
    private var visible = true

    init {
        view.setPadding(dp(12f), 0, dp(12f), 0)
        screen.addView(view, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 220f, Gravity.BOTTOM, 0f, 0f, 0f, 0f))
        button.setImageResource(R.drawable.msg_translate)
        button.scaleType = ImageView.ScaleType.CENTER
        button.contentDescription = getString(R.string.NgramCaptions)
        button.visibility = View.INVISIBLE
        button.setOnClickListener { choose() }
        ScaleStateListAnimator.apply(button)
        screen.addView(button, LayoutHelper.createFrame(44, 44f, Gravity.TOP or Gravity.LEFT, 6f, 0f, 0f, 0f))
        screen.viewTreeObserver.addOnPreDrawListener(this)
        look()
    }

    private val on get() = LiveCaptions.isEnabled()

    /** [established]: both sides hear each other. */
    fun update(established: Boolean) {
        talking = established && CaptionPicker.inCalls()
        val run = talking && on && visible
        if (run && !captions.isRunning) {
            captions.start(context, account, user, true)
        } else if (!run && captions.isRunning) {
            stop()
        }
        look()
        screen.invalidate()
    }

    /** With the screen off nobody reads. */
    fun visible(now: Boolean) {
        visible = now
        update(talking)
    }

    fun destroy() {
        talking = false
        stop()
        screen.viewTreeObserver.removeOnPreDrawListener(this)
    }

    private fun stop() {
        captions.stop()
        words.clear()
        view.clear()
    }

    private fun look() {
        button.background = Theme.createSimpleSelectorCircleDrawable(dp(44f), if (on) 0x33FFFFFF else 0, ColorUtils.setAlphaComponent(-1, 76))
    }

    private fun choose() {
        CaptionPicker.calls(context, DarkBlueThemeResourcesProvider()) {
            words.clear()
            update(talking)
        }.show()
    }

    /** The button and the lines follow the controls of the call, which hide in a video call. */
    override fun onPreDraw(): Boolean {
        val shown = if (buttons.visibility == View.VISIBLE) buttons.alpha else 0f
        val alpha = if (talking) shown else 0f
        if (button.alpha != alpha) button.alpha = alpha
        val state = if (alpha > .05f) View.VISIBLE else View.INVISIBLE
        if (button.visibility != state) button.visibility = state
        val x = if (back.visibility == View.VISIBLE) dp(52f).toFloat() else 0f
        if (button.translationX != x) button.translationX = x
        val y = (back.layoutParams as FrameLayout.LayoutParams).topMargin + dp(6f).toFloat()
        if (button.translationY != y) button.translationY = y
        val up = -((buttons.layoutParams as FrameLayout.LayoutParams).bottomMargin + dp(24f) + maxOf(buttons.height - dp(12f), dp(72f)) * shown)
        if (view.translationY != up) view.translationY = up
        return true
    }

    override fun onCaption(ssrc: Int, id: Long, text: String, ended: Boolean) = words.heard(user, id, text, ended)

    override fun onState(state: Int) = when (state) {
        LiveCaptions.STATE_LOADING -> note(R.string.NgramCallsLoading, false)
        LiveCaptions.STATE_READY -> note(R.string.NgramCallsReady, true)
        else -> note(R.string.NgramCallsNoModel, true)
    }

    private var noted = 0

    /** A line about the captions themselves; 0 takes the one that is shown away soon. */
    private fun note(text: Int, ended: Boolean) {
        if (text == 0 && noted == 0) return
        view.setCaption(account, user, NOTE, getString(if (text == 0) noted else text), ended)
        noted = if (ended) 0 else text
    }

    override fun isSelfMuted() = VoIPService.getSharedInstance()?.isMicMute ?: true

    private companion object {
        /** The line about the captions themselves. */
        const val NOTE = -1L
    }
}

/** What a private call plays, for the recognition: 16 kHz, one channel. */
object CallEar : LiveCaptions.Source, JavaAudioDeviceModule.PlayedSamplesCallback {

    /** A reader that stalls keeps only the latest eight seconds. */
    private const val MOST = LiveCaptions.SAMPLE_RATE * 8
    private val samples = ShortArray(MOST)
    private var size = 0
    private var phase = 0.0
    private var sum = 0L
    private var count = 0

    override fun capture(on: Boolean) {
        synchronized(this) {
            size = 0
            phase = 0.0
            sum = 0
            count = 0
        }
        JavaAudioDeviceModule.setPlayedSamplesCallback(if (on) this else null)
    }

    /** Called by the thread that plays, every ten milliseconds. */
    override fun onPlayed(data: ByteBuffer, bytes: Int, rate: Int, channels: Int) {
        if (rate < LiveCaptions.SAMPLE_RATE || channels <= 0) return
        val from = data.duplicate().order(ByteOrder.nativeOrder()).apply { limit(position() + bytes) }.asShortBuffer()
        synchronized(this) { shrink(from, LiveCaptions.SAMPLE_RATE / rate.toDouble(), channels) }
    }

    /** Every sample of the answer is the mean of the ones it covers, with all channels together. */
    private fun shrink(from: ShortBuffer, step: Double, channels: Int) {
        while (from.remaining() >= channels) {
            repeat(channels) { sum += from.get() }
            count += channels
            phase += step
            if (phase < 1) continue
            phase -= 1
            if (size == MOST) {
                System.arraycopy(samples, MOST / 2, samples, 0, MOST / 2)
                size = MOST / 2
            }
            samples[size++] = (sum / count).toInt().toShort()
            sum = 0
            count = 0
        }
    }

    /** In the form of the group calls: who speaks, how many samples, the samples. */
    override fun read(): ByteArray? = synchronized(this) {
        if (size == 0) return null
        val out = ByteBuffer.allocate(8 + size * 2).order(ByteOrder.LITTLE_ENDIAN).putInt(OTHER).putInt(size)
        for (i in 0 until size) out.putShort(samples[i])
        size = 0
        out.array()
    }

    /** Not the number of the own microphone. */
    private const val OTHER = 1
}
