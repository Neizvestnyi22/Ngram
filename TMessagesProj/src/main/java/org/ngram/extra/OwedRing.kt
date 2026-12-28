/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.AndroidUtilities.dpf2
import org.telegram.messenger.DialogObject
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLRPC

/** A ring around the picture of a person who has been read but not answered: it grows and turns from green to red in a day. */
object OwedRing {
    private const val DAY = 24 * 3600f
    private val colors = intArrayOf(0xff3fc37b.toInt(), 0xffe6b422.toInt(), 0xffe8622a.toInt(), 0xffd5273a.toInt())
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val rect = RectF()

    /** After how many minutes the ring appears. */
    var after: Int
        get() = ExtraConfig.int("owed_after", 30)
        set(value) = ExtraConfig.put("owed_after", value)

    private fun key(account: Int, dialog: Long) = "owed_${UserConfig.getInstance(account).getClientUserId()}_$dialog"

    /** The person needs no answer to what has been said so far. */
    fun forgive(account: Int, dialog: Long) = ExtraConfig.put(key(account, dialog), MessagesController.getInstance(account).dialogMessage.get(dialog)?.firstOrNull()?.id ?: 0)

    /** For how many seconds an answer is owed; 0 when it is not. */
    @JvmStatic
    fun since(account: Int, message: MessageObject?, unread: Int): Int {
        if (message == null || !Features.on(Feature.OWED_RING) || unread > 0 || message.isOut || message.messageOwner is TLRPC.TL_messageService) return 0
        val dialog = message.dialogId
        if (!DialogObject.isUserDialog(dialog) || dialog == UserConfig.getInstance(account).getClientUserId()) return 0
        val user = MessagesController.getInstance(account).getUser(dialog)
        if (user == null || user.bot || user.support || user.deleted || dialog == 777000L || ExtraConfig.int(key(account, dialog), 0) >= message.id) return 0
        val age = ConnectionsManager.getInstance(account).currentTime - message.messageOwner.date
        return if (age >= after * 60 && age < 30 * DAY) age else 0
    }

    @JvmStatic
    fun draw(canvas: Canvas, avatar: RectF, seconds: Int) {
        val part = (seconds / DAY).coerceIn(0f, 1f)
        val at = part * (colors.size - 1)
        val i = at.toInt().coerceAtMost(colors.size - 2)
        paint.color = ColorUtils.blendARGB(colors[i], colors[i + 1], at - i)
        paint.strokeWidth = dpf2(2f)
        rect.set(avatar)
        rect.inset(-dpf2(2.5f), -dpf2(2.5f))
        paint.alpha = 50
        canvas.drawOval(rect, paint)
        paint.alpha = 255
        canvas.drawArc(rect, -90f, 360f * part.coerceAtLeast(.04f), false, paint)
    }
}
