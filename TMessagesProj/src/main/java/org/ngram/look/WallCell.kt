/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.text.TextUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.DialogObject
import org.telegram.messenger.Emoji
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.SharedConfig
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.MessageDrawable
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AvatarDrawable
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.ScaleStateListAnimator

/** A post in the look of a message in a chat: a bubble, the picture of its author beside it, and the answer as a quote. */
@SuppressLint("ViewConstructor")
internal class WallCell(context: Context, private val provider: Theme.ResourcesProvider?, private val ground: View) : ViewGroup(context) {
    class Does(val like: () -> Unit, val menu: (View) -> Unit, val who: () -> Unit, val jump: () -> Unit)

    /** [near] and [far] say that the post above and the one below are by the same person at about the same time. */
    class Post(val entry: Club.Entry, val near: Boolean, val far: Boolean, val pinned: Boolean, val asked: String?, val to: Club.Entry?, val owner: Boolean)

    private val face = FacePicture(context)
    val bubble = Bubble(context)
    private var mine = false
    private var near = false
    private var far = false

    init {
        clipChildren = false
        addView(face)
        addView(bubble)
    }

    fun set(account: Int, post: Post, does: Does) {
        mine = post.entry.from == UserConfig.getInstance(account).clientUserId
        near = post.near
        far = post.far
        face.visibility = if (mine || far) GONE else VISIBLE
        if (!mine && !far) face.set(account, post.entry.from, FACE.toFloat())
        face.setOnClickListener { does.who() }
        bubble.set(account, post, mine, does)
    }

