/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.text.TextPaint
import android.view.View
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.DialogObject
import org.telegram.messenger.ImageReceiver
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.UserObject
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AvatarDrawable
import org.telegram.ui.Components.ChoosingStickerStatusDrawable
import org.telegram.ui.Components.CubicBezierInterpolator
import org.telegram.ui.Components.PlayingGameDrawable
import org.telegram.ui.Components.RecordStatusDrawable
import org.telegram.ui.Components.RoundStatusDrawable
import org.telegram.ui.Components.SendingFileDrawable
import org.telegram.ui.Components.StatusDrawable
import java.util.function.BooleanSupplier
import kotlin.math.sin

/** Who is writing, with faces and moving dots, right above the field. */
@SuppressLint("ViewConstructor")
class TypingPill(context: Context, private val account: Int, private val dialog: Long, private val thread: Long, private val resources: Theme.ResourcesProvider?, private val shown: BooleanSupplier, private val moved: Runnable) : View(context) {
    private class Face(view: View) {
        val picture = ImageReceiver(view)
        val letters = AvatarDrawable()
        var id = 0L
    }

    private val faces = List(3) { Face(this) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val words = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(13f).toFloat(); typeface = AndroidUtilities.bold() }
    private val rect = RectF()
    private var people: List<MessagesController.PrintingUser> = emptyList()
    private var text = ""
    private var part = 0f
    private var goal = 0f
    private var motion: ValueAnimator? = null
    private var said = 0L

    /** Since when these people are shown: a long list of names goes slowly from one end to the other and back. */
    private var began = 0L
    private val edge = Paint()
    private val place = Matrix()
    private var edgeColor = 0

    /** How much place the messages leave for it: they go up while somebody writes. */
    val space get() = part * dp(37f)

