/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.os.SystemClock
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.FileLoader
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MediaController
import org.telegram.messenger.MessageObject
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.SendMessagesHelper
import org.telegram.messenger.UserConfig
import org.telegram.messenger.Utilities
import org.telegram.messenger.VideoEditedInfo
import org.telegram.messenger.camera.CameraView
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BackupImageView
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.ChatAttachAlert
import org.telegram.ui.Components.EditTextBoldCursor
import org.telegram.ui.Components.InstantCameraViewBase
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.PermissionRequest
import org.telegram.ui.Components.RadialProgressView
import org.telegram.ui.Components.ScaleStateListAnimator
import java.io.File

/**
 * Here one writes on a wall, as in a chat: a button for files, the field, and a button that records or sends. Photos, videos, a voice and a round video are laid
 * beside the words first, so that they can be heard and taken away before everybody sees them.
 */
@SuppressLint("ViewConstructor")
internal class WallBar(
    private val screen: WallActivity, private val root: FrameLayout, private val post: (String, List<Pieces.Draft>, (Boolean) -> Unit) -> Unit,
) : LinearLayout(root.context), NotificationCenter.NotificationCenterDelegate {
    private val account = screen.currentAccount
    private val accent = color(Theme.key_chat_messagePanelSend)
    private val clip = icon(R.drawable.msg_input_attach2, R.string.AccDescrAttachButton, ::gallery)
    private val island = LinearLayout(context)
    private val about = LinearLayout(context)
    private val whom = words(14f, Theme.key_chat_messagePanelSend).apply { isSingleLine = true }
    private val strip = LinearLayout(context)
    private val scroll = HorizontalScrollView(context)
    private val line = LinearLayout(context)
    private val edit = EditTextBoldCursor(context)
    private val spare = words(12f, Theme.key_chat_messagePanelHint).apply { visibility = GONE }
    private val round = icon(R.drawable.input_video, R.string.AccDescrVideoMessage) { record(true) }
    private val voice = icon(R.drawable.input_mic, R.string.AccDescrVoiceMessage) { record(false) }
    private val main = ImageView(context)
    private var shown = 0
    private val wait = RadialProgressView(context, screen.resourceProvider)

    private val taping = LinearLayout(context)
    private val dot = View(context)
    private val clock = words(16f, Theme.key_chat_messagePanelText)

    private val drafts = ArrayList<Pieces.Draft>()
    private var sending = false

    private enum class Tape { NONE, VOICE, ROUND }
    private var tape = Tape.NONE
    private var since = 0L
    private var finishing = false
    private var camera: InstantCameraViewBase? = null
    private var gone = false
    val recording get() = tape != Tape.NONE

    private fun color(key: Int) = Theme.getColor(key, screen.resourceProvider)

    private fun words(size: Float, key: Int) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
        setTextColor(color(key))
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun icon(picture: Int, says: Int, action: () -> Unit) = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER
        setImageResource(picture)
        setColorFilter(color(Theme.key_chat_messagePanelIcons))
        contentDescription = getString(says)
        background = Theme.createSelectorDrawable(color(Theme.key_listSelector), Theme.RIPPLE_MASK_CIRCLE_20DP)
        setOnClickListener { action() }
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.BOTTOM
        clipChildren = false
        setPadding(dp(3f), 0, dp(3f), dp(3f))
        val side = SIDE + 2 * EDGE
        clip.background = screen.glass(clip, dp(SIDE / 2f), dp(EDGE.toFloat()))
        ScaleStateListAnimator.apply(clip)
        addView(clip, LayoutHelper.createLinear(side, side))
        island.orientation = VERTICAL
        island.isClickable = true
        island.minimumHeight = dp(side.toFloat())
        island.background = screen.glass(island, dp(SIDE / 2f), dp(EDGE.toFloat()))
        island.setPadding(dp(EDGE.toFloat()), dp(EDGE.toFloat()), dp(EDGE.toFloat()), dp(EDGE.toFloat()))
        addView(island, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, -3, 0, -3, 0))

        about.gravity = Gravity.CENTER_VERTICAL
        about.visibility = GONE
        about.setPadding(dp(14f), dp(5f), dp(2f), 0)
        about.addView(View(context).apply { background = Theme.createRoundRectDrawable(dp(1.5f), accent) }, LayoutHelper.createLinear(3, 26, 0f, 0f, 10f, 0f))
        about.addView(whom, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f))
        about.addView(icon(R.drawable.ic_close_white, R.string.Cancel) { screen.forget() }, LayoutHelper.createLinear(40, 34))
        island.addView(about, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 40))

        scroll.isHorizontalScrollBarEnabled = false
        scroll.visibility = GONE
        scroll.clipToPadding = false
        scroll.setPadding(dp(10f), 0, dp(10f), 0)
        scroll.addView(strip)
        island.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0f, 6f, 0f, 0f))

        edit.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17f)
            setTextColor(color(Theme.key_chat_messagePanelText))
            setHintTextColor(color(Theme.key_chat_messagePanelHint))
            hint = getString(R.string.NgramWallWrite)
            setCursorColor(color(Theme.key_chat_messagePanelCursor))
            setCursorSize(dp(20f))
            setCursorWidth(1.5f)
            background = null
            setPadding(dp(14f), dp(10f), dp(6f), dp(11f))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
            maxLines = 5
            filters = arrayOf(InputFilter.LengthFilter(Wall.MOST_WORDS))
            doAfterTextChanged { ready() }
        }
        line.gravity = Gravity.BOTTOM
        line.addView(edit, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f))
        line.addView(spare, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 4f, 0f, 8f, 14f))
        line.addView(voice, LayoutHelper.createLinear(40, SIDE))
        line.addView(round, LayoutHelper.createLinear(40, SIDE, 0f, 0f, 3f, 0f))
        island.addView(line, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))

        taping.visibility = GONE
        taping.gravity = Gravity.CENTER_VERTICAL
        taping.setPadding(dp(16f), 0, dp(4f), 0)
        dot.background = Theme.createCircleDrawable(dp(10f), color(Theme.key_text_RedBold))
        taping.addView(dot, LayoutHelper.createLinear(10, 10, 0f, 0f, 10f, 0f))
        taping.addView(clock, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f))
        taping.addView(words(15f, Theme.key_chat_messagePanelSend).apply {
            text = getString(R.string.Cancel)
            typeface = AndroidUtilities.bold()
            gravity = Gravity.CENTER
            setPadding(dp(16f), 0, dp(16f), 0)
            background = Theme.createSimpleSelectorRoundRectDrawable(dp(18f), 0, color(Theme.key_listSelector))
            setOnClickListener { cancel() }
        }, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 36))
        island.addView(taping, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, SIDE))

        val last = FrameLayout(context)
        main.scaleType = ImageView.ScaleType.CENTER
        main.setColorFilter(color(Theme.key_chat_messagePanelVoicePressed))
        main.background = Theme.createCircleDrawable(dp(SIDE.toFloat()), color(Theme.key_chat_messagePanelVoiceBackground))
        ScaleStateListAnimator.apply(main)
        main.setOnClickListener {
            when {
                recording -> finish()
                full -> send()
                else -> record(false)
            }
        }
        last.addView(main, LayoutHelper.createFrame(SIDE, SIDE, Gravity.CENTER))
        wait.setSize(dp(22f))
        wait.setProgressColor(color(Theme.key_chat_messagePanelVoicePressed))
        last.addView(wait, LayoutHelper.createFrame(SIDE, SIDE, Gravity.CENTER))
        addView(last, LayoutHelper.createLinear(side, side))

        for (one in EVENTS) NotificationCenter.getInstance(account).addObserver(this, one)
        ready()
    }

    private val full get() = !edit.text.isNullOrBlank() || drafts.isNotEmpty()

    private fun ready() {
        val blank = edit.text.isNullOrBlank()
        // a voice may stand beside pictures, too
        voice.visibility = if (blank && drafts.isNotEmpty() && !sending && drafts.size < Pieces.MOST) VISIBLE else GONE
        round.visibility = if (full || sending) GONE else VISIBLE
        wait.visibility = if (sending) VISIBLE else GONE
        strip.alpha = if (sending) .5f else 1f
        val rest = Wall.MOST_WORDS - (edit.text?.length ?: 0)
        spare.visibility = if (rest <= 100) VISIBLE else GONE
        spare.text = rest.toString()
        taping.visibility = if (recording) VISIBLE else GONE
        line.visibility = if (recording) GONE else VISIBLE
        clip.visibility = if (recording) GONE else VISIBLE
        val sign = if (sending) 0 else if (recording) R.drawable.ic_ab_done else if (full) R.drawable.ic_send else R.drawable.input_mic
        if (sign == shown) return
        shown = sign
        if (sign == 0) main.setImageDrawable(null) else main.setImageResource(sign)
        main.contentDescription = getString(if (recording) R.string.Done else if (full) R.string.Send else R.string.AccDescrVoiceMessage)
    }

    /** What the words answer; null when they answer nothing. */
    fun set(words: String?, question: Boolean) {
        about.visibility = if (words == null) GONE else VISIBLE
        whom.text = words?.replace('\n', ' ')
        edit.hint = getString(if (words == null) R.string.NgramWallWrite else if (question) R.string.NgramWallAnswer else R.string.Reply)
    }

    fun open() {
        if (recording) return
        edit.requestFocus()
        AndroidUtilities.showKeyboard(edit)
    }

    private fun send() = screen.agreed {
        val said = edit.text.toString().trim()
        if (sending || recording || said.isEmpty() && drafts.isEmpty()) return@agreed
        sending = true
        silence()
        ready()
        post(said, drafts.toList()) { done ->
            sending = false
            if (done) {
                edit.setText("")
                drafts.clear()
                lay()
                AndroidUtilities.hideKeyboard(edit)
            }
            ready()
        }
    }

    // what is laid beside the words

    private fun add(new: Pieces.Draft) {
        if (drafts.size >= Pieces.MOST) return full()
        drafts.add(new)
        lay()
        ready()
    }

    private fun full() {
        BulletinFactory.of(screen).createErrorBulletin(formatString(R.string.NgramWallMost, Pieces.MOST)).show()
    }

    private fun lay() {
        strip.removeAllViews()
        scroll.visibility = if (drafts.isEmpty()) GONE else VISIBLE
        for (one in drafts) strip.addView(chip(one), LayoutHelper.createLinear(if (one.kind == Pieces.Kind.VOICE) 230 else 72, 72, 0f, 0f, 8f, 0f))
        scroll.post { scroll.fullScroll(FOCUS_RIGHT) }
    }

    private fun chip(one: Pieces.Draft) = FrameLayout(context).apply {
        if (one.kind == Pieces.Kind.VOICE) {
            val own = FrameLayout(context)
            own.background = Theme.createRoundRectDrawable(dp(16f), color(Theme.key_windowBackgroundGray))
            own.setPadding(dp(10f), 0, dp(26f), 0)
            own.addView(VoicePiece(context, local(one), screen.resourceProvider), LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
            addView(own, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat(), Gravity.FILL, 0f, 8f, 0f, 4f))
        } else {
            addView(BackupImageView(context).apply {
                setRoundRadius(dp(if (one.kind == Pieces.Kind.ROUND) 32f else 12f))
                setImage(one.picture, "72_72", Theme.createRoundRectDrawable(dp(if (one.kind == Pieces.Kind.ROUND) 32f else 12f), color(Theme.key_windowBackgroundGray)))
            }, LayoutHelper.createFrame(64, 64f, Gravity.BOTTOM or Gravity.LEFT, 0f, 0f, 0f, 0f))
            if (one.length > 0) addView(TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f)
                setTextColor(-1)
                text = AndroidUtilities.formatShortDuration(one.length.toInt())
                setPadding(dp(5f), dp(1f), dp(5f), dp(1f))
                background = Theme.createRoundRectDrawable(dp(8f), 0x80000000.toInt())
            }, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.BOTTOM or Gravity.LEFT, 5f, 0f, 0f, 5f))
        }
        addView(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(5f), dp(5f), dp(5f), dp(5f))
            setImageResource(R.drawable.ic_close_white)
            setColorFilter(-1)
            contentDescription = getString(R.string.Delete)
            background = Theme.createCircleDrawable(dp(22f), 0xB3000000.toInt())
            setOnClickListener {
                if (sending) return@setOnClickListener
                silence()
                drafts.remove(one)
                forget(one)
                lay()
                ready()
            }
        }, LayoutHelper.createFrame(22, 22, Gravity.TOP or Gravity.RIGHT))
    }

    /** What was recorded here is of no use to anybody any more. */
    private fun forget(one: Pieces.Draft) {
        if (one.kind == Pieces.Kind.VOICE || one.kind == Pieces.Kind.ROUND) File(one.path).delete()
    }

    /** A message that is only on this phone, for the player. */
    private fun local(one: Pieces.Draft): MessageObject {
        val message = TLRPC.TL_message()
        message.id = UserConfig.getInstance(account).newMessageId
        message.dialog_id = UserConfig.getInstance(account).clientUserId
        message.from_id = TLRPC.TL_peerUser().apply { user_id = message.dialog_id }
        message.peer_id = TLRPC.TL_peerUser().apply { user_id = message.dialog_id }
        message.out = true
        message.message = ""
        message.attachPath = one.path
        message.media = TLRPC.TL_messageMediaDocument().apply {
            flags = 1
            document = TLRPC.TL_document().apply {
                mime_type = "audio/ogg"
                file_reference = ByteArray(0)
                size = File(one.path).length()
                dc_id = Int.MIN_VALUE
                attributes.add(TLRPC.TL_documentAttributeAudio().apply { voice = true; duration = one.length; waveform = one.wave })
            }
        }
        return MessageObject(account, message, false, false)
    }

    private fun silence() {
        RoundPiece.stop()
        val music = MediaController.getInstance()
        music.playingMessageObject?.takeIf { it.id < 0 && it.isVoice }?.let { music.cleanupPlayer(true, true) }
    }

    private fun gallery() {
        val activity = screen.parentActivity ?: return
        val left = Pieces.MOST - drafts.size
        if (sending) return
        if (left <= 0) return full()
        AndroidUtilities.hideKeyboard(edit)
        val sheet = ChatAttachAlert(activity, screen, false, false, true, screen.resourceProvider)
        sheet.setDelegate(object : ChatAttachAlert.ChatAttachViewDelegate {
            override fun didPressedButton(button: Int, arg: Boolean, notify: Boolean, date: Int, period: Int, effect: Long, invert: Boolean, document: Boolean, stars: Long) {
                if (button == 7 || button == 8) {
                    val chosen = sheet.photoLayout.selectedPhotos
                    for (key in sheet.photoLayout.selectedPhotosOrder) (chosen[key] as? MediaController.PhotoEntry)?.let(::take)
                }
                sheet.dismiss(true)
            }
        })
        sheet.photoLayout.setIncludeVideosInGallery(true)
        sheet.setMaxSelectedPhotos(left, true)
        // the gallery alone, without files and polls
        sheet.enablePollAttachMode(1 shl ChatAttachAlert.LAYOUT_TYPE_PHOTO)
        sheet.photoLayout.loadGalleryPhotos()
        sheet.init()
        screen.showDialog(sheet)
    }

    private fun take(one: MediaController.PhotoEntry) {
        if (one.isVideo) {
            val info = one.editedInfo
            val length = if (info != null && info.estimatedDuration > 0) info.estimatedDuration / 1000.0 else one.duration.toDouble()
            add(Pieces.Draft(Pieces.Kind.VIDEO, one.path, one.thumbPath ?: "vthumb://${one.imageId}:${one.path}", length, info = info))
        } else {
            val path = one.imagePath ?: one.path
            add(Pieces.Draft(Pieces.Kind.PHOTO, path, path, 0.0))
        }
    }

    // a voice and a round video

    private fun record(round: Boolean) {
        if (sending || recording) return
        if (drafts.size >= Pieces.MOST) return full()
        val needs = if (round) arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO) else arrayOf(Manifest.permission.RECORD_AUDIO)
        PermissionRequest.ensureAllPermissions(
            if (round) R.raw.permission_request_camera else R.raw.permission_request_microphone,
            if (round) R.string.PermissionNoAudioVideoWithHint else R.string.PermissionNoAudioWithHint, needs,
        ) { may -> if (may && !gone && !recording) begin(round) }
    }

    private fun begin(round: Boolean) {
        silence()
        val music = MediaController.getInstance()
        music.playingMessageObject?.takeIf { !music.isMessagePaused }?.let(music::pauseMessage)
        AndroidUtilities.hideKeyboard(edit)
        finishing = false
        since = 0
        if (round) {
            if (!CameraView.isCameraAllowed()) return
            tape = Tape.ROUND
            val view = camera ?: InstantCameraViewBase.create(context, host, screen.resourceProvider, false).also {
                camera = it
                root.addView(it, root.indexOfChild(this), LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
            }
            view.showCamera(false)
        } else {
            tape = Tape.VOICE
            // the number of the group, so that no draft of a real chat is touched
            music.startRecording(account, -(Club.place?.id ?: 1), null, null, null, screen.classGuid, false, null, 0, null)
        }
        ready()
        tick.run()
    }

    private val tick = object : Runnable {
        override fun run() {
            AndroidUtilities.cancelRunOnUIThread(this)
            if (!recording) return
            val gone = if (since == 0L) 0 else SystemClock.elapsedRealtime() - since
            clock.text = AndroidUtilities.formatShortDuration((gone / 1000).toInt())
            dot.alpha = if (finishing || gone / 500 % 2 == 0L) 1f else .25f
            AndroidUtilities.runOnUIThread(this, 100)
        }
    }

    private fun finish() {
        if (finishing) return
        // there is no sound and no picture yet
        if (since == 0L) return cancel()
        finishing = true
        if (tape == Tape.VOICE) MediaController.getInstance().stopRecording(2, false, 0, false, 0) else camera?.send(1, false, 0, 0, 0, 0, 0)
    }

    fun cancel() {
        val was = tape
        ended()
        if (was == Tape.VOICE) MediaController.getInstance().stopRecording(0, false, 0, false, 0)
        if (was == Tape.ROUND) camera?.cancel(false)
    }

    /** The app goes to the background: a voice is kept, the camera is let go. */
    fun leave() {
        if (tape == Tape.VOICE) finish() else if (tape == Tape.ROUND) cancel()
        if (camera != null && tape == Tape.NONE) camera?.hideCamera(false)
        silence()
    }

    fun destroy() {
        gone = true
        if (recording) cancel()
        silence()
        for (one in EVENTS) NotificationCenter.getInstance(account).removeObserver(this, one)
        camera?.destroy(true)
        // while it is on its way the files are still needed; they go away by themselves
        if (!sending) drafts.forEach(::forget)
    }

    private fun ended() {
        tape = Tape.NONE
        finishing = false
        ready()
    }

    private val host = object : InstantCameraViewBase.Delegate {
        override fun getFragmentView(): View = root
        override fun getParentActivity(): Activity? = screen.parentActivity
        override fun getClassGuid() = screen.classGuid
        override fun getDialogId() = -(Club.place?.id ?: 1)

        override fun sendMedia(entry: MediaController.PhotoEntry?, info: VideoEditedInfo?, notify: Boolean, date: Int, period: Int, document: Boolean, stars: Long) {
            val path = entry?.path
            if (tape == Tape.ROUND) {
                ended()
                camera?.startAnimation(false, false)
            }
            if (path == null || gone) return
            // the camera uploads while it records, as for a chat; here it goes only when the post is sent
            FileLoader.getInstance(account).cancelFileUpload(path, false)
            // its own copy: the camera may clean up after itself
            Utilities.globalQueue.postRunnable {
                val own = File(File(path).parentFile, "wall_${System.nanoTime()}.mp4")
                val kept = if (File(path).renameTo(own)) own else File(path)
                val about = TLRPC.TL_documentAttributeVideo()
                SendMessagesHelper.fillVideoAttribute(kept.path, about, null)
                AndroidUtilities.runOnUIThread { if (gone) kept.delete() else add(Pieces.Draft(Pieces.Kind.ROUND, kept.path, "vthumb://0:${kept.path}", about.duration)) }
            }
        }
    }

    override fun didReceivedNotification(id: Int, account: Int, vararg args: Any?) {
        if (args.firstOrNull() != screen.classGuid) return
        when (id) {
            NotificationCenter.recordStarted -> if (recording && since == 0L) since = SystemClock.elapsedRealtime()
            NotificationCenter.audioDidSent -> {
                val made = args.getOrNull(1) as? TLRPC.Document ?: return
                val path = args.getOrNull(2) as? String ?: return
                if (tape != Tape.VOICE) {
                    File(path).delete()
                    return
                }
                ended()
                val sound = made.attributes.firstNotNullOfOrNull { it as? TLRPC.TL_documentAttributeAudio }
                add(Pieces.Draft(Pieces.Kind.VOICE, path, null, sound?.duration ?: 0.0, sound?.waveform))
            }
            NotificationCenter.audioRecordTooShort -> if (recording) ended()
            NotificationCenter.recordStartError -> if (recording) {
                ended()
                BulletinFactory.of(screen).createErrorBulletin(getString(R.string.NgramWallNoTape)).show()
            }
        }
    }

    private companion object {
        const val SIDE = 44
        const val EDGE = 5
        val EVENTS = intArrayOf(NotificationCenter.recordStarted, NotificationCenter.audioDidSent, NotificationCenter.audioRecordTooShort, NotificationCenter.recordStartError)
    }
}
