/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.ViewGroup
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.FileLoader
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.ImageReceiver
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BulletinFactory

/** The photo and the pattern behind the name in a profile. The photo is loaded by Telegram as any other. */
class LookHeader(private val view: View) {
    private val photo = ImageReceiver(view).apply {
        setAspectFit(false)
        setCrossfadeWithOldImage(true)
    }
    private val shade = Paint()
    private val tile = Paint(Paint.FILTER_BITMAP_FLAG)
    private var words: String? = null
    private var key: Any? = null
    private var height = 0f
    private var shadeHeight = 0f

    fun attach() = photo.onAttachedToWindow()

    fun detach() = photo.onDetachedFromWindow()

    fun set(dialog: Long) {
        val look = Looks.of(dialog)
        val file = Looks.localPhoto(dialog)
        val message = look?.photo
        val new: Any? = file?.let { it.path + it.lastModified() } ?: message?.id
        if (new != key) {
            key = new
            val picture = message?.media?.photo
            when {
                file != null -> photo.setImage(ImageLocation.getForPath(file.path), "720_720", null as android.graphics.drawable.Drawable?, null, file.path + file.lastModified(), 0)
                picture != null -> {
                    val big = FileLoader.getClosestPhotoSizeWithSize(picture.sizes, 1280)
                    val small = FileLoader.getClosestPhotoSizeWithSize(picture.sizes, 40)
                    photo.setImage(ImageLocation.getForPhoto(big, picture), "720_720", ImageLocation.getForPhoto(small, picture), "720_720_b", null, big?.size?.toLong() ?: 0, null, MessageObject(UserConfig.selectedAccount, message, false, true), 1)
                }
                else -> photo.clearImage()
            }
        }
        val pattern = look?.get(Perk.PATTERN)
        if (pattern != words) {
            words = pattern
            tile.shader = pattern?.let(::pattern)
        }
        view.invalidate()
    }

    /** The emoji again and again, every second row moved by a half. */
    private fun pattern(text: String): Shader {
        val step = dp(52f)
        val signs = text.codePoints().toArray().let { codes ->
            // joined emoji stay whole
            val iterator = java.text.BreakIterator.getCharacterInstance().apply { setText(text) }
            val all = ArrayList<String>()
            var from = iterator.first()
            while (true) {
                val to = iterator.next()
                if (to == java.text.BreakIterator.DONE) break
                all.add(text.substring(from, to))
                from = to
            }
            all.filter(String::isNotBlank).ifEmpty { listOf(String(codes, 0, codes.size)) }
        }
        val columns = maxOf(2, signs.size)
        val bitmap = Bitmap.createBitmap(step * columns, step * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = dp(20f).toFloat()
            color = 0xFFFFFFFF.toInt()
            textAlign = Paint.Align.CENTER
        }
        for (row in 0..1) for (column in 0..columns) canvas.drawText(signs[(column + row) % signs.size], step * (column + if (row == 0) .5f else 0f), step * (row + .6f), paint)
        return BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    /** Down to [bottom]; the picture keeps its size while the header is rolled up. */
    fun draw(canvas: Canvas, width: Int, bottom: Float, alpha: Float) {
        if (alpha <= 0 || key == null && words == null) return
        height = maxOf(height, bottom)
        canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), bottom)
        if (key != null) {
            photo.setImageCoords(0f, (bottom - height) * .5f, width.toFloat(), height)
            photo.alpha = alpha
            photo.draw(canvas)
            // the white words must be readable over any photo
            if (shadeHeight != height) {
                shadeHeight = height
                shade.shader = LinearGradient(0f, 0f, 0f, height, intArrayOf(0x66000000, 0x26000000, 0x8C000000.toInt()), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
            }
            shade.alpha = (255 * alpha).toInt()
            canvas.drawRect(0f, 0f, width.toFloat(), bottom, shade)
        }
        if (words != null) {
            tile.alpha = (56 * alpha).toInt()
            canvas.drawRect(0f, 0f, width.toFloat(), bottom, tile)
        }
        canvas.restore()
    }
}

/** Small calls from the screens of Telegram. */
object LookHooks {
    private val rowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rowMatrix = Matrix()
    private val rowShaders = HashMap<Palette, Shader>()

    /** The ring and the thing in the corner, over the picture in [rect]. */
    @JvmStatic
    fun picture(canvas: Canvas, rect: RectF, radius: Float, dialog: Long, alpha: Float) {
        val look = Looks.of(dialog) ?: return
        Frame.of(look[Perk.FRAME])?.draw(canvas, rect.left, rect.top, rect.width(), radius, alpha)
        Decor.of(look[Perk.DECOR])?.draw(canvas, rect.left, rect.top, rect.width(), alpha)
    }

