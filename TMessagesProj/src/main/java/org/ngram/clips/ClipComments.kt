/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.ngram.glass.IosStyle
import org.ngram.glass.Spring
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ChatObject
import org.telegram.messenger.Emoji
import org.telegram.messenger.FileLoader
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MediaDataController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.MessagesController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.SendMessagesHelper
import org.telegram.messenger.UserObject
import org.telegram.messenger.Utilities
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.TLObject
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.FeedPostTextView
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.AvatarDrawable
import org.telegram.ui.Components.BackupImageView
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.CubicBezierInterpolator
import org.telegram.ui.Components.EditTextCaption
import org.telegram.ui.Components.ItemOptions
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RadialProgressView
import org.telegram.ui.Components.ScaleStateListAnimator
import org.telegram.ui.PhotoViewer
import org.telegram.ui.ProfileActivity
import org.telegram.ui.ReportBottomSheet

/**
 * The comments of a clip: a sheet that lies over the lower part of the video and can be pulled up to the whole screen.
 * Answers stand under the comment they belong to. The sheet is as high as it can get from the start and is only moved,
 * so that a finger that pulls it does not make the list lay itself out again and again.
 */
@SuppressLint("ViewConstructor", "NotifyDataSetChanged")
class ClipComments(private val host: ClipsActivity) : FrameLayout(host.context), NotificationCenter.NotificationCenterDelegate {

    var isOpen = false
        private set
    private var clip: Clip? = null
    private var generation = 0
    private val requests = ArrayList<Int>()

    /** The copy of the post in the discussion group: comments are replies to it. */
    private var root: MessageObject? = null
    private var discussion: TLRPC.TL_messages_discussionMessage? = null
    private var group = 0L
    private val all = ArrayList<MessageObject>()
    private val byId = HashMap<Int, MessageObject>()
    private var items: List<Item> = emptyList()
    private var total = 0
    private var loading = false
    private var ended = false
    private var failed = false
    private var fresh = 0
    private var answered: MessageObject? = null
    private var edited: MessageObject? = null

    /** The comments whose answers are all shown, and those whose text is. */
    private val opened = HashSet<Int>()
    private val unfolded = HashSet<Int>()
    private var flashed = 0

    /** What is looked for among the comments; null when nothing is. */
    private var query: String? = null
    private val found = ArrayList<MessageObject>()
    private var foundAll = false
    private var searches = 0
    private var searching = false

    private val title = TextView(context)
    private val top = FrameLayout(context)
    private val buttons = LinearLayout(context)
    private val find = EditText(context)
    private val findRow = LinearLayout(context)
    private val list = RecyclerView(context)
    private val manager = LinearLayoutManager(context)
    private val empty = TextView(context)
    private val progress = RadialProgressView(context)
    private val pill = TextView(context)
    private val bar = LinearLayout(context)
    private val emoji = LinearLayout(context)
    private val answerRow = LinearLayout(context)
    private val answerText = TextView(context)
    private val row = LinearLayout(context)
    private val edit = EditTextCaption(context, null)
    private val send: ImageView
    private val note = TextView(context)

    // where the sheet is

    /** How far down the sheet is moved when it leaves room for the video. */
    private var rest = 0f
    private var place = 0f
    private var wide = false
    private var keyboard = false
    private var animator: ValueAnimator? = null
    private val spring = Spring(320f, 32f, .5f)
    private var springing = false
    private var springDone: (() -> Unit)? = null

