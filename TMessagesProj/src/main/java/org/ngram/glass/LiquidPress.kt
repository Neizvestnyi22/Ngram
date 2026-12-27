/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.glass

import android.graphics.Matrix
import android.os.Build
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import org.telegram.messenger.AndroidUtilities.dpf2

/**
 * A piece of glass under a finger: it swells when touched, stretches after the finger and swings back when let go.
 * The numbers are those of Glisse (https://github.com/0kzh/glisse, MIT, Copyright (c) 2026 Kelvin Zhang).
 */
class LiquidPress(private val changed: Runnable) : Choreographer.FrameCallback {

    private val swell = Spring(PRESS_STIFFNESS, PRESS_DAMPING)
    private val pullX = Spring(RELEASE_STIFFNESS, RELEASE_DAMPING, 0.1f)
    private val pullY = Spring(RELEASE_STIFFNESS, RELEASE_DAMPING, 0.1f)
    private var width = 1f
    private var height = 1f
    private var startX = 0f
    private var startY = 0f
    private var lastFrame = 0L
    private var running = false

    var held = false
        private set

    var scaleX = 1f
        private set
    var scaleY = 1f
        private set
    var shiftX = 0f
        private set
    var shiftY = 0f
        private set

    val still get() = !running && !held && swell.still && pullX.still && pullY.still

    fun down(x: Float, y: Float, width: Float, height: Float) {
        if (!IosStyle.moves() || width <= 0f || height <= 0f) return
        this.width = width
        this.height = height
        startX = x
        startY = y
        pullX.snap(0f)
        pullY.snap(0f)
        held = true
        swell.tune(PRESS_STIFFNESS, PRESS_DAMPING)
        swell.target = 1f
        run()
    }

    fun move(x: Float, y: Float) {
        if (!held) return
        pullX.snap(x - startX)
        pullY.snap(y - startY)
        run()
    }

    fun up() {
        if (!held) return
        held = false
        swell.tune(RELEASE_STIFFNESS, RELEASE_DAMPING)
        swell.target = 0f
        pullX.target = 0f
        pullY.target = 0f
        run()
    }

    fun touch(event: MotionEvent, width: Float, height: Float) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> down(event.x, event.y, width, height)
            MotionEvent.ACTION_MOVE -> move(event.x, event.y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> up()
        }
    }

    /** The shape it has now, around a point. */
    fun matrix(into: Matrix, centerX: Float, centerY: Float) {
        into.setScale(scaleX, scaleY, centerX, centerY)
        into.postTranslate(shiftX, shiftY)
    }

    private fun run() {
        if (running) return
        running = true
        lastFrame = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun doFrame(time: Long) {
        val seconds = if (lastFrame == 0L) 0.008f else (time - lastFrame) / 1e9f
        lastFrame = time
        val a = swell.step(seconds)
        val b = pullX.step(seconds)
        val c = pullY.step(seconds)
        shape()
        running = a || b || c
        if (running) Choreographer.getInstance().postFrameCallback(this)
        changed.run()
    }

    private fun shape() {
        val force = IosStyle.force()
        val base = 1f + dpf2(15f) * force * swell.value / max(width, height)
        val aspect = width / height
        val dx = pullX.value / aspect
        val dy = pullY.value
        val length = hypot(dx, dy)
        if (length < 0.01f) {
            scaleX = base
            scaleY = base
            shiftX = 0f
            shiftY = 0f
            return
        }
        // the further it is pulled, the less it gives
        val rubber = 1f - 1f / (1f + length / height / (5f * aspect).coerceIn(0.5f, 5f))
        val nx = dx / length
        val ny = dy / length
        val stretch = 1f + dpf2(10f) * force / height * rubber * abs(abs(nx) - abs(ny))
        val along = abs(nx) > abs(ny)
        scaleX = base * if (along) stretch else 1f / stretch
        scaleY = base * if (along) 1f / stretch else stretch
        shiftX = nx * dpf2(13f) * force * rubber
        shiftY = ny * dpf2(13f) * force * rubber
    }

    companion object {
        private const val PRESS_STIFFNESS = 515f
        private const val PRESS_DAMPING = 27.3f
        private const val RELEASE_STIFFNESS = 250f
        private const val RELEASE_DAMPING = 11.8f

        /** For a whole view: over whatever else moves it, so nothing has to know about it. */
        @JvmStatic
        fun of(view: View): LiquidPress? {
            if (Build.VERSION.SDK_INT < 29 || !IosStyle.moves()) return null
            val matrix = Matrix()
            var press: LiquidPress? = null
            press = LiquidPress {
                press?.let {
                    it.matrix(matrix, view.width / 2f, view.height / 2f)
                    view.setAnimationMatrix(if (it.still) null else matrix)
                }
            }
            return press
        }
    }
}
