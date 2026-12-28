/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.watch

import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.view.View
import android.view.ViewGroup
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.LocaleController.getString
import org.telegram.ui.ChatActivity
import org.telegram.ui.LaunchActivity
import org.telegram.utils.pip.PipAction
import org.telegram.utils.pip.PipContent
import org.telegram.utils.pip.PipCoordinator
import org.telegram.utils.pip.PipSession
import org.telegram.utils.pip.PipTextureView
import kotlin.math.abs

/**
 * Where the picture of the room is: in the panel of the chat, on the whole screen, or in Telegram's floating window, which goes on
 * over the other chats and, where the phone allows it, over other apps. To close the window is to leave the room.
 */
internal class RoomWindow(private val room: Room) {
    /** Something on the screen that can hold the picture. */
    interface Place {
        /** It takes the view in; the view has no parent then. */
        fun take(screen: Screen)
        fun seen(): Boolean
    }

    private var place: Place? = null
    private var now: Window? = null

    /** It was made small by a button: it stays so although the chat is open. */
    var small = false
        private set
    val floats get() = now?.session?.isFloating == true

    /** A place has come to the screen. */
    fun dock(to: Place) {
        place = to
        if (!small) back()
    }

    fun gone(from: Place) {
        if (place === from) place = null
    }

    /** The app is left: what cannot be shown elsewhere rests. */
    fun hidden() { if (!floats) room.screen?.hide() }

    fun holds(one: Place) = place === one

    /** The picture returns from the window, or from another place, into the present one. */
    fun back() {
        val to = place ?: return
        val screen = room.screen ?: return
        val window = now
        if (window != null && window.session.isFloating) {
            if (window.session.state != PipSession.STATE_FLOATING) return // the system still shows it; asked again a little later
            window.session.completeExpand { texture ->
                (screen as? FileScreen)?.home()
                texture?.release()
            }
        }
        small = false
        if (window == null || window.screen !== screen) renew(screen)
        settle(to, screen)
    }

    private fun settle(to: Place, screen: Screen) {
        to.take(screen)
        now?.session?.invalidate()
    }

    private fun renew(screen: Screen): Window {
        now?.let { old ->
            now = null
            old.session.release()
        }
        return Window(screen).also { now = it }
    }

    /** [byHand]: the button was pressed, and the chat stays open below. */
    fun float(byHand: Boolean = false) {
        val screen = room.screen ?: return
        val activity = LaunchActivity.instance ?: return
        if (room.over || floats) return
        small = byHand
        val window = now?.takeIf { it.screen === screen && it.session.isAlive } ?: renew(screen)
        val picture = (screen as? FileScreen)?.frame()
        (screen.parent as? ViewGroup)?.removeView(screen)
        window.session.startFloating(activity, picture, true)?.let { (screen as FileScreen).away(it) }
    }

    /** Another film: the window, if there is one, shows it at once. */
    fun changed() {
        if (floats) {
            val was = small
            now?.let { now = null; it.session.release() }
            float(was)
        } else place?.takeIf { it.seen() }?.let(::dock)
    }

    fun invalidate() = now?.session?.invalidate()

    fun tick() {
        now?.wake()
        val to = place
        if (floats && !small && to != null && to.seen()) back()
    }

    fun close() {
        now?.let { now = null; it.session.release() }
        place = null
    }

    private inner class Window(val screen: Screen) : PipContent {
        private var slept = false
        private val texture get() = screen is FileScreen && screen.video
        val session: PipSession = PipCoordinator.getInstance().register(this)

        fun wake() {
            if (slept && !ApplicationLoader.mainInterfacePaused) {
                slept = false
                screen.show()
            }
        }

        override fun getContentWidth() = (1000 * screen.shape).toInt().coerceAtLeast(1)
        override fun getContentHeight() = 1000
        override fun getFloatingView(): View? = if (texture) null else screen
        override fun isOverlayAllowed() = screen !is TubeScreen || MessagesController.getInstance(room.account).config.youtubePipType.get() != "inapp"
        override fun isSecure() = room.media?.messageOwner?.noforwards == true || MessagesController.getInstance(room.account).isPeerNoForwards(room.dialog)
        override fun hasPlaybackControls() = screen is FileScreen && room.leads

        // a song goes on unseen; YouTube is seen while it plays
        override fun pausesWhenAppHidden() = screen is TubeScreen
        override fun isPlaying() = room.beat?.plays == true && !isCompleted
        override fun isCompleted() = screen.duration.let { it > 0 && screen.position >= it - 300 }
        override fun play() { if (!isPlaying) room.toggle() }
        override fun pause() {
            if (screen is TubeScreen) {
                slept = true
                screen.hide()
            } else if (isPlaying) room.toggle()
        }

        override fun getDuration() = screen.duration
        override fun getCurrentPosition() = screen.position
        override fun getBufferedProgress() = 0f
        override fun seekTo(positionMs: Long) {
            // the window asks a paused player to draw its frame again: that is not a word for the others
            if (abs(positionMs - screen.position) < 100) screen.seek(positionMs) else room.seek(positionMs)
        }

        override fun getSystemActions(out: MutableList<PipAction>, maxActions: Int) {
            if (room.leads) out.add(PipAction(1, if (isPlaying) R.drawable.ic_pauseinline else R.drawable.ic_playinline, getString(if (isPlaying) R.string.AccActionPause else R.string.AccActionPlay), true))
        }

        override fun onSystemAction(actionId: Int) = room.toggle()
        override fun needsPipOutsideApp() = texture && isPlaying
        override fun isPrimaryVisible() = !floats && place?.seen() == true && screen.isShown
        override fun getPrimaryVideoRect(outScreenRect: Rect) {
            val view = (screen as? FileScreen)?.picture
            if (view == null || !view.isAttachedToWindow) return outScreenRect.setEmpty()
            val at = IntArray(2).also(view::getLocationOnScreen)
            outScreenRect.set(at[0], at[1], at[0] + view.width, at[1] + view.height)
        }

        override fun releasePrimary(target: PipTextureView) { (screen as? FileScreen)?.away(target) }
        override fun restorePrimary(surfaceTexture: SurfaceTexture) {
            (screen as? FileScreen)?.home()
            surfaceTexture.release()
        }

        override fun restorePrimary(surfaceTexture: SurfaceTexture, lastFrame: Bitmap?) = restorePrimary(surfaceTexture)

        override fun onExpandRequested() {
            if (place?.seen() == true) return back()
            small = false
            LaunchActivity.getSafeLastFragment()?.presentFragment(ChatActivity.of(room.dialog))
        }

        override fun onDismissed() {
            if (now !== this) return
            now = null
            if (!room.over) room.leave()
        }
    }
}
