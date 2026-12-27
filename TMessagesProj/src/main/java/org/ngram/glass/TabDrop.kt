/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.glass

import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.view.View
import androidx.annotation.RequiresApi
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.telegram.messenger.AndroidUtilities.dpf2
import org.telegram.ui.ActionBar.Theme

/**
 * The mark of the chosen tab: a drop of glass that rises when it is moved, bends the tabs under it, stretches with its
 * speed and lands on the next one. After the segmented control of Glisse (https://github.com/0kzh/glisse, MIT,
 * Copyright (c) 2026 Kelvin Zhang).
 */
class TabDrop(private val host: View, private val resources: Theme.ResourcesProvider?) {

    interface Bar {
        fun widthAt(x: Float): Float
        fun drawTabs(canvas: Canvas)
    }

    private val place = Spring(420f, 32f, 0.1f)
    private val lift = Spring(420f, 24f)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0 }
    private val shape = RectF()
    private val path = Path()
    private var placed = false
    private var lastTime = 0L
    private var lens: Lens? = null

    /** Where it is now, in the host. */
    val x get() = place.value

    fun forget() {
        placed = false
    }

    fun draw(canvas: Canvas, target: Float, held: Boolean, top: Float, bottom: Float, bar: Bar) {
        if (!placed) {
            placed = true
            place.snap(target)
            lift.snap(if (held) 1f else 0f)
        }
        val now = System.nanoTime()
        val seconds = if (place.still && lift.still) 0.008f else (now - lastTime) / 1e9f
        lastTime = now
        // under the finger it hurries, on its own it glides
        if (held) place.tune(1400f, 62f) else place.tune(420f, 32f)
        place.target = target
        val away = abs(place.value - target)
        lift.target = if (held || away > dpf2(6f)) 1f else 0f
        val moving = place.step(seconds) or lift.step(seconds)

        val up = lift.value.coerceIn(0f, 1.3f)
        val rush = (abs(place.velocity) / dpf2(5200f)).coerceAtMost(0.28f) * IosStyle.force().coerceAtLeast(0.2f) * 1.6f
        val height = (bottom - top + dpf2(12f) * up) / sqrt(1f + rush)
        val width = (bar.widthAt(place.value) + dpf2(16f) * up) * (1f + rush)
        val middle = (top + bottom) / 2f
        shape.set(place.value - width / 2f, middle - height / 2f, place.value + width / 2f, middle + height / 2f)
        val radius = height / 2f

        val glass = up > 0.02f && IosStyle.canRefract && canvas.isHardwareAccelerated
        paint.color = Theme.multAlpha(Theme.getColor(Theme.key_glass_tabSelected, resources), 0.09f * if (glass) (1f - up).coerceIn(0f, 1f) else 1f)
        canvas.drawRoundRect(shape, radius, radius, paint)
        if (glass) {
            val lens = lens ?: Lens().also { lens = it }
            path.rewind()
            path.addRoundRect(shape, radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipOutPath(path)
            shadow.setShadowLayer(dpf2(9f), 0f, dpf2(2f), Theme.multAlpha(0xFF000000.toInt(), 0.16f * up.coerceAtMost(1f)))
            canvas.drawRoundRect(shape, radius, radius, shadow)
            lens.record(host, bar)
            canvas.drawRenderNode(lens.tabs)
            canvas.restore()
            lens.draw(canvas, shape, radius, up.coerceAtMost(1f), resources)
        } else {
            bar.drawTabs(canvas)
        }
        if (moving || held) host.postInvalidateOnAnimation()
    }

    @RequiresApi(33)
    private class Lens {
        val tabs = RenderNode("tabs")
        private val picture = RenderNode("drop picture")
        private val frame = RenderNode("drop")
        private val outline = Outline()
        private val optics = LiquidLens()

        fun record(host: View, bar: Bar) {
            val room = dpf2(16f).roundToInt()
            tabs.setPosition(-room, -room, host.width + room, host.height + room)
            val canvas = tabs.beginRecording()
            canvas.translate(room.toFloat(), room.toFloat())
            bar.drawTabs(canvas)
            tabs.endRecording()
        }

        fun draw(canvas: Canvas, shape: RectF, radius: Float, up: Float, resources: Theme.ResourcesProvider?) {
            val w = shape.width().roundToInt().coerceAtLeast(1)
            val h = shape.height().roundToInt().coerceAtLeast(1)
            picture.setPosition(0, 0, w, h)
            val inside = picture.beginRecording()
            // the drop magnifies what is under it
            val zoom = 1f + 0.12f * up
            inside.scale(zoom, zoom, w / 2f, h / 2f)
            inside.translate(-shape.left, -shape.top)
            inside.drawRenderNode(tabs)
            picture.endRecording()

            val dark = resources?.isDark ?: Theme.isCurrentThemeDark()
            val tint = Theme.multAlpha(-1, (if (dark) 0.10f else 0.42f) * up)
            optics.shape(w / 2f, h / 2f, w.toFloat(), h.toFloat(), radius, tint)
            optics.optics(w.toFloat(), h.toFloat(), 1f, up)
            picture.setRenderEffect(RenderEffect.createRuntimeShaderEffect(optics.shader, "img"))

            frame.setPosition(0, 0, w, h)
            outline.setRoundRect(0, 0, w, h, radius)
            frame.setOutline(outline)
            frame.setClipToOutline(true)
            frame.beginRecording().drawRenderNode(picture)
            frame.endRecording()
            canvas.save()
            canvas.translate(shape.left, shape.top)
            canvas.drawRenderNode(frame)
            canvas.restore()
        }
    }
}
