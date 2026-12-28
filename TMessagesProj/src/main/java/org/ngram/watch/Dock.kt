/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.watch

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.text.TextUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.AvatarsImageView
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.ChatActivityTopPanelLayout
import org.telegram.ui.Components.ItemOptions
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.PlayPauseDrawable
import org.telegram.ui.Components.SeekBarView
import org.telegram.ui.Components.VideoForwardDrawable
import org.telegram.ui.ProfileActivity
import java.util.Locale
import kotlin.math.abs

/**
 * The room at the top of its chat, among Telegram's own panels: the picture, the time, who is here. Below it the chat is what it
 * always is, so photos, voice and round messages, stickers and answers are there without anything of our own.
 */
class Dock private constructor(private val chat: ChatActivity, private val panel: ChatActivityTopPanelLayout) : RoomWindow.Place {
    private var room: Room? = null
    private var body: Body? = null
    private var awake = false
    private val look: () -> Unit = { refresh() }
    private val ticking = object : Runnable {
        override fun run() {
            val one = room ?: return
            one.quiet = chat.chatActivityEnterView?.isRecordingAudioVideo == true
            one.window.tick()
            body?.times()
            AndroidUtilities.runOnUIThread(this, 250)
        }
    }

    init { Room.watch(look) }

    fun resume() {
        awake = true
        refresh()
        val one = room ?: return
        one.screen?.show()
        one.window.dock(this)
        body?.renew()
        AndroidUtilities.cancelRunOnUIThread(ticking)
        ticking.run()
    }

    fun pause() {
        awake = false
        AndroidUtilities.cancelRunOnUIThread(ticking)
        // the whole app or only this chat is left: that is known a moment later
        AndroidUtilities.runOnUIThread({ if (!awake) left() }, 30)
    }

    private fun left() {
        val one = room ?: return
        one.quiet = false
        if (!one.window.holds(this)) return
        if (ApplicationLoader.mainInterfacePaused) {
            one.window.hidden()
            return
        }
        one.window.gone(this)
        one.window.float()
    }

    fun destroy() {
        Room.unwatch(look)
        room?.forget(look)
        if (awake) pause() else left()
    }

    override fun seen() = awake
    override fun take(screen: Screen) { body?.take(screen) }

