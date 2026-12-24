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
import android.graphics.PorterDuff
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.Emoji
import org.telegram.messenger.ChatObject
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
import org.telegram.ui.ProfileActivity
import org.telegram.ui.ReportBottomSheet

/** The comments of a clip in a panel over it: the video goes on above them. */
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
    private var shown: List<MessageObject> = emptyList()
    private var total = 0
    private var loading = false
    private var ended = false
    private var order = NEWEST
    private var answered: MessageObject? = null

    private val title = TextView(context)
    private val list = RecyclerView(context)
    private val manager = LinearLayoutManager(context)
    private val empty = TextView(context)
    private val progress = RadialProgressView(context)
    private val bar = LinearLayout(context)
    private val emoji = LinearLayout(context)
    private val answerRow = LinearLayout(context)
    private val answerText = TextView(context)
    private val row = LinearLayout(context)
    private val edit = EditTextCaption(context, null)
    private val send: ImageView
    private val note = TextView(context)
    private var animator: ValueAnimator? = null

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
        list.setPadding(0, 0, 0, dp(8f))
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(view: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && manager.findLastVisibleItemPosition() >= shown.size - 8) load()
                if (kotlin.math.abs(dy) > dp(6f) && edit.isFocused && view.scrollState == RecyclerView.SCROLL_STATE_DRAGGING) AndroidUtilities.hideKeyboard(edit)
            }
        })
        val body = LinearLayout(context)
        body.orientation = LinearLayout.VERTICAL
        body.addView(header(), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 58))
        val middle = FrameLayout(context)
        middle.setBackgroundColor(themed(Theme.key_windowBackgroundGray))
        middle.addView(list, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        empty.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
        empty.setTextColor(themed(Theme.key_windowBackgroundWhiteGrayText))
        empty.gravity = Gravity.CENTER
        middle.addView(empty, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.CENTER, 32f, 0f, 32f, 0f))
        progress.setProgressColor(ClipPage.accent())
        middle.addView(progress, LayoutHelper.createFrame(40, 40, Gravity.CENTER))
        body.addView(middle, LinearLayout.LayoutParams(LayoutHelper.MATCH_PARENT, 0, 1f))

        bar.orientation = LinearLayout.VERTICAL
        for (symbol in QUICK) {
            val view = TextView(context)
            view.text = org.telegram.messenger.Emoji.replaceEmoji(symbol, view.paint.fontMetricsInt.also { view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 24f) }, false)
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
        answerRow.addView(button(R.drawable.msg_close, getString(R.string.Cancel)) { answer(null) }, LayoutHelper.createLinear(34, 30))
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
        body.addView(bar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
        addView(body, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        visibility = View.GONE
    }

    // the panel wears the theme of the app: here one reads and writes as in a chat
    private fun themed(key: Int) = Theme.getColor(key)

    private fun button(icon: Int, about: String, press: (View) -> Unit) = host.button(icon, about, press).apply {
        setColorFilter(themed(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.SRC_IN)
    }

    /** Takes a finger that pulls the panel down. */
    @SuppressLint("ClickableViewAccessibility")
    private fun header(): View {
        val header = FrameLayout(context)
        val grip = View(context)
        grip.background = Theme.createRoundRectDrawable(dp(2f), themed(Theme.key_sheet_scrollUp))
        header.addView(grip, LayoutHelper.createFrame(36, 4f, Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0f, 7f, 0f, 0f))
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
        title.typeface = AndroidUtilities.bold()
        title.setTextColor(themed(Theme.key_windowBackgroundWhiteBlackText))
        title.maxLines = 1
        header.addView(title, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.LEFT or Gravity.CENTER_VERTICAL, 18f, 6f, 150f, 0f))
        val buttons = LinearLayout(context)
        buttons.addView(button(R.drawable.msg_list, getString(R.string.NgramClipsOrder), ::chooseOrder), LayoutHelper.createLinear(44, 44))
        buttons.addView(button(R.drawable.msg_openin, getString(R.string.NgramClipsOpenChat)) { openChat() }, LayoutHelper.createLinear(44, 44))
        buttons.addView(button(R.drawable.msg_close, getString(R.string.Close)) { close() }, LayoutHelper.createLinear(44, 44))
        header.addView(buttons, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 44f, Gravity.RIGHT or Gravity.CENTER_VERTICAL, 0f, 6f, 4f, 0f))
        var from = 0f
        var tracker: VelocityTracker? = null
        header.setOnTouchListener { _, event ->
            // the header moves with the panel, so the place is taken on the screen
            val moved = android.view.MotionEvent.obtain(event).apply { setLocation(event.rawX, event.rawY) }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    animator?.cancel()
                    from = event.rawY - translationY
                    tracker = VelocityTracker.obtain()
                }
                MotionEvent.ACTION_MOVE -> place((event.rawY - from).coerceAtLeast(0f))
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    tracker?.computeCurrentVelocity(1000)
                    val fast = tracker?.yVelocity ?: 0f
                    tracker?.recycle()
                    tracker = null
                    if (fast > dp(700f) || translationY > height * .35f && fast > -dp(300f)) close() else slide(0f, null)
                }
            }
            tracker?.addMovement(moved)
            moved.recycle()
            true
        }
        return header
    }

    private fun place(y: Float) {
        translationY = y
        host.onComments(if (height == 0) 0f else 1f - (y / height).coerceIn(0f, 1f))
    }

    private fun slide(to: Float, done: (() -> Unit)?) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(translationY, to).apply {
            duration = 280
            interpolator = CubicBezierInterpolator.EASE_OUT_QUINT
            addUpdateListener { place(it.animatedValue as Float) }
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

    /** The keyboard, or the bar of the system, takes this much of the bottom. */
    fun setSpace(size: Int) {
        if (paddingBottom != size) setPadding(0, 0, 0, size)
    }

    fun open(new: Clip) {
        if (isOpen && clip === new) return
        isOpen = true
        if (clip !== new) {
            forget()
            clip = new
            edit.setText("")
        }
        host.notificationCenter.addObserver(this, NotificationCenter.didReceiveNewMessages)
        host.notificationCenter.addObserver(this, NotificationCenter.messageReceivedByServer)
        host.notificationCenter.addObserver(this, NotificationCenter.didUpdateReactions)
        host.notificationCenter.addObserver(this, NotificationCenter.messagesDeleted)
        visibility = View.VISIBLE
        AndroidUtilities.setLightNavigationBar(host.parentActivity, AndroidUtilities.computePerceivedBrightness(themed(Theme.key_windowBackgroundWhite)) > .7f)
        val size = layoutParams.height
        place(size.toFloat())
        translationY = size.toFloat()
        slide(0f, null)
        if (root == null) findRoot()
        if (all.isEmpty()) load()
        show()
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        AndroidUtilities.setLightNavigationBar(host.parentActivity, false)
        unsubscribe()
        AndroidUtilities.hideKeyboard(edit)
        edit.clearFocus()
        slide(height.toFloat()) { visibility = View.GONE }
    }

    private fun unsubscribe() {
        for (id in intArrayOf(NotificationCenter.didReceiveNewMessages, NotificationCenter.messageReceivedByServer, NotificationCenter.didUpdateReactions, NotificationCenter.messagesDeleted)) {
            host.notificationCenter.removeObserver(this, id)
        }
    }

    fun destroy() {
        animator?.cancel()
        unsubscribe()
        forget()
    }

    private fun forget() {
        generation++
        requests.forEach { ConnectionsManager.getInstance(host.currentAccount).cancelRequest(it, true) }
        requests.clear()
        root = null
        discussion = null
        group = 0
        all.clear()
        byId.clear()
        shown = emptyList()
        total = 0
        loading = false
        ended = false
        answer(null)
        list.adapter?.notifyDataSetChanged()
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
            showBar()
        }
    }

    private fun load() {
        val clip = clip ?: return
        if (loading || ended || clip.replies == null) {
            show()
            return
        }
        loading = true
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
                ended = true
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

    private fun show() {
        shown = if (order == POPULAR) all.sortedByDescending { score(it) } else all.toList()
        list.adapter?.notifyDataSetChanged()
        val none = clip?.replies == null
        title.text = when {
            none -> getString(R.string.CommentsTitle)
            total > 0 -> LocaleController.formatPluralString("Comments", total)
            else -> LocaleController.formatPluralString("Comments", clip?.replies?.replies ?: 0)
        }
        progress.visibility = if (loading && shown.isEmpty()) View.VISIBLE else View.GONE
        empty.visibility = if (!loading && shown.isEmpty()) View.VISIBLE else View.GONE
        empty.text = getString(if (none) R.string.NgramClipsNoComments else R.string.NgramClipsFirstComment)
        showBar()
    }

    private fun score(message: MessageObject) = likes(message) * 2 + (message.messageOwner.replies?.replies ?: 0)

    private fun likes(message: MessageObject) = message.messageOwner.reactions?.results?.sumOf { it.count } ?: 0

    /** Who may write: everyone, only the members, or nobody from here. */
    private fun showBar() {
        val chat = if (group > 0) host.messagesController.getChat(group) else null
        val paid = group > 0 && host.messagesController.getSendPaidMessagesStars(-group) > 0
        val mustJoin = chat != null && ChatObject.isNotInChat(chat) && chat.join_to_send
        val can = chat != null && !paid && !mustJoin && ChatObject.canSendMessages(chat) && ChatObject.canSendPlain(chat)
        bar.visibility = if (clip?.replies == null || root == null) View.GONE else View.VISIBLE
        row.visibility = if (can) View.VISIBLE else View.GONE
        emoji.visibility = row.visibility
        answerRow.visibility = if (can && answered != null) View.VISIBLE else View.GONE
        note.visibility = if (can) View.GONE else View.VISIBLE
        if (can || chat == null) return
        note.text = getString(if (mustJoin) R.string.NgramClipsJoinChat else R.string.NgramClipsOpenChat)
        note.setOnClickListener {
            if (mustJoin) host.messagesController.addUserToChat(group, host.userConfig.currentUser, 0, null, host) { showBar() } else openChat()
        }
    }

    private fun chooseOrder(anchor: View) {
        val options = ItemOptions.makeOptions(host.fragmentView as ViewGroup, null, anchor)
        for ((value, name) in listOf(POPULAR to R.string.NgramClipsPopularFirst, NEWEST to R.string.NgramClipsNewFirst, OLDEST to R.string.NgramClipsOldFirst)) {
            options.addChecked(order == value, getString(name)) {
                if (order == value) return@addChecked
                order = value
                generation++
                all.clear()
                byId.clear()
                ended = false
                loading = false
                if (root == null) findRoot()
                load()
                show()
                list.scrollToPosition(0)
            }
        }
        options.show()
    }

    private fun answer(message: MessageObject?) {
        answered = message
        if (message != null) {
            answerText.text = LocaleController.formatString(R.string.NgramClipsAnswerTo, author(message).first)
            edit.requestFocus()
            AndroidUtilities.showKeyboard(edit)
        }
        answerRow.visibility = if (message != null) View.VISIBLE else View.GONE
    }

    private fun send() {
        val root = root ?: return
        val text = arrayOf<CharSequence>(AndroidUtilities.getTrimmedString(edit.text))
        if (text[0].isEmpty()) {
            AndroidUtilities.shakeView(edit)
            return
        }
        val entities = MediaDataController.getInstance(host.currentAccount).getEntities(text, true)
        host.sendMessagesHelper.sendMessage(
            SendMessagesHelper.SendMessageParams.of(text[0].toString(), -group, answered ?: root, root, null, true, entities, null, null, true, 0, 0, null, false),
        )
        clip?.let { Taste.of(host.currentAccount).learn(it, .8f) }
        edit.setText("")
        answer(null)
        AndroidUtilities.hideKeyboard(edit)
    }

    private fun openChat() {
        val clip = clip ?: return
        val root = root
        val found = discussion
        if (root == null || found == null) {
            host.openPost(clip)
            return
        }
        val arguments = android.os.Bundle()
        arguments.putLong("chat_id", group)
        arguments.putInt("message_id", 1)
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
                val mine = (args[1] as List<*>).filterIsInstance<MessageObject>().filter {
                    it.id !in byId && (it.replyTopMsgId == root.id || it.messageOwner.reply_to?.reply_to_msg_id == root.id)
                }
                if (mine.isEmpty()) return
                for (message in mine) {
                    byId[message.id] = message
                    if (order == OLDEST) all.add(message) else all.add(0, message)
                }
                total += mine.size
                clip?.replies?.let { it.replies += mine.size }
                show()
                if (order != POPULAR && mine.any { it.isOut }) list.scrollToPosition(if (order == OLDEST) shown.size - 1 else 0)
                host.refreshPages()
            }
            NotificationCenter.messageReceivedByServer -> {
                val message = byId.remove(args[0] as Int) ?: return
                byId[args[1] as Int] = message
                list.adapter?.notifyDataSetChanged()
            }
            NotificationCenter.didUpdateReactions -> {
                if (args[0] != -group) return
                val message = byId[args[1] as Int] ?: return
                (args[2] as? TLRPC.TL_messageReactions)?.let { MessageObject.updateReactions(message.messageOwner, it) }
                list.adapter?.notifyDataSetChanged()
            }
            NotificationCenter.messagesDeleted -> {
                if (args[1] != group) return
                val gone = (args[0] as List<*>).mapNotNull { byId.remove(it as Int) }
                if (gone.isEmpty()) return
                all.removeAll(gone.toSet())
                total = maxOf(0, total - gone.size)
                show()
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

    private fun menu(view: View, message: MessageObject): Boolean {
        val free = !host.messagesController.isPeerNoForwards(-group) && !message.messageOwner.noforwards
        val text = message.messageOwner.message
        ItemOptions.makeOptions(host.fragmentView as ViewGroup, null, view)
            .addIf(row.visibility == View.VISIBLE && message.id > 0, R.drawable.menu_reply, getString(R.string.Reply)) { answer(message) }
            .addIf(free && !text.isNullOrEmpty(), R.drawable.msg_copy, getString(R.string.Copy)) {
                AndroidUtilities.addToClipboard(text)
                BulletinFactory.of(host).createCopyBulletin(getString(R.string.TextCopied)).show()
            }
            .addIf(!text.isNullOrEmpty(), R.drawable.msg_translate, getString(R.string.TranslateMessage)) { host.translate(message) }
            .addIf(!message.isOut && message.id > 0, R.drawable.msg_report, getString(R.string.ReportChat), true) { ReportBottomSheet.openMessage(host, message) }
            .show()
        return true
    }

    private inner class Comments : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = shown.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder = object : RecyclerView.ViewHolder(Row()) {}
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = (holder.itemView as Row).bind(shown[position])
    }

    /** A message as in a chat: the others on the left with their faces, one's own on the right. */
    private inner class Row : FrameLayout(host.context) {
        private val avatar = BackupImageView(context)
        private val bubble = LinearLayout(context)
        private val name = small(14f)
        private val quote = LinearLayout(context)
        private val quoted = small(13f)
        private val quoteText = small(13f)
        private val text = FeedPostTextView(context, null)
        private val media = BackupImageView(context)
        private val time = small(12f)
        private val reply = small(13f)
        private val chip = LinearLayout(context)
        private val heart = ImageView(context)
        private val count = small(13f)
        private var message: MessageObject? = null

        init {
            layoutParams = RecyclerView.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT)
            setPadding(dp(8f), dp(3f), dp(8f), dp(3f))
            avatar.setRoundRadius(dp(18f))
            avatar.setOnClickListener { message?.let { host.presentFragment(ProfileActivity.of(it.fromChatId)) } }
            addView(avatar, LayoutHelper.createFrame(36, 36, Gravity.BOTTOM or Gravity.LEFT))
            bubble.orientation = LinearLayout.VERTICAL
            bubble.minimumWidth = dp(196f)
            bubble.setPadding(dp(11f), dp(6f), dp(9f), dp(6f))
            name.typeface = AndroidUtilities.bold()
            bubble.addView(name, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT))
            quote.orientation = LinearLayout.VERTICAL
            quote.setPadding(dp(9f), dp(3f), dp(8f), dp(4f))
            quoted.typeface = AndroidUtilities.bold()
            quote.addView(quoted)
            quote.addView(quoteText)
            quote.setOnClickListener {
                val to = message?.messageOwner?.reply_to?.reply_to_msg_id ?: return@setOnClickListener
                val at = shown.indexOfFirst { it.id == to }
                if (at >= 0) list.smoothScrollToPosition(at)
            }
            bubble.addView(quote, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0f, 3f, 0f, 3f))
            text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
            text.includeFontPadding = false
            NotificationCenter.listenEmojiLoading(text)
            text.setMonoCopier { span -> message?.let { host.links.copyMono(it, span) } }
            text.setOnLinkPressListener { span -> message?.let { host.links.onClick(text, it, null, span) } }
            text.setOnLinkLongPressListener { span -> message?.let { host.links.onLongClick(text, it, null, span) } }
            text.setOnClickListener { pressed() }
            text.setOnLongClickListener { message?.let { menu(bubble, it) } ?: false }
            bubble.addView(text, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0f, 2f, 0f, 0f))
            media.setRoundRadius(dp(10f))
            bubble.addView(media, LayoutHelper.createLinear(160, 160, 0f, 4f, 0f, 0f))

            val under = LinearLayout(context)
            under.gravity = Gravity.CENTER_VERTICAL
            chip.gravity = Gravity.CENTER
            chip.setPadding(dp(8f), 0, dp(8f), 0)
            chip.contentDescription = getString(R.string.NgramClipsLike)
            chip.setOnClickListener { message?.let(::like) }
            ScaleStateListAnimator.apply(chip)
            heart.scaleType = ImageView.ScaleType.FIT_CENTER
            chip.addView(heart, LayoutHelper.createLinear(16, 16))
            count.typeface = AndroidUtilities.bold()
            chip.addView(count, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 5f, 0f, 0f, 0f))
            under.addView(chip, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 26))
            reply.typeface = AndroidUtilities.bold()
            reply.text = getString(R.string.Reply)
            reply.setPadding(dp(12f), dp(4f), dp(12f), dp(4f))
            reply.setOnClickListener { pressed() }
            under.addView(reply, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT))
            under.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            under.addView(time, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM, 4, 0, 0, 0))
            bubble.addView(under, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 5f, 0f, 0f))
            addView(bubble, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.TOP or Gravity.LEFT, 43f, 0f, 34f, 0f))
            bubble.setOnClickListener { pressed() }
            bubble.setOnLongClickListener { message?.let { menu(bubble, it) } ?: false }
        }

        /** The colours and the side of the bubble. */
        private fun dress(out: Boolean, author: Int) {
            val large = dp(16f).toFloat()
            val small = dp(5f).toFloat()
            bubble.background = GradientDrawable().apply {
                setColor(themed(if (out) Theme.key_chat_outBubble else Theme.key_chat_inBubble))
                cornerRadii = floatArrayOf(large, large, large, large, if (out) small else large, if (out) small else large, if (out) large else small, if (out) large else small)
            }
            (bubble.layoutParams as LayoutParams).apply {
                gravity = Gravity.TOP or if (out) Gravity.RIGHT else Gravity.LEFT
                leftMargin = dp(if (out) 60f else 43f)
                rightMargin = dp(if (out) 0f else 34f)
            }
            avatar.visibility = if (out) View.GONE else View.VISIBLE
            name.visibility = avatar.visibility
            name.setTextColor(author)
            val ink = themed(if (out) Theme.key_chat_messageTextOut else Theme.key_chat_messageTextIn)
            val link = themed(if (out) Theme.key_chat_messageLinkOut else Theme.key_chat_messageLinkIn)
            text.setTextColor(ink)
            text.setLinkTextColor(link)
            text.setAccentColor(link)
            quoteText.setTextColor(ink)
            time.setTextColor(themed(if (out) Theme.key_chat_outTimeText else Theme.key_chat_inTimeText))
            reply.setTextColor(link)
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

        private fun small(size: Float) = TextView(host.context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        private fun pressed() {
            if (row.visibility == View.VISIBLE) message?.takeIf { it.id > 0 }?.let(::answer)
        }

        fun bind(new: MessageObject) {
            val same = message === new
            message = new
            val (who, from) = author(new)
            val out = new.isOutOwner
            dress(out, nameColor(new.fromChatId))
            val drawable = AvatarDrawable()
            if (from is TLRPC.User) drawable.setInfo(host.currentAccount, from) else if (from is TLRPC.Chat) drawable.setInfo(host.currentAccount, from)
            avatar.setForUserOrChat(from, drawable)
            name.text = if (new.fromChatId == clip?.dialog) "$who · ${getString(R.string.NgramClipsAuthor)}" else who
            val to = new.messageOwner.reply_to?.reply_to_msg_id?.takeIf { it != root?.id }?.let { byId[it] }
            quote.visibility = if (to != null) View.VISIBLE else View.GONE
            if (to != null) {
                val tint = if (out) themed(Theme.key_chat_messageLinkOut) else nameColor(to.fromChatId)
                quote.background = quoteBackground(tint)
                quoted.setTextColor(tint)
                quoted.text = author(to).first
                quoteText.text = Emoji.replaceEmoji(to.messageOwner.message?.ifEmpty { null } ?: to.messageText ?: "", quoteText.paint.fontMetricsInt, false)
            }
            if (!same) {
                val written = !new.messageOwner.message.isNullOrEmpty()
                val picture = picture(new)
                text.visibility = if (written || picture == null) View.VISIBLE else View.GONE
                text.setPostText(if (written) host.format(new, text.paint.fontMetricsInt) else new.messageText, new.messageOwner.noforwards)
                media.visibility = if (picture != null) View.VISIBLE else View.GONE
                if (picture != null) media.setImage(picture, "160_160", null as ImageLocation?, null, 0, new) else media.setImageDrawable(null)
            }
            time.text = if (new.id < 0 || new.isSending) getString(R.string.NgramClipsSending) else LocaleController.stringForMessageListDate(new.messageOwner.date.toLong())
            reply.visibility = if (row.visibility == View.VISIBLE && !out) View.VISIBLE else View.GONE
            val liked = new.choosenReactions.any { !it.isStar }
            heart.setImageResource(if (liked) R.drawable.media_like_active else R.drawable.media_like)
            val likes = likes(new)
            val tint = themed(if (out) Theme.key_chat_messageLinkOut else Theme.key_chat_messageLinkIn)
            chip.background = Theme.createRoundRectDrawable(dp(13f), if (liked) ClipPage.accent() else ColorUtils.setAlphaComponent(tint, 26))
            heart.setColorFilter(if (liked) Color.WHITE else tint, PorterDuff.Mode.SRC_IN)
            count.setTextColor(if (liked) Color.WHITE else tint)
            count.visibility = if (likes > 0) View.VISIBLE else View.GONE
            count.text = LocaleController.formatShortNumber(likes, null)
        }

        private fun nameColor(id: Long) = themed(Theme.keys_avatar_nameInMessage[AvatarDrawable.getColorIndex(id).coerceIn(0, Theme.keys_avatar_nameInMessage.size - 1)])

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

    private companion object {
        const val PAGE = 40
        const val POPULAR = 0
        const val NEWEST = 1
        const val OLDEST = 2
        val QUICK = arrayOf("❤️", "🔥", "😂", "😍", "👏", "😮", "😢", "👍")
    }
}
