/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.glass

import android.animation.StateListAnimator
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.Components.ChatActivityEnterView
import org.telegram.ui.Components.FragmentFloatingButton
import org.telegram.ui.Components.chat.buttons.ChatActivityBlurredRoundButton
import org.telegram.ui.Components.chat.layouts.ChatActivityChannelButtonsLayout
import org.telegram.ui.MainTabsLayout
import org.telegram.ui.Stories.recorder.ButtonWithCounterView
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.hypot

/**
 * Buttons answer to a finger as the back arrow does: they swell, stretch after it and swing back. A window shows its touches
 * here and the button under the finger is found, so buttons themselves know nothing about it. The shape lies over whatever
 * else moves a button, and touches go their usual way.
 */
object LiquidTouch {

    private class Held(val view: View) {
        val matrix = Matrix()
        val usual: StateListAnimator? = view.stateListAnimator
        val press = LiquidPress(::changed).also { if (view is EditText) it.gain = 0.45f }

        init {
            // the usual shrinking would go against it
            if (usual != null) view.stateListAnimator = null
        }

        private fun changed() {
            press.matrix(matrix, view.width / 2f, view.height / 2f)
            if (!press.still) return view.setAnimationMatrix(matrix)
            view.setAnimationMatrix(null)
            if (usual != null && usual in plain && view.stateListAnimator == null) view.stateListAnimator = usual
            held.remove(view)
        }
    }

    private val plain: MutableSet<StateListAnimator> = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))
    private val held = HashMap<View, Held>()
    private var now: Held? = null
    private var startX = 0f
    private var startY = 0f

    /** An animation that only makes a view smaller under a finger, so the liquid one may stand for it. */
    @JvmStatic
    fun plain(animator: StateListAnimator) {
        plain.add(animator)
    }

    @JvmStatic
    fun forget(animator: StateListAnimator?) {
        if (animator != null) plain.remove(animator)
    }

    /** Every touch of a window, before its views get it. */
    @JvmStatic
    fun touch(root: View?, event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                now?.press?.up()
                now = null
                if (root == null || Build.VERSION.SDK_INT < 29 || !IosStyle.moves()) return
                val view = find(root, event.x, event.y) ?: return
                if (view === root.rootView) return
                startX = event.x
                startY = event.y
                now = held.getOrPut(view) { Held(view) }.also { it.press.down(event.x, event.y, view.width.toFloat(), view.height.toFloat()) }
            }
            MotionEvent.ACTION_MOVE -> now?.let {
                // a list has begun to scroll, or the finger has left the button
                val chosen = it.view is EditText && it.view.hasSelection()
                if (chosen || !it.view.isPressed && hypot(event.x - startX, event.y - startY) > ViewConfiguration.get(it.view.context).scaledTouchSlop) stop() else it.press.move(event.x, event.y)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> stop()
        }
    }

    private fun stop() {
        now?.press?.up()
        now = null
    }

    fun busy() = held.isNotEmpty()

    private val place = IntArray(2)
    private var middleX = 0f
    private var middleY = 0f

    /** The press of a button that stands on the piece of glass at [bounds] of [host]: the glass goes with it. */
    fun on(host: View, bounds: Rect, field: Boolean = false): LiquidPress? {
        if (held.isEmpty()) return null
        host.getLocationInWindow(place)
        val left = place[0]
        val top = place[1]
        for (one in held.values) {
            if (one.view is EditText != field || one.view.rootView !== host.rootView) continue
            // where a view stands, without the shape it has now
            var x = one.view.width / 2f
            var y = one.view.height / 2f
            var view: View = one.view
            while (true) {
                x += view.left + view.translationX
                y += view.top + view.translationY
                val parent = view.parent as? View ?: break
                x -= parent.scrollX
                y -= parent.scrollY
                view = parent
            }
            if (bounds.contains((x - left).toInt(), (y - top).toInt())) {
                middleX = x - left
                middleY = y - top
                return one.press
            }
        }
        return null
    }

    /** The button at a point; the root when something else takes the touch there, null when nothing does. */
    private fun find(view: View, x: Float, y: Float): View? {
        // these have their own answer to a finger
        if (view is MainTabsLayout || view is FragmentFloatingButton || view is ActionBar && view.isLiquid) return view.rootView
        if (view is ViewGroup) {
            val point = FloatArray(2)
            for (i in view.childCount - 1 downTo 0) {
                val child = view.getChildAt(i) ?: continue
                if (child.visibility != View.VISIBLE || child.alpha < 0.1f) continue
                point[0] = x + view.scrollX - child.left
                point[1] = y + view.scrollY - child.top
                val turned = child.matrix
                if (!turned.isIdentity) {
                    val back = Matrix()
                    if (!turned.invert(back)) continue
                    back.mapPoints(point)
                }
                if (point[0] < 0 || point[1] < 0 || point[0] >= child.width || point[1] >= child.height) continue
                find(child, point[0], point[1])?.let { return it }
                if (child.isClickable) return if (fits(child)) child else view.rootView
            }
        }
        return null
    }

    /** The field of a chat stands on glass, other fields do not. */
    private fun ofChat(view: View): Boolean {
        var parent = view.parent
        while (parent != null) {
            if (parent is ChatActivityEnterView) return parent.isIosField
            parent = parent.parent
        }
        return false
    }

    /** [glass] of [host] in the shape of the button that stands on it, with the light under the finger. */
    @JvmStatic
    fun draw(canvas: Canvas, host: View, glass: Drawable, edge: Float, field: Boolean) {
        val bounds = glass.bounds
        val press = on(host, bounds, field)
        if (press == null || press.still) return glass.draw(canvas)
        // around the middle of the button and not of its glass: otherwise the words and the glass below them part
        val x = middleX
        val y = middleY
        press.matrix(shape, x, y)
        canvas.save()
        canvas.concat(shape)
        glass.draw(canvas)
        val height = bounds.height() - edge * 2
        press.glow(canvas, bounds.left + edge, bounds.top + edge, bounds.right - edge, bounds.bottom - edge, minOf(height / 2f, dp(24f).toFloat()), x - press.width / 2f, y - press.height / 2f)
        canvas.restore()
    }

    private val shape = Matrix()

    private fun fits(view: View): Boolean {
        if (view is EditText) return view.isEnabled && ofChat(view)
        if (!view.isEnabled || view is RecyclerView || view is MainTabsLayout || view is FragmentFloatingButton || view is ActionBar) return false
        val animator = view.stateListAnimator
        if (held.containsKey(view) || animator != null && animator in plain) return view.height <= dp(120f)
        if (animator != null || view.parent is RecyclerView || view.width < dp(16f) || view.height < dp(16f)) return false
        if (view.width <= dp(72f) && view.height <= dp(72f)) return true
        if (view.height <= dp(60f) && (view is ChatActivityBlurredRoundButton || view.parent?.parent is ChatActivityChannelButtonsLayout)) return true
        return view.height <= dp(60f) && (view is ButtonWithCounterView || view is TextView && view.width <= dp(240f))
    }
}
