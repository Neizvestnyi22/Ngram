/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.clips

import android.content.Context
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ChatObject
import org.telegram.messenger.FileLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.AvatarDrawable
import org.telegram.ui.Components.BackupImageView
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.ItemOptions
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RadialProgressView
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble
import org.telegram.ui.Components.ScaleStateListAnimator
import org.telegram.ui.Components.ShareAlert
import org.telegram.ui.Components.VideoPlayer

/** Videos of channels, one to a screen. */
class ClipsActivity : BaseFragment() {

    private val feeds = arrayOfNulls<ClipsFeed>(2)
    private var tab = 0
    private lateinit var pages: RecyclerView
    private lateinit var manager: LinearLayoutManager
    private lateinit var empty: TextView
    private lateinit var progress: RadialProgressView
    private val tabs = ArrayList<TextView>()
    private var current = -1
    private var muted = false
    private var shown = false

    private val feed get() = feeds[tab]!!

    override fun onFragmentCreate(): Boolean {
        for (i in 0..1) feeds[i] = ClipsFeed(currentAccount, i == 1) { if (i == tab) update() }
        return super.onFragmentCreate()
    }

    override fun onFragmentDestroy() {
        feeds.forEach { it?.close() }
        super.onFragmentDestroy()
    }

    override fun createView(context: Context): View {
        actionBar.setAddToContainer(false)
        val root = FrameLayout(context)
        root.setBackgroundColor(Color.BLACK)
        pages = RecyclerView(context)
        manager = LinearLayoutManager(context)
        pages.layoutManager = manager
        pages.adapter = Clips()
        pages.itemAnimator = null
        pages.overScrollMode = View.OVER_SCROLL_NEVER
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
        root.addView(empty, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.CENTER, 32f, 0f, 32f, 0f))

