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
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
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

/** Posts of channels, one to a screen. */
class ClipsActivity : BaseFragment(), NotificationCenter.NotificationCenterDelegate, WindowAnimatedInsetsProvider.Listener {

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
    private val dots = ArrayList<View>()
    private var shown = false
    private var keyboard = 0
    private val loadedChats = HashSet<Long>()

    lateinit var links: NewsLinks
        private set
    var speed = 1f
        private set

    private val feed get() = feeds[tab]!!

    init {
        resourceProvider = DarkThemeResourceProvider()
    }

    override fun onFragmentCreate(): Boolean {
        for (i in 0..1) feeds[i] = ClipsFeed(currentAccount, i == 1) { reset -> if (i == tab) update(reset) }
        links = NewsLinks(this, resourceProvider) { _, _ -> false }
        MediaDataController.getInstance(currentAccount).loadReactions(false, null)
        for (id in OBSERVED) notificationCenter.addObserver(this, id)
        return super.onFragmentCreate()
    }

    override fun onFragmentDestroy() {
        for (id in OBSERVED) notificationCenter.removeObserver(this, id)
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
                comments.layoutParams.height = MeasureSpec.getSize(heightSpec) * 66 / 100
                // the keyboard must leave room for the list
                if (keyboard > dp(100f)) comments.layoutParams.height = minOf(MeasureSpec.getSize(heightSpec) - AndroidUtilities.statusBarHeight - dp(90f), MeasureSpec.getSize(heightSpec) * 45 / 100 + keyboard)
                super.onMeasure(widthSpec, heightSpec)
            }
        }
        root.setBackgroundColor(Color.BLACK)
        fragmentView = root
        pages = RecyclerView(context)
        manager = LinearLayoutManager(context)
        pages.layoutManager = manager
        pages.adapter = Pages()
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
        top.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x66000000, 0))
        top.addView(button(R.drawable.ic_ab_back, getString(R.string.AccDescrGoBack)) { finishFragment() }.apply { background = ClipPage.glass(20f) },
            LayoutHelper.createFrame(40, 40f, Gravity.LEFT, 10f, 0f, 0f, 0f))
        top.addView(button(R.drawable.msg_settings, getString(R.string.NgramClipsSettings)) { presentFragment(ClipsSettingsActivity(feeds[0])) }.apply { background = ClipPage.glass(20f) },
            LayoutHelper.createFrame(40, 40f, Gravity.RIGHT, 0f, 0f, 10f, 0f))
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
            pages.scrollToPosition(0)
        } else {
            pages.adapter?.notifyDataSetChanged()
        }
        showState()
        pages.post { if (fragmentView != null) select() }
    }

    private fun showState() {
        val none = feed.clips.isEmpty()
        progress.visibility = if (none && feed.loading) View.VISIBLE else View.GONE
        empty.visibility = if (none && !feed.loading) View.VISIBLE else View.GONE
        empty.text = getString(if (feed.failed) R.string.NgramClipsOffline else if (tab == 0) R.string.NgramClipsNoneForYou else R.string.NgramClipsNoneAdded) + "\n\n" + getString(R.string.NgramClipsRetry)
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
        if (from >= 0) pages.adapter?.notifyItemRangeChanged(from, feed.clips.size - from)
        if (position >= feed.clips.size - 4) feed.load()
        clip.messages.forEach { messagesController.addToViewsQueue(it) }
        if (loadedChats.add(clip.channel)) messagesController.loadFullChat(clip.channel, classGuid, false)
        for (near in listOf(clip, feed.clips.getOrNull(position + 1))) {
            if (near != null && !near.whole) feed.complete(near) { forPages { if (it.clip === near) it.partsFound() } }
        }
        if (ClipsConfig.preload) {
            // the beginning of the next video
            feed.clips.getOrNull(position + 1)?.messages?.firstOrNull()?.takeIf { it.isVideo }?.let {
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
        val free = (root.height - AndroidUtilities.statusBarHeight - root.height * .66f).coerceAtLeast(1f)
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
    private fun link(clip: Clip) = ChatObject.getPublicUsername(messagesController.getChat(clip.channel))?.let { "https://${messagesController.linkPrefix}/$it/${clip.id}" }

    private fun download(clip: Clip) {
        val activity = parentActivity ?: return
        if (Build.VERSION.SDK_INT in 23..28 && activity.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 4)
            return
        }
        val message = clip.messages.getOrNull(clip.part) ?: return
        MediaController.saveFilesFromMessages(activity, accountInstance, arrayListOf(message)) { count ->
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
        }
        options.add(R.drawable.msg_minvideo, getString(R.string.NgramClipsClean)) {
            ClipsConfig.clean = !ClipsConfig.clean
            refreshPages()
            if (ClipsConfig.clean) BulletinFactory.of(this).createSimpleBulletin(R.raw.info, getString(R.string.NgramClipsCleanHint)).show()
        }
        options.addGap()

        // what concerns the post
        val post = options.makeSwipeback()
        post.add(R.drawable.ic_ab_back, getString(R.string.Back)) { options.closeSwipeback() }
        post.addGap()
        post.addIf(free, R.drawable.msg_gallery, getString(R.string.SaveToGallery)) { download(clip); options.dismiss() }
        link(clip)?.let { url ->
            post.add(R.drawable.msg_link, getString(R.string.CopyLink)) {
                AndroidUtilities.addToClipboard(url)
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

        if (tab == 0) options.add(R.drawable.msg_help, getString(R.string.NgramClipsWhy)) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.info, reason(clip)).show()
        }
        options.add(R.drawable.msg_fave, getString(R.string.NgramClipsMoreLike)) {
            taste.learn(clip, 1.8f)
            BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(R.string.NgramClipsMoreLikeDone)).show()
        }
        options.add(R.drawable.msg_unfave, getString(R.string.NgramClipsLessLike)) {
            taste.learn(clip, -2.2f)
            taste.markSeen(clip)
            feed.remove(clip)
        }
        options.add(R.drawable.msg_cancel, getString(R.string.NgramClipsHide)) { hide(clip, chat) }
        options.addIf(chat?.creator != true, R.drawable.msg_report, getString(R.string.ReportChat), true) { ReportBottomSheet.openMessage(this, clip.main) }
        options.addGap()
        options.add(R.drawable.msg_settings, getString(R.string.NgramClipsSettings)) { presentFragment(ClipsSettingsActivity(feeds[0])) }
        options.show()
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
                if (!ChatObject.isChannelAndNotMegaGroup(chat) || -dialog in ClipsConfig.hidden) return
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
        refreshPages()
        // the settings may ask for another feed
        if (feed.clips.isNotEmpty() && feed.outdated) refresh()
        select()
    }

    override fun onPause() {
        super.onPause()
        shown = false
        parentActivity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (fragmentView != null) forPages { it.activate(false) }
    }

    override fun onBackPressed(invoked: Boolean): Boolean {
        if (reactions != null) {
            if (invoked) closeReactions()
            return false
        }
        if (fragmentView != null && comments.isOpen) {
            if (invoked) comments.close()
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

        /** In the order of Reason in clips.rs. */
        private val REASONS = intArrayOf(
            R.string.NgramClipsWhyMixed, R.string.NgramClipsWhyChannel, R.string.NgramClipsWhyTopic, R.string.NgramClipsWhyFresh,
            R.string.NgramClipsWhyPopular, R.string.NgramClipsWhyUnknown, R.string.NgramClipsWhyAsked, R.string.NgramClipsWhyJoined, R.string.NgramClipsWhyWish,
        )

        fun reason(clip: Clip): String = if (clip.reason == TOPIC && clip.topic != null) LocaleController.formatString(R.string.NgramClipsWhyTopicOf, getString(clip.topic!!.title)) else getString(REASONS[clip.reason.coerceIn(REASONS.indices)])

        private val OBSERVED = intArrayOf(
            NotificationCenter.didUpdateReactions, NotificationCenter.chatInfoDidLoad, NotificationCenter.didUpdateMessagesViews, NotificationCenter.didReceiveNewMessages,
        )
    }
}
