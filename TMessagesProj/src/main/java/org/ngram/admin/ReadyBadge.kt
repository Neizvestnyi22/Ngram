/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.core.graphics.PathParser
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val RING = "M12 5.6a6.4 6.4 0 1 1 0 12.8a6.4 6.4 0 1 1 0-12.8z"

/**
 * Badges that come with the app: nothing has to be downloaded for them, and the words under them are in the language of
 * whoever looks. The [number] is what is written on the board and never changes; numbers of emoji are far longer.
 */
enum class ReadyBadge(val number: Long, val title: Int, private val top: Long, private val bottom: Long, private val sign: String, private val line: Float = 0f) {
    TEAM(1, R.string.NgramBadgeTeam, 0xFF7A6BFF, 0xFF3D7BFF, "M7.2 17V7h2.7l4.4 5.9V7h2.5v10h-2.7L9.7 11.100V17z"),
    FOUNDER(2, R.string.NgramBadgeFounder, 0xFFFFC83D, 0xFFFF8A1F, "M5.800 15.300L4.800 8.300l4 2.900L12 6.300l3.200 4.900l4-2.900l-1 7z M5.900 16.500h12.200v1.700H5.900z"),
    DEVELOPER(3, R.string.NgramBadgeDeveloper, 0xFF3FC1FF, 0xFF1C7FF0, "M8.600 8.300L5 12l3.600 3.700 M15.400 8.300L19 12l-3.600 3.700 M13.300 6.800l-2.600 10.400", 1.7f),
    TESTER(4, R.string.NgramBadgeTester, 0xFF45D6A8, 0xFF12A57C, "M9.600 5.700h4.800 M10.600 6v4.300L6.900 16.600a1.100 1.100 0 0 0 1 1.700h8.200a1.100 1.100 0 0 0 1-1.700L13.400 10.300V6 M8.700 14.300h6.600", 1.5f),
    HUNTER(5, R.string.NgramBadgeHunter, 0xFFFF7A6B, 0xFFE23D4F, "M12 8.700a3.300 3.300 0 0 1 3.300 3.300v2.500a3.300 3.300 0 0 1-6.600 0V12A3.300 3.300 0 0 1 12 8.700z M10 8.500L8.600 6.300 M14 8.500l1.400-2.200 M8.500 12.900H5.700 M18.300 12.900h-2.800 M8.900 16l-2.300 1.700 M15.100 16l2.300 1.700 M12 9v8.500", 1.4f),
    DESIGNER(6, R.string.NgramBadgeDesigner, 0xFFFF7ED1, 0xFFC03DE0, "M12 5.200c3 3.500 4.900 5.900 4.900 8.400a4.900 4.900 0 0 1-9.800 0C7.100 11.100 9 8.700 12 5.200z"),
    TRANSLATOR(7, R.string.NgramBadgeTranslator, 0xFF5BD0F5, 0xFF2A8FD8, "$RING M5.800 12h12.400 M12 5.700c3.600 3.900 3.600 8.700 0 12.600 M12 5.700c-3.600 3.900-3.600 8.700 0 12.600", 1.4f),
    PLUGINS(8, R.string.NgramBadgePlugins, 0xFF9BDB4D, 0xFF4CA82A, "M10.100 7.400a1.900 1.900 0 1 1 3.800 0h2.900v3.300a1.900 1.900 0 1 1 0 3.800v3.300H7.200v-3.300a1.900 1.900 0 1 0 0-3.800V7.400z"),
    MODERATOR(9, R.string.NgramBadgeModerator, 0xFF6F9BFF, 0xFF3A5BE0, "M12 5.200l5.800 2.200v4.200c0 3.600-2.500 6-5.800 7.300c-3.300-1.300-5.800-3.700-5.800-7.300V7.400z"),
    HELPER(10, R.string.NgramBadgeHelper, 0xFF55D98A, 0xFF1FA95C, "M7 7.300h10a1.700 1.700 0 0 1 1.700 1.700v5a1.700 1.700 0 0 1-1.700 1.700h-4.600l-3.700 2.900v-2.900H7A1.700 1.700 0 0 1 5.300 14V9A1.700 1.700 0 0 1 7 7.300z"),
    SUPPORTER(11, R.string.NgramBadgeSupporter, 0xFFFF6FA0, 0xFFEB2F6B, "M12 18.300C7.200 14.900 5.300 12.600 5.300 10.100A3.300 3.300 0 0 1 11.200 8L12 8.900l.8-.9a3.300 3.300 0 0 1 5.900 2.100c0 2.500-1.900 4.800-6.700 8.200z"),
    FRIEND(12, R.string.NgramBadgeFriend, 0xFFFFD04D, 0xFFF5A31B, "$RING M9.700 10v.7 M14.300 10v.7 M9.200 13.800c1.500 1.800 4.100 1.800 5.600 0", 1.6f),
    VIP(13, R.string.NgramBadgeVip, 0xFF74E3F2, 0xFF23A9D6, "M8.500 6.700h7L18.900 10.500L12 18.300L5.100 10.500z"),
    LEGEND(14, R.string.NgramBadgeLegend, 0xFFFFA63D, 0xFFF0602A, "M12 5l2.100 4.500l4.900.6l-3.600 3.400l.9 4.900L12 16l-4.300 2.400l.9-4.900L5 10.100l4.900-.6z"),
    BLOGGER(15, R.string.NgramBadgeBlogger, 0xFFFF6B6B, 0xFFE0304E, "M9 7.200a.6.600 0 0 1 .9-.5l7.700 4.800a.6.600 0 0 1 0 1l-7.700 4.800a.6.600 0 0 1-.9-.5z"),
    VETERAN(16, R.string.NgramBadgeVeteran, 0xFFB59A7A, 0xFF85674A, "$RING M12 8.700V12l2.500 1.700", 1.7f),
    ACTIVE(17, R.string.NgramBadgeActive, 0xFFFF9A3D, 0xFFF04A23, "M12.500 5c.4 2.700 4.200 4.400 4.200 8.200a4.700 4.700 0 0 1-9.400.2c0-1.800.9-3 1.900-4c.2 1 .7 1.600 1.300 1.900C10.300 9.200 10.900 6.700 12.500 5z"),
    MUSICIAN(18, R.string.NgramBadgeMusician, 0xFFA77BFF, 0xFF6A3DE8, "M10.200 7.300l6.800-1.600v8.500a2.200 1.900 0 1 1-1.600-1.800V9.100l-3.600.8v6a2.200 1.900 0 1 1-1.600-1.800z");

