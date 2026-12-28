/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.edit
import org.ngram.admin.Board
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.guard.Guard
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AvatarDrawable
import org.telegram.ui.Components.BackupImageView
import org.telegram.ui.Components.LayoutHelper

/**
 * The wall of a person, a channel, a group or a bot. What is written on it stands in the open group of Ngram, so Telegram itself
 * says who wrote it. Its owner decides what is hidden and who may not write; every phone applies that when it shows the wall.
 */
object Wall {
    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_wall", Context.MODE_PRIVATE) }
    private val known = HashMap<Long, List<Club.Entry>>()
    private val asked = HashMap<Long, Long>()

    /** The wall that belongs to nobody: everybody who uses Ngram writes on it, and the author keeps order there. */
    const val COMMON = 0L

    fun isOpen(dialog: Long) = Club.there && if (dialog == COMMON) Features.on(Feature.COMMON_WALL) else Looks.value(dialog, Perk.GUESTS) != null

    /** What the one who keeps order on this wall has decided. */
    internal fun rule(dialog: Long, perk: Perk): String? = if (dialog == COMMON) Board.common(perk) else Looks.value(dialog, perk)

    /** What the owner asks the guests; the answers come to the wall. */
    fun questions(dialog: Long): List<String> = rule(dialog, Perk.ASK)?.lines()?.map(String::trim)?.filter(String::isNotEmpty)?.take(MOST_QUESTIONS).orEmpty()

    /** A word for a question: the answer carries it, and the question itself is not repeated. */
    internal fun mark(question: String) = "%08x".format(java.util.Locale.ROOT, question.trim().hashCode())

    /** The user has deleted it; the group is read again later. */
    internal fun drop(dialog: Long, id: Int) {
        known[dialog] = of(dialog).filter { it.id != id }
    }

    /** What was read last. */
    fun of(dialog: Long): List<Club.Entry> = known[dialog].orEmpty()

    fun load(account: Int, dialog: Long, again: Boolean, done: (Boolean) -> Unit) {
        if (!isOpen(dialog)) return done(false)
        val now = System.currentTimeMillis()
        if (!again && now - (asked[dialog] ?: 0) in 0 until 120_000) return done(true)
        asked[dialog] = now
        Club.wall(account, dialog) { found ->
            if (found == null) asked.remove(dialog) else known[dialog] = found
            done(found != null)
        }
    }

    /** Everything that may be shown, the pinned one first and then the newest; answers to one post follow it from the oldest. */
    fun shown(account: Int, dialog: Long): List<Pair<Club.Entry, Boolean>> {
        val blocked = MessagesController.getInstance(account).blockePeers
        return order(
            of(dialog), rule(dialog, Perk.HIDDEN).numbers().toSet(), rule(dialog, Perk.SHUT).numbers().toSet(), rule(dialog, Perk.PIN)?.toLongOrNull(),
        ) { from -> from != dialog && (blocked.indexOfKey(from) >= 0 || Guard.hides(account, from)) }
    }

    internal fun String?.numbers(): List<Long> = this?.split(',')?.mapNotNull { it.trim().toLongOrNull() }.orEmpty()

    internal fun order(all: List<Club.Entry>, hidden: Set<Long>, shut: Set<Long>, pin: Long?, away: (Long) -> Boolean): List<Pair<Club.Entry, Boolean>> {
        val good = all.filter { (it.text.isNotEmpty() || it.media.isNotEmpty()) && it.from != 0L && it.id.toLong() !in hidden && it.from !in shut && !away(it.from) }
            // the same words again and again are one post
            .distinctBy { listOf(it.from, it.reply, it.text, it.media.map { one -> one.id }) }
        val roots = good.filter { it.reply == 0 }
        val under = good.filter { it.reply != 0 }.groupBy { it.reply }
        // what was answered to is gone, and so is the answer
        return roots.sortedWith(compareByDescending<Club.Entry> { it.id.toLong() == pin }.thenByDescending { it.id })
            .flatMap { root -> listOf(root to false) + under[root.id].orEmpty().sortedBy { it.id }.map { it to true } }
    }

