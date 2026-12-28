/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.content.Context
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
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
import org.telegram.messenger.FileLog
import org.telegram.messenger.LanguageDetector
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.ChatMessageCell
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.LayoutHelper
import java.text.BreakIterator
import java.util.Locale

/** The voices of the phone itself: nothing that is read leaves it. Works on the main thread. */
object Reader {
    private var engine: TextToSpeech? = null
    private var turn = 0
    private var next: (() -> String?)? = null
    private var changed: () -> Unit = {}
    private val parts = ArrayDeque<String>()
    private val audio get() = ApplicationLoader.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focus: AudioFocusRequest? = null

    /** A part is being said right now. */
    var speaking = false
        private set
    var paused = false
        private set
    val open get() = engine != null

    /** [next] gives the next text, or null when there is none for now: then [poke] asks again. */
    fun start(wrong: () -> Unit, changed: () -> Unit, next: () -> String?) {
        stop()
        this.next = next
        this.changed = changed
        val mine = ++turn
        engine = TextToSpeech(ApplicationLoader.applicationContext) { status ->
            AndroidUtilities.runOnUIThread {
                if (mine != turn || engine == null) return@runOnUIThread
                if (status != TextToSpeech.SUCCESS) {
                    stop()
                    return@runOnUIThread wrong()
                }
                engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) = AndroidUtilities.runOnUIThread { said(id) }
                    @Deprecated("Deprecated in Java") override fun onError(id: String?) = onDone(id)
                })
                step()
            }
        }
    }

    fun stop() {
        turn++
        next = null
        parts.clear()
        speaking = false
        paused = false
        engine?.shutdown()
        engine = null
        quiet(false)
    }

    fun poke() {
        if (open && !speaking && !paused) step()
    }

    /** Leaves what is being said and takes the next text. */
    fun skip() {
        if (!open) return
        silence()
        parts.clear()
        paused = false
        step()
    }

    fun pause(on: Boolean) {
        if (!open || paused == on) return
        paused = on
        if (on) silence() else step()
        changed()
    }

    private fun silence() {
        turn++
        speaking = false
        engine?.stop()
        quiet(false)
    }

    private fun said(id: String?) {
        if (id != turn.toString()) return
        speaking = false
        parts.removeFirstOrNull()
        step()
    }

    private fun step() {
        if (parts.isEmpty()) {
            // a post or a message may be longer than the engine takes, and a pause goes on from the sentence it was at
            next?.invoke()?.let { text -> parts.addAll(sentences(text)) }
            if (parts.isEmpty()) {
                quiet(false)
                return changed()
            }
            changed()
        }
        val now = engine ?: return
        val part = parts.first()
        val mine = ++turn
        speaking = true
        quiet(true)
        language(part) { locale ->
            if (mine != turn || engine !== now) return@language
            tune(now, locale)
            if (now.speak(part, TextToSpeech.QUEUE_FLUSH, null, mine.toString()) != TextToSpeech.SUCCESS) said(mine.toString())
        }
    }

    internal fun sentences(text: String): List<String> {
        val words = BreakIterator.getSentenceInstance().apply { setText(text) }
        val all = ArrayList<String>()
        var from = 0
        while (true) {
            val to = words.next()
            if (to == BreakIterator.DONE) break
            text.substring(from, to).trim().chunked(600).filterTo(all) { part -> part.any(Char::isLetterOrDigit) }
            from = to
        }
        return all
    }

    private fun tune(now: TextToSpeech, locale: Locale) = try {
        fun local(one: android.speech.tts.Voice) = !one.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in one.features.orEmpty()
        if (now.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) now.language = locale
        val fit = now.voices.orEmpty().filter { it.locale.language == Locale(locale.language).language && local(it) }
        val kept = ExtraConfig.text("speak_voice")
        // the voice chosen in the settings speaks its own language, and the voice of the engine all others
        (fit.firstOrNull { it.name == kept } ?: now.voice?.takeIf(::local) ?: fit.minByOrNull { it.name })?.let { now.voice = it }
        now.setSpeechRate(ExtraConfig.int("speak_speed", 100) / 100f)
        now.setPitch(Math.pow(2.0, ExtraConfig.int("speak_pitch", 0) / 12.0).toFloat())
    } catch (e: Exception) {
        FileLog.e(e)
    }

    private fun language(text: String, done: (Locale) -> Unit) {
        val guess = alphabet(text)
        if (text.length < 20 || !LanguageDetector.hasSupport()) return done(guess)
        LanguageDetector.detectLanguage(text, { code ->
            AndroidUtilities.runOnUIThread { done(if (code.isNullOrEmpty() || code == "und") guess else Locale.forLanguageTag(code)) }
        }, { AndroidUtilities.runOnUIThread { done(guess) } })
    }

    /** For short texts only the alphabet is looked at: a phone set to Russian would otherwise read English letter by letter, and the other way round. */
    private fun alphabet(text: String): Locale {
        val cyrillic = text.count { it in '\u0400'..'\u04FF' }
        val latin = text.count { it in 'a'..'z' || it in 'A'..'Z' }
        val mine = Locale.getDefault()
        val slavic = mine.language in setOf("ru", "uk", "be", "bg", "sr", "mk", "kk", "ky")
        return when {
            cyrillic > latin -> if (text.any { it in "іїєґІЇЄҐ" }) Locale("uk") else if (slavic && mine.language != "uk") mine else Locale("ru")
            latin > cyrillic -> if (slavic) Locale.ENGLISH else mine
            else -> mine
        }
    }

    /** Music becomes quiet while something is read; a call or a voice message stops the reading. */
    private fun quiet(on: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (on && focus == null) {
            focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener { if (it < 0) pause(true) }
                .build().also { audio.requestAudioFocus(it) }
        } else if (!on) {
            focus?.let { audio.abandonAudioFocusRequest(it) }
            focus = null
        }
    }
}

