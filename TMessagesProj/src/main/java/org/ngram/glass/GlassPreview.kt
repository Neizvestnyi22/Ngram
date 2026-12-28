/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.glass

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import androidx.annotation.RequiresApi
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.AndroidUtilities.dpf2
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import kotlin.math.abs
import kotlin.math.roundToInt

/** A piece of glass over a bright picture: it is dragged by a finger and shows at once what the sliders do. */
@SuppressLint("ViewConstructor")
class GlassPreview(context: Context) : View(context) {

    private val x = Spring(300f, 22f, 0.1f)
    private val y = Spring(300f, 22f, 0.1f)
    private val press = LiquidPress { invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = AndroidUtilities.bold()
        textSize = dpf2(26f)
        textAlign = Paint.Align.CENTER
        color = 0xFFFFFFFF.toInt()
    }
    private val small = Paint(text).apply { textSize = dpf2(14f) }
    private val shape = RectF()
    private val path = Path()
    private var sky: Shader? = null
    private var lens: Lens? = null
    private var lastTime = 0L
    private var grabX = 0f
    private var grabY = 0f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(190f))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        sky = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), intArrayOf(0xFF3A7BFF.toInt(), 0xFF9B4DFF.toInt(), 0xFFFF4D8D.toInt(), 0xFFFFA63D.toInt()), null, Shader.TileMode.CLAMP)
        x.snap(w / 2f)
        y.snap(h * 0.62f)
    }

    private fun drawPicture(canvas: Canvas) {
        paint.color = 0xFFFFFFFF.toInt() // the picture takes its strength from here
        paint.shader = sky
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        paint.color = 0x55FFFFFF
        val step = dpf2(26f)
        var at = step / 2f
        while (at < width) {
            canvas.drawRect(at, 0f, at + dpf2(1.5f), height.toFloat(), paint)
            at += step
        }
        at = step / 2f
        while (at < height) {
            canvas.drawRect(0f, at, width.toFloat(), at + dpf2(1.5f), paint)
            at += step
        }
        canvas.drawText("Ngram", width / 2f, height * 0.36f, text)
    }

    override fun onDraw(canvas: Canvas) {
        drawPicture(canvas)
        val now = System.nanoTime()
        val seconds = if (x.still && y.still) 0.008f else (now - lastTime) / 1e9f
        lastTime = now
        if (!IosStyle.moves()) {
            x.snap(x.target)
            y.snap(y.target)
        }
        val moving = x.step(seconds) or y.step(seconds)
        val w = dpf2(168f) * press.scaleX
        val h = dpf2(62f) * press.scaleY
        val cx = x.value + press.shiftX
        val cy = y.value + press.shiftY
        shape.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
        val radius = h / 2f
        val dark = Theme.isCurrentThemeDark()
        val tint = if (dark) 0x38202024 else 0x30FFFFFF
        if (IosStyle.refracts() && canvas.isHardwareAccelerated) {
            path.rewind()
            path.addRoundRect(shape, radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipOutPath(path)
            paint.color = 0
            paint.setShadowLayer(dpf2(12f), 0f, dpf2(3f), 0x40000000)
            canvas.drawRoundRect(shape, radius, radius, paint)
            paint.clearShadowLayer()
            canvas.restore()
            (lens ?: Lens().also { lens = it }).draw(canvas, tint)
        } else {
            paint.color = if (dark) 0xB0202024.toInt() else 0xB0FFFFFF.toInt()
            canvas.drawRoundRect(shape, radius, radius, paint)
        }
        canvas.drawText(getString(R.string.NgramIosPreview), cx, cy + small.textSize * 0.35f, small)
        if (moving) postInvalidateOnAnimation()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (abs(event.x - x.value) > dp(100f) || abs(event.y - y.value) > dp(48f)) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                grabX = event.x - x.value
                grabY = event.y - y.value
                x.tune(900f, 48f)
                y.tune(900f, 48f)
                press.down(event.x, event.y, dpf2(168f), dpf2(62f))
            }
            MotionEvent.ACTION_MOVE -> {
                x.target = event.x - grabX
                y.target = event.y - grabY
                // it stretches by how far it lags behind the finger
                press.move(event.x + (x.target - x.value), event.y + (y.target - y.value))
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                x.tune(300f, 22f)
                y.tune(300f, 22f)
                x.target = x.target.coerceIn(dpf2(100f), (width - dpf2(100f)).coerceAtLeast(dpf2(100f)))
                y.target = y.target.coerceIn(dpf2(44f), height - dpf2(44f))
                press.up()
                invalidate()
            }
        }
        return true
    }

    @RequiresApi(33)
    private inner class Lens {
        private val picture = RenderNode("glass preview")
        private val frame = RenderNode("glass preview frame")
        private val outline = Outline()
        private val optics = LiquidLens()

        fun draw(canvas: Canvas, tint: Int) {
            val w = shape.width().roundToInt().coerceAtLeast(1)
            val h = shape.height().roundToInt().coerceAtLeast(1)
            // the rim looks a little outside of the shape, so there has to be a picture there too
            val room = dp(24f)
            picture.setPosition(-room, -room, w + room, h + room)
            val inside = picture.beginRecording()
            inside.translate(room - shape.left, room - shape.top)
            drawPicture(inside)
            picture.endRecording()
            optics.optics(w.toFloat(), h.toFloat(), 1f, 1f)
            optics.shape(room + w / 2f, room + h / 2f, w.toFloat(), h.toFloat(), h / 2f, tint)
            val refraction = RenderEffect.createRuntimeShaderEffect(optics.shader, "img")
            val blur = dpf2(IosStyle.frostRadius())
            picture.setRenderEffect(if (blur < 0.5f) refraction else RenderEffect.createChainEffect(refraction, RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)))
            frame.setPosition(0, 0, w, h)
            outline.setRoundRect(0, 0, w, h, h / 2f)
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
