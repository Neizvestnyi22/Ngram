/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSmoothScroller
import androidx.recyclerview.widget.RecyclerView
import com.exteragram.messenger.utils.ui.ChatHeaderUiHelper
import org.ngram.admin.Admin
import org.ngram.glass.IosStyle
import org.ngram.guard.GuardMenu
import org.ngram.look.Wall.numbers
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MediaController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.ActionBar.ActionBarMenuItem
import org.telegram.ui.ActionBar.BackDrawable
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.ChatActionCell
import org.telegram.ui.Components.AvatarDrawable
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.ChatAvatarContainer
import org.telegram.ui.Components.ItemOptions
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RecyclerListView
import org.telegram.ui.Components.ScaleStateListAnimator
import org.telegram.ui.Components.SizeNotifierFrameLayout
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl
import org.telegram.ui.Components.chat.layouts.ChatActivityFadeView
import org.telegram.ui.ProfileActivity

/** The wall of [dialog], in the look of a chat. With a [question] a guest is asked for the answer to it at once. */
class WallActivity(private val dialog: Long, private var question: String? = null) : BaseFragment(), NotificationCenter.NotificationCenterDelegate {
    private val me get() = userConfig.clientUserId

    /** The one whose wall it is, or who has dressed up this channel, group or bot. */
    private val own get() = dialog == me || dialog in Looks.places()
    private val common = dialog == Wall.COMMON

    /** Who keeps order here. */
    private val rules get() = if (common) Admin.mine(currentAccount) && Admin.ready else own
    private var loading = true
    private var failed = false

    /** The most liked ones first instead of a talk. */
    private var popular = false

    /** Only the answers to this question are shown. */
    private var only: String? = if (own) question else null

    /** To whom the next words go. */
    private class To(val post: Int, val name: String?, val question: String?, val words: String)
    private var to: To? = null

    private val glass = ChatGlass(glassEngine)
    private lateinit var root: SizeNotifierFrameLayout
    private lateinit var content: FrameLayout
    private lateinit var list: RecyclerListView
    private lateinit var manager: LinearLayoutManager
    private lateinit var pin: Pin
    private lateinit var fade: ChatActivityFadeView
    private lateinit var empty: TextView
    private var plate: ChatAvatarContainer? = null
    private var other: ActionBarMenuItem? = null
    private var bar: WallBar? = null
    private var rows: List<Row> = emptyList()
    private var high = 0
    private var shown = false

    /** What stands in the list: a post, a day, or a word about the wall itself. */
    private class Row(val post: WallCell.Post?, val date: Int = 0)