/** Messages of a chat read aloud: one, or one after another down to the newest and then the new ones as they come. */
object ReadAloud {
    private val LINK = Regex("https?://(?:www\\.)?([^/\\s?#]+)\\S*")
    private var chat: ChatActivity? = null
    private var panel: Panel? = null
    private var now: MessageObject? = null
    private var asked: MessageObject? = null
    private var onward = false
    private var speaker = 0L
    private const val ROOM = 54f

    @JvmStatic
    fun on(chat: ChatActivity) = Features.on(Feature.READ_ALOUD) && !DialogObject.isEncryptedDialog(chat.dialogId) && !chat.isInPreviewMode && !chat.messagesController.isPeerNoForwards(chat.dialogId)

    @JvmStatic
    fun may(chat: ChatActivity, message: MessageObject?) = message != null && on(chat) && message.messageOwner?.noforwards != true && words(message).any(Char::isLetterOrDigit)

    /** What is said of a message: a link is only its site, and what is hidden stays hidden. */
    internal fun words(text: String, hidden: List<IntRange>): String {
        val line = StringBuilder(text)
        for (range in hidden) for (i in range) if (i in line.indices) line[i] = ' '
        return line.replace(LINK, "$1").trim()
    }

    private fun words(message: MessageObject): String {
        val owner = message.messageOwner ?: return ""
        val hidden = if (message.isSpoilersRevealed) emptyList() else owner.entities.orEmpty().filterIsInstance<TLRPC.TL_messageEntitySpoiler>().map { it.offset until it.offset + it.length }
        return words(owner.message.orEmpty(), hidden).ifEmpty { owner.voiceTranscription.orEmpty().takeIf { owner.voiceTranscriptionFinal }.orEmpty() }
    }

    @JvmStatic
    fun read(chat: ChatActivity, message: MessageObject) = begin(chat, message, false)

    /** From the first message on the screen. */
    fun readOn(chat: ChatActivity) {
        val first = shown(chat).filter { fits(chat, it) }.minByOrNull { it.id }
        if (first == null) BulletinFactory.of(chat).createSimpleBulletin(R.raw.chats_infotip, getString(R.string.NgramReadNothing)).show() else begin(chat, first, true)
    }

