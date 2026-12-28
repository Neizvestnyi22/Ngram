/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.calls

import android.content.Context
import android.graphics.Point
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import kotlin.math.max
import kotlin.math.roundToInt

/** How sharp and how smooth the shared screen is. Asked before each sharing. */
object ScreenQuality {

    private class Choice(val title: Int, val side: Int, val fps: Int)

    private val choices = listOf(
        Choice(R.string.NgramScreenAuto, 0, 30),
        Choice(R.string.NgramScreenSmooth, 1280, 60),
        Choice(R.string.NgramScreenSharp, 1920, 30),
        Choice(R.string.NgramScreenText, 2560, 15),
    )

    @Volatile
    private var chosen = choices[0]

    @JvmStatic
    fun ask(context: Context, start: Runnable) {
        chosen = choices[0]
        if (!Features.on(Feature.SCREEN_QUALITY)) {
            start.run()
            return
        }
        AlertDialog.Builder(context)
            .setTitle(getString(R.string.FtScreenQuality))
            .setItems(choices.map { getString(it.title) as CharSequence }.toTypedArray()) { _, which ->
                chosen = choices[which]
                start.run()
            }
            .setNegativeButton(getString(R.string.Cancel), null)
            .create()
            .show()
    }

    @JvmStatic
    fun fps() = chosen.fps

    /** null: the size that Telegram picks by itself. */
    @JvmStatic
    fun size(width: Int, height: Int): Point? {
        val side = chosen.side
        if (side == 0 || width <= 0 || height <= 0) return null
        val scale = minOf(1f, side / max(width, height).toFloat())
        fun even(value: Int) = max(16, (value * scale / 16f).roundToInt() * 16)
        return Point(even(width), even(height))
    }
}
