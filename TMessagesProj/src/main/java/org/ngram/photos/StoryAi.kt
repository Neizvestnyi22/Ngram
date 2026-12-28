/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.photos

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.os.SystemClock
import android.text.InputType
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.exteragram.messenger.ai.AiController
import com.exteragram.messenger.ai.data.Service
import com.exteragram.messenger.ai.network.ProxyDns
import com.exteragram.messenger.utils.network.ExteraHttpClient
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.EditTextBoldCursor
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Stories.recorder.StoryEntry
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

/**
 * Changes one part of a photo: circle the place, say what should be there.
 * The picture goes to the service that the user set up, and only the circled part is taken from the answer.
 */
@SuppressLint("ViewConstructor")
class StoryAi private constructor(
    context: Context,
    private val account: Int,
    private val resources: Theme.ResourcesProvider?,
    private val done: Utilities.Callback<File>,
) : FrameLayout(context) {

    private var photo: Bitmap? = null
    private val place = RectF()
    private val line = Path()
    private var circled = false
    private var drawing = false
    private var lastX = 0f
    private var lastY = 0f
    private var call: Call? = null
    private var dialog: Dialog? = null
    private val hint = TextView(context)
    private val field = EditTextBoldCursor(context)
    private val send = ImageView(context)
    private val bar = FrameLayout(context)
    private val picture = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dim = Paint().apply { color = 0x99000000.toInt() }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(3f).toFloat()
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }

    init {
        setWillNotDraw(false)
        setBackgroundColor(Color.BLACK)
        isClickable = true
        hint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
        hint.setTextColor(Color.WHITE)
        hint.gravity = Gravity.CENTER
        hint.text = getString(R.string.NgramStoryAiCircle)
        addView(hint, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 48f, Gravity.BOTTOM, 56f, 0f, 56f, 12f))

        val close = ImageView(context)
        close.setImageResource(R.drawable.ic_close_white)
        close.scaleType = ImageView.ScaleType.CENTER
        close.contentDescription = getString(R.string.Close)
        close.setOnClickListener { close() }
        addView(close, LayoutHelper.createFrame(48, 48f, Gravity.TOP or Gravity.LEFT, 4f, 4f, 0f, 0f))
        val settings = ImageView(context)
        settings.setImageResource(R.drawable.msg_settings)
        settings.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
        settings.scaleType = ImageView.ScaleType.CENTER
        settings.contentDescription = getString(R.string.NgramStoryAiModel)
        settings.setOnClickListener {
            val service = AiController.getInstance().selected
            val pictures = if (service.isOnDevice) null else PictureService.of(service.url)
            if (pictures == null) tell(getString(R.string.NgramStoryAiNoService)) else askModel(pictures, false)
        }
        addView(settings, LayoutHelper.createFrame(48, 48f, Gravity.TOP or Gravity.RIGHT, 0f, 4f, 4f, 0f))

        bar.background = Theme.createRoundRectDrawable(dp(24f), 0xFF1F1F1F.toInt())
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
        field.setTextColor(Color.WHITE)
        field.setHintTextColor(0x80FFFFFF.toInt())
        field.setCursorColor(Color.WHITE)
        field.setHint(getString(R.string.NgramStoryAiHint))
        field.background = null
        field.maxLines = 4
        field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        field.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        bar.addView(field, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.CENTER_VERTICAL, 18f, 6f, 52f, 6f))
        send.setImageResource(R.drawable.ic_ab_done)
        send.scaleType = ImageView.ScaleType.CENTER
        send.contentDescription = getString(R.string.Send)
        send.background = Theme.createCircleDrawable(dp(36f), 0xFF3390EC.toInt())
        send.setOnClickListener { start() }
        bar.addView(send, LayoutHelper.createFrame(36, 36f, Gravity.RIGHT or Gravity.BOTTOM, 0f, 0f, 6f, 6f))
        bar.minimumHeight = dp(48f)
        bar.visibility = GONE
        addView(bar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.BOTTOM, 10f, 0f, 10f, 10f))
    }

    private fun load(file: File, orientation: Int, invert: Int) = Utilities.globalQueue.postRunnable {
        val made = try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            val options = BitmapFactory.Options()
            options.inSampleSize = 1
            while (max(bounds.outWidth, bounds.outHeight) / (options.inSampleSize * 2) >= SIDE) options.inSampleSize *= 2
            val raw = BitmapFactory.decodeFile(file.path, options)
            val scale = min(1f, SIDE / max(raw.width, raw.height).toFloat())
            val matrix = Matrix()
            matrix.postScale(if (invert == 1) -scale else scale, if (invert == 2) -scale else scale)
            matrix.postRotate(orientation.toFloat())
            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        } catch (e: Throwable) {
            FileLog.e(e)
            null
        }
        AndroidUtilities.runOnUIThread {
            if (made == null) close() else {
                photo = made
                requestLayout()
                invalidate()
            }
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val photo = photo ?: return
        val room = max(dp(120f), height - dp(72f))
        val scale = min(width / photo.width.toFloat(), room / photo.height.toFloat())
        val w = photo.width * scale
        val h = photo.height * scale
        val was = RectF(place)
        place.set((width - w) / 2, (room - h) / 2, (width + w) / 2, (room + h) / 2)
        if (!was.isEmpty && was != place) {
            line.transform(Matrix().apply { setRectToRect(was, place, Matrix.ScaleToFit.FILL) })
        }
    }

    override fun onDraw(canvas: Canvas) {
        val photo = photo ?: return
        canvas.drawBitmap(photo, null, place, picture)
        if (line.isEmpty) return
        if (circled) {
            canvas.save()
            canvas.clipPath(line, android.graphics.Region.Op.DIFFERENCE)
            canvas.drawRect(place, dim)
            canvas.restore()
            val speed = if (call != null) 4f else 14f
            stroke.pathEffect = DashPathEffect(floatArrayOf(dp(14f).toFloat(), dp(8f).toFloat()), -(SystemClock.uptimeMillis() % 100_000) / speed)
            postInvalidateOnAnimation()
        } else {
            stroke.pathEffect = null
        }
        canvas.drawPath(line, stroke)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (photo == null || call != null) return true
        val x = event.x.coerceIn(place.left, place.right)
        val y = event.y.coerceIn(place.top, place.bottom)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (place.contains(event.x, event.y)) {
                AndroidUtilities.hideKeyboard(field)
                drawing = true
                circled = false
                bar.visibility = GONE
                hint.visibility = VISIBLE
                line.rewind()
                line.moveTo(x, y)
                lastX = x
                lastY = y
            }
            MotionEvent.ACTION_MOVE -> if (drawing) {
                line.quadTo(lastX, lastY, (lastX + x) / 2, (lastY + y) / 2)
                lastX = x
                lastY = y
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (drawing) {
                drawing = false
                line.close()
                val bounds = RectF()
                line.computeBounds(bounds, true)
                if (min(bounds.width(), bounds.height()) < dp(16f)) {
                    line.rewind()
                } else {
                    circled = true
                    hint.visibility = GONE
                    bar.visibility = VISIBLE
                    field.requestFocus()
                    AndroidUtilities.showKeyboard(field)
                }
                invalidate()
            }
        }
        return true
    }

    private fun preferences() = ApplicationLoader.applicationContext.getSharedPreferences("ngram_story_ai", Context.MODE_PRIVATE)

    private fun start() {
        val wish = field.text.toString().trim()
        if (wish.isEmpty() || !circled || call != null) return
        AndroidUtilities.hideKeyboard(field)
        val service = AiController.getInstance().selected
        val pictures = if (service.isOnDevice) null else PictureService.of(service.url)
        if (pictures == null) {
            tell(getString(R.string.NgramStoryAiNoService))
            return
        }
        if (preferences().getBoolean(pictures.host, false)) {
            request(service, pictures, wish)
        } else {
            askModel(pictures, true) { request(service, pictures, wish) }
        }
    }

    /** The model for pictures, and, before the first picture goes to a service, the consent to send it there. */
    private fun askModel(pictures: PictureService, consent: Boolean, next: (() -> Unit)? = null) {
        val name = EditTextBoldCursor(context)
        name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
        name.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resources))
        name.setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, resources))
        name.setSingleLine()
        name.background = null
        name.setText(model(pictures))
        val box = FrameLayout(context)
        box.addView(name, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 40f, Gravity.TOP, 24f, 0f, 24f, 0f))
        val text = getString(R.string.NgramStoryAiModelInfo)
        AlertDialog.Builder(context, resources)
            .setTitle(getString(R.string.NgramStoryAiModel))
            .setMessage(if (!consent) text else formatString(R.string.NgramStoryAiConsent, pictures.host) + "\n\n" + text)
            .setView(box)
            .setPositiveButton(getString(if (!consent) R.string.Save else R.string.Continue)) { _, _ ->
                val edit = preferences().edit().putString("model:" + pictures.host, name.text.toString().trim().ifEmpty { pictures.model })
                if (consent) edit.putBoolean(pictures.host, true)
                edit.apply()
                next?.invoke()
            }
            .setNegativeButton(getString(R.string.Cancel), null)
            .show()
    }

    private fun model(pictures: PictureService) = preferences().getString("model:" + pictures.host, null)
        ?: preferences().getString("model", null)?.takeIf { pictures.keeps(it) } ?: pictures.model

    /** The circled part in the pixels of the photo. */
    private fun mask(photo: Bitmap): Path = Path(line).apply {
        transform(Matrix().apply { setRectToRect(place, RectF(0f, 0f, photo.width.toFloat(), photo.height.toFloat()), Matrix.ScaleToFit.FILL) })
    }

    private fun request(service: Service, pictures: PictureService, wish: String) {
        val photo = photo ?: return
        val part = mask(photo)
        val square = square(photo.width, photo.height, RectF().also { part.computeBounds(it, true) })
        val client = ExteraHttpClient.client.newBuilder().dns(ProxyDns.INSTANCE)
            .connectTimeout(30, TimeUnit.SECONDS).readTimeout(4, TimeUnit.MINUTES).build()
        val model = model(pictures)
        working(true)
        val waiting = object : Callback {
            override fun onFailure(call: Call, e: IOException) = finish(null, e.localizedMessage)

            override fun onResponse(call: Call, response: Response) = response.use {
                try {
                    val answer = PictureService.read(String(it.body.byteStream().use(::read)))
                    if (!it.isSuccessful) {
                        finish(null, answer.problem?.take(300) ?: "HTTP ${it.code}")
                        return
                    }
                    val bytes = answer.bytes ?: answer.url?.let { url ->
                        client.newCall(Request.Builder().url(url).build()).execute().use { file -> file.body.byteStream().use(::read) }
                    }
                    if (bytes == null) finish(null, answer.problem?.take(300)) else finish(save(blend(photo, part, square, bytes)), null)
                } catch (e: Throwable) {
                    FileLog.e(e)
                    finish(null, if (it.isSuccessful) null else "HTTP ${it.code}")
                }
            }
        }
        Utilities.globalQueue.postRunnable {
            try {
                val sent = piece(photo, square)
                val made = client.newCall(
                    pictures.request(service.key, model, wish, png(sent), { png(marked(sent, part, square, true)) }, { png(marked(sent, part, square, false)) })
                )
                sent.recycle()
                AndroidUtilities.runOnUIThread {
                    if (!isAttachedToWindow) return@runOnUIThread
                    call = made
                    made.enqueue(waiting)
                }
            } catch (e: Throwable) {
                FileLog.e(e)
                finish(null, null)
            }
        }
    }

    private fun read(stream: java.io.InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) return out.toByteArray()
            out.write(buffer, 0, count)
            if (out.size() > LIMIT) throw IOException("The answer is too long")
        }
    }

    private fun png(bitmap: Bitmap) = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    private fun save(result: Bitmap): File {
        val file = StoryEntry.makeCacheFile(account, false)
        FileOutputStream(file).use { result.compress(Bitmap.CompressFormat.JPEG, 93, it) }
        result.recycle()
        return file
    }

    private fun finish(file: File?, error: String?) = AndroidUtilities.runOnUIThread {
        if (!isAttachedToWindow) {
            file?.delete()
            return@runOnUIThread
        }
        working(false)
        if (file == null) {
            tell(error?.takeIf { it.isNotBlank() } ?: getString(R.string.NgramStoryAiFailed))
        } else {
            done.run(file)
            close()
        }
    }

    private fun working(on: Boolean) {
        if (!on) call = null
        send.isEnabled = !on
        send.alpha = if (on) .4f else 1f
        field.isEnabled = !on
        invalidate()
    }

    private fun tell(text: String) = BulletinFactory.of(this, resources).createSimpleBulletin(R.raw.error, text).show()

    private fun close() {
        call?.cancel()
        call = null
        AndroidUtilities.hideKeyboard(field)
        AndroidUtilities.removeFromParent(this)
        dialog?.dismiss()
        dialog = null
    }

    companion object {
        private const val SIDE = 2048

        /** The side of the square that goes to the service. */
        const val SENT = 1024
        private const val LIMIT = 48 * 1024 * 1024

        /**
         * The square of the photo around the circled part, with some surroundings so that the service sees what it belongs to.
         * It lies outside the photo in part only when the circled part does not fit into a square inside it.
         */
        @JvmStatic
        fun square(width: Int, height: Int, part: RectF): RectF {
            val inside = min(width, height).toFloat()
            val need = max(part.width(), part.height()) * 1.1f
            if (need > inside) {
                val side = max(width, height).toFloat()
                return RectF((width - side) / 2, (height - side) / 2, (width + side) / 2, (height + side) / 2)
            }
            val side = (need * 2).coerceIn(min(inside, SENT / 2f), inside)
            val left = (part.centerX() - side / 2).coerceIn(0f, width - side)
            val top = (part.centerY() - side / 2).coerceIn(0f, height - side)
            return RectF(left, top, left + side, top + side)
        }

        private fun into(square: RectF) = Matrix().apply { setRectToRect(square, RectF(0f, 0f, SENT.toFloat(), SENT.toFloat()), Matrix.ScaleToFit.FILL) }

        /** The square as a picture of its own. */
        @JvmStatic
        fun piece(photo: Bitmap, square: RectF): Bitmap {
            val made = Bitmap.createBitmap(SENT, SENT, Bitmap.Config.ARGB_8888)
            made.eraseColor(0xFF808080.toInt())
            Canvas(made).drawBitmap(photo, into(square), Paint(Paint.FILTER_BITMAP_FLAG))
            return made
        }

        /** The same picture with the circled part cut out, or painted over for the services that take no masks. */
        @JvmStatic
        fun marked(piece: Bitmap, part: Path, square: RectF, cut: Boolean): Bitmap {
            val made = piece.copy(Bitmap.Config.ARGB_8888, true)
            made.setHasAlpha(true)
            Canvas(made).drawPath(Path(part).apply { transform(into(square)) }, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                if (cut) xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) else color = Color.MAGENTA
            })
            return made
        }

        /** The answer covers only the circled part, with a soft edge; everything else stays as it was. */
        @JvmStatic
        fun blend(photo: Bitmap, part: Path, square: RectF, answer: ByteArray): Bitmap {
            val made = BitmapFactory.decodeByteArray(answer, 0, answer.size) ?: throw IOException("Not a picture")
            val layer = Bitmap.createBitmap(photo.width, photo.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(layer)
            canvas.drawPath(part, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                maskFilter = BlurMaskFilter(max(2f, square.width() / 160f), BlurMaskFilter.Blur.NORMAL)
            })
            // a service may still answer with a picture that is not square: its middle is what was asked for
            val side = min(made.width, made.height)
            val middle = Rect((made.width - side) / 2, (made.height - side) / 2, (made.width + side) / 2, (made.height + side) / 2)
            canvas.drawBitmap(made, middle, square, Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) })
            made.recycle()
            val result = photo.copy(Bitmap.Config.ARGB_8888, true)
            Canvas(result).drawBitmap(layer, 0f, 0f, null)
            layer.recycle()
            return result
        }

        /** Whether photos in the editor of chats can be changed. */
        @JvmStatic
        fun on(): Boolean = Features.on(Feature.STORY_AI)

        /** Without a service of the user's own there is nobody to draw: says what is missing and, where it can, [leave]s for the settings. */
        @JvmStatic
        fun ready(context: Context, resources: Theme.ResourcesProvider?, leave: Runnable?): Boolean {
            if (AiController.canUseAI()) return true
            val asked = AlertDialog.Builder(context, resources).setTitle(getString(R.string.FtStoryAi)).setMessage(getString(R.string.NgramStoryAiNoKey))
            if (leave == null) asked.setPositiveButton(getString(R.string.OK), null) else asked.setPositiveButton(getString(R.string.NgramClipsAiSetup)) { _, _ ->
                leave.run()
                AndroidUtilities.runOnUIThread({ org.telegram.ui.LaunchActivity.getSafeLastFragment()?.presentFragment(com.exteragram.messenger.ai.ui.activities.AiPreferencesActivity()) }, 350)
            }.setNegativeButton(getString(R.string.Cancel), null)
            asked.show()
            return false
        }

        /** The same editor above another window, for a photo that is about to be sent. */
        @JvmStatic
        fun show(context: Context, account: Int, photo: File, orientation: Int, invert: Int, resources: Theme.ResourcesProvider?, done: Utilities.Callback<File>) {
            val view = StoryAi(context, account, resources, done)
            val dialog = Dialog(context, android.R.style.Theme_Black_NoTitleBar)
            view.dialog = dialog
            val box = FrameLayout(context)
            box.setBackgroundColor(Color.BLACK)
            box.addView(view, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
            ViewCompat.setOnApplyWindowInsetsListener(box) { v, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                WindowInsetsCompat.CONSUMED
            }
            dialog.setContentView(box)
            dialog.window?.let {
                it.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                it.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                WindowCompat.setDecorFitsSystemWindows(it, false)
            }
            dialog.setOnDismissListener { view.call?.cancel() }
            dialog.show()
            view.load(photo, orientation, invert)
        }

        @JvmStatic
        fun fits(entry: StoryEntry?): Boolean = Features.on(Feature.STORY_AI) && entry != null && !entry.isVideo &&
            entry.file != null && entry.filterFile == null && !entry.isCollage && !entry.isRepost && !entry.isRepostMessage && entry.botId == 0L

        @JvmStatic
        fun open(parent: FrameLayout, account: Int, entry: StoryEntry, resources: Theme.ResourcesProvider?, done: Utilities.Callback<File>) {
            val view = StoryAi(parent.context, account, resources, done)
            parent.addView(view, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
            view.load(entry.originalFile, entry.orientation, entry.invert)
        }

        /** Closes the editor when it is open. */
        @JvmStatic
        fun closeIn(parent: FrameLayout?): Boolean {
            if (parent == null) return false
            for (i in parent.childCount - 1 downTo 0) {
                (parent.getChildAt(i) as? StoryAi)?.let {
                    it.close()
                    return true
                }
            }
            return false
        }
    }
}