    private fun begin(chat: ChatActivity, message: MessageObject, onward: Boolean) {
        close()
        org.ngram.feed.NewsVoice.stop()
        this.chat = chat
        this.onward = onward
        asked = message
        panel = Panel(chat).also { it.enter() }
        chat.readAloudPanelChanged()
        Reader.start({
            close()
            BulletinFactory.of(chat).createErrorBulletin(getString(R.string.NgramSpeakNone)).show()
        }, ::changed, ::next)
        panel?.renew()
    }

    @JvmStatic
    fun closed(chat: ChatActivity) {
        if (this.chat === chat) close()
    }

    /** The room that the messages leave for the panel. */
    @JvmStatic
    fun height(chat: ChatActivity) = if (panel != null && this.chat === chat) dp(ROOM).toInt() else 0

    fun close() {
        val was = chat ?: return
        AndroidUtilities.cancelRunOnUIThread(again)
        Reader.stop()
        panel?.leave()
        panel = null
        chat = null
        now = null
        asked = null
        speaker = 0
        was.readAloudPanelChanged()
    }

    private val again = Runnable { Reader.poke() }

    private fun shown(chat: ChatActivity): List<MessageObject> {
        val list = chat.chatListView ?: return emptyList()
        return (0 until list.childCount).mapNotNull { i ->
            // what the header hides is not counted as seen
            list.getChildAt(i).takeIf { it.bottom > list.paddingTop && it.top < list.height - list.paddingBottom }?.let { (it as? ChatMessageCell)?.messageObject }
        }
    }

    private fun fits(chat: ChatActivity, one: MessageObject) = !one.isDateObject && one.id > 0 && one.dialogId == chat.dialogId && one.messageOwner?.action == null &&
        !one.isSponsored && one.messageOwner?.noforwards != true && said(one).any(Char::isLetterOrDigit)

    /** Without words of its own a photo is called a photo. */
    private fun said(one: MessageObject) = words(one).ifEmpty { if (one.messageOwner?.message.isNullOrBlank()) one.messageText?.toString().orEmpty() else "" }

    private fun next(): String? {
        val chat = chat ?: return null
        val one = asked ?: if (onward) after(chat) else null
        asked = null
        if (one == null) return null
        val before = now
        now = one
        if (onward && before != null && shown(chat).any { it.id == before.id }) chat.scrollToMessageId(one.id, 0, true, 0, true, 0)
        val from = one.fromChatId
        val name = if (onward && !one.isFromChannel && from != speaker) name(one) else null
        speaker = from
        return if (name == null) said(one) else "$name. ${said(one)}"
    }

    private fun after(chat: ChatActivity): MessageObject? {
        val last = now ?: return null
        return chat.messages.filter { it.id > last.id && fits(chat, it) }.minByOrNull { it.id }
    }

    private fun name(one: MessageObject): String {
        if (one.isOutOwner) return getString(R.string.FromYou)
        return one.messagesController().getUserOrChat(one.fromChatId)?.let { DialogObject.getName(it) }.orEmpty()
    }

    private fun MessageObject.messagesController() = org.telegram.messenger.MessagesController.getInstance(currentAccount)

    private fun changed() {
        val panel = panel ?: return
        AndroidUtilities.cancelRunOnUIThread(again)
        if (!Reader.speaking && !Reader.paused && Reader.open && asked == null) {
            // one message is over by itself; a chat waits for what is loaded or written next
            if (now != null && !onward) AndroidUtilities.runOnUIThread({ if (!Reader.speaking && !Reader.paused && !onward && this.panel === panel) close() }, 6000)
            else AndroidUtilities.runOnUIThread(again, 1500)
        }
        AndroidUtilities.runOnUIThread { this.panel?.renew() }
    }

    private class Panel(private val chat: ChatActivity) : LinearLayout(chat.contentView.context), ViewTreeObserver.OnPreDrawListener {
        private val container: FrameLayout = chat.contentView
        private val title = TextView(context)
        private val text = TextView(context)
        private val play = icon(R.drawable.ic_pauseinline, R.string.AccActionPause) { Reader.pause(!Reader.paused) }
        private val further = TextView(context)
        private var leaving = false

