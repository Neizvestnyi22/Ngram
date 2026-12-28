/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import androidx.annotation.RequiresApi
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LiteMode
import org.telegram.messenger.SharedConfig
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory
import org.telegram.ui.Components.blur3.DownscaleScrollableNoiseSuppressor
import org.telegram.ui.Components.chat.WallpaperBitmapProvider
import org.telegram.utils.glass.GlassEngine
import org.telegram.utils.glass.source.GlassSourceBitmap
import org.telegram.utils.glass.source.GlassSourceRenderNode
import org.telegram.utils.glass.source.GlassSourceWrapped

/** The glass of a chat for a screen that looks like one: its wallpaper and what is scrolled over it are seen through the panels. */
internal class ChatGlass(private val engine: GlassEngine) {
    private val wallpaper = GlassSourceWrapped()
    private val maker = WallpaperBitmapProvider()
    private val still: DownscaleScrollableNoiseSuppressor?

    /** Only the wallpaper: what is scrolled goes away under it. */
    val ground = BlurredBackgroundDrawableViewFactory(wallpaper).also { it.setGlassEngine(engine) }
    val panels: BlurredBackgroundDrawableViewFactory

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SharedConfig.chatBlurEnabled()) {
            val noise = DownscaleScrollableNoiseSuppressor()
            still = noise
            engine.addNoiseSuppressor(noise)
            val liquid = LiteMode.isEnabled(LiteMode.FLAG_LIQUID_GLASS)
            panels = BlurredBackgroundDrawableViewFactory(node(noise, if (liquid) DownscaleScrollableNoiseSuppressor.DRAW_GLASS else DownscaleScrollableNoiseSuppressor.DRAW_FROSTED_GLASS))
            panels.setOutset(dp(if (liquid) 8f else 48f))
            if (liquid) panels.setLiquidGlassEffectAllowed(true)
        } else {
            still = null
            panels = BlurredBackgroundDrawableViewFactory(wallpaper)
        }
        panels.setGlassEngine(engine)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun node(noise: DownscaleScrollableNoiseSuppressor, kind: Int) = GlassSourceRenderNode(wallpaper).apply {
        setScrollableNoiseSuppressor(noise, kind)
        setUnderSource(wallpaper)
    }

    fun paper(drawable: Drawable?, width: Int, height: Int) {
        wallpaper.source = maker.updateSourceFromBackgroundViewDrawable(drawable)
        size(width, height)
    }

    fun size(width: Int, height: Int) {
        if (width > 0 && height > 0) (wallpaper.source as? GlassSourceBitmap)?.setParentSize(width, height, 0)
    }

    /** The engine calls it when the panels or what is under them have moved. */
    fun renew(flags: Int, root: ViewGroup, list: ViewGroup) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || still == null) return
        val top = place(list, root)
        if (flags and GlassEngine.FLAG_INVALIDATED_POSITIONS != 0) {
            val panels = engine.allVisibleDrawablesWithDisplayListPositionsMerged
            panels.clip(0f, top, root.width.toFloat(), top + list.height)
            still.setupRenderNodes(panels)
        }
        still.invalidateResultRenderNodes({ canvas, position -> draw(canvas, position, list, top) }, root.width, root.height)
    }

    private fun place(list: View, root: View): Float {
        var top = 0f
        var one: View? = list
        while (one != null && one !== root) {
            top += one.y
            one = one.parent as? View
        }
        return top
    }

    private fun draw(canvas: Canvas, position: RectF, list: ViewGroup, top: Float) {
        canvas.save()
        canvas.clipRect(position)
        canvas.translate(0f, top)
        for (i in 0 until list.childCount) {
            val one = list.getChildAt(i)
            if (one.y + top > position.bottom || one.y + one.height + top < position.top) continue
            canvas.save()
            canvas.translate(one.x, one.y)
            one.draw(canvas)
            canvas.restore()
        }
        canvas.restore()
    }
}
