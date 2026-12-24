/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.TextUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ChatObject
import org.telegram.messenger.Emoji
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.FeedPostTextView
import org.telegram.ui.Components.AvatarDrawable
import org.telegram.ui.Components.BackupImageView
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.ScaleStateListAnimator

/** One post on the whole screen, with its buttons and caption. */
@SuppressLint("ViewConstructor")
class ClipPage(private val host: ClipsActivity) : FrameLayout(host.context) {

    var clip: Clip? = null
        private set
    private var active = false
    private var playingSince = 0L
    private var played = 0L

    private val parts = RecyclerView(context)
    private val pieces = Parts()
    private val partsManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
    private val controls = FrameLayout(context)
    private val shade = View(context)
    private val line = SeekLine(context) { on -> controls.animate().alpha(if (on) .15f else 1f).setDuration(150).start() }
    private val paused = ImageView(context)
    private val fast = label(13f)
    private val place = label(13f)

    private val avatar = BackupImageView(context)
    private val join = ImageView(context)
    private val heart = ImageView(context)
    private val likes = label(12f)
    private val comments = label(12f)
    private val shares = label(12f)
    private val reaction: FrameLayout
    private val name = label(16f)
    private val details = TextView(context)
    private val caption: Caption
    private val more = label(14f)

    init {
        parts.layoutManager = partsManager
        parts.adapter = pieces
        parts.itemAnimator = null
        parts.overScrollMode = View.OVER_SCROLL_NEVER
        parts.isNestedScrollingEnabled = false
        PagerSnapHelper().attachToRecyclerView(parts)
        parts.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(view: RecyclerView, state: Int) {
                if (state != RecyclerView.SCROLL_STATE_IDLE) return
                val at = partsManager.findFirstCompletelyVisibleItemPosition()
                val clip = clip ?: return
                if (at < 0 || at == clip.part) return
                clip.part = at
                showPlace()
                resume()
            }
        })
        addView(parts, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))

        shade.background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xCC000000.toInt(), 0x66000000, 0))
        controls.addView(shade, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 300, Gravity.BOTTOM))

        val edge = AndroidUtilities.navigationBarHeight / AndroidUtilities.density
        val bottom = LinearLayout(context)
        bottom.orientation = LinearLayout.VERTICAL

        val titles = LinearLayout(context)
        titles.orientation = LinearLayout.VERTICAL
        titles.setOnClickListener { clip?.let(host::openChannel) }
        name.maxLines = 1
        name.gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
        name.ellipsize = TextUtils.TruncateAt.END
        name.compoundDrawablePadding = dp(4f)
        titles.addView(name, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT))
        details.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
        details.setTextColor(0xCCFFFFFF.toInt())
        details.maxLines = 1
        details.ellipsize = TextUtils.TruncateAt.END
        details.setShadowLayer(dp(2f).toFloat(), 0f, 0f, 0x66000000)
        titles.addView(details, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0f, 1f, 0f, 0f))
        bottom.addView(titles, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT))

        caption = Caption()
        bottom.addView(caption, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 9f, 0f, 0f))
        more.text = getString(R.string.NgramClipsMore)
        more.setPadding(0, dp(3f), dp(12f), dp(3f))
        more.visibility = View.GONE
        more.setOnClickListener { caption.expanded = !caption.expanded }
        bottom.addView(more, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT))

        controls.addView(bottom, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.BOTTOM, 14f, 0f, 72f, 28f + edge))

        // what can be done with it, one under another by the thumb
        val column = LinearLayout(context)
        column.orientation = LinearLayout.VERTICAL
        column.gravity = Gravity.CENTER_HORIZONTAL
        val author = FrameLayout(context)
        avatar.setRoundRadius(dp(24f))
        avatar.setOnClickListener { clip?.let(host::openChannel) }
        ScaleStateListAnimator.apply(avatar)
        author.addView(avatar, LayoutHelper.createFrame(48, 48, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        join.setImageResource(R.drawable.msg_mini_addstory)
        join.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
        join.scaleType = ImageView.ScaleType.CENTER
        join.background = Theme.createRoundRectDrawable(dp(11f), accent())
        join.contentDescription = getString(R.string.NgramClipsJoin)
        join.setOnClickListener { join() }
        author.addView(join, LayoutHelper.createFrame(22, 22, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        column.addView(author, LayoutHelper.createLinear(56, 60, 0f, 0f, 0f, 14f))
        reaction = round(column, heart, likes, getString(R.string.NgramClipsLike)) { host.react(this, null, false) }
        reaction.setOnLongClickListener { host.showReactions(this, it) }
        round(column, icon(R.drawable.msg_msgbubble3), comments, getString(R.string.CommentsTitle)) { clip?.let(host::openComments) }
        round(column, icon(R.drawable.msg_saved), null, getString(R.string.NgramClipsSave)) { clip?.let(host::save) }
        round(column, icon(R.drawable.msg_share), shares, getString(R.string.ShareFile)) { clip?.let(host::share) }
        round(column, icon(R.drawable.ic_ab_other), null, getString(R.string.AccDescrMoreOptions)) { host.showMenu(this, it) }
        controls.addView(column, LayoutHelper.createFrame(56, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.BOTTOM or Gravity.RIGHT, 0f, 0f, 6f, 18f + edge))

        place.background = Theme.createRoundRectDrawable(dp(12f), 0x80000000.toInt())
        place.setPadding(dp(10f), dp(3f), dp(10f), dp(4f))
        controls.addView(place, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.TOP or Gravity.RIGHT, 0f, 58f + AndroidUtilities.statusBarHeight / AndroidUtilities.density, 12f, 0f))
        addView(controls, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        addView(line, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 60f, Gravity.BOTTOM, 0f, 0f, 0f, edge))

        paused.setImageResource(R.drawable.ic_play)
        paused.setColorFilter(0xCCFFFFFF.toInt(), PorterDuff.Mode.SRC_IN)
        paused.scaleType = ImageView.ScaleType.CENTER_INSIDE
        paused.visibility = View.GONE
        paused.isClickable = false
        addView(paused, LayoutHelper.createFrame(64, 64, Gravity.CENTER))
        fast.background = Theme.createRoundRectDrawable(dp(14f), 0x80000000.toInt())
        fast.setPadding(dp(12f), dp(5f), dp(12f), dp(6f))
        fast.text = getString(R.string.NgramClipsFast)
        fast.visibility = View.GONE
        addView(fast, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0f, 64f + AndroidUtilities.statusBarHeight / AndroidUtilities.density, 0f, 0f))
    }

    private fun label(size: Float) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
        typeface = AndroidUtilities.bold()
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setShadowLayer(dp(2f).toFloat(), 0f, 0f, 0x66000000)
    }

    private fun icon(resource: Int) = ImageView(context).apply {
        setImageResource(resource)
        setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
    }

    /** A round button of glass with its number below. */
    private fun round(column: LinearLayout, icon: ImageView, number: TextView?, about: String, press: (View) -> Unit): FrameLayout {
        val button = FrameLayout(context)
        button.background = glass(22f)
        button.contentDescription = about
        icon.scaleType = ImageView.ScaleType.FIT_CENTER
        button.addView(icon, LayoutHelper.createFrame(24, 24, Gravity.CENTER))
        button.setOnClickListener(press)
        ScaleStateListAnimator.apply(button)
        column.addView(button, LayoutHelper.createLinear(44, 44, 0f, 0f, 0f, if (number == null) 12f else 3f))
        if (number != null) column.addView(number, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 0f, 0f, 9f))
        return button
    }

    val media get() = (parts.findViewHolderForAdapterPosition(clip?.part ?: 0)?.itemView as? ClipMedia)

    @SuppressLint("NotifyDataSetChanged")
    fun bind(new: Clip) {
        if (clip !== new) {
            release()
            clip = new
            giveWay(0f)
            caption.expanded = false
            caption.scrollTo(0, 0)
            caption.show(new)
            pieces.update()
            partsManager.scrollToPosition(new.part)
        }
        refresh()
    }

    /** The rest of an album has been found. */
    @SuppressLint("NotifyDataSetChanged")
    fun partsFound() {
        val clip = clip ?: return
        if (!pieces.outdated) return
        pieces.update()
        partsManager.scrollToPosition(clip.part)
        refresh()
        if (active) post { if (active) resume() }
    }

    fun refresh() {
        val clip = clip ?: return
        val chat = host.messagesController.getChat(clip.channel)
        val counters = ClipsConfig.counters
        controls.visibility = if (ClipsConfig.clean) View.INVISIBLE else View.VISIBLE
        line.visibility = if (ClipsConfig.clean) View.INVISIBLE else View.VISIBLE
        showReaction(clip)
        likes.text = short(clip.reactions)
        comments.text = short(clip.replies?.replies ?: 0)
        shares.text = short(clip.forwards)
        for (view in arrayOf(likes, comments, shares)) view.visibility = if (counters && view.text.isNotEmpty()) View.VISIBLE else View.GONE
        val drawable = AvatarDrawable()
        if (chat != null) drawable.setInfo(host.currentAccount, chat)
        avatar.setForUserOrChat(chat, drawable)
        avatar.contentDescription = chat?.title
        join.visibility = if (chat != null && ChatObject.isNotInChat(chat)) View.VISIBLE else View.GONE
        name.text = chat?.title?.let { Emoji.replaceEmoji(it, name.paint.fontMetricsInt, false) }
        val verified = if (chat?.verified == true) badge else null
        name.setCompoundDrawables(null, null, verified, null)
        // when it was posted, how many have seen it and how many have passed it on
        val parts = arrayListOf(LocaleController.formatDateTime(clip.date.toLong(), true))
        if (counters && clip.views > 0) parts.add(LocaleController.formatPluralStringComma("Views", clip.views))
        if (counters && clip.forwards > 0) parts.add(LocaleController.formatPluralStringComma("Shares", clip.forwards))
        details.text = parts.joinToString(" · ")
        caption.visibility = if (ClipsConfig.captions && !clip.text.isNullOrEmpty()) View.VISIBLE else View.GONE
        caption.showMore()
        showPlace()
    }

    private val badge by lazy {
        val star = context.getDrawable(R.drawable.verified_area)!!.mutate().apply { setTint(0xFF4FB3FF.toInt()) }
        val tick = context.getDrawable(R.drawable.verified_check)!!.mutate().apply { setTint(Color.WHITE) }
        LayerDrawable(arrayOf(star, tick)).apply { setBounds(0, 0, dp(16f), dp(16f)) }
    }

    /** The buttons and the text give way to the comments, [part] is from 0 to 1. */
    fun giveWay(part: Float) {
        controls.alpha = 1f - part
        line.alpha = 1f - part
    }

    private fun short(count: Int) = if (count > 0) LocaleController.formatShortNumber(count, null) else ""

    private fun showPlace() {
        val clip = clip ?: return
        val count = clip.messages.size
        place.visibility = if (count > 1) View.VISIBLE else View.GONE
        place.text = LocaleController.formatString(R.string.Of, clip.part + 1, count)
    }

    private fun showReaction(clip: Clip) {
        val mine = clip.main.choosenReactions.firstOrNull { !it.isStar }
        val drawable = mine?.emojicon?.takeIf { it != "❤" }?.let { Emoji.getEmojiBigDrawable(it) }
        if (drawable != null) {
            heart.setImageDrawable(drawable)
            heart.clearColorFilter()
        } else {
            heart.setImageResource(if (mine != null) R.drawable.media_like_active else R.drawable.media_like)
            heart.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
        }
        // the chosen reaction is filled with the colour of the theme, as under a message
        reaction.background = if (mine != null) Theme.createRoundRectDrawable(dp(22f), accent()) else glass(22f)
    }

    // playing

    fun activate(on: Boolean) {
        if (active == on) {
            if (on && !manuallyPaused && media?.player?.isPlaying != true) resume()
            return
        }
        active = on
        if (on) {
            partsFound()
            manuallyPaused = false
            played = 0
            resume()
        } else {
            stopFast()
            pause()
            line.player = null
            clip?.let { clip ->
                val taste = Taste.of(host.currentAccount)
                if (played > 1000) taste.markSeen(clip)
                val length = if (clip.messages.size == 1 && clip.messages[0].isVideo) (clip.messages[0].duration * 1000).toLong() else 0
                if (played > 300) taste.watched(clip, played, length)
            }
        }
    }

    private var manuallyPaused = false

    private fun resume() {
        if (!active) return
        for (i in 0 until parts.childCount) (parts.getChildAt(i) as? ClipMedia)?.let { if (it !== media) it.play(false) }
        val media = media
        if (media == null) {
            // the part is not laid out yet
            parts.post { if (active && this.media != null) resume() }
            return
        }
        media.ended = if (ClipsConfig.autoNext) ({ next() }) else null
        media.play(true)
        media.setSpeed(host.speed)
        line.player = media.player
        if (playingSince == 0L) playingSince = SystemClock.elapsedRealtime()
        paused.visibility = View.GONE
    }

    private fun pause() {
        if (playingSince != 0L) played += SystemClock.elapsedRealtime() - playingSince
        playingSince = 0
        for (i in 0 until parts.childCount) (parts.getChildAt(i) as? ClipMedia)?.play(false)
    }

    /** The next part of the album, or the next clip after the last one. */
    private fun next() {
        val clip = clip ?: return
        if (clip.part + 1 < clip.messages.size) parts.smoothScrollToPosition(clip.part + 1) else host.next(this)
    }

    fun toggle() {
        val media = media ?: return
        if (!media.isVideo) return
        if (media.player?.isPlaying == true) {
            manuallyPaused = true
            pause()
            paused.visibility = View.VISIBLE
            paused.alpha = 0f
            paused.scaleX = 1.6f
            paused.scaleY = 1.6f
            paused.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160).start()
        } else {
            manuallyPaused = false
            resume()
        }
    }

    fun mute() = media?.player?.setMute(ClipsConfig.muted)

    fun speed(value: Float) = media?.setSpeed(value)

    fun relayout() {
        for (i in 0 until parts.childCount) parts.getChildAt(i).requestLayout()
    }

    fun release() {
        if (active) activate(false)
        for (i in 0 until parts.childCount) (parts.getChildAt(i) as? ClipMedia)?.release()
        clip = null
        paused.visibility = View.GONE
    }

    // gestures

    private var fastOn = false

    private fun stopFast() {
        if (!fastOn) return
        fastOn = false
        fast.visibility = View.GONE
        media?.setSpeed(host.speed)
        controls.animate().alpha(1f).setDuration(150).start()
    }

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (ClipsConfig.clean) {
                ClipsConfig.clean = false
                host.refreshPages()
            } else if (caption.expanded) {
                caption.expanded = false
            } else {
                toggle()
            }
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (!ClipsConfig.doubleTap) return false
            burst(e.x, e.y)
            host.react(this@ClipPage, null, true)
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            if (!ClipsConfig.holdSpeed || media?.player?.isPlaying != true) return
            fastOn = true
            parent?.requestDisallowInterceptTouchEvent(true)
            parts.requestDisallowInterceptTouchEvent(true)
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            media?.setSpeed(2f)
            fast.visibility = View.VISIBLE
            controls.animate().alpha(.2f).setDuration(150).start()
        }
    })

    @SuppressLint("ClickableViewAccessibility")
    private fun listen(view: View) = view.setOnTouchListener { _, event ->
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) stopFast()
        gestures.onTouchEvent(event)
    }

    private fun burst(x: Float, y: Float) {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        val size = dp(96f)
        val view = ImageView(context)
        view.setImageResource(R.drawable.media_like_active)
        view.setColorFilter(HEART, PorterDuff.Mode.SRC_IN)
        view.scaleType = ImageView.ScaleType.FIT_CENTER
        view.rotation = (-18..18).random().toFloat()
        addView(view, LayoutParams(size, size))
        view.x = x - size / 2
        view.y = y - size
        view.scaleX = .3f
        view.scaleY = .3f
        view.animate().scaleX(1f).scaleY(1f).setInterpolator(OvershootInterpolator(2f)).setDuration(260).withEndAction {
            view.animate().alpha(0f).translationYBy(-dp(70f).toFloat()).scaleX(1.25f).scaleY(1.25f).setInterpolator(null).setStartDelay(120).setDuration(320)
                .withEndAction { removeView(view) }.start()
        }.start()
    }

    fun pulse() {
        heart.animate().cancel()
        heart.scaleX = .6f
        heart.scaleY = .6f
        heart.animate().scaleX(1f).scaleY(1f).setInterpolator(OvershootInterpolator(4f)).setDuration(320).start()
    }

    private fun join() {
        val clip = clip ?: return
        host.join(clip)
        join.animate().alpha(0f).setDuration(200).withEndAction {
            join.visibility = View.GONE
            join.alpha = 1f
        }.start()
    }

    private inner class Parts : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        /** A page that waits for its turn is not told about the rest of its album, so it keeps the list it has laid out. */
        private var laid: List<MessageObject> = emptyList()

        val outdated get() = clip?.messages.orEmpty() !== laid

        @SuppressLint("NotifyDataSetChanged")
        fun update() {
            laid = clip?.messages.orEmpty()
            notifyDataSetChanged()
        }

        override fun getItemCount() = laid.size

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder {
            val view = ClipMedia(parent.context, host.currentAccount)
            view.layoutParams = RecyclerView.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT)
            listen(view)
            return object : RecyclerView.ViewHolder(view) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            (holder.itemView as ClipMedia).bind(laid[position])
        }

        override fun onViewRecycled(holder: RecyclerView.ViewHolder) = (holder.itemView as ClipMedia).release()
    }

    /** The text of the post with everything Telegram can put in it: two lines at first, the whole of it after a tap. */
    private inner class Caption : ScrollView(host.context) {
        private val text = FeedPostTextView(context, host.resourceProvider)
        private var cut = false

        var expanded = false
            set(value) {
                if (field == value) return
                field = value
                this@ClipPage.more.text = getString(if (value) R.string.NgramClipsLess else R.string.NgramClipsMore)
                this@ClipPage.shade.layoutParams.height = if (value) LayoutHelper.MATCH_PARENT else dp(300f)
                this@ClipPage.shade.requestLayout()
                if (!value) scrollTo(0, 0)
                requestLayout()
            }

        init {
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            val box = FrameLayout(context)
            text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
            text.setTextColor(Color.WHITE)
            text.setLinkTextColor(0xFF9AD0FF.toInt())
            text.includeFontPadding = false
            text.gravity = Gravity.TOP or Gravity.LEFT
            text.setShadowLayer(dp(2f).toFloat(), 0f, 0f, 0x66000000)
            text.setAccentColor(0xFF9AD0FF.toInt())
            NotificationCenter.listenEmojiLoading(text)
            text.setMonoCopier { span -> clip?.captioned?.let { host.links.copyMono(it, span) } }
            text.setOnLinkPressListener { span -> clip?.let { clip -> clip.captioned?.let { host.links.onClick(text, it, ArrayList(clip.messages), span) } } }
            text.setOnLinkLongPressListener { span -> clip?.let { clip -> clip.captioned?.let { host.links.onLongClick(text, it, ArrayList(clip.messages), span) } } }
            text.setOnClickListener { if (cut || expanded) expanded = !expanded }
            box.addView(text, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat()))
            addView(box, LayoutHelper.createScroll(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0))
        }

        fun show(clip: Clip) {
            val message = clip.captioned
            if (message == null) {
                text.setPostText(null, false)
                return
            }
            text.setPostText(host.format(message, text.paint.fontMetricsInt), host.isProtected(clip))
        }

        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val layout = text.layout ?: return
            val all = text.measuredHeight
            val two = layout.getLineBottom(minOf(LINES, layout.lineCount) - 1) + text.paddingTop
            if (cut != layout.lineCount > LINES) {
                cut = !cut
                post(::showMore)
            }
            val most = host.fragmentView.height.takeIf { it > 0 }?.let { it * 45 / 100 } ?: dp(300f)
            setMeasuredDimension(measuredWidth, if (expanded) minOf(all, most) else minOf(all, two))
        }

        fun showMore() {
            more.visibility = if (cut && visibility == View.VISIBLE) View.VISIBLE else View.GONE
        }

        override fun onInterceptTouchEvent(event: MotionEvent) = expanded && super.onInterceptTouchEvent(event)

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent) = expanded && super.onTouchEvent(event)

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (expanded && event.actionMasked == MotionEvent.ACTION_DOWN && (canScrollVertically(1) || canScrollVertically(-1))) parent.requestDisallowInterceptTouchEvent(true)
            return super.dispatchTouchEvent(event)
        }
    }

    companion object {
        const val HEART = 0xFFFF2E46.toInt()

        /** Seen on a dark video as well as on a bright one. */
        fun glass(radius: Float) = GradientDrawable().apply {
            setColor(0x73303030)
            setStroke(maxOf(1, dp(.66f)), 0x33FFFFFF)
            cornerRadius = dp(radius).toFloat()
        }

        /** The colour that the user has given to the app. */
        fun accent() = Theme.getColor(Theme.key_featuredStickers_addButton)

        private const val LINES = 2
    }
}