    /** It was asked for from elsewhere: it is brighter for a moment. */
    fun flash() {
        bubble.animate().alpha(.45f).setDuration(160).withEndAction { bubble.animate().alpha(1f).setDuration(320).start() }.start()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val whole = MeasureSpec.getSize(widthSpec)
        val exact = MeasureSpec.makeMeasureSpec(dp(FACE.toFloat()), MeasureSpec.EXACTLY)
        face.measure(exact, exact)
        val most = minOf(whole - dp(if (mine) 60f else 48f + 44f), dp(420f))
        bubble.measure(MeasureSpec.makeMeasureSpec(most, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        setMeasuredDimension(whole, bubble.measuredHeight + dp(if (near) 0f else 4f) + dp(if (far) 0f else 2f))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val top = dp(if (near) 0f else 4f)
        val left = if (mine) measuredWidth - bubble.measuredWidth - dp(1f) else dp(49f)
        bubble.layout(left, top, left + bubble.measuredWidth, top + bubble.measuredHeight)
        val side = face.measuredWidth
        val low = top + bubble.measuredHeight - dp(2f)
        face.layout(dp(6f), low - side, dp(6f) + side, low)
    }

    /** What lies in it, and the shape around: Telegram's own, with its tail, its colours and its corners. */
    inner class Bubble(context: Context) : LinearLayout(context) {
        private val shapes = HashMap<Int, MessageDrawable>()
        private val name = words(14f).apply { typeface = AndroidUtilities.bold(); isSingleLine = true }
        private val rank = words(12f).apply { isSingleLine = true; text = getString(R.string.ChannelCreator) }
        private val head = LinearLayout(context)
        private val quote = Quote()
        private val text = words(SharedConfig.fontSize.toFloat())
        private val pieces = WallPieces(context, provider)
        private val stamp = Stamp()
        private val low = Stamp()
        private val said = Tail(text, stamp)
        private val heart = ImageView(context)
        private val likes = words(14f).apply { typeface = AndroidUtilities.bold(); isSingleLine = true }
        private val chip = LinearLayout(context)
        private val foot = Tail(chip, low)
        private var bare = false
        private var out = false

        // two touches are a like, one opens what can be done
        private var does: Does? = null
        private val hand = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(event: MotionEvent) = true
            override fun onSingleTapConfirmed(event: MotionEvent): Boolean {
                does?.menu?.invoke(this@Bubble)
                return true
            }

            override fun onDoubleTap(event: MotionEvent): Boolean {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                does?.like?.invoke()
                return true
            }

            override fun onLongPress(event: MotionEvent) {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                does?.menu?.invoke(this@Bubble)
            }
        })

        init {
            orientation = VERTICAL
            setWillNotDraw(false)
            clipChildren = false
            head.gravity = Gravity.CENTER_VERTICAL
            head.addView(name, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f))
            head.addView(rank, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 10f, 0f, 0f, 0f))
            addView(head, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 10f, 5f, 10f, 0f))
            addView(quote, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 9f, 5f, 9f, 1f))
            addView(pieces, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 4f, 4f, 4f, 0f))
            addView(said, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 10f, 3f, 10f, 0f))
            chip.gravity = Gravity.CENTER_VERTICAL
            chip.setPadding(dp(8f), 0, dp(10f), 0)
            chip.minimumHeight = dp(28f)
            chip.addView(heart, LayoutHelper.createLinear(18, 18, 0f, 0f, 5f, 0f))
            chip.addView(likes)
            ScaleStateListAnimator.apply(chip)
            addView(foot, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 9f, 5f, 10f, 1f))
            isClickable = true
        }

        private fun words(size: Float) = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
            ellipsize = TextUtils.TruncateAt.END
        }

        fun set(account: Int, post: Post, mine: Boolean, does: Does) {
            this.does = does
            out = mine
            val entry = post.entry
            val alone = entry.media.singleOrNull()
            // a round video has no bubble around it
            bare = entry.text.isEmpty() && post.to == null && post.asked == null && alone != null && Pieces.kind(alone.messageOwner) == Pieces.Kind.ROUND
            // the tail takes its place at the side it is on
            setPadding(dp(if (out) 2f else 8f), dp(2f), dp(if (out) 8f else 2f), dp(8f))

            val known = MessagesController.getInstance(account).getUserOrChat(entry.from)?.let { DialogObject.getName(it) } ?: entry.name
            head.visibility = if (out || post.near || bare) GONE else VISIBLE
            name.setTextColor(tone(entry.from))
            name.text = Looks.name(known, entry.from)
            name.setOnClickListener { does.who() }
            rank.visibility = if (post.owner) VISIBLE else GONE
            rank.setTextColor(color(Theme.key_chat_inTimeText))

            quote.visibility = if (post.to == null && post.asked == null) GONE else VISIBLE
            if (post.asked != null) quote.set(getString(R.string.NgramLookAsk), post.asked, null)
            else post.to?.let { to ->
                val whom = MessagesController.getInstance(account).getUserOrChat(to.from)?.let { DialogObject.getName(it) } ?: to.name
                quote.set(whom, Wall.line(to), if (out) null else tone(to.from))
            }
            quote.setOnClickListener { does.jump() }

            val size = SharedConfig.fontSize.toFloat()
            text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
            text.setTextColor(color(if (out) Theme.key_chat_messageTextOut else Theme.key_chat_messageTextIn))
            text.text = Emoji.replaceEmoji(entry.text, text.paint.fontMetricsInt, false)
            pieces.set(entry.media, out, bare)

            val time = LocaleController.getInstance().formatterDay.format(entry.date * 1000L)
            val liked = entry.votes > 0
            said.visibility = if (entry.text.isEmpty()) GONE else VISIBLE
            foot.visibility = if (liked || entry.text.isEmpty()) VISIBLE else GONE
            chip.visibility = if (liked) VISIBLE else GONE
            stamp.set(time, post.pinned, !liked)
            low.set(time, post.pinned, true)

            if (liked) {
                val back = color(if (out) Theme.key_chat_outReactionButtonBackground else Theme.key_chat_inReactionButtonBackground)
                val front = color(if (entry.voted) (if (out) Theme.key_chat_outReactionButtonTextSelected else Theme.key_chat_inReactionButtonTextSelected) else if (out) Theme.key_chat_outReactionButtonText else Theme.key_chat_inReactionButtonText)
                chip.background = if (bare) Theme.createServiceDrawable(dp(14f), chip, ground, provider) else Theme.createRoundRectDrawable(dp(14f), if (entry.voted) back else Theme.multAlpha(back, .12f))
                val shown = if (bare) color(Theme.key_chat_serviceText) else front
                heart.setImageResource(if (entry.voted) R.drawable.msg_reactions_filled else R.drawable.msg_reactions)
                // half clear colours must not let the picture itself show through
                heart.colorFilter = PorterDuffColorFilter(shown, PorterDuff.Mode.SRC_IN)
                likes.setTextColor(shown)
                likes.text = entry.votes.toString()
                chip.contentDescription = getString(R.string.NgramWallLike) + ", ${entry.votes}"
                chip.setOnClickListener { does.like() }
            }
            contentDescription = listOfNotNull(known, post.asked, Wall.line(entry), time, if (post.pinned) getString(R.string.NgramWallPinned) else null).joinToString(", ")
        }

        private fun color(key: Int) = Theme.getColor(key, provider)
        private fun tone(who: Long) = color(Theme.keys_avatar_nameInMessage[AvatarDrawable.getColorIndex(who)])

        override fun onInterceptTouchEvent(event: MotionEvent) = false

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            hand.onTouchEvent(event)
            return true
        }

        override fun performClick(): Boolean {
            does?.menu?.invoke(this)
            return true
        }

        override fun onInitializeAccessibilityNodeInfo(info: android.view.accessibility.AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.isClickable = true
        }

        /** Words under one photo are not wider than it, so there is nothing empty beside it. */
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val sides = paddingLeft + paddingRight + dp(8f)
            if (!bare && pieces.visibility == VISIBLE && pieces.isPicture) {
                pieces.measure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthSpec) - sides, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
                super.onMeasure(MeasureSpec.makeMeasureSpec(pieces.measuredWidth + sides, MeasureSpec.EXACTLY), heightSpec)
            } else super.onMeasure(widthSpec, heightSpec)
        }

        override fun onDraw(canvas: Canvas) {
            if (bare) return
            val kind = if (far) MessageDrawable.TYPE_MEDIA else MessageDrawable.TYPE_TEXT
            val shape = shapes.getOrPut(kind) { MessageDrawable(kind, out, false, provider) }
            // the outgoing ones carry a part of one gradient over the whole screen
            var top = 0f
            var one: View? = this
            while (one != null && one !== ground) {
                top += one.y
                one = one.parent as? View
            }
            shape.setTop(top.toInt(), ground.measuredWidth, ground.measuredHeight, near, far)
            // without a tail the shape begins where the text does
            val shift = if (far) dp(6f) else 0
            shape.setBounds(if (out) 0 else shift, 0, width - if (out) shift else 0, height - dp(if (far) 1f else 2f))
            shape.draw(canvas)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            invalidate()
        }

        /** What it answers, as Telegram shows it. */
        private inner class Quote : LinearLayout(context) {
            private val whom = words(14f).apply { typeface = AndroidUtilities.bold(); isSingleLine = true }
            private val what = words(14f)
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

            init {
                orientation = VERTICAL
                setPadding(dp(10f), dp(3f), dp(9f), dp(4f))
                clipToOutline = true
                addView(whom)
                addView(what)
            }

            fun set(name: String, line: String, tone: Int?) {
                val accent = tone ?: color(if (out) Theme.key_chat_outReplyNameText else Theme.key_chat_inReplyNameText)
                paint.color = tone ?: color(if (out) Theme.key_chat_outReplyLine else Theme.key_chat_inReplyLine)
                background = Theme.createRoundRectDrawable(dp(5f), Theme.multAlpha(accent, .1f))
                whom.setTextColor(accent)
                whom.text = name
                what.setTextColor(color(if (out) Theme.key_chat_outReplyMessageText else Theme.key_chat_inReplyMessageText))
                what.maxLines = 2
                what.text = Emoji.replaceEmoji(line, what.paint.fontMetricsInt, false)
            }

            override fun dispatchDraw(canvas: Canvas) {
                super.dispatchDraw(canvas)
                canvas.drawRect(0f, 0f, dp(3f).toFloat(), height.toFloat(), paint)
            }
        }

        /** The time, and a pin before it. */
        private inner class Stamp : TextView(context) {
            init {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
                compoundDrawablePadding = dp(2f)
                isSingleLine = true
            }

            fun set(time: String, pinned: Boolean, seen: Boolean) {
                visibility = if (seen) VISIBLE else GONE
                text = time
                val tone = color(if (bare) Theme.key_chat_serviceText else if (out) Theme.key_chat_outTimeText else Theme.key_chat_inTimeText)
                setTextColor(tone)
                background = if (bare) Theme.createServiceDrawable(dp(10f), this, ground, provider) else null
                if (bare) setPadding(dp(7f), dp(2f), dp(7f), dp(2f)) else setPadding(0, 0, 0, 0)
                val pin = if (pinned) context.getDrawable(R.drawable.msg_pin_mini)?.mutate()?.apply { colorFilter = PorterDuffColorFilter(tone, PorterDuff.Mode.SRC_IN) } else null
                setCompoundDrawablesRelativeWithIntrinsicBounds(pin, null, null, null)
            }
        }
    }

    /** The time stands at the end of the last line when there is place for it, and under the text when there is none. */
    @SuppressLint("ViewConstructor")
    private class Tail(private val main: View, private val stamp: View) : ViewGroup(main.context) {
        init {
            addView(main)
            addView(stamp)
        }

        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val most = MeasureSpec.getSize(widthSpec)
            val free = MeasureSpec.makeMeasureSpec(most, MeasureSpec.AT_MOST)
            val any = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            if (main.visibility != GONE) main.measure(free, any)
            if (stamp.visibility != GONE) stamp.measure(free, any)
            val h = if (main.visibility == GONE) 0 else main.measuredHeight
            val side = if (stamp.visibility == GONE) 0 else stamp.measuredWidth
            val high = if (stamp.visibility == GONE) 0 else stamp.measuredHeight
            val lines = (main as? TextView)?.layout
            // a text of several lines is as wide as the longest of them
            val w = if (main.visibility == GONE) 0 else if (lines == null || (0 until lines.lineCount).any { lines.getParagraphDirection(it) < 0 }) main.measuredWidth
            else (0 until lines.lineCount).maxOf { Math.ceil(lines.getLineWidth(it).toDouble()).toInt() }.coerceAtMost(main.measuredWidth)
            val last = if (lines == null) w else {
                val line = lines.lineCount - 1
                // a line written from the right ends where the time would stand
                if (lines.getParagraphDirection(line) < 0) lines.width else Math.ceil(lines.getLineWidth(line).toDouble()).toInt()
            }
            val room = if (w == 0) 0 else dp(10f)
            val beside = side == 0 || last + room + side <= most
            val need = if (beside) maxOf(w, last + (if (side == 0) 0 else room + side)) else maxOf(w, side)
            val wide = if (MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY) most else need
            setMeasuredDimension(wide, if (beside) maxOf(h, high) else h + high)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            if (main.visibility != GONE) main.layout(0, 0, main.measuredWidth, main.measuredHeight)
            if (stamp.visibility != GONE) stamp.layout(measuredWidth - stamp.measuredWidth, measuredHeight - stamp.measuredHeight, measuredWidth, measuredHeight)
        }
    }

    private companion object {
        const val FACE = 42
    }
}
