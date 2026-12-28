/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ImageReceiver
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.UserObject
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AvatarDrawable
import kotlin.math.sin

/** Who is writing, with faces and moving dots, right above the field. */
@SuppressLint("ViewConstructor")
class TypingPill(context: Context, private val account: Int, private val dialog: Long, private val thread: Long, private val resources: Theme.ResourcesProvider?) : View(context) {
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
    private var frame = 0L

    init {
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun update() {
        val controller = MessagesController.getInstance(account)
        val now = if (!Features.on(Feature.TYPING_PILL)) emptyList() else controller.printingUsers[dialog]?.get(thread.toInt()).orEmpty().toList()
        goal = if (now.isEmpty()) 0f else 1f
        if (now.isNotEmpty()) {
            people = now
            text = say(controller, now)
            now.take(3).forEachIndexed { i, one ->
                val face = faces[i]
                if (face.id != one.userId) {
                    face.id = one.userId
                    val user = controller.getUser(one.userId)
                    face.letters.setInfo(account, user)
                    face.picture.setForUserOrChat(user, face.letters)
                    face.picture.setRoundRadius(dp(11f))
                }
            }
            visibility = VISIBLE
        }
        if (part != goal) { frame = 0; invalidate() }
    }

    private fun say(controller: MessagesController, now: List<MessagesController.PrintingUser>): String {
        if (now.size > 1) return formatString(R.string.NgramTypingMany, now.size)
        val name = UserObject.getFirstName(controller.getUser(now[0].userId)).take(24)
        val doing = when (now[0].action) {
            is TLRPC.TL_sendMessageRecordAudioAction, is TLRPC.TL_sendMessageUploadAudioAction -> R.string.NgramTypingVoice
            is TLRPC.TL_sendMessageRecordRoundAction, is TLRPC.TL_sendMessageUploadRoundAction -> R.string.NgramTypingRound
            is TLRPC.TL_sendMessageUploadPhotoAction -> R.string.NgramTypingPhoto
            is TLRPC.TL_sendMessageUploadVideoAction, is TLRPC.TL_sendMessageRecordVideoAction -> R.string.NgramTypingVideo
            is TLRPC.TL_sendMessageUploadDocumentAction -> R.string.NgramTypingFile
            is TLRPC.TL_sendMessageChooseStickerAction -> R.string.NgramTypingSticker
            is TLRPC.TL_sendMessageGamePlayAction -> R.string.NgramTypingGame
            else -> R.string.NgramTypingText
        }
        return "$name · ${getString(doing)}"
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        faces.forEach { it.picture.onAttachedToWindow() }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        faces.forEach { it.picture.onDetachedFromWindow() }
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val passed = if (frame == 0L) 16 else (now - frame).coerceAtMost(40)
        frame = now
        part = if (part < goal) minOf(goal, part + passed / 180f) else maxOf(goal, part - passed / 180f)
        if (part <= 0f && goal == 0f) {
            post { if (goal == 0f) visibility = GONE }
            return
        }
        val count = people.size.coerceAtMost(3)
        val face = dp(22f)
        val left = dp(4f).toFloat()
        val line = TextUtils.ellipsize(text, words, width - dp(70f) - face - (count - 1) * dp(14f).toFloat(), TextUtils.TruncateAt.END).toString()
        val wide = words.measureText(line)
        val from = left + face + (count - 1) * dp(14f) + dp(7f)
        canvas.save()
        canvas.translate(0f, (1f - part) * height)
        canvas.scale(.85f + .15f * part, .85f + .15f * part, 0f, height.toFloat())
        rect.set(0f, 0f, from + wide + dp(36f), height.toFloat())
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
        canvas.drawText(line, from, height / 2f - (words.ascent() + words.descent()) / 2f, words)
        paint.color = Theme.getColor(Theme.key_chat_messagePanelSend, resources)
        paint.alpha = (255 * part).toInt()
        for (i in 0 until 3) {
            val jump = sin(now / 140.0 - i * .9).coerceAtLeast(0.0).toFloat()
            canvas.drawCircle(from + wide + dp(10f) + i * dp(7f), height / 2f + dp(2f) - jump * dp(4f), dp(2.2f).toFloat(), paint)
        }
        canvas.restore()
        postInvalidateOnAnimation()
    }
}