    init {
        background = GradientDrawable().apply {
            setColor(themed(Theme.key_windowBackgroundWhite))
            val r = dp(18f).toFloat()
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
        isClickable = true
        clipToOutline = true

        list.layoutManager = manager
        list.adapter = Comments()
        list.itemAnimator = null
        list.clipToPadding = false
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(view: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && manager.findLastVisibleItemPosition() >= items.size - 8) if (query != null) search(false) else load()
                if (kotlin.math.abs(dy) > dp(6f) && view.scrollState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    if (edit.isFocused) AndroidUtilities.hideKeyboard(edit)
                    if (find.isFocused) AndroidUtilities.hideKeyboard(find)
                }
                if (fresh > 0 && ClipsConfig.commentOrder != OLDEST && manager.findFirstVisibleItemPosition() == 0) {
                    fresh = 0
                    showPill()
                }
            }
        })
        addView(list, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat(), Gravity.TOP, 0f, HEADER, 0f, 0f))
        empty.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
        empty.setTextColor(themed(Theme.key_windowBackgroundWhiteGrayText))
        empty.gravity = Gravity.CENTER
        empty.setOnClickListener { if (failed) again() }
        addView(empty, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.CENTER, 32f, 0f, 32f, 0f))
        progress.setProgressColor(ClipPage.accent())
        addView(progress, LayoutHelper.createFrame(40, 40, Gravity.CENTER))
        pill.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        pill.typeface = AndroidUtilities.bold()
        pill.setTextColor(Color.WHITE)
        pill.gravity = Gravity.CENTER
        pill.setPadding(dp(16f), 0, dp(16f), 0)
        pill.background = Theme.createRoundRectDrawable(dp(17f), ClipPage.accent())
        pill.visibility = GONE
        ScaleStateListAnimator.apply(pill)
        pill.setOnClickListener {
            fresh = 0
            showPill()
            if (ClipsConfig.commentOrder == OLDEST) list.smoothScrollToPosition((items.size - 1).coerceAtLeast(0)) else list.smoothScrollToPosition(0)
        }
        addView(pill, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 34f, Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0f, HEADER + 8f, 0f, 0f))

        bar.orientation = LinearLayout.VERTICAL
        bar.setBackgroundColor(themed(Theme.key_windowBackgroundWhite))
        bar.isClickable = true
        for (symbol in QUICK) {
            val view = TextView(context)
            view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 24f)
            view.text = Emoji.replaceEmoji(symbol, view.paint.fontMetricsInt, false)
            view.gravity = Gravity.CENTER
            NotificationCenter.listenEmojiLoading(view)
            ScaleStateListAnimator.apply(view)
            view.setOnClickListener { edit.text?.insert(edit.selectionEnd.coerceAtLeast(0), symbol) }
            emoji.addView(view, LinearLayout.LayoutParams(0, dp(40f), 1f))
        }
        bar.addView(emoji, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 40, 10f, 2f, 10f, 0f))
        answerRow.gravity = Gravity.CENTER_VERTICAL
        answerText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
        answerText.setTextColor(ClipPage.accent())
        answerText.maxLines = 1
        answerText.ellipsize = TextUtils.TruncateAt.END
        answerRow.addView(answerText, LinearLayout.LayoutParams(0, LayoutHelper.WRAP_CONTENT, 1f))
        answerRow.addView(button(R.drawable.msg_close, getString(R.string.Cancel)) { stopWriting() }, LayoutHelper.createLinear(34, 30))
        bar.addView(answerRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 18f, 0f, 8f, 0f))
        row.gravity = Gravity.BOTTOM
        edit.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
        edit.setTextColor(themed(Theme.key_chat_messagePanelText))
        edit.setHintColor(themed(Theme.key_chat_messagePanelHint))
        edit.setHintText(getString(R.string.NgramClipsWrite))
        edit.setCursorColor(ClipPage.accent())
        edit.background = null
        edit.setPadding(0, dp(9f), 0, dp(10f))
        edit.maxLines = 5
        edit.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        edit.filters = arrayOf(InputFilter.LengthFilter(4096))
        // the hint is drawn from the edge of the field whatever its padding is
        val field = FrameLayout(context)
        field.background = Theme.createRoundRectDrawable(dp(20f), themed(Theme.key_windowBackgroundGray))
        field.addView(edit, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.CENTER_VERTICAL, 16f, 0f, 16f, 0f))
        row.addView(field, LinearLayout.LayoutParams(0, LayoutHelper.WRAP_CONTENT, 1f))
        send = host.button(R.drawable.ic_send, getString(R.string.Send)) { send() }
        send.background = Theme.createRoundRectDrawable(dp(20f), ClipPage.accent())
        row.addView(send, LayoutHelper.createLinear(40, 40, 8f, 0f, 0f, 0f))
        bar.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 12f, 6f, 12f, 8f))
        note.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
        note.typeface = AndroidUtilities.bold()
        note.setTextColor(ClipPage.accent())
        note.gravity = Gravity.CENTER
        note.background = Theme.createRoundRectDrawable(dp(22f), themed(Theme.key_windowBackgroundGray))
        ScaleStateListAnimator.apply(note, .03f, 1.2f)
        bar.addView(note, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 12f, 8f, 12f, 8f))
        bar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> post(::fitList) }
        addView(bar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM))
        addView(header(), LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, HEADER.toInt(), Gravity.TOP))
        visibility = GONE
    }

    // the sheet wears the theme of the app: here one reads and writes as in a chat
    private fun themed(key: Int) = Theme.getColor(key)

    private fun button(icon: Int, about: String, press: (View) -> Unit) = host.button(icon, about, press).apply {
        setColorFilter(themed(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.SRC_IN)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun header(): View {
        top.setBackgroundColor(themed(Theme.key_windowBackgroundWhite))
        val grip = View(context)
        grip.background = Theme.createRoundRectDrawable(dp(2f), themed(Theme.key_sheet_scrollUp))
        top.addView(grip, LayoutHelper.createFrame(36, 4f, Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0f, 7f, 0f, 0f))
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17f)
        title.typeface = AndroidUtilities.bold()
        title.setTextColor(themed(Theme.key_windowBackgroundWhiteBlackText))
        title.maxLines = 1
        title.ellipsize = TextUtils.TruncateAt.END
        top.addView(title, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.LEFT or Gravity.CENTER_VERTICAL, 18f, 6f, 186f, 0f))
        buttons.addView(button(R.drawable.outline_header_search, getString(R.string.NgramClipsFindComment)) { startSearch() }, LayoutHelper.createLinear(44, 44))
        buttons.addView(button(R.drawable.msg_list, getString(R.string.NgramClipsOrder), ::chooseOrder), LayoutHelper.createLinear(44, 44))
        buttons.addView(button(R.drawable.msg_openin, getString(R.string.NgramClipsOpenChat)) { openChat() }, LayoutHelper.createLinear(44, 44))
        buttons.addView(button(R.drawable.msg_close, getString(R.string.Close)) { close() }, LayoutHelper.createLinear(44, 44))
        top.addView(buttons, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 44f, Gravity.RIGHT or Gravity.CENTER_VERTICAL, 0f, 6f, 4f, 0f))

        findRow.gravity = Gravity.CENTER_VERTICAL
        findRow.visibility = GONE
        find.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
        find.setTextColor(themed(Theme.key_windowBackgroundWhiteBlackText))
        find.setHintTextColor(themed(Theme.key_windowBackgroundWhiteHintText))
        find.hint = getString(R.string.NgramClipsFindComment)
        find.background = Theme.createRoundRectDrawable(dp(19f), themed(Theme.key_windowBackgroundGray))
        find.setPadding(dp(16f), 0, dp(16f), 0)
        find.isSingleLine = true
        find.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        find.setOnEditorActionListener { _, _, _ ->
            AndroidUtilities.hideKeyboard(find)
            true
        }
        find.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(text: Editable?) {
                if (query == null) return
                query = text.toString().trim()
                AndroidUtilities.cancelRunOnUIThread(lookUp)
                AndroidUtilities.runOnUIThread(lookUp, 350)
            }
        })
        findRow.addView(find, LinearLayout.LayoutParams(0, dp(38f), 1f))
        findRow.addView(button(R.drawable.msg_close, getString(R.string.Cancel)) { stopSearch() }, LayoutHelper.createLinear(44, 44))
        top.addView(findRow, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 44f, Gravity.CENTER_VERTICAL, 14f, 6f, 4f, 0f))
        top.setOnTouchListener { _, event ->
            pull(event)
            true
        }
        return top
    }

    // the finger that moves the sheet

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var grabbed = 0f
    private var pulled = false
    private var tracker: VelocityTracker? = null

    /** The list has nothing above, so a finger that goes down takes the sheet along. */
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                pulled = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = event.rawY - downY
                val inList = event.y > top.bottom && event.y < bar.top + bar.translationY
                if (inList && dy > slop && dy > kotlin.math.abs(event.rawX - downX) * 1.5f && !list.canScrollVertically(-1)) {
                    pull(event, true)
                    return true
                }
            }
        }
        return super.onInterceptTouchEvent(event)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (tracker != null) pull(event)
        return true
    }

    private fun pull(event: MotionEvent, start: Boolean = false) {
        if (start || event.actionMasked == MotionEvent.ACTION_DOWN) {
            stop()
            grabbed = event.rawY - place
            downY = event.rawY
            pulled = start
            tracker?.recycle()
            tracker = VelocityTracker.obtain()
        }
        // the sheet moves under the finger, so the place is taken on the screen
        val moved = MotionEvent.obtain(event).apply { setLocation(event.rawX, event.rawY) }
        tracker?.addMovement(moved)
        moved.recycle()
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (kotlin.math.abs(event.rawY - downY) > slop) pulled = true
                if (pulled) move((event.rawY - grabbed).coerceAtLeast(0f))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracker?.computeCurrentVelocity(1000)
                val speed = tracker?.yVelocity ?: 0f
                tracker?.recycle()
                tracker = null
                if (!pulled) {
                    // a tap on the header: up to the whole screen and back
                    if (event.actionMasked == MotionEvent.ACTION_UP && event.y < top.bottom && query == null) {
                        wide = !wide
                        settle(0f)
                    }
                    return
                }
                val aim = place + speed * .12f
                val low = if (keyboard) 0f else rest
                when {
                    aim > low + (height - low) * .4f -> close(speed)
                    keyboard -> settle(speed)
                    else -> {
                        wide = aim < rest / 2f
                        settle(speed)
                    }
                }
            }
        }
    }

    private fun settle(speed: Float) = slide(if (wide || keyboard) 0f else rest, speed, null)

    private fun move(y: Float) {
        place = y
        translationY = y
        val shift = minOf(y, rest)
        // what is at the bottom of the sheet stays at the bottom of the screen
        bar.translationY = -shift
        empty.translationY = (dp(HEADER) - shift) / 2f
        progress.translationY = empty.translationY
        host.onComments(if (height == 0) 0f else 1f - ((y - rest) / (height - rest).coerceAtLeast(1f)).coerceIn(0f, 1f))
    }

    /** Under the field is the bar of the system: the comments must not be seen through it. */
    override fun drawChild(canvas: android.graphics.Canvas, child: View, drawingTime: Long): Boolean {
        val done = super.drawChild(canvas, child, drawingTime)
        if (child === bar && paddingBottom > 0) canvas.drawRect(0f, bar.y + bar.height, width.toFloat(), bar.y + bar.height + paddingBottom, floor)
        return done
    }

    private val floor = android.graphics.Paint().apply { color = themed(Theme.key_windowBackgroundWhite) }

    /** The last comment must be seen above the field wherever the sheet is. */
    private fun fitList() {
        val shift = if (wide || keyboard) 0 else rest.toInt()
        val bottom = shift + (if (bar.visibility == VISIBLE) bar.height else 0) + dp(8f)
        if (list.paddingBottom != bottom) list.setPadding(0, 0, 0, bottom)
    }

    private fun stop() {
        animator?.cancel()
        springing = false
        springDone = null
    }

    private fun slide(to: Float, speed: Float, done: (() -> Unit)?) {
        stop()
        fitList()
        if (IosStyle.moves()) {
            spring.snap(place)
            spring.velocity = speed
            spring.target = to
            springDone = done
            springing = true
            last = 0L
            postOnAnimation(tick)
            return
        }
        animator = ValueAnimator.ofFloat(place, to).apply {
            duration = 280
            interpolator = CubicBezierInterpolator.EASE_OUT_QUINT
            addUpdateListener { move(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                private var stopped = false
                override fun onAnimationCancel(animation: Animator) {
                    stopped = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!stopped) done?.invoke()
                }
            })
            start()
        }
    }

    private var last = 0L
    private val tick = object : Runnable {
        override fun run() {
            if (!springing) return
            val now = System.nanoTime()
            val more = spring.step(if (last == 0L) .016f else (now - last) / 1e9f)
            last = now
            // the sheet has nothing below its lower edge, so it does not swing over the top
            move(spring.value.coerceAtLeast(0f))
            if (more) {
                postOnAnimation(this)
                return
            }
            springing = false
            springDone?.also { springDone = null }?.invoke()
        }
    }

    /** The height of the whole sheet and how much of it the video takes. */
    fun setRest(value: Float) {
        if (rest == value) return
        rest = value
        if (isOpen && !springing && animator?.isRunning != true && tracker == null) post { if (isOpen) settle(0f) }
    }

    /** The keyboard, or the bar of the system, takes this much of the bottom. */
    fun setSpace(size: Int) {
        if (paddingBottom != size) setPadding(0, 0, 0, size)
        val up = size > dp(100f)
        if (keyboard == up) return
        keyboard = up
        if (isOpen) settle(0f)
    }

    fun open(new: Clip) {
        if (isOpen && clip === new) return
        isOpen = true
        wide = ClipsConfig.commentsWide
        if (clip !== new) {
            keepDraft()
            forget()
            clip = new
            edit.setText(drafts[draftKey(new)] ?: "")
            edit.setSelection(edit.length())
        }
        for (id in OBSERVED) host.notificationCenter.addObserver(this, id)
        visibility = VISIBLE
        AndroidUtilities.setLightNavigationBar(host.parentActivity, AndroidUtilities.computePerceivedBrightness(themed(Theme.key_windowBackgroundWhite)) > .7f)
        move(layoutParams.height.toFloat())
        settle(0f)
        if (root == null) findRoot()
        if (all.isEmpty()) load()
        show()
    }

    fun close(speed: Float = 0f) {
        if (!isOpen) return
        isOpen = false
        keepDraft()
        AndroidUtilities.setLightNavigationBar(host.parentActivity, false)
        unsubscribe()
        AndroidUtilities.hideKeyboard(edit)
        AndroidUtilities.hideKeyboard(find)
        edit.clearFocus()
        stopSearch()
        slide(height.toFloat(), speed) { visibility = GONE }
    }

    /** The back button: out of the search and out of an answer first, then out of the comments. */
    fun back() {
        if (query != null) stopSearch() else if (edited != null || answered != null) stopWriting() else close()
    }

    private fun unsubscribe() {
        for (id in OBSERVED) host.notificationCenter.removeObserver(this, id)
    }

    fun destroy() {
        stop()
        keepDraft()
        AndroidUtilities.cancelRunOnUIThread(lookUp)
        unsubscribe()
        forget()
    }

    private fun draftKey(clip: Clip) = clip.dialog to clip.id

    /** What was begun and not sent waits for the next time, until the app is closed. */
    private fun keepDraft() {
        val clip = clip ?: return
        if (edited != null) return
        val text = edit.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) drafts.remove(draftKey(clip)) else drafts[draftKey(clip)] = text
    }

    private fun forget() {
        generation++
        requests.forEach { ConnectionsManager.getInstance(host.currentAccount).cancelRequest(it, true) }
        requests.clear()
        root = null
        discussion = null
        group = 0
        opened.clear()
        unfolded.clear()
        fresh = 0
        total = 0
        clear()
        stopWriting()
        showPill()
        list.adapter?.notifyDataSetChanged()
    }

    private fun clear() {
        all.clear()
        byId.clear()
        items = emptyList()
        loading = false
        ended = false
        failed = false
    }

    /** From the beginning: in another order, or after a failure. */
    private fun again() {
        generation++
        clear()
        if (root == null) findRoot()
        load()
        show()
        list.scrollToPosition(0)
    }

    private fun ask(request: TLObject, done: (TLObject?) -> Unit) {
        val current = generation
        requests.add(ConnectionsManager.getInstance(host.currentAccount).sendRequest(request) { response, _ ->
            AndroidUtilities.runOnUIThread { if (current == generation) done(response) }
        })
    }

    private fun post(clip: Clip) = clip.messages.firstOrNull { it.messageOwner.replies?.comments == true } ?: clip.messages.first()

    private fun findRoot() {
        val clip = clip ?: return
        if (clip.replies == null) return
        val request = TLRPC.TL_messages_getDiscussionMessage()
        request.peer = host.messagesController.getInputPeer(clip.dialog)
        request.msg_id = post(clip).id
        ask(request) { response ->
            val result = response as? TLRPC.TL_messages_discussionMessage
            val message = result?.messages?.lastOrNull() ?: return@ask
            host.messagesController.putUsers(result.users, false)
            host.messagesController.putChats(result.chats, false)
            discussion = result
            root = MessageObject(host.currentAccount, message, false, false).also {
                it.messageOwner.isThreadMessage = true
                group = -it.dialogId
            }
            if (group > 0) host.messagesController.loadFullChat(group, host.classGuid, false)
            show()
        }
    }

    private fun load() {
        val clip = clip ?: return
        if (loading || ended || failed || clip.replies == null) return
        loading = true
        val order = ClipsConfig.commentOrder
        val request = TLRPC.TL_messages_getReplies()
        request.peer = host.messagesController.getInputPeer(clip.dialog)
        request.msg_id = post(clip).id
        request.limit = PAGE
        val last = all.lastOrNull { it.id > 0 }
        if (order == OLDEST) {
            request.offset_id = (last?.id ?: 0) + 1
            request.add_offset = -PAGE
        } else {
            request.offset_id = last?.id ?: 0
        }
        ask(request) { response ->
            loading = false
            val result = response as? TLRPC.messages_Messages
            if (result == null) {
                failed = true
                show()
                return@ask
            }
            host.messagesController.putUsers(result.users, false)
            host.messagesController.putChats(result.chats, false)
            total = maxOf(result.count, result.messages.size, total)
            val more = result.messages.filter { it !is TLRPC.TL_messageEmpty && it.id !in byId }.map { MessageObject(host.currentAccount, it, false, true) }
            ended = more.isEmpty() || result.messages.size < PAGE / 2
            for (message in if (order == OLDEST) more.sortedBy { it.id } else more) {
                all.add(message)
                byId[message.id] = message
            }
            show()
            // the best are looked for among more than one page
            if (order == POPULAR && !ended && all.size < PAGE * 3) load()
        }
    }

    // search

    private fun startSearch() {
        if (clip?.replies == null) return
        query = ""
        title.visibility = GONE
        buttons.visibility = GONE
        findRow.visibility = VISIBLE
        find.setText("")
        find.requestFocus()
        AndroidUtilities.showKeyboard(find)
        show()
    }

    private fun stopSearch() {
        if (query == null) return
        query = null
        searches++
        searching = false
        found.clear()
        AndroidUtilities.cancelRunOnUIThread(lookUp)
        AndroidUtilities.hideKeyboard(find)
        find.clearFocus()
        title.visibility = VISIBLE
        buttons.visibility = VISIBLE
        findRow.visibility = GONE
        show()
    }

    private val lookUp = Runnable { search(true) }

    private fun search(new: Boolean) {
        val text = query ?: return
        val root = root
        if (new) {
            searches++
            searching = false
            found.clear()
            foundAll = false
            list.scrollToPosition(0)
        }
        if (searching || foundAll || text.isEmpty() || root == null) {
            show()
            return
        }
        searching = true
        val current = searches
        val request = TLRPC.TL_messages_search()
        request.peer = host.messagesController.getInputPeer(-group)
        request.q = text
        request.top_msg_id = root.id
        request.flags = request.flags or 2
        request.saved_reaction = null
        request.filter = TLRPC.TL_inputMessagesFilterEmpty()
        request.offset_id = found.lastOrNull()?.id ?: 0
        request.limit = PAGE
        ask(request) { response ->
            if (current != searches) return@ask
            searching = false
            val result = response as? TLRPC.messages_Messages
            if (result != null) {
                host.messagesController.putUsers(result.users, false)
                host.messagesController.putChats(result.chats, false)
                val known = found.mapTo(HashSet()) { it.id }
                result.messages.filter { it !is TLRPC.TL_messageEmpty && it.id !in known && it.id != root.id }.mapTo(found) { byId[it.id] ?: MessageObject(host.currentAccount, it, false, true) }
            }
            foundAll = result == null || result.messages.size < PAGE / 2
            show()
        }
        show()
    }

    // what the list shows

    /** A comment, or with [more] the line that opens and closes the answers to [head]. */
    private class Item(val message: MessageObject?, val head: MessageObject, val inside: Boolean, val more: Int = 0)

    /** The comment that this one answers; none when it answers the post. */
    private fun answeredBy(message: MessageObject): MessageObject? {
        val to = message.messageOwner.reply_to?.reply_to_msg_id ?: return null
        return if (to == 0 || to == root?.id || to == message.id) null else byId[to]
    }

    private fun head(message: MessageObject): MessageObject? {
        var at = answeredBy(message) ?: return null
        for (i in 0 until 60) at = answeredBy(at) ?: return at
        return at
    }

    private fun arrange(): List<Item> {
        if (query != null) return found.map { Item(it, it, false) }
        val popular = ClipsConfig.commentOrder == POPULAR
        if (!ClipsConfig.threads) return (if (popular) all.sortedByDescending { likes(it) } else all).map { Item(it, it, false) }
        val answers = HashMap<MessageObject, ArrayList<MessageObject>>()
        val heads = ArrayList<MessageObject>()
        for (message in all) {
            val head = head(message)
            if (head == null) heads.add(message) else answers.getOrPut(head) { ArrayList() }.add(message)
        }
        if (popular) heads.sortByDescending { likes(it) * 2 + (answers[it]?.size ?: 0) }
        val result = ArrayList<Item>(all.size + heads.size)
        for (head in heads) {
            result.add(Item(head, head, false))
            // one that is still being sent has no number of its own yet
            val under = answers[head]?.sortedBy { if (it.id > 0) it.id else Int.MAX_VALUE } ?: continue
            val open = head.id in opened
            (if (open) under else under.take(FIRST)).mapTo(result) { Item(it, head, true) }
            if (under.size > FIRST) result.add(Item(null, head, true, if (open) 0 else under.size - FIRST))
        }
        return result
    }

    private fun show() {
        items = arrange()
        list.adapter?.notifyDataSetChanged()
        val none = clip?.replies == null
        title.text = when {
            none -> getString(R.string.CommentsTitle)
            total > 0 -> LocaleController.formatPluralString("Comments", total)
            else -> LocaleController.formatPluralString("Comments", clip?.replies?.replies ?: 0)
        }
        val busy = if (query != null) searching else loading
        progress.visibility = if (busy && items.isEmpty()) VISIBLE else GONE
        empty.visibility = if (!busy && items.isEmpty() && query != "") VISIBLE else GONE
        empty.text = getString(
            when {
                query != null -> R.string.NgramClipsNothingFound
                none -> R.string.NgramClipsNoComments
                failed -> R.string.NgramClipsLoadFailed
                else -> R.string.NgramClipsFirstComment
            },
        )
        showBar()
    }

    private fun showPill() {
        pill.visibility = if (fresh > 0) VISIBLE else GONE
        if (fresh > 0) pill.text = LocaleController.formatString(R.string.NgramClipsNewComments, fresh)
    }

    private fun likes(message: MessageObject) = message.messageOwner.reactions?.results?.sumOf { it.count } ?: 0

    /** Who may write: everyone, only the members, or nobody from here. */
    private fun showBar() {
        val chat = if (group > 0) host.messagesController.getChat(group) else null
        val paid = group > 0 && host.messagesController.getSendPaidMessagesStars(-group) > 0
        val mustJoin = chat != null && ChatObject.isNotInChat(chat) && chat.join_to_send
        val can = chat != null && !paid && !mustJoin && ChatObject.canSendMessages(chat) && ChatObject.canSendPlain(chat)
        bar.visibility = if (clip?.replies == null || root == null || query != null) GONE else VISIBLE
        row.visibility = if (can) VISIBLE else GONE
        emoji.visibility = if (can && ClipsConfig.quickEmoji && edited == null) VISIBLE else GONE
        answerRow.visibility = if (can && (answered != null || edited != null)) VISIBLE else GONE
        note.visibility = if (can) GONE else VISIBLE
        fitList()
        if (can || chat == null) return
        note.text = getString(if (mustJoin) R.string.NgramClipsJoinChat else R.string.NgramClipsOpenChat)
        note.setOnClickListener {
            if (mustJoin) host.messagesController.addUserToChat(group, host.userConfig.currentUser, 0, null, host) { showBar() } else openChat()
        }
    }

    private val canWrite get() = row.visibility == VISIBLE && bar.visibility == VISIBLE

    private fun chooseOrder(anchor: View) {
        val options = ItemOptions.makeOptions(host.fragmentView as ViewGroup, null, anchor)
        for ((value, name) in listOf(POPULAR to R.string.NgramClipsPopularFirst, NEWEST to R.string.NgramClipsNewFirst, OLDEST to R.string.NgramClipsOldFirst)) {
            options.addChecked(ClipsConfig.commentOrder == value, getString(name)) {
                if (ClipsConfig.commentOrder == value) return@addChecked
                ClipsConfig.commentOrder = value
                again()
            }
        }
        options.addGap()
        options.addChecked(ClipsConfig.threads, getString(R.string.NgramClipsThreads)) {
            ClipsConfig.threads = !ClipsConfig.threads
            show()
        }
        options.show()
    }

    // writing

    private fun answer(message: MessageObject) {
        if (edited != null) stopWriting()
        answered = message
        answerText.text = LocaleController.formatString(R.string.NgramClipsAnswerTo, author(message).first)
        write()
    }

    private fun change(message: MessageObject) {
        keepDraft()
        answered = null
        edited = message
        answerText.text = getString(R.string.NgramClipsEditing)
        edit.setText(message.messageOwner.message)
        edit.setSelection(edit.length())
        write()
    }

    private fun write() {
        showBar()
        edit.requestFocus()
        AndroidUtilities.showKeyboard(edit)
    }

    private fun stopWriting() {
        if (edited != null) edit.setText(clip?.let { drafts[draftKey(it)] } ?: "")
        edited = null
        answered = null
        showBar()
    }

    private fun send() {
        val root = root ?: return
        val text = arrayOf<CharSequence>(AndroidUtilities.getTrimmedString(edit.text))
        if (text[0].isEmpty()) {
            AndroidUtilities.shakeView(edit)
            return
        }
        val entities = MediaDataController.getInstance(host.currentAccount).getEntities(text, true)
        val old = edited
        if (old != null) {
            host.sendMessagesHelper.editMessage(old, text[0].toString(), true, host, entities, 0, 0)
            stopWriting()
        } else {
            host.sendMessagesHelper.sendMessage(
                SendMessagesHelper.SendMessageParams.of(text[0].toString(), -group, answered ?: root, root, null, true, entities, null, null, true, 0, 0, null, false),
            )
            clip?.let { Taste.of(host.currentAccount).learn(it, .8f) }
            edit.setText("")
            clip?.let { drafts.remove(draftKey(it)) }
            stopWriting()
        }
        AndroidUtilities.hideKeyboard(edit)
    }

    private fun openChat(at: MessageObject? = null) {
        val clip = clip ?: return
        val root = root
        val found = discussion
        if (root == null || found == null) {
            host.openPost(clip)
            return
        }
        val arguments = android.os.Bundle()
        arguments.putLong("chat_id", group)
        arguments.putInt("message_id", at?.id ?: 1)
        arguments.putInt("unread_count", found.unread_count)
        val chat = ChatActivity(arguments)
        val messages = ArrayList(found.messages.map { MessageObject(host.currentAccount, it, true, true) })
        chat.setThreadMessages(messages, host.messagesController.getChat(clip.channel), post(clip).id, found.read_inbox_max_id, found.read_outbox_max_id, null)
        host.presentFragment(chat)
    }

    override fun didReceivedNotification(id: Int, account: Int, vararg args: Any?) {
        when (id) {
            NotificationCenter.didReceiveNewMessages -> {
                val root = root ?: return
                if (args[0] != -group || args[2] as Boolean) return
                val new = (args[1] as List<*>).filterIsInstance<MessageObject>().filter {
                    it.id !in byId && (it.replyTopMsgId == root.id || it.messageOwner.reply_to?.reply_to_msg_id == root.id)
                }
                if (new.isEmpty()) return
                val oldest = ClipsConfig.commentOrder == OLDEST
                val away = if (oldest) list.canScrollVertically(1) else list.canScrollVertically(-1)
                for (message in new) {
                    byId[message.id] = message
                    // the later pages are still to come: there it would stand in the middle of them
                    if (!oldest) all.add(0, message) else if (ended || message.isOut) all.add(message) else byId.remove(message.id)
                }
                total += new.size
                clip?.replies?.let { it.replies += new.size }
                val mine = new.lastOrNull { it.isOut }
                mine?.let { head(it) }?.let { opened.add(it.id) }
                if (mine == null && away && query == null) fresh += new.size
                show()
                showPill()
                if (mine != null && query == null) items.indexOfFirst { it.message === mine }.let { if (it >= 0) manager.scrollToPositionWithOffset(it, dp(60f)) }
                host.refreshPages()
            }
            NotificationCenter.messageReceivedByServer -> {
                val message = byId.remove(args[0] as Int) ?: return
                byId[args[1] as Int] = message
                if (opened.remove(args[0] as Int)) opened.add(args[1] as Int)
                list.adapter?.notifyDataSetChanged()
            }
            NotificationCenter.didUpdateReactions -> {
                if (args[0] != -group) return
                val message = byId[args[1] as Int] ?: return
                (args[2] as? TLRPC.TL_messageReactions)?.let { MessageObject.updateReactions(message.messageOwner, it) }
                list.adapter?.notifyDataSetChanged()
            }
            NotificationCenter.replaceMessagesObjects -> {
                if (args[0] != -group) return
                var changed = false
                for (new in (args[1] as List<*>).filterIsInstance<MessageObject>()) {
                    val at = all.indexOfFirst { it.id == new.id }
                    if (at < 0) continue
                    all[at] = new
                    byId[new.id] = new
                    changed = true
                }
                if (changed) show()
            }
            NotificationCenter.messagesDeleted -> {
                if (args[1] != group) return
                val gone = (args[0] as List<*>).mapNotNull { byId.remove(it as Int) }.toSet()
                if (gone.isEmpty()) return
                all.removeAll(gone)
                found.removeAll(gone)
                total = maxOf(0, total - gone.size)
                clip?.replies?.let { it.replies = maxOf(0, it.replies - gone.size) }
                if (answered in gone || edited in gone) stopWriting()
                show()
                host.refreshPages()
            }
        }
    }

    /** The name and the user or the chat that has written it. */
    private fun author(message: MessageObject): Pair<String, TLObject?> {
        val id = message.fromChatId
        if (id > 0) {
            val user = host.messagesController.getUser(id)
            return (UserObject.getUserName(user) ?: "") to user
        }
        val chat = host.messagesController.getChat(-id)
        return (chat?.title ?: "") to chat
    }

    private fun like(message: MessageObject) {
        val reaction = host.quickReaction(group) ?: return
        if (message.id <= 0) return
        val mine = message.choosenReactions.firstOrNull { !it.isStar }
        message.selectReaction(mine ?: reaction, false, false)
        host.sendMessagesHelper.sendReaction(message, message.choosenReactions, mine ?: reaction, false, true, host) {}
        list.adapter?.notifyDataSetChanged()
    }

    private fun jump(to: MessageObject) {
        head(to)?.let { if (opened.add(it.id)) show() }
        val at = items.indexOfFirst { it.message === to }
        if (at < 0) return
        flashed = to.id
        manager.scrollToPositionWithOffset(at, dp(60f))
        list.adapter?.notifyItemChanged(at)
    }

    private fun menu(view: View, message: MessageObject): Boolean {
        val chat = host.messagesController.getChat(group)
        val sent = message.id > 0
        val free = !host.messagesController.isPeerNoForwards(-group) && !message.messageOwner.noforwards
        val text = message.messageOwner.message
        val link = clip?.let(host::link)
        ItemOptions.makeOptions(host.fragmentView as ViewGroup, null, view)
            .addIf(canWrite && sent, R.drawable.menu_reply, getString(R.string.Reply)) { answer(message) }
            .addIf(free && !text.isNullOrEmpty(), R.drawable.msg_copy, getString(R.string.Copy)) {
                AndroidUtilities.addToClipboard(text)
                BulletinFactory.of(host).createCopyBulletin(getString(R.string.TextCopied)).show()
            }
            .addIf(link != null && sent, R.drawable.msg_link, getString(R.string.CopyLink)) {
                AndroidUtilities.addToClipboard("$link?comment=${message.id}")
                BulletinFactory.of(host).createCopyLinkBulletin().show()
            }
            .addIf(!text.isNullOrEmpty(), R.drawable.msg_translate, getString(R.string.TranslateMessage)) { host.translate(message) }
            .addIf(sent, R.drawable.msg_openin, getString(R.string.NgramClipsOpenChat)) { openChat(message) }
            .addIf(canWrite && sent && message.isOut && !text.isNullOrEmpty() && message.canEditMessage(chat), R.drawable.msg_edit, getString(R.string.Edit)) { change(message) }
            .addIf(!message.isOut && sent, R.drawable.msg_report, getString(R.string.ReportChat), true) { ReportBottomSheet.openMessage(host, message) }
            .addIf(sent && message.canDeleteMessage(false, chat), R.drawable.msg_delete, getString(R.string.Delete), true) { delete(message) }
            .show()
        return true
    }

    private fun delete(message: MessageObject) {
        val dialog = AlertDialog.Builder(context)
            .setTitle(getString(R.string.Delete))
            .setMessage(getString(R.string.NgramClipsDeleteComment))
            .setPositiveButton(getString(R.string.Delete)) { _, _ -> host.messagesController.deleteMessages(arrayListOf(message.id), null, null, -group, 0, true, 0) }
            .setNegativeButton(getString(R.string.Cancel), null)
            .create()
        host.showDialog(dialog)
        dialog.redPositive()
    }

    private fun openMedia(message: MessageObject) {
        if (!message.isPhoto && !message.isVideo && !message.isGif) {
            openChat(message)
            return
        }
        PhotoViewer.getInstance().setParentActivity(host)
        PhotoViewer.getInstance().openPhoto(message, null, -group, 0, 0, PhotoViewer.EmptyPhotoViewerProvider())
    }

    private inner class Comments : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = items.size
        override fun getItemViewType(position: Int) = if (items[position].message != null) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder = object : RecyclerView.ViewHolder(if (type == 0) Row() else MoreRow()) {}
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val item = items[position]
            (holder.itemView as? Row)?.bind(item) ?: (holder.itemView as MoreRow).bind(item)
        }
    }

    /** Shows the rest of the answers, or takes them away again. */
    private inner class MoreRow : TextView(host.context) {
        init {
            layoutParams = RecyclerView.LayoutParams(LayoutHelper.MATCH_PARENT, dp(34f))
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
            typeface = AndroidUtilities.bold()
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(64f), 0, dp(16f), 0)
            setTextColor(themed(Theme.key_windowBackgroundWhiteBlueText))
        }

        fun bind(item: Item) {
            text = if (item.more > 0) LocaleController.formatString(R.string.NgramClipsShowAnswers, item.more) else getString(R.string.NgramClipsHideAnswers)
            setOnClickListener {
                val id = item.head.id
                if (!opened.remove(id)) opened.add(id)
                show()
                // after a long branch is closed the comment it hung on must not be lost
                if (id !in opened) items.indexOfFirst { it.message === item.head }.let { at -> if (at in 0 until manager.findFirstVisibleItemPosition()) list.scrollToPosition(at) }
            }
        }
    }

    /** One comment: the face, the name with the time, the text, and the heart at the right edge. */
    private inner class Row : FrameLayout(host.context) {
        private val avatar = BackupImageView(context)
        private val column = LinearLayout(context)
        private val name = small(13f)
        private val badge = small(11f)
        private val time = small(12f)
        private val quote = LinearLayout(context)
        private val quoted = small(13f)
        private val quoteText = small(13f)
        private val text = FeedPostTextView(context, null)
        private val fold = small(14f)
        private val mediaBox = FrameLayout(context)
        private val media = BackupImageView(context)
        private val play = ImageView(context)
        private val reply = small(13f)
        private val like = LinearLayout(context)
        private val heart = ImageView(context)
        private val count = small(12f)
        private var message: MessageObject? = null
        private val glow = Paint()
        private var glowing: ValueAnimator? = null

        init {
            layoutParams = RecyclerView.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT)
            setPadding(0, dp(8f), 0, dp(4f))
            setWillNotDraw(false)
            val gray = themed(Theme.key_windowBackgroundWhiteGrayText)
            avatar.setOnClickListener { message?.let { host.presentFragment(ProfileActivity.of(it.fromChatId)) } }
            addView(avatar)
            column.orientation = LinearLayout.VERTICAL

            val names = LinearLayout(context)
            names.gravity = Gravity.CENTER_VERTICAL
            name.typeface = AndroidUtilities.bold()
            // a long name gives way to what stands after it
            names.addView(name, LinearLayout.LayoutParams(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0f))
            badge.typeface = AndroidUtilities.bold()
            badge.text = getString(R.string.NgramClipsAuthor)
            badge.setTextColor(ClipPage.accent())
            badge.setPadding(dp(6f), dp(1f), dp(6f), dp(1f))
            badge.background = Theme.createRoundRectDrawable(dp(8f), ColorUtils.setAlphaComponent(ClipPage.accent(), 30))
            names.addView(badge, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 6f, 0f, 0f, 0f))
            time.setTextColor(gray)
            names.addView(time, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 6f, 0f, 0f, 0f))
            column.addView(names, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))

            quote.orientation = LinearLayout.VERTICAL
            quote.setPadding(dp(9f), dp(3f), dp(8f), dp(4f))
            quoted.typeface = AndroidUtilities.bold()
            quote.addView(quoted)
            quoteText.setTextColor(themed(Theme.key_windowBackgroundWhiteBlackText))
            quote.addView(quoteText)
            quote.setOnClickListener { message?.let(::answeredBy)?.let(::jump) }
            column.addView(quote, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0f, 4f, 0f, 2f))

            val link = themed(Theme.key_windowBackgroundWhiteLinkText)
            text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
            text.setTextColor(themed(Theme.key_windowBackgroundWhiteBlackText))
            text.setLinkTextColor(link)
            text.setAccentColor(link)
            text.includeFontPadding = false
            NotificationCenter.listenEmojiLoading(text)
            text.setMonoCopier { span -> message?.let { host.links.copyMono(it, span) } }
            text.setOnLinkPressListener { span -> message?.let { host.links.onClick(text, it, null, span) } }
            text.setOnLinkLongPressListener { span -> message?.let { host.links.onLongClick(text, it, null, span) } }
            text.setOnClickListener { pressed() }
            text.setOnLongClickListener { held() }
            column.addView(text, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0f, 3f, 0f, 0f))
            fold.typeface = AndroidUtilities.bold()
            fold.setTextColor(gray)
            fold.text = getString(R.string.NgramClipsMore)
            fold.setPadding(0, dp(3f), dp(12f), dp(3f))
            fold.setOnClickListener {
                message?.let { unfolded.add(it.id) }
                text.maxLines = Int.MAX_VALUE
                requestLayout()
            }
            column.addView(fold, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT))

            media.setRoundRadius(dp(12f))
            mediaBox.addView(media, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
            play.setImageResource(R.drawable.ic_play)
            play.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
            play.scaleType = ImageView.ScaleType.CENTER_INSIDE
            play.setPadding(dp(9f), dp(9f), dp(9f), dp(9f))
            play.background = Theme.createRoundRectDrawable(dp(20f), 0x80000000.toInt())
            mediaBox.addView(play, LayoutHelper.createFrame(40, 40, Gravity.CENTER))
            mediaBox.setOnClickListener { message?.let(::openMedia) }
            mediaBox.setOnLongClickListener { held() }
            column.addView(mediaBox, LayoutHelper.createLinear(160, 160, 0f, 5f, 0f, 0f))

            reply.typeface = AndroidUtilities.bold()
            reply.text = getString(R.string.Reply)
            reply.setTextColor(gray)
            reply.setPadding(0, dp(5f), dp(16f), dp(5f))
            reply.setOnClickListener { pressed() }
            column.addView(reply, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT))
            addView(column)

            like.orientation = LinearLayout.VERTICAL
            like.gravity = Gravity.CENTER_HORIZONTAL
            like.contentDescription = getString(R.string.NgramClipsLike)
            like.setPadding(0, dp(12f), 0, dp(6f))
            like.setOnClickListener { message?.let(::like) }
            ScaleStateListAnimator.apply(like)
            heart.scaleType = ImageView.ScaleType.FIT_CENTER
            like.addView(heart, LayoutHelper.createLinear(20, 20))
            count.gravity = Gravity.CENTER
            like.addView(count, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 2f, 0f, 0f))
            addView(like, LayoutHelper.createFrame(48, LayoutHelper.WRAP_CONTENT, Gravity.TOP or Gravity.RIGHT))
            setOnClickListener { pressed() }
            setOnLongClickListener { held() }
        }

        private fun small(size: Float) = TextView(host.context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        private fun pressed() {
            if (canWrite) message?.takeIf { it.id > 0 }?.let(::answer)
        }

        private fun held() = message?.let { menu(column, it) } ?: false

        /** A long comment is cut, and says so. */
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            super.onMeasure(widthSpec, heightSpec)
            val long = text.visibility == VISIBLE && text.maxLines == FOLD && (text.layout?.lineCount ?: 0) > FOLD
            if (long != (fold.visibility == VISIBLE)) {
                fold.visibility = if (long) VISIBLE else GONE
                super.onMeasure(widthSpec, heightSpec)
            }
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            if (glow.alpha > 0 && glowing != null) canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glow)
        }

        /** The answered message: tinted, with a stripe on the left. */
        private fun quoteBackground(tint: Int): LayerDrawable {
            val radius = dp(5f).toFloat()
            val back = GradientDrawable().apply { setColor(ColorUtils.setAlphaComponent(tint, 26)); cornerRadius = radius }
            val stripe = GradientDrawable().apply { setColor(tint); cornerRadii = floatArrayOf(radius, radius, 0f, 0f, 0f, 0f, radius, radius) }
            return LayerDrawable(arrayOf(back, stripe)).apply {
                setLayerGravity(1, Gravity.LEFT or Gravity.FILL_VERTICAL)
                setLayerWidth(1, dp(3f))
            }
        }

        private fun flash() {
            glowing?.cancel()
            glow.color = ClipPage.accent()
            glowing = ValueAnimator.ofInt(60, 0).apply {
                duration = 1400
                addUpdateListener {
                    glow.alpha = it.animatedValue as Int
                    invalidate()
                }
                start()
            }
        }

        fun bind(item: Item) {
            val new = item.message ?: return
            val same = message === new
            message = new
            if (flashed == new.id) {
                flashed = 0
                flash()
            } else if (!same) {
                glowing?.cancel()
                glowing = null
            }
            // answers stand to the right of what they answer and have smaller faces
            val left = if (item.inside) 64f else 16f
            val face = if (item.inside) 26 else 36
            avatar.setRoundRadius(dp(face / 2f))
            avatar.layoutParams = LayoutHelper.createFrame(face, face.toFloat(), Gravity.TOP or Gravity.LEFT, left, 2f, 0f, 0f)
            column.layoutParams = LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.TOP or Gravity.LEFT, left + face + 12f, 0f, 50f, 0f)

            val (who, from) = author(new)
            val drawable = AvatarDrawable()
            if (from is TLRPC.User) drawable.setInfo(host.currentAccount, from) else if (from is TLRPC.Chat) drawable.setInfo(host.currentAccount, from)
            avatar.setForUserOrChat(from, drawable)
            name.setTextColor(nameColor(new.fromChatId))
            val to = answeredBy(new)
            // inside a branch it is clear what is answered, unless it is another answer
            name.text = if (item.inside && to != null && to !== item.head) "$who › ${author(to).first}" else who
            badge.visibility = if (new.fromChatId == clip?.dialog) VISIBLE else GONE
            val sending = new.id < 0 || new.isSending
            time.text = when {
                new.isSendError -> getString(R.string.NgramClipsNotSent)
                sending -> getString(R.string.NgramClipsSending)
                else -> LocaleController.stringForMessageListDate(new.messageOwner.date.toLong()) + if (new.messageOwner.edit_date != 0 && !new.messageOwner.edit_hide) " · ${getString(R.string.EditedMessage)}" else ""
            }

            quote.visibility = if (to != null && !item.inside) VISIBLE else GONE
            if (to != null && !item.inside) {
                val tint = nameColor(to.fromChatId)
                quote.background = quoteBackground(tint)
                quoted.setTextColor(tint)
                quoted.text = author(to).first
                quoteText.text = Emoji.replaceEmoji(to.messageOwner.message?.ifEmpty { null } ?: to.messageText ?: "", quoteText.paint.fontMetricsInt, false)
            }
            if (!same) {
                val written = !new.messageOwner.message.isNullOrEmpty()
                val picture = picture(new)
                text.visibility = if (written || picture == null) VISIBLE else GONE
                text.maxLines = if (new.id in unfolded) Int.MAX_VALUE else FOLD
                text.setPostText(if (written) host.format(new, text.paint.fontMetricsInt) else new.messageText, new.messageOwner.noforwards)
                mediaBox.visibility = if (picture != null) VISIBLE else GONE
                if (picture != null) {
                    val (w, h) = size(new)
                    mediaBox.layoutParams = LayoutHelper.createLinear(w, h, 0f, 5f, 0f, 0f)
                    media.setImage(picture, "${w}_$h", null as ImageLocation?, null, 0, new)
                    play.visibility = if (new.isVideo || new.isGif) VISIBLE else GONE
                } else media.setImageDrawable(null)
            }
            reply.visibility = if (canWrite && !sending) VISIBLE else GONE
            val liked = new.choosenReactions.any { !it.isStar }
            heart.setImageResource(if (liked) R.drawable.media_like_active else R.drawable.media_like)
            heart.setColorFilter(if (liked) ClipPage.HEART else themed(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.SRC_IN)
            val likes = likes(new)
            count.setTextColor(if (liked) ClipPage.HEART else themed(Theme.key_windowBackgroundWhiteGrayText))
            count.visibility = if (likes > 0) VISIBLE else INVISIBLE
            count.text = LocaleController.formatShortNumber(likes, null)
            like.visibility = if (sending) INVISIBLE else VISIBLE
        }

        private fun nameColor(id: Long) = themed(Theme.keys_avatar_nameInMessage[AvatarDrawable.getColorIndex(id).coerceIn(0, Theme.keys_avatar_nameInMessage.size - 1)])

        /** In the proportions of the picture, inside of a square. */
        private fun size(message: MessageObject): Pair<Int, Int> {
            if (message.isSticker || message.isAnimatedSticker) return 112 to 112
            val photo = FileLoader.getClosestPhotoSizeWithSize(message.photoThumbs, 320) ?: return 160 to 160
            if (photo.w <= 0 || photo.h <= 0) return 160 to 160
            val scale = 190f / maxOf(photo.w, photo.h)
            return (photo.w * scale).toInt().coerceAtLeast(72) to (photo.h * scale).toInt().coerceAtLeast(72)
        }

        private fun picture(message: MessageObject): ImageLocation? {
            if (message.isSticker || message.isAnimatedSticker) {
                val document = message.document ?: return null
                return ImageLocation.getForDocument(FileLoader.getClosestPhotoSizeWithSize(document.thumbs, 320), document) ?: ImageLocation.getForDocument(document)
            }
            if (!message.isPhoto && !message.isVideo && !message.isGif) return null
            val size = FileLoader.getClosestPhotoSizeWithSize(message.photoThumbs, 320) ?: return null
            return ImageLocation.getForObject(size, message.photoThumbsObject)
        }
    }

    companion object {
        const val POPULAR = 0
        const val NEWEST = 1
        const val OLDEST = 2
        private const val PAGE = 40
        private const val HEADER = 58f

        /** So many answers are seen without asking for them, and so many lines of a long comment. */
        private const val FIRST = 1
        private const val FOLD = 9
        private val QUICK = arrayOf("❤️", "🔥", "😂", "😍", "👏", "😮", "😢", "👍")
        private val drafts = HashMap<Pair<Long, Int>, String>()
        private val OBSERVED = intArrayOf(
            NotificationCenter.didReceiveNewMessages, NotificationCenter.messageReceivedByServer, NotificationCenter.didUpdateReactions,
            NotificationCenter.replaceMessagesObjects, NotificationCenter.messagesDeleted,
        )
    }
}