    private fun refresh() {
        val fresh = Room.now?.takeIf { it.dialog == chat.dialogId && it.account == chat.currentAccount && !it.over }
        if (fresh !== room) {
            room?.forget(look)
            room = fresh
            fresh?.listen(look)
            body?.let { old ->
                body = null
                panel.setViewVisible(old, false)
                AndroidUtilities.runOnUIThread({ panel.removeView(old) }, 400)
            }
            if (fresh != null) {
                val made = Body(panel.context, fresh).also { body = it }
                panel.addView(made, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
                panel.setPriority(made, 0)
                panel.setDebugName(made, "together")
                panel.setViewVisible(made, true)
                if (awake) resume()
            }
        }
        body?.renew()
    }

    @SuppressLint("ViewConstructor")
    private inner class Body(context: Context, private val one: Room) : LinearLayout(context) {
        private val stage = Stage(context, { one }, ::press)
        private val seek = SeekBarView(context, chat.resourceProvider)
        private val mark = PlayPauseDrawable(16)
        private val button = icon(0, R.string.AccActionPlay) { press { one.toggle() } }
        private val head = line(14f, Theme.key_chat_topPanelTitle).apply { typeface = AndroidUtilities.bold() }
        private val under = line(12f, Theme.key_chat_topPanelMessage)
        private val faces = AvatarsImageView(context, false)
        private val little = icon(R.drawable.msg_voice_pip, R.string.NgramTogetherSmall) { if (one.window.floats) one.window.back() else one.window.float(true); renew() }
        private val whole = icon(R.drawable.msg_maxvideo, R.string.NgramTogetherWhole) { chat.presentFragment(TogetherActivity()) }
        private val more = icon(R.drawable.ic_ab_other, R.string.AccDescrMoreOptions, ::menu)
        private var dragging = false
        private var people = emptyList<Long>()

        init {
            orientation = VERTICAL
            stage.touched = { chat.presentFragment(TogetherActivity()) }
            addView(stage, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
            seek.setReportChanges(false)
            seek.setDelegate(object : SeekBarView.SeekBarViewDelegate {
                override fun onSeekBarDrag(stop: Boolean, progress: Float) {
                    val end = one.screen?.duration ?: 0
                    if (stop && end > 0) one.seek((end * progress).toLong())
                }

                override fun onSeekBarPressed(pressed: Boolean) { dragging = pressed }
            })
            addView(seek, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 24, 2f, 4f, 2f, 0f))
            val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            mark.setColor(color(Theme.key_chat_topPanelLine))
            button.colorFilter = null
            button.setImageDrawable(mark)
            mark.setParent(button)
            row.addView(button, LayoutHelper.createLinear(44, 44))
            val words = LinearLayout(context).apply { orientation = VERTICAL }
            words.addView(head)
            words.addView(under)
            row.addView(words, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 0, 0, 4, 0))
            faces.setStyle(org.telegram.ui.Components.AvatarsDrawable.STYLE_MESSAGE_SEEN)
            faces.setSize(dp(24f))
            faces.setOnClickListener { who(ItemOptions.makeOptions(chat, faces)).show() }
            row.addView(faces, LayoutHelper.createLinear(24, 32, 0f, 0f, 4f, 0f))
            row.addView(little, LayoutHelper.createLinear(38, 44))
            row.addView(whole, LayoutHelper.createLinear(38, 44))
            row.addView(more, LayoutHelper.createLinear(38, 44))
            addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 0f, 0f, 2f, 2f))
        }

        private fun color(key: Int) = Theme.getColor(key, chat.resourceProvider)

        private fun icon(picture: Int, about: Int, press: () -> Unit) = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            if (picture != 0) setImageResource(picture)
            colorFilter = PorterDuffColorFilter(color(Theme.key_chat_topPanelClose), PorterDuff.Mode.SRC_IN)
            background = Theme.createSelectorDrawable(color(Theme.key_listSelector), 1, dp(18f))
            contentDescription = getString(about)
            setOnClickListener { press() }
        }

        private fun line(size: Float, key: Int) = TextView(context).apply {
            setTextColor(color(key))
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }

        fun take(screen: Screen) = stage.take(screen)

        /** What changes rarely: who is here and which buttons make sense. */
        fun renew() {
            val song = one.media?.isMusic == true
            stage.visibility = if (song || one.window.floats) GONE else VISIBLE
            whole.visibility = if (song || one.window.floats) GONE else VISIBLE
            little.setImageResource(if (one.window.floats) R.drawable.pip_enlarge else R.drawable.msg_voice_pip)
            little.contentDescription = getString(if (one.window.floats) R.string.NgramTogetherBig else R.string.NgramTogetherSmall)
            val all = one.people()
            if (all != people) {
                val first = people.isEmpty()
                people = all
                val controller = MessagesController.getInstance(one.account)
                val shown = all.take(3)
                for (i in 0 until 3) faces.setObject(i, one.account, shown.getOrNull(i)?.let(controller::getUserOrChat))
                faces.setCount(shown.size)
                faces.layoutParams = faces.layoutParams.apply { width = dp(24f) + (shown.size - 1).coerceAtLeast(0) * dp(16f) }
                faces.commitTransition(!first)
                faces.contentDescription = all.joinToString { DialogObject.getName(one.account, it) }
            }
            times()
        }

        fun times() {
            val end = one.length()
            val at = one.at()
            mark.setPause(one.plays())
            button.contentDescription = getString(if (one.plays()) R.string.AccActionPause else R.string.AccActionPlay)
            if (!dragging && end > 0) seek.setProgress(at / end.toFloat())
            val time = clock(at) + " / " + clock(end)
            val state = one.state().ifEmpty { if (people.size < 2) getString(R.string.NgramTogetherAlone) else getString(R.string.NgramTogetherPaused) }
            val song = one.media?.isMusic == true
            put(head, if (song) one.title else time)
            put(under, if (song) "$time · $state" else state)
            stage.times()
        }

        private fun put(view: TextView, text: String) { if (view.text.toString() != text) view.text = text }

        private fun menu() {
            val options = ItemOptions.makeOptions(chat, more, true)
            if (one.leads) {
                val speeds = options.makeSwipeback()
                speeds.add(R.drawable.ic_ab_back, getString(R.string.Back)) { options.closeSwipeback() }
                speeds.addGap()
                for (value in floatArrayOf(.75f, 1f, 1.25f, 1.5f, 2f)) speeds.addChecked(abs((one.beat?.speed ?: 1f) - value) < .01f, "$value×".replace(".0×", "×")) {
                    one.speed(value)
                    options.dismiss()
                }
                options.add(R.drawable.msg_speed, getString(R.string.NgramTogetherSpeed)) { options.openSwipeback(speeds) }
            }
            val people = options.makeSwipeback()
            people.add(R.drawable.ic_ab_back, getString(R.string.Back)) { options.closeSwipeback() }
            people.addGap()
            who(people)
            options.add(R.drawable.msg_groups, getString(R.string.NgramTogetherWho)) { options.openSwipeback(people) }
            options.add(R.drawable.msg_voice_speaker, getString(R.string.NgramTogetherShift), ::shift)
            options.addGap()
            options.add(R.drawable.msg_leave, getString(if (one.hosting) R.string.NgramTogetherEnd else R.string.NgramTogetherLeave), true) { one.leave() }
            options.setGravity(Gravity.RIGHT).show()
        }

        private fun who(options: ItemOptions): ItemOptions {
            for (person in one.people().take(12)) options.add(R.drawable.msg_openprofile, DialogObject.getName(one.account, person)) { chat.presentFragment(ProfileActivity.of(person)) }
            return options
        }

        private fun shift() {
            val steps = (-300..300 step 50).toList()
            org.ngram.ui.Pick.one(chat.context, chat.resourceProvider, getString(R.string.NgramTogetherShift), steps.map { if (it > 0) "+$it" else "$it" }, steps.indexOf(one.shift), message = getString(R.string.NgramTogetherShiftInfo)) { one.shift = steps[it] }?.show()
        }

        private fun press(what: () -> Unit) {
            if (one.leads) what() else BulletinFactory.of(chat).createSimpleBulletin(R.raw.chats_infotip, getString(R.string.NgramTogetherHostOnly)).show()
        }
    }

    companion object {
        /** Null where there is no room for it: in previews, searches and the like. */
        @JvmStatic
        fun of(chat: ChatActivity, panel: ChatActivityTopPanelLayout): Dock? =
            if (chat.chatMode != 0 || chat.isInPreviewMode || chat.isInsideContainer || !Features.on(Feature.TOGETHER)) null else Dock(chat, panel)

        internal fun clock(ms: Long): String = (ms / 1000).let { s -> if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60) }
    }
}

