/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.glass

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import com.exteragram.messenger.getAvatarCorners
import com.exteragram.messenger.utils.ui.AccountsUiHelper
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ImageReceiver
import org.telegram.messenger.MessagesStorage
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AvatarDrawable
import org.telegram.ui.Components.CubicBezierInterpolator
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.glass.GlassTabView
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * Dragging the own photo in the bottom bar up or down turns it like a wheel with the photos of all accounts;
 * the one it stops at is opened.
 */
class AccountSwipe(private val tab: GlassTabView, private val current: Int) {

    private var ready = false
    private var held = false
    private var startX = 0f
    private var startY = 0f
    private var place = 0f
    private var speed: VelocityTracker? = null
    private var wheel: Wheel? = null
    private var moving: ValueAnimator? = null

    /** Whether the finger turns the wheel, so that nobody else gets this touch. [taken] runs once, when that begins. */
    fun touch(event: MotionEvent, under: View?, taken: Runnable): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (moving != null) return true
                held = false
                ready = under === tab && Features.on(Feature.ACCOUNT_SWIPE) && accounts().size > 1
                startX = event.x
                startY = event.y
            }
            MotionEvent.ACTION_MOVE -> {
                if (moving != null) return true
                if (ready && !held) {
                    val x = abs(event.x - startX)
                    val y = abs(event.y - startY)
                    val slop = ViewConfiguration.get(tab.context).scaledTouchSlop
                    if (event.eventTime - event.downTime >= ViewConfiguration.getLongPressTimeout() || x > slop && x > y) {
                        ready = false
                    } else if (y > slop && y > x * 1.3f) {
                        held = true
                        startY = event.y
                        tab.cancelLongPress()
                        tab.isPressed = false
                        tab.parent?.requestDisallowInterceptTouchEvent(true)
                        taken.run()
                        speed = VelocityTracker.obtain()
                        begin()
                    }
                }
                if (held) {
                    speed?.addMovement(event)
                    turn((startY - event.y) / dp(STEP))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                ready = false
                if (moving != null) return true
                if (!held) return false
                held = false
                var target = place.roundToInt()
                speed?.let {
                    it.addMovement(event)
                    it.computeCurrentVelocity(1000)
                    if (target == 0 && abs(it.yVelocity) > dp(FLING)) target = -sign(it.yVelocity).toInt()
                    it.recycle()
                }
                speed = null
                settle(if (event.actionMasked == MotionEvent.ACTION_CANCEL) 0 else target)
                return true
            }
        }
        return held
    }

    private fun begin() {
        val all = accounts()
        val from = max(0, all.indexOf(current))
        val view = Wheel(tab, List(all.size) { all[(from + it) % all.size] })
        tab.addView(view, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        tab.backupImageView.alpha = 0f
        wheel = view
        place = 0f
        view.place = 0f
    }

    private fun turn(to: Float) {
        val view = wheel ?: return
        if (to.roundToInt() != place.roundToInt()) {
            tab.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            tab.setText(view.name(to.roundToInt()))
        }
        place = to
        view.place = to
        view.invalidate()
    }

    private fun settle(target: Int) {
        val view = wheel ?: return
        moving = ValueAnimator.ofFloat(place, target.toFloat()).apply {
            duration = 200
            interpolator = CubicBezierInterpolator.EASE_OUT_QUINT
            addUpdateListener { turn(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    moving = null
                    val account = view.account(target)
                    if (account == current) putBack() else AccountsUiHelper.switchTo(account)
                }
            })
            start()
        }
    }

    private fun putBack() {
        wheel?.let(tab::removeView)
        wheel = null
        tab.backupImageView.alpha = 1f
        tab.updateCaption()
    }

    @SuppressLint("ViewConstructor")
    private class Wheel(private val tab: GlassTabView, private val accounts: List<Int>) : View(tab.context) {
        var place = 0f
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Theme.getColor(Theme.key_chats_unreadCounter) }
        private val unread = accounts.mapIndexed { i, it -> i > 0 && MessagesStorage.getInstance(it).mainUnreadCount > 0 }
        private val photos = accounts.map { account ->
            val user = UserConfig.getInstance(account).currentUser
            ImageReceiver(this).apply {
                currentAccount = account
                setRoundRadius(getAvatarCorners(SIZE.toFloat()))
                setForUserOrChat(user, AvatarDrawable(user))
            }
        }

        private fun at(index: Int) = Math.floorMod(index, accounts.size)
        fun account(index: Int) = accounts[at(index)]
        fun name(index: Int): String = UserConfig.getInstance(account(index)).currentUser?.first_name.orEmpty().take(12)

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            photos.forEach { it.onAttachedToWindow() }
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            photos.forEach { it.onDetachedFromWindow() }
        }

        override fun onDraw(canvas: Canvas) {
            val photo = tab.backupImageView
            val x = photo.x + photo.width / 2f - left
            val y = photo.y + photo.height / 2f - top
            canvas.save()
            canvas.clipRect(0, 0, width, height)
            val first = floor(place).toInt() - 1
            for (i in first..first + 3) {
                val far = abs(i - place)
                val alpha = 1f - far * .8f
                if (alpha <= 0f) continue
                val half = dp(SIZE.toFloat()) / 2f * (1f - far * .3f)
                val center = y + (i - place) * dp(SPACE)
                photos[at(i)].let {
                    it.alpha = alpha
                    it.setImageCoords(x - half, center - half, half * 2, half * 2)
                    it.draw(canvas)
                }
                if (unread[at(i)]) {
                    dot.alpha = (alpha * 255).toInt()
                    canvas.drawCircle(x + half * .8f, center - half * .8f, dp(3.5f).toFloat(), dot)
                }
            }
            canvas.restore()
        }
    }

    companion object {
        private const val STEP = 36f
        private const val SPACE = 27f
        private const val FLING = 500f
        private const val SIZE = 22

        /** The accounts of the wheel; the debug screens put their own here. */
        @JvmField
        var accounts: () -> List<Int> = { AccountsUiHelper.activated() }
    }
}