    val words: String get() = getString(title)

    fun drawable(): Drawable = Seal(this)

    /** A seal with waves on its rim and a white sign; all in a field of 24 by 24. */
    class Seal internal constructor(val badge: ReadyBadge) : Drawable() {
        private val back = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 1f, 0f, 23f, badge.top.toInt(), badge.bottom.toInt(), Shader.TileMode.CLAMP)
        }
        private val front = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = -1
            if (badge.line > 0) {
                style = Paint.Style.STROKE
                strokeWidth = badge.line
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
        }
        private val sign: Path = PathParser.createPathFromPathData(badge.sign)

        override fun draw(canvas: Canvas) {
            val size = minOf(bounds.width(), bounds.height())
            if (size <= 0) return
            canvas.save()
            canvas.translate(bounds.exactCenterX() - size / 2f, bounds.exactCenterY() - size / 2f)
            canvas.scale(size / 24f, size / 24f)
            canvas.drawPath(RIM, back)
            canvas.drawPath(sign, front)
            canvas.restore()
        }

        // a row of a list asks for its size
        override fun getIntrinsicWidth() = AndroidUtilities.dp(24f)

        override fun getIntrinsicHeight() = AndroidUtilities.dp(24f)

        override fun setAlpha(alpha: Int) {
            back.alpha = alpha
            front.alpha = alpha
        }

        // the colours say which badge it is, so they do not follow the theme
        override fun setColorFilter(filter: ColorFilter?) {}

        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    companion object {
        private val RIM = Path().apply {
            val steps = 180
            for (i in 0..steps) {
                val angle = 2 * PI * i / steps
                val radius = 10.6 + .55 * cos(angle * 10)
                val x = (12 + radius * sin(angle)).toFloat()
                val y = (12 - radius * cos(angle)).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }

        @JvmStatic
        fun of(number: Long): ReadyBadge? = if (number in 1..entries.size) entries.firstOrNull { it.number == number } else null
    }
}