/** The picture itself. Two touches at the side go ten seconds back or on, as in Telegram's own viewer, in the middle they stop and start it. */
@SuppressLint("ViewConstructor")
internal class Stage(context: Context, private val room: () -> Room?, private val press: (() -> Unit) -> Unit) : FrameLayout(context) {
    private val word = TextView(context).apply {
        setTextColor(-1)
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
        gravity = Gravity.CENTER
        setPadding(dp(24f), 0, dp(24f), 0)
    }
    private val jump = VideoForwardDrawable(false)
    var touched: (() -> Unit)? = null
    private val hand = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(event: MotionEvent) = true
        override fun onSingleTapConfirmed(event: MotionEvent): Boolean {
            touched?.invoke()
            return true
        }

        override fun onDoubleTap(event: MotionEvent): Boolean {
            val left = event.x < width / 3f
            if (!left && event.x < width * 2 / 3f) press { room()?.toggle() } else press {
                room()?.step(if (left) -STEP else STEP)
                jump.setOneShootAnimation(true)
                jump.setLeftSide(left)
                jump.addTime(STEP)
                invalidate()
            }
            return true
        }
    })

    init {
        setBackgroundColor(0xff000000.toInt())
        addView(word, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        jump.setDelegate(object : VideoForwardDrawable.VideoForwardDrawableDelegate {
            override fun onAnimationEnd() {}
            override fun invalidate() = this@Stage.invalidate()
        })
    }

    fun take(screen: Screen) {
        if (screen.parent === this) return times()
        for (i in childCount - 1 downTo 0) if (getChildAt(i) is Screen) removeViewAt(i)
        (screen.parent as? ViewGroup)?.removeView(screen)
        addView(screen, 0, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER))
        requestLayout()
        times()
    }

    fun times() {
        val text = room()?.trouble().orEmpty()
        if (word.text.toString() != text) word.text = text
        // nothing may lie over the player of YouTube while it plays
        word.visibility = if (text.isEmpty()) GONE else VISIBLE
        keepScreenOn = room()?.plays() == true
    }

    override fun onInterceptTouchEvent(event: MotionEvent) = room()?.screen !is TubeScreen
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent) = room()?.screen !is TubeScreen && hand.onTouchEvent(event)

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        if (MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY) return super.onMeasure(widthSpec, heightSpec)
        val wide = MeasureSpec.getSize(widthSpec)
        val shape = room()?.screen?.shape ?: (16 / 9f)
        val high = minOf((wide / shape).toInt(), (AndroidUtilities.displaySize.y * .34f).toInt())
        super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(high, MeasureSpec.EXACTLY))
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (jump.isAnimating) {
            jump.setBounds(0, 0, width, height)
            jump.draw(canvas)
        }
    }

    private companion object { const val STEP = 10_000L }
}