    override fun onFragmentCreate(): Boolean {
        glassEngine.setGlassInvalidationListener { if (::list.isInitialized) glass.renew(it, root, list) }
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.didSetNewWallpapper)
        load()
        return super.onFragmentCreate()
    }

    override fun didReceivedNotification(id: Int, account: Int, vararg args: Any?) {
        if (id != NotificationCenter.didSetNewWallpapper || fragmentView == null) return
        root.setBackgroundImage(Theme.getCachedWallpaper(), Theme.isWallpaperMotion())
        list.invalidateViews()
    }

    override fun onResume() {
        super.onResume()
        root.onResume()
        AndroidUtilities.requestAdjustResize(parentActivity, classGuid)
        val asked = question
        if (asked != null && !own) {
            question = null
            AndroidUtilities.runOnUIThread({ if (parentActivity != null) answer(asked) }, 350)
        }
    }

    private fun name(who: Long) = messagesController.getUserOrChat(who)?.let { DialogObject.getName(it) }

    internal fun glass(view: View, radius: Int, edge: Int = 0): Drawable =
        glass.panels.create(view, BlurredBackgroundProviderImpl.bottomPanelChatActivity(resourceProvider)).setRadius(radius.toFloat()).setPadding(edge)

    override fun createActionBar(context: Context): ActionBar = ActionBar(context, resourceProvider).apply {
        setAddToContainer(false)
        castShadows = false
        background = null
        setOccupyStatusBar(!AndroidUtilities.isTablet())
        setItemsColor(getThemedColor(Theme.key_actionBarDefaultIcon), false)
        setItemsBackgroundColor(getThemedColor(Theme.key_actionBarDefaultSelector), false)
        setBackButtonDrawable(BackDrawable(false))
        setActionBarMenuOnItemClick(object : ActionBar.ActionBarMenuOnItemClick() {
            override fun onItemClick(id: Int) {
                when (id) {
                    -1 -> if (onBackPressed(true)) finishFragment()
                    ASK -> ask()
                    OWNER -> presentFragment(ProfileActivity.of(dialog))
                    POPULAR -> sort()
                }
            }
        })
    }

    override fun isSupportEdgeToEdge() = true
    override fun drawEdgeNavigationBar() = false
    override fun isLightStatusBar() = ChatHeaderUiHelper.isLightChatStatusBar(actionBar, getThemedColor(Theme.key_windowBackgroundGray))

    override fun onInsetsInternal(view: View, windowInsets: WindowInsetsCompat): WindowInsetsCompat {
        // the part of the keyboard that the window has not given way to
        val place = IntArray(2).also(view::getLocationInWindow)
        val below = if (view.height == 0) 0 else (view.rootView.height - place[1] - view.height).coerceAtLeast(0)
        val low = maxOf(windowInsets.getInsets(WindowInsetsCompat.Type.ime()).bottom, windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom)
        content.setPadding(0, 0, 0, (low - below).coerceAtLeast(0))
        list.post(::room)
        return super.onInsetsInternal(view, windowInsets)
    }

    override fun createView(context: Context): View {
        Theme.createChatResources(context, false)
        root = object : SizeNotifierFrameLayout(context) {
            override fun isStatusBarVisible() = false
            override fun isActionBarVisible() = false

            override fun onUpdateBackgroundDrawable(drawable: Drawable?) {
                super.onUpdateBackgroundDrawable(drawable)
                glass.paper(drawable, measuredWidth, measuredHeight)
                if (::fade.isInitialized) fade.invalidate()
            }

            override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
                super.onSizeChanged(w, h, oldW, oldH)
                glass.size(w, h)
            }
        }
        root.setBackgroundImage(Theme.getCachedWallpaper(), Theme.isWallpaperMotion())
        content = FrameLayout(context).apply { clipToPadding = false }
        root.addView(content, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))

        manager = LinearLayoutManager(context).apply { stackFromEnd = true }
        list = RecyclerListView(context, resourceProvider).apply {
            layoutManager = manager
            adapter = Posts()
            clipToPadding = false
            itemAnimator = null
            isVerticalScrollBarEnabled = false
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(view: RecyclerView, dx: Int, dy: Int) {
                    // the colours of one's own bubbles depend on where they are on the screen
                    for (i in 0 until view.childCount) (view.getChildAt(i) as? WallCell)?.bubble?.invalidate()
                }

                override fun onScrollStateChanged(view: RecyclerView, state: Int) {
                    if (state == RecyclerView.SCROLL_STATE_DRAGGING) AndroidUtilities.hideKeyboard(parentActivity?.currentFocus)
                }
            })
        }
        glassEngine.addScrolledView(list)
        // it goes on under the system's buttons
        root.addView(list, root.indexOfChild(content), LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        fade = ChatActivityFadeView(context).apply {
            setup(glass.ground)
            ChatHeaderUiHelper.setupChatTopFade(this, actionBar, getThemedColor(Theme.key_windowBackgroundGray), AndroidUtilities.statusBarHeight + ActionBar.getCurrentActionBarHeight() + dp(2f))
            setFadeZoneBottom(AndroidUtilities.navigationBarHeight + dp(60f))
            setFadeHeightBottom(dp(60f))
        }
        root.addView(fade, root.indexOfChild(content), LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))

        empty = words(context, 15f, Theme.key_chat_serviceText).apply {
            gravity = Gravity.CENTER
            setPadding(dp(18f), dp(10f), dp(18f), dp(11f))
            background = Theme.createServiceDrawable(dp(18f), this, root, resourceProvider)
            setOnClickListener { if (own && !Wall.isOpen(dialog)) presentFragment(LookActivity(at = Perk.GUESTS)) }
        }
        content.addView(empty, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.CENTER, 40f, 0f, 40f, 0f))

        if (Wall.isOpen(dialog)) {
            val bar = WallBar(this, content) { text, drafts, sent -> post(text, drafts, sent) }.also { bar = it }
            content.addView(bar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM))
            bar.addOnLayoutChangeListener { _, _, a, _, b, _, _, _, _ ->
                if (high != b - a) {
                    high = b - a
                    list.post(::room)
                }
            }
        }
        pin = Pin(context)
        content.addView(pin, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 48 + 2 * EDGE, Gravity.TOP))
        head(context)
        content.addView(actionBar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat()))
        fragmentView = root
        // a screen that draws under the system's buttons by itself is not told of them otherwise
        ViewCompat.setOnApplyWindowInsetsListener(root, ::onInsetsInternal)
        room()
        refresh()
        return root
    }

    /** The header of a chat: the name in the middle, and the picture beside it or on the button of the menu. */
    private fun head(context: Context) {
        val plate = ChatAvatarContainer(context, null, false, resourceProvider).also { this.plate = it }
        ChatHeaderUiHelper.setupGlassAvatarContainer(plate)
        plate.setOccupyStatusBar(!AndroidUtilities.isTablet())
        actionBar.addView(plate, 0, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT.toFloat(), Gravity.TOP or Gravity.LEFT, ChatHeaderUiHelper.getAvatarContainerLeftMargin(false).toFloat(), 0f, 52f, 0f))
        if (common) plate.avatarImageView.setImageDrawable(AvatarDrawable().apply { setInfo(5, "N", null) }) else {
            messagesController.getUser(dialog)?.let(plate::setUserAvatar) ?: messagesController.getChat(-dialog)?.let(plate::setChatAvatar)
            plate.setOnClickListener { presentFragment(ProfileActivity.of(dialog)) }
        }
        other = actionBar.createMenu().addItem(0, R.drawable.ic_ab_other, resourceProvider).also { item ->
            item.contentDescription = getString(R.string.AccDescrMoreOptions)
            item.addSubItem(POPULAR, R.drawable.msg_reactions, getString(R.string.NgramWallPopular))
            if (!common) item.addSubItem(OWNER, R.drawable.msg_openprofile, getString(R.string.OpenProfile))
            if (common && rules) item.addSubItem(ASK, R.drawable.msg_help, getString(R.string.NgramCommonAsk))
        }
        actionBar.setupGlass(glass.panels, BlurredBackgroundProviderImpl.topPanelChatActivity(resourceProvider), false)
        ChatHeaderUiHelper.applyChatHeaderGlassStyle(actionBar)
        if (IosStyle.chatHeader()) {
            plate.moveAvatarTo(other)
            actionBar.setChatAvatarContainer(plate)
            plate.setActionBar(actionBar)
        }
    }

    /** The posts begin under the header and what is pinned, and end over the field. */
    private fun room() {
        if (!::pin.isInitialized) return
        val top = (if (AndroidUtilities.isTablet()) 0 else AndroidUtilities.statusBarHeight) + ActionBar.getCurrentActionBarHeight()
        (pin.layoutParams as FrameLayout.LayoutParams).let {
            val margin = top - dp(3f)
            if (it.topMargin != margin) {
                it.topMargin = margin
                pin.layoutParams = it
            }
        }
        val above = top + if (pin.visibility == View.VISIBLE) dp(50f) else dp(4f)
        val under = content.paddingBottom + high + dp(4f)
        if (list.paddingTop != above || list.paddingBottom != under) {
            val low = !list.canScrollVertically(1)
            list.setPadding(0, above, 0, under)
            if (low && !popular) end()
        }
    }

    private fun end() {
        if (rows.isNotEmpty()) manager.scrollToPositionWithOffset(rows.size - 1, -100_000)
    }

    private fun sort() {
        popular = !popular
        refresh()
        if (popular) manager.scrollToPositionWithOffset(0, 0) else end()
    }

    private fun load() {
        loading = true
        Wall.load(currentAccount, dialog, true) { got ->
            loading = false
            failed = !got && Wall.of(dialog).isEmpty()
            if (own || common) Wall.seen(dialog)
            refresh()
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun refresh() {
        if (fragmentView == null) return
        val pinned = Wall.rule(dialog, Perk.PIN)?.toIntOrNull()
        val questions = Wall.questions(dialog)
        if (only != null && only !in questions) only = null
        val all = Wall.shown(currentAccount, dialog).map { it.first }
        val known = all.associateBy { it.id }
        val mark = only?.let(Wall::mark)
        val some = all.filter { mark == null || (known[it.reply] ?: it).answer == mark }
            .let { found -> if (popular) found.filter { it.reply == 0 }.sortedWith(compareByDescending<Club.Entry> { it.votes }.thenByDescending { it.id }) else found.sortedBy { it.id } }
        val low = !shown || !list.canScrollVertically(1)
        rows = buildList {
            if (some.isNotEmpty() && mark == null) add(Row(null))
            some.forEachIndexed { i, one ->
                val before = some.getOrNull(i - 1)
                val after = some.getOrNull(i + 1)
                if (!popular && (before == null || day(before) != day(one))) add(Row(null, one.date))
                add(Row(WallCell.Post(one, before != null && close(before, one), after != null && close(one, after), one.id == pinned,
                    if (mark == null) questions.firstOrNull { one.answer == Wall.mark(it) } else null, known[one.reply], one.from == dialog && !common)))
            }
        }
        list.adapter?.notifyDataSetChanged()
        if (rows.isNotEmpty() && low && !popular) end()
        shown = shown || rows.isNotEmpty()

        empty.visibility = if (some.isEmpty()) View.VISIBLE else View.GONE
        empty.text = getString(when {
            !Wall.isOpen(dialog) -> if (own) R.string.NgramWallClosedOwn else R.string.NgramWallClosed
            loading -> R.string.Loading
            failed -> R.string.NgramSyncNoNetwork
            own -> R.string.NgramWallEmptyOwn
            else -> R.string.NgramWallEmpty
        })
        val whose = if (common) null else name(dialog).orEmpty()
        plate?.setTitle(if (whose == null) getString(R.string.NgramCommon) else Looks.name(whose, dialog) ?: whose)
        plate?.setSubtitle(if (common) getString(if (all.isEmpty()) R.string.NgramCommonAbout else R.string.NgramCommonPosts) + (if (all.isEmpty()) "" else " · ${all.size}")
            else getString(R.string.NgramWall) + if (all.isEmpty()) "" else " · ${all.size}")
        pin.set(questions, known[pinned])
        room()
    }

    private fun day(post: Club.Entry) = LocaleController.formatDateChat(post.date.toLong())

    /** They stand together, as in a chat: by one person, within a few minutes, and nothing else between them. */
    private fun close(one: Club.Entry, next: Club.Entry) = !popular && one.from == next.from && next.date - one.date in 0..300 && day(one) == day(next)

    /** The post comes to the middle of the screen and is shown for a moment. */
    private fun jump(id: Int) {
        val at = rows.indexOfFirst { it.post?.entry?.id == id }
        if (at < 0) {
            if (only == null && !popular) return
            only = null
            popular = false
            refresh()
            if (rows.any { it.post?.entry?.id == id }) jump(id)
            return
        }
        val slow = object : LinearSmoothScroller(list.context) {
            override fun calculateDtToFit(start: Int, end: Int, from: Int, to: Int, snap: Int) = (from + to) / 2 - (start + end) / 2
            override fun onStop() {
                super.onStop()
                (list.findViewHolderForAdapterPosition(at)?.itemView as? WallCell)?.flash()
            }
        }
        if (manager.findFirstVisibleItemPosition() - at > 15) manager.scrollToPositionWithOffset(at + 5, 0)
        slow.targetPosition = at
        list.post { manager.startSmoothScroll(slow) }
    }

    private inner class Posts : RecyclerListView.SelectionAdapter() {
        override fun isEnabled(holder: RecyclerView.ViewHolder) = false
        override fun getItemCount() = rows.size
        override fun getItemViewType(at: Int) = if (rows[at].post != null) POST else if (rows[at].date != 0) DAY else ABOUT

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder {
            val view = when (type) {
                POST -> WallCell(parent.context, resourceProvider, root)
                DAY -> ChatActionCell(parent.context, false, resourceProvider)
                else -> FrameLayout(parent.context).apply {
                    addView(words(parent.context, 14f, Theme.key_chat_serviceText).apply {
                        gravity = Gravity.CENTER
                        setPadding(dp(14f), dp(7f), dp(14f), dp(8f))
                        text = getString(if (common) R.string.NgramCommonInfo else R.string.NgramWallInfo)
                        background = Theme.createServiceDrawable(dp(16f), this, root, resourceProvider)
                    }, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.CENTER, 36f, 8f, 36f, 6f))
                }
            }
            view.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            return RecyclerListView.Holder(view)
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, at: Int) {
            val row = rows[at]
            when (val view = holder.itemView) {
                is ChatActionCell -> view.setCustomDate(row.date, false, false)
                is WallCell -> {
                    val post = row.post ?: return
                    view.set(currentAccount, post, WallCell.Does(
                        { like(post.entry) }, { menu(post, it) }, { presentFragment(ProfileActivity.of(post.entry.from)) },
                        { if (post.asked != null) { only = post.asked; refresh(); end() } else post.to?.let { jump(it.id) } },
                    ))
                }
            }
        }
    }

    private fun words(context: Context, size: Float, color: Int) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
        setTextColor(getThemedColor(color))
        ellipsize = TextUtils.TruncateAt.END
    }

    /** What the owner asks and what is pinned, in the place of a pinned message. A touch goes on to the next of them. */
    private inner class Pin(context: Context) : LinearLayout(context) {
        private val title = words(context, 14f, Theme.key_chat_topPanelTitle).apply { typeface = AndroidUtilities.bold(); isSingleLine = true }
        private val said = words(context, 14f, Theme.key_chat_topPanelMessage).apply { isSingleLine = true }
        private val button = words(context, 14f, Theme.key_featuredStickers_buttonText)
        private val close = ImageView(context)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var questions: List<String> = emptyList()
        private var post: Club.Entry? = null
        private var at = 0
        private val count get() = questions.size + if (post != null) 1 else 0

        init {
            gravity = Gravity.CENTER_VERTICAL
            setWillNotDraw(false)
            setPadding(dp(EDGE + 24f), 0, dp(EDGE + 8f), 0)
            background = glass.panels.create(this, BlurredBackgroundProviderImpl.topPanelChatActivity(resourceProvider)).setRadius(dp(20f).toFloat()).setPadding(dp(EDGE.toFloat()))
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                addView(title)
                addView(said)
            }, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f))
            button.apply {
                text = getString(R.string.NgramWallAnswer)
                typeface = AndroidUtilities.bold()
                gravity = Gravity.CENTER
                setPadding(dp(14f), 0, dp(14f), 0)
                background = Theme.createRoundRectDrawable(dp(16f), getThemedColor(Theme.key_featuredStickers_addButton))
                ScaleStateListAnimator.apply(this)
                setOnClickListener { questions.getOrNull(at)?.let(::answer) }
            }
            addView(button, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 32, 10f, 0f, 0f, 0f))
            close.scaleType = ImageView.ScaleType.CENTER
            close.setImageResource(R.drawable.ic_close_white)
            close.setColorFilter(getThemedColor(Theme.key_chat_topPanelClose))
            close.contentDescription = getString(R.string.Close)
            close.setOnClickListener {
                only = null
                refresh()
                end()
            }
            addView(close, LayoutHelper.createLinear(40, 40))
            visibility = GONE
            setOnClickListener { touch() }
        }

        fun set(asks: List<String>, pinned: Club.Entry?) {
            questions = asks
            post = pinned
            visibility = if (count > 0) VISIBLE else GONE
            if (count == 0) return
            only?.let { at = asks.indexOf(it) }
            at = at.coerceIn(0, count - 1)
            show()
        }

        private fun show() {
            val ask = questions.getOrNull(at)
            val answers = if (ask == null) 0 else Wall.of(dialog).count { it.answer == Wall.mark(ask) }
            title.text = if (ask == null) getString(R.string.PinnedMessage) else getString(R.string.NgramLookAsk) + if (answers > 0) " · " + getString(R.string.NgramWallAnswers) + " $answers" else ""
            said.text = (ask ?: post?.let(Wall::line)).orEmpty().replace('\n', ' ')
            button.visibility = if (ask != null && !own && only == null && bar != null) VISIBLE else GONE
            close.visibility = if (only != null) VISIBLE else GONE
            contentDescription = "${title.text}, ${said.text}"
            invalidate()
        }

        private fun touch() {
            val ask = questions.getOrNull(at)
            if (ask == null) {
                post?.let { jump(it.id) }
                if (count > 1) at = 0
                show()
                return
            }
            // the whole of a long question, and what can be done with it
            val options = ItemOptions.makeOptions(this@WallActivity, this, false).setScrimViewBackground(null)
            options.addText(ask, 15).addGap()
            if (!own && bar != null) options.add(R.drawable.menu_reply, getString(R.string.NgramWallAnswer)) { answer(ask) }
            val answers = Wall.of(dialog).any { it.answer == Wall.mark(ask) }
            options.addIf(answers && only != ask, R.drawable.msg_viewreplies, getString(R.string.NgramWallAnswers)) {
                only = ask
                refresh()
                end()
            }
            questions.forEachIndexed { i, one -> if (i != at) options.add(R.drawable.msg_help, one.replace('\n', ' ').let { if (it.length > 34) it.take(33) + "…" else it }) { turn(i) } }
            options.addIf(post != null, R.drawable.msg_pin, getString(R.string.PinnedMessage)) { turn(questions.size) }
            options.show()
        }

        private fun turn(to: Int) {
            if (only != null) {
                only = null
                refresh()
            }
            at = to.coerceIn(0, count - 1)
            show()
            if (at == questions.size) post?.let { jump(it.id) }
        }

        /** As many parts as there are things here, and the one that is shown is brighter. */
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val left = dp(EDGE + 12f).toFloat()
            val whole = dp(32f).toFloat()
            val gap = if (count > 1) dp(2f).toFloat() else 0f
            val part = (whole - gap * (count - 1)) / count
            var top = (height - whole) / 2
            val tone = getThemedColor(Theme.key_chat_topPanelLine)
            repeat(count) { i ->
                paint.color = if (i == at) tone else Theme.multAlpha(tone, .4f)
                canvas.drawRoundRect(left, top, left + dp(2.5f), top + part, dp(1.5f).toFloat(), dp(1.5f).toFloat(), paint)
                top += part + gap
            }
        }
    }

    /** What can be done with a post, beside its bubble. */
    private fun menu(post: WallCell.Post, view: View) {
        val one = post.entry
        val who = name(one.from) ?: one.name
        val pinned = Wall.rule(dialog, Perk.PIN) == one.id.toString()
        val head = one.reply == 0
        AndroidUtilities.hideKeyboard(parentActivity?.currentFocus)
        ItemOptions.makeOptions(this, view, false).setScrimViewBackground(null)
            .setGravity(if (one.from == me) Gravity.RIGHT else Gravity.LEFT)
            .add(if (one.voted) R.drawable.msg_reactions_filled else R.drawable.msg_reactions, getString(R.string.NgramWallLike)) { like(one) }
            .addIf(bar != null, R.drawable.menu_reply, getString(R.string.Reply)) {
                write(To(if (head) one.id else one.reply, if (head) null else who, null, formatString(R.string.NgramWallReplyTo, who) + ": " + Wall.line(one)))
            }
            .addIf(one.text.isNotEmpty(), R.drawable.msg_copy, getString(R.string.Copy)) {
                AndroidUtilities.addToClipboard(one.text)
                BulletinFactory.of(this).createCopyBulletin(getString(R.string.TextCopied)).show()
            }
            .addIf(rules && head, R.drawable.msg_pin, getString(if (pinned) R.string.NgramWallUnpin else R.string.NgramWallPin)) { change(Perk.PIN, if (pinned) null else one.id.toString()) }
            .addIf(rules && one.from != me, R.drawable.msg_archive_hide, getString(R.string.NgramWallHide)) { add(Perk.HIDDEN, one.id.toLong(), if (common) 600 else 80) }
            .addIf(rules && one.from != me, R.drawable.msg_block, getString(R.string.NgramWallShut)) {
                sure(getString(R.string.NgramWallShut), formatString(if (common) R.string.NgramCommonShutSure else R.string.NgramWallShutSure, who), getString(R.string.NgramWallShut)) { add(Perk.SHUT, one.from, if (common) 400 else 60) }
            }
            .addIf(one.from == me, R.drawable.msg_delete, getString(R.string.Delete), true) {
                Club.remove(currentAccount, listOf(one.id) + one.media.map { it.id })
                Wall.drop(dialog, one.id)
                refresh()
            }
            .addIf(one.from != me, R.drawable.msg_report, getString(R.string.ReportChat)) { GuardMenu.report(this, one.from) }
            .show()
    }

    private fun answer(one: String) = write(To(0, null, one, one))

    private fun write(to: To) {
        this.to = to
        bar?.set(to.words, to.question != null)
        bar?.open()
    }

    private fun post(said: String, drafts: List<Pieces.Draft>, sent: (Boolean) -> Unit) {
        val to = to
        val text = if (to?.name != null && to.post != 0 && said.isNotEmpty()) "${to.name}, $said" else said
        Club.post(currentAccount, dialog, text, to?.post ?: 0, to?.question?.let(Wall::mark), drafts) {
            sent(it == Club.Result.DONE)
            if (parentActivity == null) return@post
            if (it == Club.Result.DONE) {
                forget()
                shown = false
                BulletinFactory.of(this).createSimpleBulletin(R.raw.done, getString(R.string.NgramWallDone)).show()
                // Telegram's search finds a new message a moment later
                AndroidUtilities.runOnUIThread({ load() }, 1500)
            } else told(it)
        }
    }

    /** The next words answer nobody. */
    internal fun forget() {
        to = null
        bar?.set(null, false)
    }

    override fun onPause() {
        super.onPause()
        root.onPause()
        bar?.leave()
        RoundPiece.stop()
    }

    override fun onBackPressed(invoked: Boolean): Boolean {
        if (bar?.recording != true) return super.onBackPressed(invoked)
        if (invoked) bar?.cancel()
        return false
    }

    override fun onFragmentDestroy() {
        super.onFragmentDestroy()
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.didSetNewWallpapper)
        bar?.destroy()
        // nothing here shows how to stop it any more
        val music = MediaController.getInstance()
        music.playingMessageObject?.takeIf { it.isVoice && Wall.of(dialog).any { post -> post.media.any { one -> music.isPlayingMessage(one) } } }?.let { music.cleanupPlayer(true, true) }
    }

    private fun like(post: Club.Entry) = agreed {
        Club.vote(currentAccount, post) { if (it == Club.Result.DONE) load() else told(it) }
    }

    private fun add(perk: Perk, number: Long, most: Int) {
        fun with(now: String?) = (now.numbers() + number).distinct().takeLast(most).joinToString(",")
        if (common) decide(perk, ::with) else change(perk, with(Looks.mine(dialog)[perk]))
    }

    /** On the wall of everybody the author decides, and all phones read it with the badges. */
    private fun decide(perk: Perk, made: (String?) -> String?) = Admin.common(perk, {
        if (parentActivity != null) {
            val wrong = when (it) {
                Admin.Result.DONE -> 0
                Admin.Result.HALF -> R.string.NgramVaultUnseen
                Admin.Result.NO_RIGHT -> R.string.NgramAdminNoRight
                Admin.Result.NO_NETWORK -> R.string.NgramSyncNoNetwork
                Admin.Result.FAILED -> R.string.NgramSyncFailed
            }
            if (wrong != 0) BulletinFactory.of(this).createErrorBulletin(getString(wrong)).show()
            refresh()
        }
    }, made)

    /** What everybody is asked: up to three questions, each on a line of its own. */
    private fun ask() = fields(getString(R.string.NgramCommonAsk), getString(R.string.NgramCommonAskInfo), listOf(Field(getString(R.string.NgramLookAsk), 400, needed = false, lines = 3)), start = listOf(Wall.rule(dialog, Perk.ASK))) { (text) ->
        decide(Perk.ASK) { text.trim() }
    }

    /** It is written in the look of the owner, so all phones do it. */
    private fun change(perk: Perk, value: String?) {
        if (common) {
            decide(perk) { value }
            return
        }
        Looks.choose(dialog, perk, value)
        refresh()
        Club.publish(currentAccount, dialog) { if (parentActivity != null && it != Club.Result.DONE) told(it) }
    }

    private companion object {
        const val ASK = 1
        const val OWNER = 2
        const val POPULAR = 3
        const val POST = 0
        const val DAY = 1
        const val ABOUT = 2
        const val EDGE = 5
    }
}
