/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.guard

import android.content.Context
import android.graphics.drawable.Drawable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import androidx.core.content.edit
import org.json.JSONObject
import org.ngram.admin.Board
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.BuildConfig
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.messenger.UserObject
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.ScamDrawable

/**
 * Warnings of the author of Ngram about people, bots, channels and groups, and those whom the user has put away on this
 * phone. A warning never takes a chat away: it says what is known, and the user decides. Nothing here is told to Telegram.
 */
object Guard {
    /** A reason, and the [badge] that stands next to the name once the author has confirmed it. */
    enum class Kind(val title: Int, val badge: Int) {
        SCAM(R.string.NgramGuardScam, R.string.NgramGuardBadgeScam), SPAM(R.string.NgramGuardSpam, R.string.NgramGuardBadgeSpam),
        FAKE(R.string.NgramGuardFake, R.string.NgramGuardBadgeFake), VIRUS(R.string.NgramGuardVirus, R.string.NgramGuardBadgeVirus),
        ABUSE(R.string.NgramGuardAbuse, R.string.NgramGuardBadgeAbuse), ADULT(R.string.NgramGuardAdult, R.string.NgramGuardBadgeAdult),
        FRAUD(R.string.NgramGuardFraud, R.string.NgramGuardBadgeFraud), PRIVACY(R.string.NgramGuardPrivacy, R.string.NgramGuardBadgePrivacy),
        LIES(R.string.NgramGuardLies, R.string.NgramGuardBadgeLies), STOLEN(R.string.NgramGuardStolen, R.string.NgramGuardBadgeStolen),
        OTHER(R.string.NgramGuardOther, R.string.NgramGuardBadgeOther), MISTAKE(R.string.NgramGuardMistake, R.string.NgramGuardBadgeOther);

        companion object {
            fun of(name: String) = entries.find { it.name == name } ?: OTHER
            val reasons get() = entries - MISTAKE
        }
    }

    /** What the author says: a warning, or that it is better not to go there at all ([block]). */
    class Mark(val block: Boolean, val kind: Kind, val why: String?, val at: Long, val until: Long) {
        val title get() = getString(if (block) R.string.NgramGuardBlocked else R.string.NgramGuardWarning)
        val words get() = listOfNotNull(getString(kind.title), why).joinToString("\n")

        fun write(): JSONObject = JSONObject().put("block", block).put("kind", kind.name).put("at", at).apply {
            if (!why.isNullOrBlank()) put("why", why)
            if (until > 0) put("until", until)
        }

        companion object {
            fun parse(one: JSONObject) = Mark(
                one.optBoolean("block"), Kind.of(one.optString("kind")).takeIf { it != Kind.MISTAKE } ?: Kind.OTHER,
                one.optString("why").trim().take(MOST_WORDS).ifEmpty { null }, one.optLong("at"), one.optLong("until").coerceAtLeast(0),
            )
        }
    }

    const val MOST_WORDS = 500

    /** The codes for signing in come from these; a warning about them could lock somebody out. */
    private val TELEGRAM = setOf(489000L, 1271266957L)
    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_guard", Context.MODE_PRIVATE) }

    @Volatile private var marks: Map<Long, Mark> = emptyMap()
    @Volatile private var away: Map<Long, Set<Long>>? = null

    /** Grows when somebody is put away or a warning comes, so that the feeds look again. */
    @Volatile var version = 0
        private set

    private fun me(account: Int) = UserConfig.getInstance(account).clientUserId

    /** Nobody can be warned about these, whatever the list says. */
    fun isSafe(dialog: Long): Boolean = dialog == 0L || UserObject.isService(dialog) || dialog in TELEGRAM || BuildConfig.NGRAM_OWNER != 0L && dialog == BuildConfig.NGRAM_OWNER ||
        Board.isHelper(dialog) || (0 until UserConfig.MAX_ACCOUNT_COUNT).any { me(it) == dialog } ||
        dialog < 0 && listOfNotNull(Board.place, Board.club, Board.newsPlace).any { it.id == -dialog }