    /** A post in one line, where there is no place for its pictures. */
    internal fun line(post: Club.Entry): String = post.text.replace('\n', ' ').ifEmpty {
        when (post.media.firstOrNull()?.let { Pieces.kind(it.messageOwner) }) {
            Pieces.Kind.PHOTO -> getString(R.string.AttachPhoto)
            Pieces.Kind.VIDEO -> getString(R.string.AttachVideo)
            Pieces.Kind.ROUND -> getString(R.string.AttachRound)
            Pieces.Kind.VOICE -> getString(R.string.AttachAudio)
            null -> ""
        }
    }

    /** How many posts of others the owner has not seen yet. */
    fun fresh(account: Int, dialog: Long): Int {
        val seen = store.getInt("seen_$dialog", 0)
        val me = UserConfig.getInstance(account).clientUserId
        return shown(account, dialog).count { it.first.id > seen && it.first.from != me }
    }

    fun seen(dialog: Long) = of(dialog).maxOfOrNull { it.id }?.let { last -> store.edit { putInt("seen_$dialog", last) } } ?: Unit

    /** Without signs that nobody sees or that turn a text around. */
    internal fun clean(text: String) = text.filter { it == '\n' || !it.isISOControl() && it !in '\u202A'..'\u202E' && it !in '\u2066'..'\u2069' && it != '\u200E' && it != '\u200F' }
        .replace(Regex("\\n{3,}"), "\n\n").trim().take(MOST_WORDS)

    const val MOST_WORDS = 1000
    const val MOST_QUESTIONS = 3
}

/** The picture of somebody with the frame they have. */
internal class FacePicture(context: Context) : BackupImageView(context) {
    private var dialog = 0L
    private val rect = RectF()

    fun set(account: Int, dialog: Long, size: Float) {
        this.dialog = dialog
        val one = MessagesController.getInstance(account).getUserOrChat(dialog)
        setRoundRadius(dp(size / 2))
        setForUserOrChat(one, AvatarDrawable().apply { setInfo(account, one) })
    }

    override fun onDraw(canvas: Canvas) {
        Drawn.watch(this)
        // "width" is a field of the parent here, and it is -1
        val side = measuredWidth.toFloat()
        rect.set(0f, 0f, side, measuredHeight.toFloat())
        val saved = LookHooks.begin(canvas, rect, side / 2, dialog)
        super.onDraw(canvas)
        canvas.restoreToCount(saved)
        LookHooks.picture(canvas, rect, side / 2, dialog, 1f)
    }
}