        val top = FrameLayout(context)
        top.setPadding(0, AndroidUtilities.statusBarHeight, 0, 0)
        top.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x80000000.toInt(), 0))
        top.addView(button(context, R.drawable.ic_ab_back, getString(R.string.AccDescrGoBack)) { finishFragment() }, LayoutHelper.createFrame(48, 48f, Gravity.LEFT, 4f, 0f, 0f, 0f))
        val row = LinearLayout(context)
        tabs.clear()
        for (i in 0..1) {
            val title = TextView(context)
            title.text = getString(if (i == 0) R.string.NgramClipsForYou else R.string.NgramClipsAdded)
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
            title.typeface = AndroidUtilities.bold()
            title.gravity = Gravity.CENTER
            title.setPadding(dp(12f), 0, dp(12f), 0)
            title.setTextColor(Color.WHITE)
            title.setOnClickListener { open(i) }
            ScaleStateListAnimator.apply(title)
            tabs.add(title)
            row.addView(title, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 48))
        }
        top.addView(row, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 48, Gravity.CENTER_HORIZONTAL or Gravity.TOP))
        root.addView(top, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP))
        fragmentView = root
        open(tab)
        return root
    }

    private fun button(context: Context, icon: Int, name: String, press: (View) -> Unit) = ImageView(context).apply {
        setImageResource(icon)
        scaleType = ImageView.ScaleType.CENTER
        setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
        contentDescription = name
        ScaleStateListAnimator.apply(this)
        setOnClickListener(press)
    }

    private fun open(index: Int) {
        tab = index
        tabs.forEachIndexed { i, view -> view.alpha = if (i == tab) 1f else .55f }
        current = -1
        pages.scrollToPosition(0)
        update()
        if (feed.clips.isEmpty()) feed.load()
        update()
    }

    private fun update() {
        if (fragmentView == null) return
        pages.adapter?.notifyDataSetChanged()
        progress.visibility = if (feed.clips.isEmpty() && feed.loading) View.VISIBLE else View.GONE
        empty.visibility = if (feed.clips.isEmpty() && !feed.loading) View.VISIBLE else View.GONE
        empty.text = getString(if (tab == 0) R.string.NgramClipsNoneForYou else R.string.NgramClipsNoneAdded)
        pages.post { select() }
    }

    private fun select() {
        val position = manager.findFirstCompletelyVisibleItemPosition().takeIf { it >= 0 } ?: manager.findFirstVisibleItemPosition()
        if (position < 0) return
        current = position
        for (i in 0 until pages.childCount) {
            (pages.getChildViewHolder(pages.getChildAt(i)) as? Page)?.let { it.play(it.adapterPosition == current && shown) }
        }
        if (position >= feed.clips.size - 4) feed.load()
        feed.clips.getOrNull(position)?.let { messagesController.addToViewsQueue(it) }
    }

    override fun onResume() {
        super.onResume()
        shown = true
        parentActivity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (fragmentView != null) select()
    }

    override fun onPause() {
        super.onPause()
        shown = false
        parentActivity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (fragmentView != null) for (i in 0 until pages.childCount) (pages.getChildViewHolder(pages.getChildAt(i)) as? Page)?.play(false)
    }

    override fun isLightStatusBar() = false
    override fun getNavigationBarColor() = Color.BLACK

    override fun isSupportEdgeToEdge() = true

    override fun drawEdgeNavigationBar() = false

    private inner class Clips : RecyclerView.Adapter<Page>() {
        override fun getItemCount() = feed.clips.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int) = Page(parent.context)
        override fun onBindViewHolder(page: Page, position: Int) = page.bind(feed.clips[position])
        override fun onViewRecycled(page: Page) = page.release()
        override fun onViewDetachedFromWindow(page: Page) = page.play(false)
    }

    private inner class Page(context: Context) : RecyclerView.ViewHolder(FrameLayout(context)) {
        private val box = itemView as FrameLayout
        private val cover = BackupImageView(context)
        private val video = TextureView(context)
        private val likes = TextView(context)
        private val comments = TextView(context)
        private val likeIcon: ImageView
        private val avatar = BackupImageView(context)
        private val name = TextView(context)
        private val members = TextView(context)
        private val join = TextView(context)
        private val text = TextView(context)
        private var player: VideoPlayer? = null
        private var message: MessageObject? = null

        init {
            box.layoutParams = RecyclerView.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT)
            cover.imageReceiver.setAspectFit(true)
            box.addView(cover, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
            video.isOpaque = false
            box.addView(video, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER))
            box.setOnClickListener {
                val playing = player ?: return@setOnClickListener
                if (playing.isPlaying) playing.pause() else playing.play()
            }
            val shade = View(context)
            shade.background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xB3000000.toInt(), 0))
            box.addView(shade, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 260, Gravity.BOTTOM))

            val column = LinearLayout(context)
            column.orientation = LinearLayout.VERTICAL
            likeIcon = button(context, R.drawable.media_like, getString(R.string.NgramClipsLike)) { like() }
            column.addView(likeIcon, LayoutHelper.createLinear(48, 44))
            column.addView(count(likes), LayoutHelper.createLinear(48, LayoutHelper.WRAP_CONTENT))
            column.addView(button(context, R.drawable.msg_msgbubble, getString(R.string.CommentsTitle)) { openPost() }, LayoutHelper.createLinear(48, 44, 0f, 8f, 0f, 0f))
            column.addView(count(comments), LayoutHelper.createLinear(48, LayoutHelper.WRAP_CONTENT))
            column.addView(button(context, R.drawable.msg_filled_shareout, getString(R.string.ShareFile)) { share() }, LayoutHelper.createLinear(48, 44, 0f, 8f, 0f, 0f))
            column.addView(button(context, R.drawable.ic_ab_other, getString(R.string.AccDescrMoreOptions), ::menu), LayoutHelper.createLinear(48, 44, 0f, 8f, 0f, 0f))
            box.addView(column, LayoutHelper.createFrame(48, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.BOTTOM or Gravity.RIGHT, 0f, 0f, 6f, 96f))

            val bottom = LinearLayout(context)
            bottom.orientation = LinearLayout.VERTICAL
            val line = LinearLayout(context)
            line.gravity = Gravity.CENTER_VERTICAL
            avatar.setRoundRadius(dp(18f))
            avatar.setOnClickListener { openPost() }
            line.addView(avatar, LayoutHelper.createLinear(36, 36))
            val names = LinearLayout(context)
            names.orientation = LinearLayout.VERTICAL
            name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
            name.typeface = AndroidUtilities.bold()
            name.setTextColor(Color.WHITE)
            name.maxLines = 1
            name.ellipsize = TextUtils.TruncateAt.END
            name.maxWidth = dp(170f)
            members.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
            members.setTextColor(0xB3FFFFFF.toInt())
            names.addView(name)
            names.addView(members)
            line.addView(names, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 10f, 0f, 10f, 0f))
            join.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            join.typeface = AndroidUtilities.bold()
            join.setTextColor(Color.WHITE)
            join.gravity = Gravity.CENTER
            join.setPadding(dp(14f), 0, dp(14f), 0)
            join.background = Theme.createRoundRectDrawable(dp(15f), 0x40FFFFFF)
            ScaleStateListAnimator.apply(join)
            join.setOnClickListener { join() }
            line.addView(join, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 30))
            bottom.addView(line)
            text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            text.setTextColor(Color.WHITE)
            text.maxLines = 2
            text.ellipsize = TextUtils.TruncateAt.END
            text.setOnClickListener { text.maxLines = if (text.maxLines == 2) 14 else 2 }
            bottom.addView(text, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 8f, 0f, 0f))
            box.addView(bottom, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.BOTTOM, 14f, 0f, 64f, 14f))
            bottom.setPadding(0, 0, 0, AndroidUtilities.navigationBarHeight)
        }

        private fun count(view: TextView) = view.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
            typeface = AndroidUtilities.bold()
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        private fun chat(): TLRPC.Chat? = message?.let { messagesController.getChat(-it.dialogId) }

        fun bind(clip: MessageObject) {
            if (message === clip) {
                refresh()
                return
            }
            release()
            message = clip
            text.maxLines = 2
            val document = clip.document
            val thumb = FileLoader.getClosestPhotoSizeWithSize(document.thumbs, 640)
            cover.setImage(ImageLocation.getForDocument(thumb, document), null, null as ImageLocation?, null, 0, clip)
            cover.alpha = 1f
            refresh()
        }

        private fun refresh() {
            val clip = message ?: return
            val chat = chat()
            likes.text = short(clip.messageOwner.reactions?.results?.sumOf { it.count } ?: 0)
            val liked = clip.messageOwner.reactions?.results?.any { it.chosen } == true
            likeIcon.setImageResource(if (liked) R.drawable.media_like_active else R.drawable.media_like)
            likeIcon.setColorFilter(if (liked) 0xFFFF3B4E.toInt() else Color.WHITE, PorterDuff.Mode.SRC_IN)
            comments.text = short(clip.messageOwner.replies?.takeIf { it.comments }?.replies ?: 0)
            val drawable = AvatarDrawable()
            if (chat != null) drawable.setInfo(currentAccount, chat)
            avatar.setForUserOrChat(chat, drawable)
            name.text = chat?.title
            val count = chat?.participants_count ?: 0
            members.text = if (count > 0) LocaleController.formatPluralStringComma("Subscribers", count) else ""
            members.visibility = if (count > 0) View.VISIBLE else View.GONE
            join.visibility = if (chat != null && ChatObject.isNotInChat(chat)) View.VISIBLE else View.GONE
            join.text = getString(R.string.ChannelJoin)
            text.text = clip.messageOwner.message
            text.visibility = if (TextUtils.isEmpty(clip.messageOwner.message)) View.GONE else View.VISIBLE
        }

        private fun short(count: Int) = if (count > 0) LocaleController.formatShortNumber(count, null) else ""

        fun play(on: Boolean) {
            val clip = message ?: return
            if (!on) {
                player?.pause()
                return
            }
            player?.let {
                it.play()
                return
            }
            val document = clip.document ?: return
            val new = VideoPlayer()
            player = new
            new.setTextureView(video)
            new.setLooping(true)
            new.setMute(muted)
            new.setDelegate(object : VideoPlayer.VideoPlayerDelegate {
                override fun onStateChanged(playWhenReady: Boolean, playbackState: Int) = Unit
                override fun onError(player: VideoPlayer, e: Exception) = FileLog.e(e)
                override fun onRenderedFirstFrame() {
                    cover.animate().alpha(0f).setDuration(120).start()
                }

                override fun onVideoSizeChanged(width: Int, height: Int, unappliedRotationDegrees: Int, pixelWidthHeightRatio: Float) {
                    if (width <= 0 || height <= 0 || box.width == 0) return
                    val scale = minOf(box.width / width.toFloat(), box.height / height.toFloat())
                    val fill = maxOf(box.width / width.toFloat(), box.height / height.toFloat())
                    val used = if (fill / scale < 1.18f) fill else scale
                    video.layoutParams = (video.layoutParams as FrameLayout.LayoutParams).also {
                        it.width = (width * used).toInt()
                        it.height = (height * used).toInt()
                    }
                }
            })
            try {
                new.preparePlayer(VideoPlayer.VideoUri.getUri(currentAccount, document, FileLoader.getInstance(currentAccount).getFileReference(clip)), "other")
                new.setPlayWhenReady(true)
            } catch (e: Exception) {
                FileLog.e(e)
            }
        }

        fun release() {
            player?.releasePlayer(true)
            player = null
            message = null
            cover.animate().cancel()
        }

        private fun like() {
            val clip = message ?: return
            val heart = ReactionsLayoutInBubble.VisibleReaction.fromEmojicon("❤")
            clip.selectReaction(heart, false, false)
            sendMessagesHelper.sendReaction(clip, clip.choosenReactions, heart, false, true, this@ClipsActivity) { refresh() }
            refresh()
        }

        private fun openPost() {
            val clip = message ?: return
            val arguments = Bundle()
            arguments.putLong("chat_id", -clip.dialogId)
            arguments.putInt("message_id", clip.id)
            presentFragment(ChatActivity(arguments))
        }

        private fun share() {
            val clip = message ?: return
            if (messagesController.isPeerNoForwards(clip.dialogId)) {
                BulletinFactory.of(this@ClipsActivity).createSimpleBulletin(R.raw.error, getString(R.string.NgramClipsProtected)).show()
                return
            }
            val link = ChatObject.getPublicUsername(chat())?.let { "https://t.me/$it/${clip.id}" }
            showDialog(ShareAlert(parentActivity, arrayListOf(clip), null, true, link, false))
        }

        private fun join() {
            val chat = chat() ?: return
            messagesController.addUserToChat(chat.id, userConfig.currentUser, 0, null, this@ClipsActivity) { refresh() }
            join.text = getString(R.string.NgramClipsJoined)
            join.postDelayed({ join.visibility = View.GONE }, 1200)
        }

        private fun menu(anchor: View) {
            val clip = message ?: return
            ItemOptions.makeOptions(this@ClipsActivity, anchor)
                .add(R.drawable.msg_channel, getString(R.string.OpenChannel2)) { openPost() }
                .add(if (muted) R.drawable.msg_unmute else R.drawable.msg_mute, getString(if (muted) R.string.NgramClipsSound else R.string.NgramClipsMute)) {
                    muted = !muted
                    player?.setMute(muted)
                }
                .add(R.drawable.msg_cancel, getString(R.string.NgramClipsHide)) { feed.hide(clip) }
                .show()
        }
    }
}
