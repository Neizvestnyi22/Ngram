/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.os.Build
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import org.ngram.voice.CaptionPicker
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ChatObject
import org.telegram.messenger.Emoji
import org.telegram.messenger.FileLoader
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MediaController
import org.telegram.messenger.MediaDataController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.ItemOptions
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RadialProgressView
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble.VisibleReaction
import org.telegram.ui.Components.ReactionsContainerLayout
import org.telegram.ui.Components.ScaleStateListAnimator
import org.telegram.ui.Components.ShareAlert
import org.telegram.ui.Components.TranslateAlert2
import org.telegram.ui.Components.inset.WindowAnimatedInsetsProvider
import org.telegram.ui.LaunchActivity
import org.telegram.ui.NewsLinks
import org.telegram.ui.ReportBottomSheet
import org.telegram.ui.Stories.DarkThemeResourceProvider

/** Posts of channels, one to a screen: two feeds, or one about a single thing, the [focus]. */
class ClipsActivity @JvmOverloads constructor(private val focus: ClipsFeed.Focus? = null) : BaseFragment(), NotificationCenter.NotificationCenterDelegate, WindowAnimatedInsetsProvider.Listener {

    private val feeds = arrayOfNulls<ClipsFeed>(2)
    private var tab = 0
    private lateinit var root: FrameLayout
    private lateinit var pages: RecyclerView
    private lateinit var manager: LinearLayoutManager
    private lateinit var empty: TextView
    private lateinit var progress: RadialProgressView
    private lateinit var refreshing: RadialProgressView
    private lateinit var top: View
    private lateinit var comments: ClipComments
    private val tabs = ArrayList<TextView>()

    /** The posts that the pages know about. */
    private var drawn: List<Clip> = emptyList()
    private val dots = ArrayList<View>()
    private var shown = false
    private var keyboard = 0
    private val loadedChats = HashSet<Long>()

    lateinit var links: NewsLinks
        private set
    var speed = if (ClipsConfig.keepSpeed) ClipsConfig.speed / 100f else 1f
        private set

    /** The video stops at the end of this clip, or at [sleepAt] by the clock of the phone. */
    var sleepAtEnd = false
        private set
    private var sleepAt = 0L
    private var watching = 0L

    /** Where the feed was left the last time, until it has been shown. */
    private var start = -1

    /** The clips here were chosen by the order, so there is something to say about why. */
    val explains get() = tab == 0 && focus?.plain != true
    private lateinit var night: View

    private val feed get() = feeds[tab]!!

    init {
        resourceProvider = DarkThemeResourceProvider()
    }

    override fun onFragmentCreate(): Boolean {
        if (focus == null && ClipsConfig.startAdded) tab = 1
        for (i in 0..1) feeds[i] = ClipsFeed(currentAccount, if (i == 0 && focus != null) focus.plain else i == 1, focus.takeIf { i == 0 }) { reset -> if (i == tab) update(reset) }
        kept?.takeIf { focus == null && ClipsConfig.keepFeed && it.account == currentAccount && it.version == ClipsConfig.version && SystemClock.elapsedRealtime() - it.at < KEEP }?.let {
            tab = it.tab
            start = it.place
            feeds[tab]!!.begin(it.clips)
        }
        if (focus == null) kept = null
        links = NewsLinks(this, resourceProvider) { _, _ -> false }
        MediaDataController.getInstance(currentAccount).loadReactions(false, null)
        for (id in OBSERVED) notificationCenter.addObserver(this, id)
        return super.onFragmentCreate()
    }

    override fun onFragmentDestroy() {
        org.ngram.sync.Sync.maybe(true)
        for (id in OBSERVED) notificationCenter.removeObserver(this, id)
        if (focus == null && fragmentView != null && ClipsConfig.keepFeed) {
            val at = feed.clips.indexOf(current()?.clip)
            // what is far behind is not worth the memory
            val from = (at - 10).coerceAtLeast(0)
            if (at >= 0) kept = Kept(currentAccount, tab, feed.clips.drop(from).take(60), at - from, ClipsConfig.version, SystemClock.elapsedRealtime())
        }
        if (focus == null) feeds[0]?.let { ClipsDigest.maybe(currentAccount, it) }
        LaunchActivity.instance?.rootAnimatedInsetsListener?.unsubscribeFromWindowInsetsAnimation(this)
        AndroidUtilities.removeAdjustResize(parentActivity, classGuid)
        feeds.forEach { it?.close() }
        if (fragmentView != null) {
            comments.destroy()
            forPages { it.release() }
        }
        super.onFragmentDestroy()
    }