    /** The new list, without what has ended. */
    internal fun take(all: Map<Long, Mark>, now: Long) {
        val new = all.filter { (dialog, mark) -> (mark.until == 0L || mark.until > now) && !isSafe(dialog) }
        val same = new.size == marks.size && new.all { (dialog, mark) -> marks[dialog]?.let { it.at == mark.at && it.block == mark.block && it.kind == mark.kind } == true }
        marks = new
        if (same) return
        changed()
        for (account in 0 until UserConfig.MAX_ACCOUNT_COUNT) if (UserConfig.getInstance(account).isClientActivated) NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogsNeedReload)
    }

    private fun changed() {
        version++
        channels = null
    }

    @JvmStatic
    fun mark(dialog: Long): Mark? = if (marks.isEmpty() || !Features.on(Feature.GUARD)) null else marks[dialog]

    // those whom the user has put away

    private fun away(user: Long): Set<Long> {
        val all = away ?: HashMap<Long, Set<Long>>().also { map ->
            for ((key, value) in store.all) if (key.startsWith("away_")) map[key.substring(5).toLongOrNull() ?: continue] = (value as? Set<*>).orEmpty().mapNotNullTo(HashSet()) { (it as? String)?.toLongOrNull() }
            away = map
        }
        return all[user].orEmpty()
    }

    @JvmStatic
    fun isAway(account: Int, dialog: Long) = dialog in away(me(account))

    fun all(account: Int): Set<Long> = away(me(account))

    fun setAway(account: Int, dialog: Long, put: Boolean) {
        val user = me(account)
        val new = if (put) away(user) + dialog else away(user) - dialog
        store.edit { if (new.isEmpty()) remove("away_$user") else putStringSet("away_$user", new.mapTo(HashSet()) { it.toString() }) }
        away = away.orEmpty() + (user to new)
        changed()
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogsNeedReload)
    }

    /** Its posts are not shown in feeds and not recommended. */
    fun hides(account: Int, dialog: Long) = isAway(account, dialog) || mark(dialog)?.block == true

    @Volatile private var channels: Pair<Long, Set<Long>>? = null

    /** The same for the clips, which know channels by positive numbers. */
    fun hiddenChannels(account: Int = UserConfig.selectedAccount): Set<Long> {
        val user = me(account)
        channels?.let { if (it.first == user) return it.second }
        val warned = if (Features.on(Feature.GUARD)) marks.filterValues { it.block }.keys else emptySet()
        return (away(user) + warned).filter { it < 0 }.mapTo(HashSet()) { -it }.also { channels = user to it }
    }

    // messages

    private fun sender(message: MessageObject) = message.messageOwner?.let { if (it.from_id == null) 0 else MessageObject.getPeerId(it.from_id) } ?: 0

    /** A message in a group from somebody whom the user has put away. Asked while a message is drawn. */
    @JvmStatic
    fun covers(message: MessageObject): Boolean {
        val mine = away(me(message.currentAccount))
        if (mine.isEmpty() || message.isOutOwner) return false
        val from = sender(message)
        return from != 0L && from != message.dialogId && from in mine
    }

    /** The words of such a message are not shown; the message itself stays, and comes back together with its writer. */
    @JvmStatic
    fun cover(message: MessageObject, text: CharSequence?): CharSequence? {
        if (text.isNullOrEmpty() || !covers(message)) return text
        val words = getString(R.string.NgramGuardHidden)
        return SpannableString(words).apply { setSpan(StyleSpan(android.graphics.Typeface.ITALIC), 0, words.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }

    /** Whoever is put away makes no sound. A warning of the author does not silence anybody: that is up to the user. */
    @JvmStatic
    fun silences(message: MessageObject, dialog: Long) = isAway(message.currentAccount, dialog) || covers(message) || sender(message).let { it != 0L && isQuiet(message.currentAccount, it) }

    /** Its words stay on the screen but call for no attention, in whatever chat they are written. */
    fun isQuiet(account: Int, dialog: Long) = quiet(me(account)).contains(dialog)

    @Volatile private var quiet: Pair<Long, Set<Long>>? = null

    private fun quiet(user: Long): Set<Long> {
        quiet?.let { if (it.first == user) return it.second }
        return store.getStringSet("quiet_$user", null).orEmpty().mapNotNullTo(HashSet()) { it.toLongOrNull() }.also { quiet = user to it }
    }

    fun setQuiet(account: Int, dialog: Long, put: Boolean) {
        val user = me(account)
        val new = if (put) quiet(user) + dialog else quiet(user) - dialog
        store.edit { putStringSet("quiet_$user", new.mapTo(HashSet()) { it.toString() }) }
        quiet = user to new
    }

    // labels next to the name

    private val labels = HashMap<Int, ScamDrawable>()
    private const val ORANGE = 0xFFE07A10.toInt()

    private fun color(type: Int, resources: Theme.ResourcesProvider? = null) = if ((type - ScamDrawable.TYPE_NGRAM) % 2 == 1) Theme.getColor(Theme.key_text_RedRegular, resources) else ORANGE

    /** With the letter of the app, so that nobody takes it for a word of Telegram. */
    @JvmStatic
    fun labelText(type: Int): String = "N · " + getString(Kind.entries[(type - ScamDrawable.TYPE_NGRAM) / 2].badge)

    /** 0 when there is nothing to say; otherwise the type of the label. */
    @JvmStatic
    fun label(dialog: Long): Int = mark(dialog)?.let { ScamDrawable.TYPE_NGRAM + it.kind.ordinal * 2 + (if (it.block) 1 else 0) } ?: 0

    /** One for all lines of the list of chats. */
    @JvmStatic
    fun listLabel(type: Int): ScamDrawable = labels.getOrPut(type) { ScamDrawable(11, type) }.apply { checkText(); setColor(color(type)) }

    @JvmStatic
    fun drawable(dialog: Long, resources: Theme.ResourcesProvider?): Drawable? =
        label(dialog).takeIf { it != 0 }?.let { ScamDrawable(11, it).apply { setColor(color(it, resources)) } }

    // what the user has seen and still wants to open

    fun opened(dialog: Long, mark: Mark) = store.getLong("open_$dialog", -1) == mark.at

    fun open(dialog: Long, mark: Mark) = store.edit { putLong("open_$dialog", mark.at) }

    /** An app of a bot with a warning opens only after a question. True when it has to wait for the answer. */
    @JvmStatic
    fun stops(context: Context, bot: Long, go: Runnable, leave: Runnable): Boolean {
        val mark = mark(bot) ?: return false
        if (opened(bot, mark)) return false
        var answered = false
        AlertDialog.Builder(context).setTitle(mark.title).setMessage(mark.words + "\n\n" + getString(R.string.NgramGuardFrom))
            .setPositiveButton(getString(R.string.NgramGuardLeave), null)
            .setNegativeButton(getString(R.string.NgramGuardOpen)) { _, _ ->
                answered = true
                open(bot, mark)
                go.run()
            }.setOnDismissListener { if (!answered) leave.run() }.show()
        return true
    }
}