        init {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), 0, dp(4f), 0)
            background = Theme.createRoundRectDrawable(dp(24f), chat.getThemedColor(Theme.key_actionBarDefaultSubmenuBackground))
            elevation = dp(3f).toFloat()
            isClickable = true
            addView(play, LayoutHelper.createLinear(40, 40))
            val column = LinearLayout(context)
            column.orientation = VERTICAL
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
            title.typeface = AndroidUtilities.bold()
            title.setTextColor(chat.getThemedColor(Theme.key_featuredStickers_addButton))
            text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            text.setTextColor(chat.getThemedColor(Theme.key_actionBarDefaultSubmenuItem))
            for (line in listOf(title, text)) {
                line.maxLines = 1
                line.ellipsize = TextUtils.TruncateAt.END
                column.addView(line)
            }
            addView(column, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 4, 0, 4, 0))
            further.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            further.typeface = AndroidUtilities.bold()
            further.gravity = Gravity.CENTER
            further.setPadding(dp(10f), 0, dp(10f), 0)
            further.setTextColor(chat.getThemedColor(Theme.key_featuredStickers_addButton))
            further.background = Theme.createSelectorDrawable(chat.getThemedColor(Theme.key_listSelector), Theme.RIPPLE_MASK_ROUNDRECT_6DP)
            further.setOnClickListener {
                onward = true
                Reader.skip()
                renew()
            }
            addView(further, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 40))
            addView(icon(R.drawable.msg_close, R.string.Close) { close() }, LayoutHelper.createLinear(40, 40))
        }

        private fun icon(picture: Int, about: Int, click: () -> Unit) = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageResource(picture)
            colorFilter = PorterDuffColorFilter(chat.getThemedColor(Theme.key_actionBarDefaultSubmenuItemIcon), PorterDuff.Mode.SRC_IN)
            background = Theme.createSelectorDrawable(chat.getThemedColor(Theme.key_listSelector))
            contentDescription = getString(about)
            setOnClickListener { click() }
        }

        fun renew() {
            val waits = Reader.open && now != null && !Reader.speaking && !Reader.paused
            title.text = getString(if (Reader.paused) R.string.NgramReadPaused else if (waits) (if (onward) R.string.NgramReadWaits else R.string.NgramReadDone) else R.string.NgramReadNow)
            text.text = now?.let { one ->
                val line = said(one).replace('\n', ' ')
                if (onward && !one.isFromChannel) name(one) + ": " + line else line
            }.orEmpty()
            further.text = getString(if (onward) R.string.Next else R.string.NgramReadOn)
            // nothing newer: "next" would have nothing to do
            further.visibility = if (onward && (waits || now != null && after(chat) == null)) View.GONE else View.VISIBLE
            play.setImageResource(if (Reader.paused) R.drawable.ic_playinline else R.drawable.ic_pauseinline)
            play.contentDescription = getString(if (Reader.paused) R.string.AccActionPlay else R.string.AccActionPause)
            play.alpha = if (waits) .4f else 1f
            play.isEnabled = !waits
            keepScreenOn = Reader.speaking
        }

        fun enter() {
            container.addView(this, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 48f, Gravity.BOTTOM or Gravity.LEFT, 8f, 0f, 8f, 0f))
            alpha = 0f
            animate().alpha(1f).setDuration(180).start()
        }

        fun leave() {
            isEnabled = false
            leaving = true
            animate().alpha(0f).setDuration(160).withEndAction { container.removeView(this) }.start()
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            viewTreeObserver.addOnPreDrawListener(this)
        }

        override fun onDetachedFromWindow() {
            viewTreeObserver.removeOnPreDrawListener(this)
            super.onDetachedFromWindow()
        }

        /** Over the input, or over the buttons that a channel has in its place, whatever their height is. */
        override fun onPreDraw(): Boolean {
            val list = chat.chatListView?.takeIf { !leaving } ?: return true
            val y = list.y + list.height - list.paddingBottom + dp(ROOM) - dp(6f) - bottom
            if (translationY != y) translationY = y
            return true
        }
    }
}