/** The door to a wall in the profile: what the owner asks, and who wrote last. */
class WallRow(context: Context, private val provider: Theme.ResourcesProvider?) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        clipChildren = false
    }

    private fun words(size: Float, color: Int) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
        setTextColor(Theme.getColor(color, provider))
        ellipsize = TextUtils.TruncateAt.END
    }

    /** False when there is nothing of a wall. */
    fun set(account: Int, dialog: Long, open: (question: String?) -> Unit): Boolean {
        removeAllViews()
        if (!Wall.isOpen(dialog)) return false
        val self = dialog == UserConfig.getInstance(account).clientUserId
        for (question in Wall.questions(dialog)) addView(ask(dialog, question, self, open), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 16f, 4f, 16f, 6f))
        addView(door(account, dialog, self) { open(null) }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
        return true
    }

    private fun ask(dialog: Long, question: String, self: Boolean, open: (String?) -> Unit) = LinearLayout(context).apply {
        val accent = Theme.getColor(Theme.key_featuredStickers_addButton, provider)
        val answers = Wall.of(dialog).count { it.answer == Wall.mark(question) }
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14f), dp(10f), dp(12f), dp(11f))
        background = Theme.createSimpleSelectorRoundRectDrawable(dp(14f), Theme.multAlpha(accent, .09f), Theme.multAlpha(accent, .18f))
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(words(13f, Theme.key_windowBackgroundWhiteGrayText2).apply {
                text = getString(R.string.NgramLookAsk) + if (answers > 0) " · " + getString(R.string.NgramWallAnswers) + " $answers" else ""
            })
            addView(words(15.5f, Theme.key_windowBackgroundWhiteBlackText).apply {
                text = question
                typeface = AndroidUtilities.bold()
                maxLines = 3
            }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 1f, 0f, 0f))
        }, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f))
        if (!self) addView(words(14f, Theme.key_featuredStickers_buttonText).apply {
            text = getString(R.string.NgramWallAnswer)
            typeface = AndroidUtilities.bold()
            isSingleLine = true
            gravity = Gravity.CENTER
            setPadding(dp(14f), 0, dp(14f), 0)
            background = Theme.createRoundRectDrawable(dp(16f), accent)
        }, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 32, 12f, 0f, 0f, 0f))
        setOnClickListener { open(question) }
    }

    private fun door(account: Int, dialog: Long, self: Boolean, open: () -> Unit) = LinearLayout(context).apply {
        val posts = Wall.shown(account, dialog).filter { !it.second }.map { it.first }.sortedByDescending { it.date }
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false
        setPadding(dp(16f), dp(8f), dp(14f), dp(8f))
        background = Theme.getSelectorDrawable(false)
        setOnClickListener { open() }

        val people = posts.map { it.from }.distinct().take(3)
        if (people.isEmpty()) addView(ImageView(context).apply {
            val accent = Theme.getColor(Theme.key_featuredStickers_addButton, provider)
            scaleType = ImageView.ScaleType.CENTER
            setImageResource(R.drawable.msg_edit)
            setColorFilter(accent)
            background = Theme.createCircleDrawable(dp(38f), Theme.multAlpha(accent, .12f))
        }, LayoutHelper.createLinear(38, 38, 0f, 0f, 12f, 0f)) else addView(FrameLayout(context).apply {
            clipChildren = false
            // the last one lies on top
            for (i in people.indices.reversed()) addView(FacePicture(context).apply { set(account, people[i], 32f) }, LayoutHelper.createFrame(32, 32f, Gravity.CENTER_VERTICAL or Gravity.START, i * 20f, 0f, 0f, 0f))
        }, LayoutHelper.createLinear(32 + (people.size - 1) * 20, 38, 0f, 0f, 12f, 0f))

        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(words(15.5f, Theme.key_windowBackgroundWhiteBlackText).apply {
                text = getString(R.string.NgramWall) + if (posts.isEmpty()) "" else " · ${posts.size}"
                typeface = AndroidUtilities.bold()
                isSingleLine = true
            })
            addView(words(14f, Theme.key_windowBackgroundWhiteGrayText2).apply {
                val last = posts.firstOrNull()
                text = if (last == null) getString(if (self) R.string.NgramWallEmptyOwn else R.string.NgramWallEmpty) else last.name + ": " + Wall.line(last)
                isSingleLine = true
            }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 1f, 0f, 0f))
        }, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f))

        val fresh = if (self) Wall.fresh(account, dialog) else 0
        if (fresh > 0) addView(words(13f, Theme.key_chats_unreadCounterText).apply {
            text = "+$fresh"
            gravity = Gravity.CENTER
            typeface = AndroidUtilities.bold()
            setPadding(dp(7f), 0, dp(7f), 0)
            background = Theme.createRoundRectDrawable(dp(11f), Theme.getColor(Theme.key_chats_unreadCounter, provider))
        }, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 22, 8f, 0f, 0f, 0f))
        addView(ImageView(context).apply {
            setImageResource(R.drawable.msg_arrowright)
            setColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon, provider))
            if (LocaleController.isRTL) scaleX = -1f
        }, LayoutHelper.createLinear(20, 20, 6f, 0f, 0f, 0f))
    }
}