    init {
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun update() {
        val controller = MessagesController.getInstance(account)
        // another thread changes the list, so a copy of it may not come out at once
        val now = if (!shown.asBoolean) emptyList() else runCatching { controller.printingUsers[dialog]?.get(thread.toInt()).orEmpty().toList() }.getOrDefault(people)
        goal = if (now.isEmpty()) 0f else 1f
        if (now.isNotEmpty()) {
            if (now.map { it.userId } != people.map { it.userId } || goal != aim) began = SystemClock.uptimeMillis()
            people = now
            text = say(controller, now)
            said = SystemClock.uptimeMillis()
            now.take(3).forEachIndexed { i, one ->
                val face = faces[i]
                if (face.id != one.userId) {
                    face.id = one.userId
                    val user = controller.getUserOrChat(one.userId)
                    face.letters.setInfo(account, user)
                    face.picture.setForUserOrChat(user, face.letters)
                    face.picture.setRoundRadius(dp(11f))
                }
            }
            visibility = VISIBLE
        }
        move()
    }

    private var aim = 0f

    private fun move() {
        if (aim == goal) return
        aim = goal
        motion?.cancel()
        motion = ValueAnimator.ofFloat(part, goal).apply {
            duration = 240
            interpolator = CubicBezierInterpolator.DEFAULT
            addUpdateListener { set(it.animatedValue as Float) }
            start()
        }
        invalidate()
    }

    private fun set(now: Float) {
        part = now
        if (now == 0f && goal == 0f) visibility = GONE
        moved.run()
        invalidate()
    }

    private fun say(controller: MessagesController, now: List<MessagesController.PrintingUser>): String {
        val kinds = now.map { TypingKind.of(it.action) }.distinct()
        kind = kinds.singleOrNull() ?: TypingKind.TEXT
        for (one in signs.values) one?.stop()
        sign(kind)?.start()
        // the names of all of them: together if they write, and each with what they are busy with otherwise
        val (write, others) = now.partition { TypingKind.of(it.action) == TypingKind.TEXT && TypingWords.of(it.userId, TypingKind.TEXT) == null }
        val first = if (write.size > 1) listOf(formatString(R.string.NgramTypingMany, write.joinToString(", ") { name(controller, it) })) else write.map { say(controller, it) }
        return (first + others.map { say(controller, it) }).joinToString(",  ")
    }

    private fun name(controller: MessagesController, one: MessagesController.PrintingUser): String {
        val who = controller.getUserOrChat(one.userId)
        return (if (who is TLRPC.User) UserObject.getFirstName(who) else who?.let { DialogObject.getName(it) }.orEmpty()).take(24)
    }

    private fun say(controller: MessagesController, one: MessagesController.PrintingUser): String {
        val kind = TypingKind.of(one.action)
        val name = name(controller, one)
        val action = one.action
        val emoji = (action as? TLRPC.TL_sendMessageEmojiInteractionSeen)?.emoticon
        val part = if (kind.sends && action.progress in 1..99) " ${action.progress}%" else ""
        return listOf(name, (TypingWords.of(one.userId, kind) ?: getString(kind.words)) + (if (emoji.isNullOrEmpty()) "" else " $emoji") + part).filter(String::isNotEmpty).joinToString(" · ")
    }

    private var kind = TypingKind.TEXT
    private val signs = HashMap<TypingKind, StatusDrawable?>()

    /** Telegram's own moving signs; the place and the contact have still ones that glow, and writing has the dots. */
    private fun sign(kind: TypingKind): StatusDrawable? = signs.getOrPut(kind) {
        when (kind) {
            TypingKind.VOICE -> RecordStatusDrawable(true)
            TypingKind.ROUND, TypingKind.ROUND_SENT -> RoundStatusDrawable(true)
            TypingKind.VOICE_SENT, TypingKind.PHOTO, TypingKind.FILM, TypingKind.VIDEO, TypingKind.FILE -> SendingFileDrawable(true)
            TypingKind.STICKER, TypingKind.FUN -> ChoosingStickerStatusDrawable(true)
            TypingKind.GAME -> PlayingGameDrawable(false, resources)
            else -> null
        }?.apply { setIsChat(true) }
    }

    private val icons = HashMap<Int, Drawable?>()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        faces.forEach { it.picture.onAttachedToWindow() }
        // they may have begun before the chat was opened, and nothing new is told about that
        update()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        faces.forEach { it.picture.onDetachedFromWindow() }
        motion?.end()
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        if (part <= 0f) return
        val count = people.size.coerceAtMost(3)
        val face = dp(22f)
        val left = dp(4f).toFloat()
        // how much has been sent goes on without any news
        if (now - said > 700 && people.any { TypingKind.of(it.action).sends }) {
            text = say(MessagesController.getInstance(account), people)
            said = now
        }
        val whole = words.measureText(text)
        val wide = minOf(whole, width - dp(70f) - (count - 1) * dp(14f).toFloat())
        val extra = whole - wide
        val shift = if (extra <= 0f) 0f else {
            val way = extra / dp(38f) * 1000f
            val at = (now - began) % (2 * (way + 1400f)).toLong()
            when {
                at < 1400 -> 0f
                at < 1400 + way -> (at - 1400) / way * extra
                at < 2800 + way -> extra
                else -> (1f - (at - 2800 - way) / way) * extra
            }.coerceIn(0f, extra)
        }
        val from = left + face + (count - 1) * dp(14f) + dp(7f)
        canvas.save()
        canvas.translate(0f, (1f - part) * height)
        canvas.scale(.85f + .15f * part, .85f + .15f * part, 0f, height.toFloat())
        rect.set(0f, 0f, from + wide + dp(37f), height.toFloat())
        paint.color = Theme.getColor(Theme.key_chat_messagePanelBackground, resources)
        paint.alpha = (235 * part).toInt()
        canvas.drawRoundRect(rect, height / 2f, height / 2f, paint)
        for (i in count - 1 downTo 0) {
            val x = left + i * dp(14f)
            paint.color = Theme.getColor(Theme.key_chat_messagePanelBackground, resources)
            paint.alpha = (255 * part).toInt()
            canvas.drawCircle(x + face / 2f, height / 2f, face / 2f + dp(1.5f), paint)
            faces[i].picture.setImageCoords(x, (height - face) / 2f, face.toFloat(), face.toFloat())
            faces[i].picture.alpha = part
            faces[i].picture.draw(canvas)
        }
        words.color = Theme.getColor(Theme.key_chat_messagePanelText, resources)
        words.alpha = (230 * part).toInt()
        if (extra <= 0f) canvas.drawText(text, from, height / 2f - (words.ascent() + words.descent()) / 2f, words) else {
            canvas.save()
            canvas.clipRect(from, 0f, from + wide, height.toFloat())
            canvas.drawText(text, from - shift, height / 2f - (words.ascent() + words.descent()) / 2f, words)
            val back = Theme.getColor(Theme.key_chat_messagePanelBackground, resources) or 0xFF000000.toInt()
            if (edge.shader == null || edgeColor != back) {
                edgeColor = back
                edge.shader = LinearGradient(0f, 0f, 1f, 0f, back, back and 0xFFFFFF, Shader.TileMode.CLAMP)
            }
            val soft = dp(12f).toFloat()
            for (right in booleanArrayOf(false, true)) {
                place.setScale(if (right) -soft else soft, 1f)
                place.postTranslate(if (right) from + wide else from, 0f)
                edge.shader.setLocalMatrix(place)
                edge.alpha = (255 * part * ((if (right) extra - shift else shift) / soft).coerceIn(0f, 1f)).toInt()
                if (right) canvas.drawRect(from + wide - soft, 0f, from + wide, height.toFloat(), edge) else canvas.drawRect(from, 0f, from + soft, height.toFloat(), edge)
            }
            canvas.restore()
        }
        paint.color = Theme.getColor(Theme.key_chat_messagePanelSend, resources)
        paint.alpha = (255 * part).toInt()
        val tone = paint.color
        val sign = sign(kind)
        if (sign != null) {
            sign.setColor(tone)
            canvas.save()
            canvas.translate(from + wide + dp(9f), (height - sign.intrinsicHeight) / 2f)
            sign.setBounds(0, 0, sign.intrinsicWidth, sign.intrinsicHeight)
            sign.draw(canvas)
            canvas.restore()
        } else if (kind.still) icons.getOrPut(kind.icon) { context.getDrawable(kind.icon)?.mutate() }?.let {
            it.colorFilter = PorterDuffColorFilter(tone or 0xFF000000.toInt(), PorterDuff.Mode.SRC_IN)
            it.alpha = (part * (165 + 90 * sin(now / 260.0))).toInt().coerceIn(0, 255)
            val x = (from + wide + dp(7f)).toInt()
            val y = (height - dp(18f)) / 2
            it.setBounds(x, y, x + dp(18f), y + dp(18f))
            it.draw(canvas)
        } else for (i in 0 until 3) {
            val jump = sin(now / 140.0 - i * .9).coerceAtLeast(0.0).toFloat()
            canvas.drawCircle(from + wide + dp(10f) + i * dp(7f), height / 2f + dp(2f) - jump * dp(4f), dp(2.2f).toFloat(), paint)
        }
        canvas.restore()
        postInvalidateOnAnimation()
    }
}