    @JvmStatic
    fun profilePicture(canvas: Canvas, view: View, radius: Float, dialog: Long, alpha: Float) {
        val look = Looks.of(dialog) ?: return
        if (alpha <= 0) return
        val size = view.width.toFloat()
        val turns = look[Perk.TURNING] != null && look[Perk.FRAME] != null
        Frame.of(look[Perk.FRAME])?.draw(canvas, 0f, 0f, size, radius, alpha, if (turns) Frame.turn() else 0f)
        Decor.of(look[Perk.DECOR])?.draw(canvas, 0f, 0f, size, alpha)
        if (turns) view.invalidate()
    }

    /** A line of the list of chats in light colours. */
    @JvmStatic
    fun row(canvas: Canvas, width: Int, height: Int, dialog: Long) {
        val palette = Palette.of(Looks.value(dialog, Perk.ROW)) ?: return
        val shader = rowShaders.getOrPut(palette) { palette.line(100f) }
        rowMatrix.setScale(width / 100f, 1f)
        shader.setLocalMatrix(rowMatrix)
        rowPaint.shader = shader
        rowPaint.alpha = 34
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), rowPaint)
    }

    /** The profile is on the screen. */
    @JvmStatic
    fun profileOpened(screen: BaseFragment, dialog: Long, renew: Runnable) {
        Effect.of(Looks.value(dialog, Perk.EFFECT))?.play(screen.fragmentView as? ViewGroup)
        Club.load(screen.currentAccount, dialog) {
            renew.run()
            Effect.of(Looks.value(dialog, Perk.EFFECT))?.play(screen.fragmentView as? ViewGroup)
        }
    }

    /** The chat is on the screen: the greeting is shown once a day. */
    @JvmStatic
    fun chatOpened(screen: BaseFragment, dialog: Long, renew: Runnable) {
        if (!Features.on(Feature.LOOKS)) return
        Effect.of(Looks.value(dialog, Perk.CHAT))?.play(screen.fragmentView as? ViewGroup)
        val greeting = Looks.value(dialog, Perk.GREETING)
        val today = (System.currentTimeMillis() / 86_400_000L).toInt()
        if (greeting != null && greeted.put(dialog, today) != today && dialog != UserConfig.getInstance(screen.currentAccount).clientUserId) {
            BulletinFactory.of(screen).createSimpleBulletin(R.raw.chats_infotip, greeting).show()
        }
        Club.load(screen.currentAccount, dialog, renew)
    }

    private val greeted = HashMap<Long, Int>()

    @JvmStatic
    fun open(screen: BaseFragment, dialog: Long) {
        LookSheet(screen, dialog).show()
    }

    /** The button in a profile, seen by the author of Ngram and the helpers. */
    @JvmStatic
    fun gives(account: Int) = org.ngram.admin.Admin.mine(account)

    @JvmStatic
    fun cell(cell: LookCell, screen: BaseFragment, dialog: Long) {
        cell.set(dialog)
        cell.setOnClickListener { open(screen, dialog) }
    }
}

/** What some words bring to a chat: snow for the new year, hearts for love. Only on this phone, nothing is sent. */
object WordEffects {
    private val WORDS = listOf(
        Effect.CONFETTI to "с дн[её]м рождения|з днем народження|happy birthday|alles gute zum geburtstag|joyeux anniversaire|feliz cumplea[ñn]os|feliz anivers[áa]rio|buon compleanno|doğum günün kutlu|生日快乐|생일 축하|wszystkiego najlepszego|عيد ميلاد سعيد|з днём нараджэння|gefeliciteerd",
        Effect.SNOW to "с новым годом|з новим роком|happy new year|merry christmas|с рождеством|з різдвом|frohe weihnachten|frohes neues|bonne ann[ée]e|feliz navidad|feliz a[ñn]o|buon natale|feliz natal|mutlu yıllar|新年快乐|새해 복|szczęśliwego nowego|з новым годам",
        Effect.HEARTS to "люблю тебя|кохаю тебе|люблю тебе|i love you|ich liebe dich|je t.aime|te amo|ti amo|seni seviyorum|我爱你|사랑해|kocham cię|أحبك|кахаю цябе|ik hou van je",
        Effect.STARS to "поздравля(ю|ем)|вітаю|вітаємо|congratulations|congrats|herzlichen gl[üu]ckwunsch|f[ée]licitations|felicidades|felicitaciones|congratulazioni|parab[ée]ns|tebrikler|恭喜|축하|gratuluj[ęe]|تهانينا|віншую",
        Effect.LETTERS to "\\bngram\\b",
    ).map { (effect, words) -> effect to Regex(words, RegexOption.IGNORE_CASE) }
    private var last = 0L

    @JvmStatic
    fun look(messages: List<MessageObject>, over: View?) {
        if (messages.size > 5 || over == null || !Features.on(Feature.WORD_EFFECTS)) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - last < 10_000) return
        val text = messages.lastOrNull()?.messageOwner?.message?.takeIf { it.length < 400 } ?: return
        val effect = WORDS.firstOrNull { (_, words) -> words.containsMatchIn(text) }?.first ?: return
        last = now
        effect.play(over as? ViewGroup)
    }
}
