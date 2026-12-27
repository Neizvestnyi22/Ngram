/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.ngram.glass.Spring
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.AndroidUtilities.dpf2
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BackDrawable
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.ItemOptions
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.ScaleStateListAnimator
import org.telegram.ui.Dictation.SpeechSettingsActivity
import java.util.Locale

/** Two people, two languages, one phone: what one says is shown and spoken in the language of the other. */
class InterpreterActivity : BaseFragment() {

    private lateinit var talk: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var hint: TextView
    private lateinit var sides: Array<Side>
    private var voice: Voice? = null
    private var ear: Ear? = null
    private var active = -1
    private var phrase: Phrase? = null

    /** Counts the requests: only the answer to the last one is shown. */
    private var asked = 0
    private val soon = Runnable { phrase?.let { translate(it, false) } }

    private fun language(side: Int) = if (side == 0) SpeechConfig.mine else SpeechConfig.theirs

    override fun createView(context: Context): View {
        actionBar.setBackButtonDrawable(BackDrawable(false))
        actionBar.setAllowOverlayTitle(true)
        actionBar.setTitle(getString(R.string.NgramInterpreter))
        actionBar.setActionBarMenuOnItemClick(object : ActionBar.ActionBarMenuOnItemClick() {
            override fun onItemClick(id: Int) {
                if (id == -1) finishFragment() else if (id == 1) menu()
            }
        })
        val more = actionBar.createMenu().addItem(1, R.drawable.ic_ab_other)
        more.contentDescription = getString(R.string.AccDescrMoreOptions)
        this.more = more
        voice = Voice(context)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray))
        }
        val middle = FrameLayout(context)
        talk = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
        }
        scroll = ScrollView(context).apply {
            isFillViewport = true
            clipToPadding = false
            addView(talk, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        hint = TextView(context).apply {
            text = getString(R.string.NgramInterpreterHint)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
            setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText))
        }
        middle.addView(scroll, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        middle.addView(hint, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.CENTER, 40f, 0f, 40f, 0f))
        root.addView(middle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f))

        val panel = LinearLayout(context).apply {
            setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite))
            setPadding(0, dp(14f), 0, dp(14f) + AndroidUtilities.navigationBarHeight)
        }
        sides = Array(2) { Side(context, it) }
        val swap = ImageView(context).apply {
            setImageResource(R.drawable.msg_photo_switch2)
            scaleType = ImageView.ScaleType.CENTER
            imageTintList = ColorStateList.valueOf(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon))
            background = Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector))
            contentDescription = getString(R.string.NgramInterpreterSwap)
            setOnClickListener {
                stop(true)
                val mine = SpeechConfig.mine
                SpeechConfig.mine = SpeechConfig.theirs
                SpeechConfig.theirs = mine
                sides.forEach { it.update() }
            }
        }
        panel.addView(sides[1], LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f))
        panel.addView(swap, LayoutHelper.createLinear(48, 48, Gravity.CENTER_VERTICAL))
        panel.addView(sides[0], LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f))
        root.addView(panel, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
        fragmentView = root
        return root
    }

    private var more: View? = null

    /** A microphone with the name of its language under it. */
    @SuppressLint("ViewConstructor")
    private inner class Side(context: Context, val index: Int) : LinearLayout(context) {
        private val name = TextView(context)
        private val wave = Wave(context)

        init {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            addView(wave, LayoutHelper.createLinear(72, 72))
            wave.setOnClickListener { if (active == index) stop(false) else listen(index) }
            ScaleStateListAnimator.apply(wave)
            name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
            name.typeface = AndroidUtilities.bold()
            name.gravity = Gravity.CENTER
            name.maxLines = 1
            name.ellipsize = TextUtils.TruncateAt.END
            name.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText4))
            name.setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
            name.background = Theme.createRadSelectorDrawable(Theme.getColor(Theme.key_listSelector), 14, 14)
            name.setOnClickListener {
                choose(language(index), false) {
                    stop(true)
                    if (index == 0) SpeechConfig.mine = it else SpeechConfig.theirs = it
                    update()
                }
            }
            addView(name, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0f, 6f, 0f, 0f))
            update()
        }

        fun update() {
            name.text = "${title(language(index))} ▾"
            wave.contentDescription = formatString(R.string.NgramInterpreterSpeak, title(language(index)))
            wave.on = active == index
        }

        fun level(level: Float) = wave.level(level)
    }

    private class Wave(context: Context) : View(context) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val icon = context.getDrawable(R.drawable.input_mic)!!.mutate()
        private val size = Spring(170f, 17f)
        private var last = 0L
        var on = false
            set(value) {
                field = value
                if (!value) size.target = 0f
                invalidate()
            }

        fun level(level: Float) {
            size.target = if (on) level else 0f
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val now = System.nanoTime()
            val moves = size.step(if (last == 0L) 0f else (now - last) / 1e9f)
            last = if (moves) now else 0L
            val x = width / 2f
            val y = height / 2f
            fill.color = Theme.getColor(if (on) Theme.key_color_red else Theme.key_featuredStickers_addButton)
            fill.alpha = 60
            canvas.drawCircle(x, y, dpf2(30f) + dpf2(16f) * size.value.coerceAtLeast(0f), fill)
            fill.alpha = 255
            canvas.drawCircle(x, y, dpf2(30f), fill)
            icon.setTint(-1)
            val half = dp(14f)
            icon.setBounds((x - half).toInt(), (y - half).toInt(), (x + half).toInt(), (y + half).toInt())
            icon.draw(canvas)
            if (moves) postInvalidateOnAnimation()
        }
    }

    /** One phrase: what was said and what it means. */
    @SuppressLint("ViewConstructor")
    private inner class Phrase(context: Context, val side: Int, val from: String, val to: String) : LinearLayout(context) {
        val said = TextView(context)
        val meant = TextView(context)
        var words = ""
        var result = ""

        init {
            orientation = VERTICAL
            setPadding(dp(14f), dp(10f), dp(14f), dp(11f))
            val own = side == 0
            background = Theme.createSimpleSelectorRoundRectDrawable(dp(18f), Theme.getColor(if (own) Theme.key_chat_outBubble else Theme.key_windowBackgroundWhite), Theme.getColor(Theme.key_listSelector))
            said.setTextColor(Theme.getColor(if (own) Theme.key_chat_outTimeText else Theme.key_windowBackgroundWhiteGrayText2))
            meant.setTextColor(Theme.getColor(if (own) Theme.key_chat_messageTextOut else Theme.key_windowBackgroundWhiteBlackText))
            size()
            meant.setPadding(0, dp(4f), 0, 0)
            addView(said)
            addView(meant)
            setOnClickListener { if (result.isNotEmpty()) say(this) }
            setOnLongClickListener {
                ItemOptions.makeOptions(this@InterpreterActivity, this)
                    .addIf(result.isNotEmpty(), R.drawable.msg_copy, getString(R.string.NgramInterpreterCopy)) { copy(result) }
                    .add(R.drawable.msg_copy, getString(R.string.NgramInterpreterCopySaid)) { copy(words) }
                    .add(R.drawable.msg_delete, getString(R.string.Delete), true) { talk.removeView(this); empty() }
                    .show()
                true
            }
        }

        fun size() {
            said.setTextSize(TypedValue.COMPLEX_UNIT_DIP, if (SpeechConfig.large) 18f else 14f)
            meant.setTextSize(TypedValue.COMPLEX_UNIT_DIP, if (SpeechConfig.large) 27f else 18f)
        }
    }

    private fun copy(text: String) {
        if (AndroidUtilities.addToClipboard(text)) BulletinFactory.of(this).createCopyBulletin(getString(R.string.TextCopied)).show()
    }

    private fun empty() {
        hint.visibility = if (talk.childCount == 0) View.VISIBLE else View.GONE
    }

    // the talk

    private fun listen(side: Int) {
        val activity = parentActivity ?: return
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 3)
            return
        }
        stop(true)
        voice?.hush()
        val from = language(side)
        val to = language(1 - side)
        val row = Phrase(activity, side, from, to)
        ear = Ear(activity, currentAccount, object : Ear.Listener {
            override fun level(level: Float) = sides[side].level(level)
            override fun text(text: String) = heard(row, text)
            override fun done(text: String, failed: Boolean) = finished(row, text, failed)
        }).also {
            if (!it.start(from)) {
                BulletinFactory.of(this).createErrorBulletin(formatString(R.string.NgramInterpreterDeaf, title(from))).show()
                ear = null
                return
            }
        }
        fragmentView?.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        active = side
        phrase = row
        sides.forEach { it.update() }
    }

    private fun heard(row: Phrase, text: String) {
        if (text.isBlank()) return
        if (row.parent == null) {
            talk.addView(row, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, if (row.side == 0) Gravity.END else Gravity.START, if (row.side == 0) 48 else 0, 4, if (row.side == 0) 0 else 48, 4))
            empty()
        }
        row.words = text
        row.said.text = text
        down()
        // the meaning is shown while the phrase is still going on, but not for every word
        AndroidUtilities.cancelRunOnUIThread(soon)
        AndroidUtilities.runOnUIThread(soon, 900)
    }

    private fun finished(row: Phrase, text: String, failed: Boolean) {
        ear = null
        active = -1
        phrase = null
        AndroidUtilities.cancelRunOnUIThread(soon)
        sides.forEach { it.update() }
        if (text.isBlank()) {
            if (failed) BulletinFactory.of(this).createErrorBulletin(getString(R.string.NgramInterpreterFailed)).show()
            return
        }
        if (row.parent == null) heard(row, text)
        AndroidUtilities.cancelRunOnUIThread(soon)
        row.words = text
        row.said.text = text
        translate(row, true)
    }

    private fun translate(row: Phrase, last: Boolean) {
        val number = ++asked
        Words.translate(row.words, row.from, row.to) { result ->
            if (fragmentView == null || number != asked && !last) return@translate
            if (result == null) {
                if (last) {
                    row.meant.text = getString(R.string.NgramInterpreterNoTranslation)
                    down()
                }
                return@translate
            }
            row.result = result
            row.meant.text = result
            down()
            if (last && SpeechConfig.aloud) say(row)
            else if (last && SpeechConfig.turns) listen(1 - row.side)
        }
    }

    private fun say(row: Phrase) {
        val then = if (SpeechConfig.turns && talk.getChildAt(talk.childCount - 1) === row) ({ if (active == -1 && !isPaused) listen(1 - row.side) }) else null
        if (voice?.say(row.result, row.to, then) == false) BulletinFactory.of(this).createErrorBulletin(formatString(R.string.NgramInterpreterMute, title(row.to))).show()
    }

    private fun down() = scroll.post { scroll.smoothScrollTo(0, talk.height) }

    /** Ends the phrase; [drop] throws it away. */
    private fun stop(drop: Boolean) {
        val now = ear ?: return
        if (drop) {
            now.cancel()
            phrase?.let { if (it.result.isEmpty()) talk.removeView(it) }
            ear = null
            active = -1
            phrase = null
            AndroidUtilities.cancelRunOnUIThread(soon)
            sides.forEach { it.update() }
            empty()
        } else {
            now.stop()
        }
    }

    // the settings

    private fun menu() {
        val options = ItemOptions.makeOptions(this, more ?: return)
        options.addChecked(SpeechConfig.aloud, getString(R.string.NgramInterpreterAloud)) { SpeechConfig.aloud = !SpeechConfig.aloud }
        options.addChecked(SpeechConfig.turns, getString(R.string.NgramInterpreterTurns)) { SpeechConfig.turns = !SpeechConfig.turns }
        options.addChecked(SpeechConfig.large, getString(R.string.NgramInterpreterLarge)) {
            SpeechConfig.large = !SpeechConfig.large
            for (i in 0 until talk.childCount) (talk.getChildAt(i) as? Phrase)?.size()
        }
        options.addGap()
        options.add(R.drawable.msg_speed, formatString(R.string.NgramInterpreterRate, rate(SpeechConfig.rate))) {
            pick(getString(R.string.NgramInterpreterRateTitle), RATES.map(::rate)) { SpeechConfig.rate = RATES[it] }
        }
        val captions = SpeechConfig.captions
        options.add(R.drawable.msg_translate, formatString(R.string.NgramInterpreterCaptions, if (captions.isEmpty()) getString(R.string.NgramInterpreterCaptionsOff) else title(captions))) {
            choose(captions, true) { SpeechConfig.captions = it }
        }
        options.add(R.drawable.msg_settings, getString(R.string.NgramInterpreterModels)) { presentFragment(SpeechSettingsActivity()) }
        options.add(R.drawable.msg_info, getString(R.string.NgramInterpreterPrivacy)) {
            val inside = formatString(if (Ear.inside(SpeechConfig.mine) && Ear.inside(SpeechConfig.theirs)) R.string.NgramInterpreterPrivacyIn else R.string.NgramInterpreterPrivacyOut)
            AlertDialog.Builder(parentActivity).setTitle(getString(R.string.NgramInterpreterPrivacy)).setMessage(inside + "\n\n" + getString(R.string.NgramInterpreterPrivacyText)).setPositiveButton(getString(R.string.OK), null).show()
        }
        if (talk.childCount > 0) options.add(R.drawable.msg_delete, getString(R.string.NgramInterpreterClear), true) {
            stop(true)
            voice?.hush()
            talk.removeAllViews()
            empty()
        }
        options.show()
    }

    private fun rate(value: Float) = String.format(Locale.getDefault(), "%.2g×", value)

    private fun pick(title: String, names: List<String>, chosen: (Int) -> Unit) {
        showDialog(AlertDialog.Builder(parentActivity).setTitle(title).setItems(names.toTypedArray<CharSequence>()) { _, i -> chosen(i) }.create())
    }

    private fun choose(now: String, none: Boolean, chosen: (String) -> Unit) {
        val codes = LANGUAGES.sortedWith(compareBy({ it != now }, { title(it) })).let { if (none) listOf("") + it else it }
        pick(getString(R.string.NgramInterpreterLanguage), codes.map { if (it.isEmpty()) getString(R.string.NgramInterpreterCaptionsOff) else title(it) }) { chosen(codes[it]) }
    }

    override fun onPause() {
        super.onPause()
        stop(true)
        voice?.hush()
    }

    override fun onFragmentDestroy() {
        super.onFragmentDestroy()
        ear?.cancel()
        AndroidUtilities.cancelRunOnUIThread(soon)
        voice?.close()
        voice = null
    }

    companion object {
        private val RATES = listOf(.7f, .85f, 1f, 1.2f, 1.5f)
        internal val LANGUAGES = listOf(
            "ar", "bg", "cs", "da", "de", "el", "en", "es", "et", "fa", "fi", "fr", "he", "hi", "hr", "hu", "id", "it", "ja", "ka", "kk", "ko",
            "lt", "lv", "ms", "nl", "no", "pl", "pt", "ro", "ru", "sk", "sl", "sr", "sv", "th", "tr", "uk", "ur", "uz", "vi", "zh"
        )

        fun title(code: String): String = Locale.forLanguageTag(code).let { it.getDisplayLanguage(it).replaceFirstChar(Char::uppercase) }
    }
}
