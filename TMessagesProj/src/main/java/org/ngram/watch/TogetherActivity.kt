/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.watch

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.PlayPauseDrawable
import org.telegram.ui.Components.SeekBarView

/** The picture of the room on the whole screen. Back leads to the chat, where it goes on in the panel at the top. */
class TogetherActivity : BaseFragment(), RoomWindow.Place {
    private val room = Room.now
    private lateinit var stage: Stage
    private lateinit var bar: LinearLayout
    private lateinit var seek: SeekBarView
    private lateinit var clock: TextView
    private val mark = PlayPauseDrawable(18)
    private var awake = false
    private var dragging = false
    private val tube get() = room?.screen is TubeScreen
    private val changed: () -> Unit = { refresh() }
    private val hiding = Runnable { bars(false) }
    private val ticking = object : Runnable {
        override fun run() {
            times()
            AndroidUtilities.runOnUIThread(this, 250)
        }
    }

    override fun onFragmentCreate(): Boolean {
        room?.listen(changed) ?: return false
        return super.onFragmentCreate()
    }

    private fun icon(context: Context, picture: Int, about: Int, press: () -> Unit) = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER
        if (picture != 0) setImageResource(picture)
        background = Theme.createSelectorDrawable(0x30ffffff, 1, dp(20f))
        contentDescription = getString(about)
        setOnClickListener { press(); wake() }
    }

    override fun createView(context: Context): View {
        actionBar.setAddToContainer(false)
        val root = FrameLayout(context)
        root.setBackgroundColor(0xff000000.toInt())
        stage = Stage(context, { room }, ::press)
        stage.touched = { bars(bar.alpha < 1f) }
        // nothing lies over the player of YouTube: its buttons have a strip of their own
        root.addView(stage, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat(), Gravity.TOP, 0f, 0f, 0f, if (tube) 56f else 0f))
        bar = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8f), 0, dp(8f), 0)
            if (!tube) background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0, 0x99000000.toInt()))
        }
        bar.addView(icon(context, R.drawable.ic_ab_back, R.string.Back) { finishFragment() }, LayoutHelper.createLinear(44, 44))
        mark.setColor(-1)
        bar.addView(icon(context, 0, R.string.AccActionPlay) { press { room?.toggle() } }.also { it.setImageDrawable(mark); mark.setParent(it) }, LayoutHelper.createLinear(44, 44))
        seek = SeekBarView(context, resourceProvider).apply {
            setReportChanges(false)
            setColors(0x55ffffff, -1)
            setDelegate(object : SeekBarView.SeekBarViewDelegate {
                override fun onSeekBarDrag(stop: Boolean, progress: Float) {
                    val end = room?.length() ?: 0
                    if (stop && end > 0) press { room?.seek((end * progress).toLong()) }
                }

                override fun onSeekBarPressed(pressed: Boolean) { dragging = pressed; wake() }
            })
        }
        bar.addView(seek, LayoutHelper.createLinear(0, 38, 1f))
        clock = TextView(context).apply { setTextColor(-1); setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f) }
        bar.addView(clock, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 8f, 0f, 8f, 0f))
        bar.addView(icon(context, R.drawable.msg_voice_pip, R.string.NgramTogetherSmall) {
            room?.window?.gone(this)
            room?.window?.float(true)
            finishFragment()
        }, LayoutHelper.createLinear(44, 44))
        root.addView(bar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 56, Gravity.BOTTOM))
        fragmentView = root
        return root
    }

    private fun press(what: () -> Unit) {
        if (room?.leads == true) what() else BulletinFactory.of(this).createSimpleBulletin(R.raw.chats_infotip, getString(R.string.NgramTogetherHostOnly)).show()
    }

    private fun bars(on: Boolean) {
        AndroidUtilities.cancelRunOnUIThread(hiding)
        if (tube) return
        bar.animate().alpha(if (on) 1f else 0f).setDuration(180).withStartAction { if (on) bar.visibility = View.VISIBLE }.withEndAction { if (!on) bar.visibility = View.GONE }.start()
        if (on) wake()
    }

    private fun wake() {
        AndroidUtilities.cancelRunOnUIThread(hiding)
        if (!tube && !dragging) AndroidUtilities.runOnUIThread(hiding, 3000)
    }

    private fun refresh() {
        val one = room ?: return
        if (one.over) { if (awake && !isFinishing) finishFragment() } else if (::stage.isInitialized) times()
    }

    private fun times() {
        val one = room ?: return
        one.window.tick()
        val end = one.length()
        mark.setPause(one.plays())
        clock.text = Dock.clock(one.at()) + " / " + Dock.clock(end)
        if (!dragging && end > 0) seek.setProgress(one.at() / end.toFloat())
        stage.times()
    }

    override fun take(screen: Screen) = stage.take(screen)
    override fun seen() = awake

    /** The strips of the system go away for a film and come back for the chat. */
    private fun system(shown: Boolean) {
        val window = parentActivity?.window ?: return
        val hand = WindowCompat.getInsetsController(window, window.decorView)
        hand.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (shown) hand.show(WindowInsetsCompat.Type.systemBars()) else hand.hide(WindowInsetsCompat.Type.systemBars())
    }

    @SuppressLint("SourceLockedOrientationActivity")
    override fun onResume() {
        super.onResume()
        val one = room ?: return
        awake = true
        if (one.over) return finishFragment()
        parentActivity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if ((one.screen?.shape ?: 1f) > 1f) parentActivity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        system(false)
        one.screen?.show()
        one.window.dock(this)
        AndroidUtilities.cancelRunOnUIThread(ticking)
        ticking.run()
        wake()
    }

    override fun onPause() {
        super.onPause()
        awake = false
        AndroidUtilities.cancelRunOnUIThread(ticking)
        AndroidUtilities.cancelRunOnUIThread(hiding)
        parentActivity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        parentActivity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        system(true)
        if (org.telegram.messenger.ApplicationLoader.mainInterfacePaused) room?.window?.hidden()
    }

    override fun onFragmentDestroy() {
        awake = false
        room?.forget(changed)
        room?.window?.gone(this)
        super.onFragmentDestroy()
    }

    override fun isSwipeBackEnabled(event: android.view.MotionEvent?) = false
    override fun isLightStatusBar() = false
    override fun isSupportEdgeToEdge() = true
    override fun getNavigationBarColor() = 0xff000000.toInt()
}
