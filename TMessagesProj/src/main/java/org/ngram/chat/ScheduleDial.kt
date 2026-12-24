/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.chat

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.tgnet.ConnectionsManager
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AnimatedFloat
import org.telegram.ui.Components.CubicBezierInterpolator
import org.telegram.ui.MessageSendPreview
import java.util.Calendar
import java.util.Date
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Send times around the held Send button. Sliding left off the button opens the dial over the send options, sliding
 * along it picks a stop, lifting the finger schedules the message, coming back to the button returns the menu.
 */
class ScheduleDial(
    context: Context,
    account: Int,
    private val resourcesProvider: Theme.ResourcesProvider?,
    private val menu: View?,
    private val host: Host
) : View(context) {

    interface Host {
        fun schedule(date: Int, text: CharSequence)
        fun pickDate()
    }

    /** A stop without a date asks for one. */
    private class Stop(val label: String, val date: Int, val hint: String)

    private val stops = stops(ConnectionsManager.getInstance(account).currentTime)
    private val shown = AnimatedFloat(this, 0, 240, CubicBezierInterpolator.EASE_OUT_QUINT)
    private val knob = AnimatedFloat(this, 0, 180, CubicBezierInterpolator.EASE_OUT_QUINT)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = AndroidUtilities.bold()
    }
    private val oval = RectF()
    private val location = IntArray(2)

    private var opened = false
    private var selected = -1
    private var centerX = 0f
    private var centerY = 0f

    /** Touches of the Send button. True: the finger is on the dial, the menu must not see the touch. */
    fun onSendTouch(send: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                send.getLocationOnScreen(location)
                // the button is wider than its circle, which sits at the right edge
                val sendX = location[0] + send.width - send.height / 2f
                val sendY = location[1] + send.height / 2f
                val left = sendX - event.rawX
                val up = sendY - event.rawY
                val distance = hypot(left, up)
                if (!opened) {
                    // up and down belong to the menu, so the dial opens to the side only
                    if (left < dp(44f) || abs(up) > left * .6f) return false
                    getLocationOnScreen(location)
                    centerX = sendX - location[0]
                    centerY = sendY - location[1]
                    opened = true
                    selected = -1
                    invalidate()
                } else if (distance < dp(34f) || up < -dp(64f)) {
                    close()
                    return false
                }
                select(Math.toDegrees(atan2(up, left).toDouble()).toFloat())
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!opened) return false
                val stop = stops.getOrNull(selected)
                close()
                if (stop != null) {
                    if (stop.date == 0) host.pickDate() else host.schedule(stop.date, stop.hint)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                val was = opened
                close()
                return was
            }
        }
        return opened
    }

    private fun close() {
        if (!opened) return
        opened = false
        invalidate()
    }

    private fun angle(index: Int) = FROM + (TO - FROM) * index / (stops.size - 1)

    private fun select(angle: Float) {
        val step = (TO - FROM) / (stops.size - 1)
        // the knob clings to its stop: the finger has to pass the middle by a bit to leave it
        if (selected >= 0 && abs(angle - angle(selected)) < step * .6f) return
        val nearest = Math.round((angle - FROM) / step).coerceIn(0, stops.size - 1)
        if (nearest == selected) return
        if (selected < 0) knob.set(nearest.toFloat(), true)
        selected = nearest
        try {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)
        } catch (ignore: Exception) {
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val progress = shown.set(opened)
        menu?.alpha = 1f - progress
        if (progress <= 0f || selected < 0) return
        val background = Theme.getColor(Theme.key_actionBarDefaultSubmenuBackground, resourcesProvider)
        val labels = Theme.getColor(Theme.key_actionBarDefaultSubmenuItem, resourcesProvider)
        val accent = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider)
        val onAccent = Theme.getColor(Theme.key_featuredStickers_buttonText, resourcesProvider)

        val radius = dp(168f) * (.7f + .3f * progress)
        ring.strokeWidth = dp(48f).toFloat()
        ring.color = background
        ring.alpha = (255 * progress).toInt()
        ring.setShadowLayer(dp(6f) * progress, 0f, dp(1.5f).toFloat(), ColorUtils.setAlphaComponent(0, (60 * progress).toInt()))
        oval.set(centerX - radius, centerY - radius, centerX + radius, centerY + radius)
        canvas.drawArc(oval, 180f + FROM, TO - FROM, false, ring)

        val at = knob.set(selected.toFloat())
        val knobAngle = FROM + (TO - FROM) * at / (stops.size - 1)
        fill.color = accent
        fill.alpha = (255 * progress).toInt()
        canvas.drawCircle(x(knobAngle, radius), y(knobAngle, radius), dp(21f).toFloat(), fill)

        text.textSize = dp(11f).toFloat()
        for (i in stops.indices) {
            val a = angle(i)
            text.color = ColorUtils.blendARGB(labels, onAccent, (1f - abs(at - i)).coerceIn(0f, 1f))
            text.alpha = (255 * progress).toInt()
            canvas.drawText(stops[i].label, x(a, radius), y(a, radius) + dp(4f), text)
        }

        val hint = stops[selected].hint.replaceFirstChar { it.uppercase() }
        text.textSize = dp(15f).toFloat()
        text.color = labels
        text.alpha = (255 * progress).toInt()
        val width = text.measureText(hint) + dp(28f)
        val right = (centerX + dp(16f)).coerceAtMost(this.width - dp(12f).toFloat())
        val left = (right - width).coerceAtLeast(dp(12f).toFloat())
        val top = centerY - radius - dp(76f)
        fill.color = background
        fill.alpha = (255 * progress).toInt()
        oval.set(left, top, left + width, top + dp(36f))
        canvas.drawRoundRect(oval, dp(18f).toFloat(), dp(18f).toFloat(), fill)
        canvas.drawText(hint, oval.centerX(), oval.centerY() + dp(5f), text)
    }

    private fun x(angle: Float, radius: Float) = centerX - cos(Math.toRadians(angle.toDouble())).toFloat() * radius
    private fun y(angle: Float, radius: Float) = centerY - sin(Math.toRadians(angle.toDouble())).toFloat() * radius

    companion object {
        private const val FROM = 4f
        private const val TO = 88f

        /** Puts the dial over the send options, or returns null when it is switched off. */
        @JvmStatic
        fun attach(preview: MessageSendPreview, account: Int, resourcesProvider: Theme.ResourcesProvider?, menu: View?, host: Host): ScheduleDial? {
            if (!Features.on(Feature.SCHEDULE_DIAL)) return null
            val dial = ScheduleDial(preview.context, account, resourcesProvider, menu, host)
            dial.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            preview.addContentView(dial, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            return dial
        }

        private fun stops(now: Int): List<Stop> {
            val result = ArrayList<Stop>()
            for (minutes in intArrayOf(15, 30, 60, 180)) {
                val label = if (minutes < 60) formatString(R.string.NgramDialMinutes, minutes) else formatString(R.string.NgramDialHours, minutes / 60)
                val date = (now + minutes * 60) / 60 * 60
                result.add(Stop(label, date, formatString(R.string.NgramDialIn, label, day(now, date))))
            }
            val evening = at(now, 0, 21)
            if (evening - now >= 20 * 60) result.add(Stop(time(evening), evening, day(now, evening)))
            val morning = at(now, 1, 9)
            result.add(Stop(getString(R.string.NgramDialMorning), morning, day(now, morning)))
            result.add(Stop("…", 0, getString(R.string.NgramDialCustom)))
            return result
        }

        private fun at(now: Int, days: Int, hour: Int): Int {
            val calendar = Calendar.getInstance()
            calendar.timeInMillis = now * 1000L
            calendar.add(Calendar.DAY_OF_YEAR, days)
            calendar.set(Calendar.HOUR_OF_DAY, hour)
            calendar.set(Calendar.MINUTE, 0)
            calendar.set(Calendar.SECOND, 0)
            return (calendar.timeInMillis / 1000).toInt()
        }

        private fun time(date: Int) = LocaleController.getInstance().formatterDay.format(Date(date * 1000L))

        private fun day(now: Int, date: Int) =
            formatString(if (date < at(now, 1, 0)) R.string.NgramDialToday else R.string.NgramDialTomorrow, time(date))
    }
}