    override fun createView(context: Context): View {
        actionBar.setAddToContainer(false)
        root = object : FrameLayout(context) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                // as high as the comments can get; they come up to two thirds at first and are pulled further
                val size = MeasureSpec.getSize(heightSpec)
                comments.layoutParams.height = size - AndroidUtilities.statusBarHeight
                comments.setRest((size - AndroidUtilities.statusBarHeight - size * COMMENTS).coerceAtLeast(0f))
                super.onMeasure(widthSpec, heightSpec)
            }
        }
        root.setBackgroundColor(Color.BLACK)
        fragmentView = root
        pages = RecyclerView(context)
        manager = LinearLayoutManager(context)
        pages.layoutManager = manager
        pages.adapter = Pages()
        drawn = feed.clips.toList()
        pages.itemAnimator = null
        pages.overScrollMode = View.OVER_SCROLL_NEVER
        pages.setItemViewCacheSize(1)
        PagerSnapHelper().attachToRecyclerView(pages)
        pages.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(view: RecyclerView, state: Int) {
                if (state == RecyclerView.SCROLL_STATE_IDLE) select()
            }
        })
        root.addView(pages, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        night = View(context)
        night.setBackgroundColor(0x66140A00)
        night.visibility = View.GONE
        root.addView(night, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        progress = RadialProgressView(context)
        progress.setProgressColor(Color.WHITE)
        root.addView(progress, LayoutHelper.createFrame(48, 48, Gravity.CENTER))
        empty = TextView(context)
        empty.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
        empty.setTextColor(0xB3FFFFFF.toInt())
        empty.gravity = Gravity.CENTER
        empty.setPadding(dp(16f), dp(16f), dp(16f), dp(16f))
        empty.setOnClickListener { refresh() }
        root.addView(empty, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.CENTER, 24f, 0f, 24f, 0f))
        top = header(context)
        root.addView(top, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP))
        refreshing = RadialProgressView(context)
        refreshing.setProgressColor(Color.WHITE)
        refreshing.setSize(dp(26f))
        refreshing.visibility = View.GONE
        root.addView(refreshing, LayoutHelper.createFrame(34, 34f, Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0f, 54f + AndroidUtilities.statusBarHeight / AndroidUtilities.density, 0f, 0f))
        comments = ClipComments(this)
        comments.setSpace(AndroidUtilities.navigationBarHeight)
        root.addView(comments, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 400, Gravity.BOTTOM))
        listenToKeyboard()
        LaunchActivity.instance?.rootAnimatedInsetsListener?.subscribeToWindowInsetsAnimation(this)
        open(tab)
        return root
    }

    private fun header(context: Context): View {
        val top = FrameLayout(context)
        top.setPadding(0, AndroidUtilities.statusBarHeight + dp(4f), 0, dp(12f))
        top.clipToPadding = false // a pressed button grows over the edge
        top.clipChildren = false
        top.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x66000000, 0))
        top.addView(button(R.drawable.ic_ab_back, getString(R.string.AccDescrGoBack)) { finishFragment() }.apply { background = ClipPage.glass(20f) },
            LayoutHelper.createFrame(40, 40f, Gravity.LEFT, 10f, 0f, 0f, 0f))
        top.addView(button(R.drawable.msg_settings, getString(R.string.NgramClipsSettings)) { presentFragment(ClipsSettingsActivity(feeds[0])) }.apply { background = ClipPage.glass(20f) },
            LayoutHelper.createFrame(40, 40f, Gravity.RIGHT, 0f, 0f, 10f, 0f))
        if (focus != null) {
            val title = TextView(context)
            title.text = Emoji.replaceEmoji(focus.title, title.paint.fontMetricsInt, false)
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
            title.typeface = AndroidUtilities.bold()
            title.setTextColor(Color.WHITE)
            title.gravity = Gravity.CENTER
            title.maxLines = 1
            title.ellipsize = android.text.TextUtils.TruncateAt.END
            title.setPadding(dp(16f), 0, dp(16f), 0)
            title.background = ClipPage.glass(20f)
            top.addView(title, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 40f, Gravity.CENTER_HORIZONTAL or Gravity.TOP, 60f, 0f, 60f, 0f))
            return top
        }
        val row = LinearLayout(context)
        row.background = ClipPage.glass(20f)
        row.setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        tabs.clear()
        dots.clear()
        for (i in 0..1) {
            val box = FrameLayout(context)
            val title = TextView(context)
            title.text = getString(if (i == 0) R.string.NgramClipsForYou else R.string.NgramClipsAdded)
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            title.typeface = AndroidUtilities.bold()
            title.gravity = Gravity.CENTER
            title.setPadding(dp(14f), 0, dp(14f), 0)
            title.setTextColor(Color.WHITE)
            box.setOnClickListener { if (i == tab) refresh() else open(i) }
            box.setOnLongClickListener {
                orders(i, box)
                true
            }
            ScaleStateListAnimator.apply(box)
            box.addView(title, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT.toFloat()))
            val dot = View(context)
            dot.background = Theme.createRoundRectDrawable(dp(4f), ClipPage.accent())
            dot.visibility = View.GONE
            box.addView(dot, LayoutHelper.createFrame(7, 7f, Gravity.TOP or Gravity.RIGHT, 0f, 5f, 5f, 0f))
            tabs.add(title)
            dots.add(dot)
            row.addView(box, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 32))
        }
        top.addView(row, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 40, Gravity.CENTER_HORIZONTAL or Gravity.TOP))
        return top
    }

    /** In what order the posts of the tab go, at hand. */
    private fun orders(at: Int, anchor: View) {
        val choice = ClipsFiltersActivity.ORDERS[at]
        val options = ItemOptions.makeOptions(this, anchor, true)
        for (value in choice.values) options.addChecked(choice.option.get() == value, choice.name(value)) {
            choice.option.set(value)
            if (at == tab) refresh() else open(at)
        }
        options.addGap()
        options.add(R.drawable.msg_customize, getString(R.string.NgramFilters)) { presentFragment(ClipsFiltersActivity()) }
        options.show()
    }

    fun button(icon: Int, name: String, press: (View) -> Unit) = ImageView(context).apply {
        setImageResource(icon)
        scaleType = ImageView.ScaleType.CENTER
        setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
        contentDescription = name
        ScaleStateListAnimator.apply(this)
        setOnClickListener(press)
    }

    // feeds

    private fun open(index: Int) {
        tab = index
        tabs.forEachIndexed { i, view ->
            view.alpha = if (i == tab) 1f else .75f
            view.background = if (i == tab) Theme.createRoundRectDrawable(dp(16f), 0x3DFFFFFF) else null
        }
        val stale = feed.clips.isNotEmpty() && (feed.outdated || feed.hasNew)
        update(true)
        when {
            stale -> refresh()
            feed.clips.isEmpty() && feed.ended -> refresh()
            feed.clips.isEmpty() -> feed.load()
        }
        showState()
    }

    /** To the newest posts, with the top of the feed on the screen. */
    private fun refresh() {
        if (fragmentView == null) return
        feed.refresh()
        refreshing.visibility = if (feed.clips.isNotEmpty()) View.VISIBLE else View.GONE
        showState()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun update(reset: Boolean) {
        if (fragmentView == null) return
        if (reset) {
            forPages { it.activate(false) }
            pages.adapter?.notifyDataSetChanged()
            pages.scrollToPosition(start.coerceIn(0, maxOf(0, feed.clips.size - 1)))
            start = -1
        } else {
            // what is on the screen goes on playing: only what has changed is drawn anew
            val before = drawn
            val now = feed.clips
            pages.adapter?.let { adapter ->
                DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                    override fun getOldListSize() = before.size
                    override fun getNewListSize() = now.size
                    override fun areItemsTheSame(old: Int, new: Int) = before[old] === now[new]
                    override fun areContentsTheSame(old: Int, new: Int) = true
                }, false).dispatchUpdatesTo(adapter)
            }
        }
        drawn = feed.clips.toList()
        showState()
        pages.post { if (fragmentView != null) select() }
    }

    private fun showState() {
        val none = feed.clips.isEmpty()
        progress.visibility = if (none && feed.loading) View.VISIBLE else View.GONE
        empty.visibility = if (none && !feed.loading) View.VISIBLE else View.GONE
        empty.text = getString(if (feed.failed) R.string.NgramClipsOffline else if (focus != null) R.string.NgramClipsNothingFound else if (tab == 0) R.string.NgramClipsNoneForYou else R.string.NgramClipsNoneAdded) + "\n\n" + getString(R.string.NgramClipsRetry)
        if (!feed.loading) refreshing.visibility = View.GONE
        dots.forEachIndexed { i, dot -> dot.visibility = if (feeds[i]!!.hasNew) View.VISIBLE else View.GONE }
    }

    private inline fun forPages(action: (ClipPage) -> Unit) {
        for (i in 0 until pages.childCount) (pages.getChildAt(i) as? ClipPage)?.let(action)
    }

    fun refreshPages() {
        if (fragmentView != null) forPages {
            it.refresh()
            it.relayout()
        }
    }

    private fun current(): ClipPage? {
        val at = manager.findFirstCompletelyVisibleItemPosition().takeIf { it >= 0 } ?: manager.findFirstVisibleItemPosition()
        return pages.findViewHolderForAdapterPosition(at)?.itemView as? ClipPage
    }

    private fun select() {
        val page = current()
        forPages { if (it !== page) it.activate(false) }
        val clip = page?.clip ?: return
        page.activate(shown)
        if (!shown) return
        val position = feed.clips.indexOf(clip)
        val from = feed.adapt(position)
        if (from >= 0) {
            pages.adapter?.notifyItemRangeChanged(from, feed.clips.size - from)
            drawn = feed.clips.toList()
        }
        if (position >= feed.clips.size - 4) feed.load()
        clip.messages.forEach { messagesController.addToViewsQueue(it) }
        if (loadedChats.add(clip.channel)) messagesController.loadFullChat(clip.channel, classGuid, false)
        for (near in listOf(clip, feed.clips.getOrNull(position + 1))) {
            if (near != null && !near.whole) feed.complete(near) { forPages { if (it.clip === near) it.partsFound() } }
        }
        if (ClipsConfig.preload && (!ClipsConfig.wifiPreload || ApplicationLoader.isConnectedToWiFi())) {
            // the beginnings of the next videos
            for (next in 1..ClipsConfig.ahead.coerceIn(1, 3)) feed.clips.getOrNull(position + next)?.messages?.firstOrNull()?.takeIf { it.isVideo }?.let {
                ClipFiles.ahead(currentAccount, it)
                FileLoader.getInstance(currentAccount).loadFile(it.document, it, FileLoader.PRIORITY_LOW, 10)
            }
        }
    }

    fun next(page: ClipPage) {
        val at = pages.getChildAdapterPosition(page)
        if (at >= 0 && at + 1 < feed.clips.size && !comments.isOpen) pages.smoothScrollToPosition(at + 1) else page.media?.player?.let {
            it.seekTo(0)
            it.play()
        }
    }

    // what the buttons do

    fun isProtected(clip: Clip) = messagesController.isPeerNoForwards(clip.dialog) || clip.messages.any { it.messageOwner.noforwards }

    private fun refuse() = BulletinFactory.of(this).createSimpleBulletin(R.raw.error, getString(R.string.NgramClipsProtected)).show()

    /** Everything a message may have: styles, links, quotes, code, spoilers, dates, custom emoji. */
    fun format(message: MessageObject, metrics: Paint.FontMetricsInt): CharSequence {
        val source = message.messageOwner
        val text = SpannableStringBuilder(source.message ?: "")
        MessageObject.addEntitiesToText(text, source.entities, false, true, false, false)
        val ready = Emoji.replaceEmoji(text, metrics, false)
        if (source.entities.isNullOrEmpty() || ready.length != source.message?.length) return ready
        return MessageObject.replaceAnimatedEmoji(ready, source.entities, metrics)
    }

    /** The user's own quick reaction if [chat] takes it, or the first one that it takes. Null: no reactions there. */
    fun quickReaction(chat: Long): VisibleReaction? {
        val mine = MediaDataController.getInstance(currentAccount).doubleTapReaction?.takeIf { !it.startsWith("animated_") } ?: "❤"
        val full = messagesController.getChatFull(chat) ?: return VisibleReaction.fromEmojicon(mine)
        return when (val allowed = full.available_reactions) {
            is TLRPC.TL_chatReactionsSome -> {
                val all = allowed.reactions.filterNot { it is TLRPC.TL_reactionPaid }
                (all.firstOrNull { it is TLRPC.TL_reactionEmoji && it.emoticon == mine } ?: all.firstOrNull())?.let { VisibleReaction.fromTL(it) }
            }
            is TLRPC.TL_chatReactionsNone -> null
            else -> VisibleReaction.fromEmojicon(mine)
        }
    }

    /** [chosen] null is the quick reaction, or taking the old one away. A [doubleTap] never takes away. */
    fun react(page: ClipPage, chosen: VisibleReaction?, doubleTap: Boolean) {
        val clip = page.clip ?: return
        val message = clip.main
        val mine = message.choosenReactions.firstOrNull { !it.isStar }
        if (doubleTap && mine != null) {
            page.pulse()
            return
        }
        val reaction = chosen ?: mine ?: quickReaction(clip.channel)
        if (reaction == null) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.error, getString(R.string.NgramClipsNoReactions)).show()
            return
        }
        val added = message.selectReaction(reaction, false, doubleTap)
        sendMessagesHelper.sendReaction(message, message.choosenReactions, reaction, false, true, this) { page.refresh() }
        if (added && mine == null) Taste.of(currentAccount).learn(clip, 1f)
        Shelf.liked(currentAccount).put(clip, message.choosenReactions.any { !it.isStar })
        page.refresh()
        page.pulse()
    }

    private var reactions: View? = null

    private fun closeReactions() {
        val old = reactions ?: return
        reactions = null
        old.animate().alpha(0f).setDuration(160).withEndAction { root.removeView(old) }.start()
    }

    /** The reactions that the channel allows, over the button. */
    fun showReactions(page: ClipPage, anchor: View): Boolean {
        val clip = page.clip ?: return false
        val full = messagesController.getChatFull(clip.channel)
        if (full == null) {
            messagesController.loadFullChat(clip.channel, classGuid, true)
            return false
        }
        closeReactions()
        val row = ReactionsContainerLayout(ReactionsContainerLayout.TYPE_DEFAULT, this, context, currentAccount, resourceProvider)
        row.setBubbleOffset(-dp(26f).toFloat())
        val height = dp(52f) + dp(22f)
        row.setPadding(dp(4f), dp(4f), dp(4f), dp(22f))
        row.setDelegate(object : ReactionsContainerLayout.ReactionsContainerDelegate {
            override fun onReactionClicked(view: View?, reaction: VisibleReaction?, longpress: Boolean, addToRecent: Boolean) {
                closeReactions()
                if (reaction == null) return
                // stars are paid with the usual window of the channel
                if (reaction.isStar) openPost(clip) else react(page, reaction, false)
            }

            override fun onEmojiWindowDismissed() = closeReactions()
        })
        row.layoutParams = FrameLayout.LayoutParams(LayoutHelper.WRAP_CONTENT, height)    // setMessage reads them
        row.setMessage(clip.main, full, false)
        if (row.visibility != View.VISIBLE || row.itemsCount == 0) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.error, getString(R.string.NgramClipsNoReactions)).show()
            return true
        }
        val catcher = FrameLayout(context)
        catcher.setOnClickListener { closeReactions() }
        val width = (row.totalWidth + dp(8f)).coerceAtMost(root.width - dp(16f))
        val place = IntArray(2)
        val base = IntArray(2)
        anchor.getLocationInWindow(place)
        root.getLocationInWindow(base)
        val top = place[1] - base[1] - height - row.topOffset.toInt() + dp(8f)
        catcher.addView(row, FrameLayout.LayoutParams(width, height + row.topOffset.toInt(), Gravity.TOP or Gravity.RIGHT).apply {
            topMargin = top.coerceAtLeast(AndroidUtilities.statusBarHeight)
            rightMargin = dp(8f)
        })
        root.addView(catcher, FrameLayout.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT))
        reactions = catcher
        row.startEnterAnimation(false)
        return true
    }

    fun openComments(clip: Clip) {
        Taste.of(currentAccount).learn(clip, .3f)
        comments.open(clip)
        manageScroll()
    }

    private fun manageScroll() {
        pages.suppressLayout(false)
        root.requestLayout()
    }

    /** [part] from 0 to 1: the comments cover the lower part and the video shrinks into what is left. */
    fun onComments(part: Float) {
        val page = current()
        // the panel grows with the keyboard, the video keeps its size
        val free = (root.height - AndroidUtilities.statusBarHeight - root.height * COMMENTS).coerceAtLeast(1f)
        val picture = page?.media?.visibleHeight?.takeIf { it > 0 } ?: root.height
        val scale = 1f - (1f - (free / picture).coerceAtMost(1f)) * part
        pages.pivotX = root.width / 2f
        pages.pivotY = root.height / 2f
        pages.scaleX = scale
        pages.scaleY = scale
        pages.translationY = (AndroidUtilities.statusBarHeight + free / 2f - root.height / 2f) * part
        page?.giveWay(part)
        top.alpha = 1f - part
        top.visibility = if (part >= 1f) View.INVISIBLE else View.VISIBLE
    }

    fun share(clip: Clip) {
        if (isProtected(clip)) {
            refuse()
            return
        }
        Taste.of(currentAccount).learn(clip, .7f)
        showDialog(ShareAlert(parentActivity, ArrayList(clip.messages), null, true, link(clip), false, resourceProvider))
    }

    fun save(clip: Clip) {
        if (isProtected(clip)) {
            refuse()
            return
        }
        sendMessagesHelper.sendMessage(ArrayList(clip.messages), userConfig.clientUserId, false, false, true, 0, 0)
        Taste.of(currentAccount).learn(clip, 1f)
        BulletinFactory.of(this).createSimpleBulletin(R.raw.saved_messages, AndroidUtilities.replaceTags(getString(R.string.FwdMessageToSavedMessages))).show()
    }

    fun join(clip: Clip) {
        messagesController.addUserToChat(clip.channel, userConfig.currentUser, 0, null, this) { refreshPages() }
        Taste.of(currentAccount).learn(clip, 2f)
        BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(R.string.NgramClipsJoined)).show()
    }

    fun openPost(clip: Clip) {
        val arguments = Bundle()
        arguments.putLong("chat_id", clip.channel)
        arguments.putInt("message_id", clip.id)
        presentFragment(ChatActivity(arguments))
    }

    fun openChannel(clip: Clip) = openPost(clip)

    fun translate(message: MessageObject) {
        val source = message.messageOwner
        TranslateAlert2.showAlert(context, this, currentAccount, null, TranslateAlert2.getToLanguage(), source.message, source.entities, source.noforwards, null, null)
    }

    /** Null for a channel without a public name: its links open for its members only. */
    fun link(clip: Clip) = ChatObject.getPublicUsername(messagesController.getChat(clip.channel))?.let { "https://${messagesController.linkPrefix}/$it/${clip.id}" }

    private fun download(clip: Clip, all: Boolean = false) {
        val activity = parentActivity ?: return
        if (Build.VERSION.SDK_INT in 23..28 && activity.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 4)
            return
        }
        val message = clip.messages.getOrNull(clip.part) ?: return
        MediaController.saveFilesFromMessages(activity, accountInstance, if (all) ArrayList(clip.messages) else arrayListOf(message)) { count ->
            if (count > 0) BulletinFactory.of(this).createSimpleBulletin(R.raw.ic_save_to_gallery, getString(if (message.isVideo) R.string.VideoSavedHint else R.string.PhotoSavedHint)).show()
        }
    }

    fun showMenu(page: ClipPage, anchor: View) {
        val clip = page.clip ?: return
        val taste = Taste.of(currentAccount)
        val free = !isProtected(clip)
        val chat = messagesController.getChat(clip.channel)
        val options = ItemOptions.makeOptions(this, anchor, true)

        val player = page.media?.player
        if (player != null) {
            val speeds = options.makeSwipeback()
            speeds.add(R.drawable.ic_ab_back, getString(R.string.Back)) { options.closeSwipeback() }
            speeds.addGap()
            for (value in floatArrayOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f)) {
                speeds.addChecked(speed == value, if (value == 1f) getString(R.string.SpeedNormal) else "${value.toString().removeSuffix(".0")}×") {
                    speed = value
                    if (ClipsConfig.keepSpeed) ClipsConfig.speed = (value * 100).toInt()
                    page.speed(value)
                    options.dismiss()
                }
            }
            options.add(R.drawable.msg_speed, getString(R.string.Speed)) { options.openSwipeback(speeds) }
            val qualities = page.media?.qualities
            if (qualities != null && qualities.size > 1) {
                val list = options.makeSwipeback()
                list.add(R.drawable.ic_ab_back, getString(R.string.Back)) { options.closeSwipeback() }
                list.addGap()
                list.addChecked(player.selectedQuality == -1, getString(R.string.QualityAuto)) {
                    player.selectedQuality = -1
                    options.dismiss()
                }
                qualities.forEachIndexed { i, quality ->
                    list.addChecked(player.selectedQuality == i, quality.toString()) {
                        player.selectedQuality = i
                        options.dismiss()
                    }
                }
                options.add(R.drawable.menu_quality_hd, getString(R.string.Quality)) { options.openSwipeback(list) }
            }
            options.add(if (ClipsConfig.muted) R.drawable.msg_unmute else R.drawable.msg_mute, getString(if (ClipsConfig.muted) R.string.NgramClipsSound else R.string.NgramClipsMute)) {
                ClipsConfig.muted = !ClipsConfig.muted
                forPages { it.mute() }
            }
            if (CaptionPicker.offered(currentAccount)) options.add(R.drawable.outline_caption_24, getString(R.string.NgramCaptions)) {
                page.words(true)?.let { showDialog(CaptionPicker.watching(context, resourceProvider, it, free) { page.words(true) }) }
            }
        }
        val media = page.media
        if (player != null && media != null) {
            val view = options.makeSwipeback()
            view.add(R.drawable.ic_ab_back, getString(R.string.Back)) { options.closeSwipeback() }
            view.addGap()
            if (media.isWide) view.add(R.drawable.msg_photo_rotate, getString(R.string.NgramClipsTurn)) { page.turn(); options.dismiss() }
            val now = player.currentPosition
            when {
                page.loopTo >= 0 -> view.add(R.drawable.msg_cancel, getString(R.string.NgramClipsLoopOff)) { page.loop(-1, -1); options.dismiss() }
                page.loopFrom >= 0 && now > page.loopFrom + 500 -> view.add(R.drawable.msg_repeat, getString(R.string.NgramClipsLoopTo)) { page.loop(page.loopFrom, now); options.dismiss() }
                else -> view.add(R.drawable.msg_repeat, getString(R.string.NgramClipsLoopFrom)) { page.loop(now, -1); options.dismiss() }
            }
            view.addIf(free, R.drawable.msg_photos, getString(R.string.NgramClipsFrame)) { saveFrame(media); options.dismiss() }
            options.add(R.drawable.msg_video, getString(R.string.NgramClipsViewing)) { options.openSwipeback(view) }

            val sleep = options.makeSwipeback()
            sleep.add(R.drawable.ic_ab_back, getString(R.string.Back)) { options.closeSwipeback() }
            sleep.addGap()
            sleep.addChecked(sleepAt == 0L && !sleepAtEnd, getString(R.string.NgramClipsOff)) { sleepIn(0); options.dismiss() }
            sleep.addChecked(sleepAtEnd, getString(R.string.NgramClipsSleepEnd)) { sleepIn(-1); options.dismiss() }
            for (minutes in intArrayOf(10, 20, 30, 60)) sleep.add(0, formatString(R.string.NgramClipsMinutes, minutes)) { sleepIn(minutes); options.dismiss() }
            options.add(R.drawable.msg_autodelete, getString(R.string.NgramClipsSleep)) { options.openSwipeback(sleep) }
        }
        options.add(R.drawable.msg_minvideo, getString(R.string.NgramClipsClean)) {
            ClipsConfig.clean = !ClipsConfig.clean
            refreshPages()
            if (ClipsConfig.clean) BulletinFactory.of(this).createSimpleBulletin(R.raw.info, getString(R.string.NgramClipsCleanHint)).show()
        }
        options.addGap()

        val find = options.makeSwipeback()
        find.add(R.drawable.ic_ab_back, getString(R.string.Back)) { options.closeSwipeback() }
        find.addGap()
        if (chat != null) {
            find.add(R.drawable.msg_channel, getString(R.string.NgramClipsOfChannel)) { options.dismiss(); show(ClipsFeed.Focus(chat.title, chat)) }
            find.add(R.drawable.msg_fave, getString(R.string.NgramClipsSimilar)) { options.dismiss(); show(ClipsFeed.Focus(formatString(R.string.NgramClipsSimilarTo, chat.title), chat, similar = true)) }
        }
        clip.topic?.let { topic -> find.add(R.drawable.msg_topics, formatString(R.string.NgramClipsAbout, getString(topic.title))) { options.dismiss(); show(about(topic)) } }
        for (topic in clip.topics.drop(1)) find.add(R.drawable.msg_topics, formatString(R.string.NgramClipsAbout, getString(topic.title))) { options.dismiss(); show(about(topic)) }
        find.add(R.drawable.msg_search, getString(R.string.NgramClipsSearch)) { options.dismiss(); search() }
        for (old in ClipsConfig.searches.take(3)) find.add(R.drawable.msg_recent, old) { options.dismiss(); search(old) }
        find.addGap()
        find.add(R.drawable.msg_folders, getString(R.string.NgramClipsCollections)) { options.dismiss(); presentFragment(ClipsCollectionsActivity()) }
        find.add(R.drawable.msg_reactions, getString(R.string.NgramClipsLiked)) { options.dismiss(); show(ClipsFeed.Focus(getString(R.string.NgramClipsLiked), watched = Shelf.liked(currentAccount).all)) }
        find.add(R.drawable.msg_saved, getString(R.string.NgramClipsLater)) { options.dismiss(); show(ClipsFeed.Focus(getString(R.string.NgramClipsLater), watched = Shelf.later(currentAccount).all)) }
        find.add(R.drawable.msg_recent, getString(R.string.NgramClipsHistory)) { options.dismiss(); show(ClipsFeed.Focus(getString(R.string.NgramClipsHistory), watched = Watched.of(currentAccount).all)) }
        options.add(R.drawable.msg_search, getString(R.string.NgramClipsFindMore)) { options.openSwipeback(find) }
        val later = Shelf.later(currentAccount)
        options.add(R.drawable.msg_saved, getString(if (clip in later) R.string.NgramClipsLaterRemove else R.string.NgramClipsLaterAdd)) {
            later.put(clip, clip !in later)
            BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(if (clip in later) R.string.NgramClipsLaterAdded else R.string.NgramClipsLaterRemoved)).show()
        }
        options.addIf(focus == null && feed.before.isNotEmpty(), R.drawable.msg_reset, getString(R.string.NgramClipsGoBack)) { feed.goBack() }

        // what concerns the post
        val post = options.makeSwipeback()
        post.add(R.drawable.ic_ab_back, getString(R.string.Back)) { options.closeSwipeback() }
        post.addGap()
        post.addIf(free, R.drawable.msg_gallery, getString(R.string.SaveToGallery)) { download(clip); options.dismiss() }
        post.addIf(free && clip.messages.size > 1, R.drawable.msg_gallery, formatString(R.string.NgramClipsSaveAll, clip.messages.size)) { download(clip, true); options.dismiss() }
        link(clip)?.let { url ->
            post.add(R.drawable.msg_link, getString(R.string.CopyLink)) {
                AndroidUtilities.addToClipboard(url)
                BulletinFactory.of(this).createCopyLinkBulletin().show()
                options.dismiss()
            }
            val now = (page.media?.player?.currentPosition ?: 0) / 1000
            if (now > 1 && clip.messages.getOrNull(clip.part)?.isVideo == true) post.add(R.drawable.msg_link2, formatString(R.string.NgramClipsLinkAt, AndroidUtilities.formatShortDuration(now.toInt()))) {
                AndroidUtilities.addToClipboard("${url.substringBeforeLast('/')}/${clip.messages[clip.part].id}?t=$now")
                BulletinFactory.of(this).createCopyLinkBulletin().show()
                options.dismiss()
            }
        }
        clip.captioned?.let { message ->
            post.addIf(free, R.drawable.msg_copy, getString(R.string.NgramClipsCopyText)) {
                AndroidUtilities.addToClipboard(format(message, Paint().fontMetricsInt))
                BulletinFactory.of(this).createCopyBulletin(getString(R.string.TextCopied)).show()
                options.dismiss()
            }
            post.add(R.drawable.msg_translate, getString(R.string.TranslateMessage)) { translate(message); options.dismiss() }
        }
        post.add(R.drawable.msg_openin, getString(R.string.NgramClipsOpenPost)) { openPost(clip); options.dismiss() }
        options.add(R.drawable.msg_info, getString(R.string.NgramClipsPost)) { options.openSwipeback(post) }
        options.addGap()

        if (tab == 0 && focus?.plain != true) options.add(R.drawable.msg_help, getString(R.string.NgramClipsWhy)) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.info, reason(clip)).show()
        }
        options.add(R.drawable.msg_fave, getString(R.string.NgramClipsMoreLike)) {
            taste.learn(clip, 1.8f, true)
            BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(R.string.NgramClipsMoreLikeDone)).show()
        }
        options.add(R.drawable.msg_unfave, getString(R.string.NgramClipsLessLike)) {
            taste.learn(clip, -2.2f, true)
            taste.markSeen(clip)
            val back = feed.remove(clip)
            BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(R.string.NgramClipsLessLikeDone), getString(R.string.Undo)) {
                taste.learn(clip, 2.2f, true)
                back()
            }.show()
        }
        options.add(R.drawable.msg_edit, getString(if (clip.topic == null) R.string.NgramTopicSet else R.string.NgramTopicWrong)) { correct(clip) }
        options.addIf(Advices.can(chat), R.drawable.msg_channel, getString(R.string.NgramRecommendChannel)) { Advices.ask(this, chat) }
        options.add(R.drawable.msg_mute_period, getString(R.string.NgramClipsSnooze)) { snooze(clip, chat) }
        options.add(R.drawable.msg_cancel, getString(R.string.NgramClipsHide)) { hide(clip, chat) }
        options.addIf(chat?.creator != true, R.drawable.msg_report, getString(R.string.ReportChat), true) { ReportBottomSheet.openMessage(this, clip.main) }
        options.addGap()
        options.add(R.drawable.msg_customize, getString(R.string.NgramFilters) + ClipsConfig.filters.let { if (it > 0) " · $it" else "" }) { presentFragment(ClipsFiltersActivity()) }
        options.add(R.drawable.msg_settings, getString(R.string.NgramClipsSettings)) { presentFragment(ClipsSettingsActivity(feeds[0])) }
        options.show()
    }

    private fun show(focus: ClipsFeed.Focus) = presentFragment(ClipsActivity(focus))

    private fun search() = org.ngram.ui.WordsDialog.show(this, getString(R.string.NgramClipsSearch), "", getString(R.string.NgramClipsSearchHint)) { text ->
        if (text.isNotBlank()) search(text.trim())
    }

    private fun search(text: String) {
        if (!ClipsConfig.incognito) ClipsConfig.searches = listOf(text) + ClipsConfig.searches
        show(ClipsFeed.Focus(text, query = text))
    }

    private fun about(topic: ClipsTopic) = ClipsFeed.Focus(getString(topic.title), topic = topic)

    /** False when this is what is on the screen already. */
    fun ofChannel(clip: Clip): Boolean {
        val chat = messagesController.getChat(clip.channel) ?: return false
        if (focus?.plain == true && focus.chat?.id == chat.id || comments.isOpen) return false
        show(ClipsFeed.Focus(chat.title, chat))
        return true
    }

    private fun correct(clip: Clip) = Corrections.ask(this, clip) { topics, whole ->
        feeds.forEach { it?.corrected(clip, topics, whole) }
        refreshPages()
    }

    /** What the user can say about the topic of the [clip]. */
    fun showTopic(clip: Clip, anchor: View) {
        val topic = clip.topic
        if (topic == null) {
            correct(clip)
            return
        }
        val name = getString(topic.title)
        val taste = Taste.of(currentAccount)
        val options = ItemOptions.makeOptions(root, resourceProvider, anchor)
        options.add(R.drawable.msg_topics, formatString(R.string.NgramClipsAbout, name)) { show(about(topic)) }
        options.add(R.drawable.msg_fave, formatString(R.string.NgramClipsTopicMore, name)) {
            taste.prefer(topic, true)
            BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(R.string.NgramClipsMoreLikeDone)).show()
        }
        options.add(R.drawable.msg_unfave, formatString(R.string.NgramClipsTopicLess, name)) {
            taste.prefer(topic, false)
            BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(R.string.NgramClipsLessLikeDone)).show()
        }
        options.add(R.drawable.msg_edit, getString(R.string.NgramTopicWrong)) { correct(clip) }
        if (explains) options.add(R.drawable.msg_help, getString(R.string.NgramClipsWhy)) { BulletinFactory.of(this).createSimpleBulletin(R.raw.info, reason(clip)).show() }
        options.show()
    }

    private fun snooze(clip: Clip, chat: TLRPC.Chat?) {
        ClipsConfig.snooze(clip.channel, 30)
        feeds.forEach { it?.hideChannel(clip.channel) }
        BulletinFactory.of(this).createSimpleBulletin(R.raw.ic_ban, formatString(R.string.NgramClipsSnoozed, chat?.title ?: ""), getString(R.string.Undo)) {
            ClipsConfig.snooze(clip.channel, 0)
            refresh()
        }.show()
    }

    /** Somebody who presses the volume button wants to hear it. */
    fun onVolume(up: Boolean) {
        if (!up || !ClipsConfig.volumeSound || !ClipsConfig.muted) return
        ClipsConfig.muted = false
        forPages { it.mute() }
    }

    /** The headphones have been pulled out: the whole bus does not have to hear it. */
    private val unplugged = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: android.content.Intent?) {
            if (fragmentView != null) current()?.stop()
        }
    }
    private var listening = false

    private fun saveFrame(media: ClipMedia) {
        val picture = media.frame()
        if (picture == null) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.error, getString(R.string.NgramClipsNoFrame)).show()
            return
        }
        val file = java.io.File(ApplicationLoader.applicationContext.cacheDir, "clip_${System.currentTimeMillis()}.jpg")
        org.telegram.messenger.Utilities.globalQueue.postRunnable {
            val done = runCatching { file.outputStream().use { picture.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, it) } }.getOrDefault(false)
            picture.recycle()
            AndroidUtilities.runOnUIThread {
                if (done && !isFinishing) MediaController.saveFile(file.path, parentActivity, 0, null, null) {
                    if (fragmentView != null) BulletinFactory.of(this).createSimpleBulletin(R.raw.ic_save_to_gallery, getString(R.string.PhotoSavedHint)).show()
                }
            }
        }
    }

    // time

    /** In so many minutes; -1 is at the end of the clip, 0 is not at all. */
    private fun sleepIn(minutes: Int) {
        sleepAtEnd = minutes < 0
        sleepAt = if (minutes > 0) SystemClock.elapsedRealtime() + minutes * 60_000L else 0
        current()?.endsAnew()
        if (minutes != 0) BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, if (minutes < 0) getString(R.string.NgramClipsSleepEnd) else formatString(R.string.NgramClipsSleepSet, minutes)).show()
    }

    fun fallAsleep() {
        sleepAtEnd = false
        sleepAt = 0
        current()?.stop()
        // the phone may go dark now
        parentActivity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        BulletinFactory.of(this).createSimpleBulletin(R.raw.info, getString(R.string.NgramClipsAsleep)).show()
    }

    private val clock = object : Runnable {
        override fun run() {
            if (!shown || fragmentView == null) return
            val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            night.visibility = if (ClipsConfig.nightDim && (hour >= 22 || hour < 7)) View.VISIBLE else View.GONE
            if (sleepAt in 1..SystemClock.elapsedRealtime()) fallAsleep()
            watching += TICK
            val today = ClipsConfig.dayLimit
            if (today > 0 && Watched.of(currentAccount).total(1)[0] >= (today + ClipsConfig.dayMore) * 60L) offerEnd(today)
            val limit = ClipsConfig.breakAfter
            if (limit > 0 && watching >= limit * 60_000L) {
                watching = 0
                offerBreak(limit)
            }
            AndroidUtilities.runOnUIThread(this, TICK)
        }
    }

    private var asked = false

    private fun offerEnd(minutes: Int) {
        if (asked) return
        asked = true
        current()?.stop()
        showDialog(
            AlertDialog.Builder(context, resourceProvider)
                .setTitle(getString(R.string.NgramClipsEnough))
                .setMessage(formatString(R.string.NgramClipsEnoughText, minutes))
                .setPositiveButton(getString(R.string.NgramClipsBreakTake)) { _, _ -> finishFragment() }
                .setNegativeButton(formatString(R.string.NgramClipsEnoughMore, 15)) { _, _ ->
                    val watched = (Watched.of(currentAccount).total(1)[0] / 60).toInt()
                    ClipsConfig.dayMore = watched - minutes + 15
                    asked = false
                    current()?.toggle()
                }
                .create(),
        )
    }

    private fun offerBreak(minutes: Int) {
        current()?.stop()
        showDialog(
            AlertDialog.Builder(context, resourceProvider)
                .setTitle(getString(R.string.NgramClipsBreak))
                .setMessage(formatString(R.string.NgramClipsBreakText, minutes))
                .setPositiveButton(getString(R.string.NgramClipsBreakTake)) { _, _ -> finishFragment() }
                .setNegativeButton(getString(R.string.Continue)) { _, _ -> current()?.toggle() }
                .create(),
        )
    }

    private fun hide(clip: Clip, chat: TLRPC.Chat?) {
        val title = chat?.title ?: ""
        ClipsConfig.hidden = ClipsConfig.hidden + (clip.channel to title)
        feeds.forEach { it?.hideChannel(clip.channel) }
        BulletinFactory.of(this).createSimpleBulletin(R.raw.ic_ban, formatString(R.string.NgramClipsHidden, title), getString(R.string.Undo)) {
            ClipsConfig.hidden = ClipsConfig.hidden - clip.channel
            refresh()
        }.show()
    }

    // life of the screen

    override fun didReceivedNotification(id: Int, account: Int, vararg args: Any?) {
        when (id) {
            NotificationCenter.didUpdateReactions -> forClip(args[0] as Long, args[1] as Int) { clip, message ->
                (args[2] as? TLRPC.TL_messageReactions)?.let { MessageObject.updateReactions(message.messageOwner, it) }
                forPages { if (it.clip === clip) it.refresh() }
            }
            NotificationCenter.chatInfoDidLoad -> if (fragmentView != null) forPages { if (it.clip?.channel == (args[0] as TLRPC.ChatFull).id) it.refresh() }
            NotificationCenter.didUpdateMessagesViews -> updateViews(args)
            NotificationCenter.didReceiveNewMessages -> {
                if (args[2] as Boolean) return
                val dialog = args[0] as Long
                val chat = if (dialog < 0) messagesController.getChat(-dialog) else null
                if (!ChatObject.isChannelAndNotMegaGroup(chat) || -dialog in ClipsConfig.away) return
                val fits = (args[1] as List<*>).any { it is MessageObject && (it.isVideo && !it.isRoundVideo || ClipsConfig.photos && it.isPhoto) }
                if (!fits || feeds[1]!!.loadedAt == 0L) return
                feeds[1]!!.hasNew = true
                if (fragmentView != null) showState()
            }
        }
    }

    private inline fun forClip(dialog: Long, id: Int, action: (Clip, MessageObject) -> Unit) {
        for (feed in feeds) for (clip in feed!!.clips) {
            if (clip.dialog == dialog) clip.messages.firstOrNull { it.id == id }?.let { action(clip, it) }
        }
    }

    private fun updateViews(args: Array<out Any?>) {
        if (fragmentView == null) return
        val views = args[0] as? android.util.LongSparseArray<*> ?: return
        val forwards = args[1] as? android.util.LongSparseArray<*>
        forPages { page ->
            val clip = page.clip ?: return@forPages
            val seen = views.get(clip.dialog) as? android.util.SparseIntArray ?: return@forPages
            val passed = forwards?.get(clip.dialog) as? android.util.SparseIntArray
            for (message in clip.messages) {
                message.messageOwner.views = maxOf(message.messageOwner.views, seen.get(message.id))
                if (passed != null) message.messageOwner.forwards = maxOf(message.messageOwner.forwards, passed.get(message.id))
            }
            page.refresh()
        }
    }

    override fun onResume() {
        super.onResume()
        shown = true
        AndroidUtilities.requestAdjustResize(parentActivity, classGuid)
        parentActivity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (fragmentView == null) return
        AndroidUtilities.cancelRunOnUIThread(clock)
        clock.run()
        if (!listening) {
            listening = true
            androidx.core.content.ContextCompat.registerReceiver(context, unplugged, android.content.IntentFilter(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY), androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
        }
        refreshPages()
        // the settings may ask for another feed
        if (feed.clips.isNotEmpty() && feed.outdated) refresh()
        select()
        AndroidUtilities.runOnUIThread({ if (shown && !isPaused) offerTogether() }, 900)
    }

    override fun onPause() {
        super.onPause()
        shown = false
        AndroidUtilities.cancelRunOnUIThread(clock)
        if (listening) {
            listening = false
            context.unregisterReceiver(unplugged)
        }
        parentActivity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (fragmentView != null) forPages { it.activate(false) }
        // everything that has gathered goes in one letter, when the clips are left
        Offers.flush(currentAccount)
        Together.flush(currentAccount)
    }

    override fun onBackPressed(invoked: Boolean): Boolean {
        if (reactions != null) {
            if (invoked) closeReactions()
            return false
        }
        if (fragmentView != null && comments.isOpen) {
            if (invoked) comments.back()
            return false
        }
        return super.onBackPressed(invoked)
    }

    override fun isSwipeBackEnabled(event: MotionEvent?) = fragmentView == null || !comments.isOpen && reactions == null && (current()?.clip?.part ?: 0) == 0

    // the keyboard under the comments

    override fun getAnimatedInsetsTargetView(): View = fragmentView

    override fun onAnimatedInsetsChanged(view: View?, insets: WindowInsetsCompat) = placeKeyboard(insets.getInsets(WindowInsetsCompat.Type.ime()).bottom)

    override fun onAnimatedInsetsFinished() = placeKeyboard(keyboard)

    /** The layout tells the keyboard only to screens with its own bar at the bottom, so this one listens itself. */
    private fun listenToKeyboard() = ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
        keyboard = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
        if (LaunchActivity.instance?.rootAnimatedInsetsListener?.hasActiveAnimations() != true) placeKeyboard(keyboard)
        root.requestLayout()
        WindowInsetsCompat.CONSUMED
    }

    private fun placeKeyboard(size: Int) {
        if (fragmentView != null) comments.setSpace(maxOf(size, AndroidUtilities.navigationBarHeight))
    }

    override fun isLightStatusBar() = false
    override fun getNavigationBarColor() = Color.BLACK

    override fun isSupportEdgeToEdge() = true

    override fun drawEdgeNavigationBar() = false

    private inner class Pages : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = feed.clips.size

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder {
            val page = ClipPage(this@ClipsActivity)
            page.layoutParams = RecyclerView.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT)
            return object : RecyclerView.ViewHolder(page) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = (holder.itemView as ClipPage).bind(feed.clips[position])
        override fun onViewRecycled(holder: RecyclerView.ViewHolder) = (holder.itemView as ClipPage).release()
        override fun onViewDetachedFromWindow(holder: RecyclerView.ViewHolder) = (holder.itemView as ClipPage).activate(false)
    }

    companion object {
        private const val TOPIC = 2

        /** The part of the screen that the comments take before they are pulled up. */
        private const val COMMENTS = .66f

        /** In the order of Reason in clips.rs. */
        /** How often the clock is looked at, in milliseconds. */
        private const val TICK = 5_000L
        private val REASONS = intArrayOf(
            R.string.NgramClipsWhyMixed, R.string.NgramClipsWhyChannel, R.string.NgramClipsWhyTopic, R.string.NgramClipsWhyFresh,
            R.string.NgramClipsWhyPopular, R.string.NgramClipsWhyUnknown, R.string.NgramClipsWhyAsked, R.string.NgramClipsWhyJoined, R.string.NgramClipsWhyWish,
            R.string.NgramClipsWhyMood, R.string.NgramClipsWhyNear,
        )

        fun reason(clip: Clip): String = if (clip.reason == TOPIC && clip.topic != null) LocaleController.formatString(R.string.NgramClipsWhyTopicOf, getString(clip.topic!!.title)) else getString(REASONS[clip.reason.coerceIn(REASONS.indices)])

        /** The last feed, so that a look at a chat does not lose the place in it. */
        private class Kept(val account: Int, val tab: Int, val clips: List<Clip>, val place: Int, val version: Int, val at: Long)

        private var kept: Kept? = null
        private const val KEEP = 30 * 60_000L

        private val OBSERVED = intArrayOf(
            NotificationCenter.didUpdateReactions, NotificationCenter.chatInfoDidLoad, NotificationCenter.didUpdateMessagesViews, NotificationCenter.didReceiveNewMessages,
        )
    }
}
