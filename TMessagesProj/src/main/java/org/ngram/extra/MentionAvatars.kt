/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.graphics.Canvas
import android.graphics.Paint
import android.text.Spannable
import android.text.Spanned
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.ReplacementSpan
import android.view.View
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ImageReceiver
import org.telegram.messenger.MessagesController
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.TLObject
import org.telegram.ui.Components.AvatarDrawable
import java.util.WeakHashMap
import kotlin.math.ceil

/** A small picture before a mention. It is drawn together with the name, so the text itself stays as it was sent. */
object MentionAvatars {
    /** A name with a picture is never broken into two lines, so long ones go without it. */
    private const val LONGEST = 24

    /** Only those the phone already knows: nobody is asked for a picture. */
    @JvmStatic
    fun add(text: Spannable, start: Int, end: Int, name: String?, user: Long) {
        if (end - start !in 2..LONGEST || !Features.on(Feature.MENTION_AVATARS)) return
        for (i in start until end) if (!text[i].isLetterOrDigit() && text[i] !in "@_ .-") return
        val controller = MessagesController.getInstance(UserConfig.selectedAccount)
        val who = (if (user != 0L) controller.getUser(user) else controller.getUserOrChat(name?.removePrefix("@") ?: return)) ?: return
        text.setSpan(Picture(UserConfig.selectedAccount, who), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private val shown = WeakHashMap<View, List<Picture>>()

    /** [view] now shows [text]; null: it shows nothing or has left the screen. */
    @JvmStatic
    fun show(view: View, text: CharSequence?) {
        val now = (text as? Spanned)?.getSpans(0, text.length, Picture::class.java)?.toList().orEmpty()
        val before = shown[view].orEmpty()
        if (now.isEmpty() && before.isEmpty()) return
        for (picture in before) if (picture !in now) picture.leave(view)
        for (picture in now) picture.enter(view)
        if (now.isEmpty()) shown.remove(view) else shown[view] = now
    }

    private class Picture(private val account: Int, private val who: TLObject) : ReplacementSpan() {
        private var image: ImageReceiver? = null
        private var view: View? = null
        private var letters: AvatarDrawable? = null

        fun enter(where: View) {
            if (view === where) return
            view?.let(::leave)
            view = where
            image = ImageReceiver(where).apply {
                currentAccount = account
                setForUserOrChat(who, AvatarDrawable().apply { setInfo(account, who) })
                onAttachedToWindow()
            }
        }

        fun leave(where: View) {
            if (view !== where) return
            image?.onDetachedFromWindow()
            image = null
            view = null
        }

        private fun side(paint: Paint) = paint.textSize * 1.05f

        override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, metrics: Paint.FontMetricsInt?): Int {
            metrics?.let(paint::getFontMetricsInt)
            return ceil(side(paint) + dp(3f) + paint.measureText(text, start, end)).toInt()
        }

        override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            val side = side(paint)
            val upper = y + (paint.ascent() + paint.descent()) / 2 - side / 2
            val image = image
            if (image != null) {
                image.setRoundRadius((side / 2).toInt())
                image.setImageCoords(x, upper, side, side)
                image.draw(canvas)
            } else {
                // a place that does not keep the picture itself still shows the letters
                val letters = letters ?: AvatarDrawable().apply { setInfo(account, who) }.also { letters = it }
                letters.setBounds(x.toInt(), upper.toInt(), (x + side).toInt(), (upper + side).toInt())
                letters.draw(canvas)
            }
            // Android leaves the colour of a link to the span that draws in its place
            val ink = TextPaint(paint).apply { if (paint is TextPaint) linkColor = paint.linkColor }
            (text as? Spanned)?.getSpans(start, end, CharacterStyle::class.java)?.forEach { if (it !is ReplacementSpan) it.updateDrawState(ink) }
            canvas.drawText(text, start, end, x + side + dp(3f), y.toFloat(), ink)
        }
    }
}
