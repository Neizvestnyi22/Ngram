/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The photo and the pattern behind the name in a profile. The photo is loaded by Telegram as any other. */
class LookHeader(private val view: View) {
    private val photo = ImageReceiver(view).apply {
        setAspectFit(false)
        setCrossfadeWithOldImage(true)
    }
    private val shade = Paint()
    private var tile: Pattern.Tile? = null
    private var rings: Pattern.Rings? = null
    private var pour: Pour? = null
    private var strength = 56
    private var scene: Scene? = null
    private var tint: Palette? = null
    private var pace = 1f
    private var darkness = 1f

    private fun black(part: Float) = (255 * (part * darkness).coerceAtMost(.85f)).toInt() shl 24

    /** Several colours over the whole header, in one of the ways to lie. */
    private class Pour(colors: IntArray, private val way: Perk.Option?, val flows: Boolean) {
        // colours that flow come back to where they began
        private val colors = if (flows) colors + colors.reversedArray().drop(1) else colors
        private val tile = if (flows) Shader.TileMode.REPEAT else Shader.TileMode.CLAMP
        private val matrix = Matrix()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var wide = 0f
        private var high = 0f

        fun paint(width: Float, height: Float): Paint {
            if (width != wide || height != high) {
                wide = width
                high = height
                val long = if (flows) 2f else 1f
                paint.shader = when (way) {
                    Perk.Option.SIDE -> LinearGradient(0f, 0f, width * long, 0f, colors, null, tile)
                    Perk.Option.SLANT -> LinearGradient(0f, 0f, width * long, height * long, colors, null, tile)
                    Perk.Option.MIDDLE -> android.graphics.RadialGradient(width / 2, height * .45f, maxOf(width, height) * .75f, colors, null, Shader.TileMode.CLAMP)
                    else -> LinearGradient(0f, 0f, 0f, height * long, colors, null, tile)
                }
            }
            if (flows) {
                val part = if (Scene.moves) SystemClock.uptimeMillis() % LAP / LAP.toFloat() else 0f
                when (way) {
                    Perk.Option.SIDE -> matrix.setTranslate(width * 2 * part, 0f)
                    Perk.Option.SLANT -> matrix.setTranslate(width * 2 * part, height * 2 * part)
                    Perk.Option.MIDDLE -> (part * 2 * PI.toFloat()).let { matrix.setTranslate(cos(it) * width * .22f, sin(it) * height * .22f) }
                    else -> matrix.setTranslate(0f, height * 2 * part)
                }
                paint.shader.setLocalMatrix(matrix)
            }
            return paint
        }

        private companion object {
            const val LAP = 16_000L
        }
    }
    private var live = false
    private var words: List<Any?>? = null
    private var key: Any? = null
    private var height = 0f
    private var shadeHeight = 0f

    fun attach() {
        live = true
        photo.onAttachedToWindow()
        tile?.start()
        rings?.start()
    }

    fun detach() {
        live = false
        photo.onDetachedFromWindow()
        tile?.stop()
        rings?.stop()
    }

    fun set(dialog: Long) {
        val look = Looks.of(dialog)
        show(look, Looks.localPhoto(dialog))
    }

    /** What is chosen at this moment, also before anybody sees it. */
    internal fun show(look: Look?, file: java.io.File?) {
        val message = look?.photo
        val blur = look?.get(Perk.BLUR) != null
        val filter = if (blur) "160_160_b2" else "720_720"
        val new: Any? = (file?.let { it.path + it.lastModified() } ?: message?.id?.toString())?.plus(filter)
        if (new != key) {
            key = new
            val picture = message?.media?.photo
            when {
                file != null -> photo.setImage(ImageLocation.getForPath(file.path), filter, null as android.graphics.drawable.Drawable?, null, file.path + file.lastModified(), 0)
                picture != null -> {
                    val big = FileLoader.getClosestPhotoSizeWithSize(picture.sizes, 1280)
                    val small = FileLoader.getClosestPhotoSizeWithSize(picture.sizes, 40)
                    photo.setImage(ImageLocation.getForPhoto(big, picture), filter, ImageLocation.getForPhoto(small, picture), "720_720_b", null, big?.size?.toLong() ?: 0, null, MessageObject(UserConfig.selectedAccount, message, false, true), 1)
                }
                else -> photo.clearImage()
            }
        }
        val pattern = look?.get(Perk.PATTERN)
        val lay = Perk.Option.of(look?.get(Perk.LAY))
        val size = when (Perk.Option.of(look?.get(Perk.SIZE))) { Perk.Option.SMALL -> .7f; Perk.Option.LARGE -> 1.5f; else -> 1f }
        val moves = look?.get(Perk.MOVE) != null
        if (listOf(pattern, lay, size, moves) != words) {
            words = listOf(pattern, lay, size, moves)
            tile?.stop()
            rings?.stop()
            // nothing chosen is the way of Telegram: rings round the picture
            tile = if (pattern == null || lay == null) null else Pattern.Tile(pattern, view, size, lay, moves)
            rings = if (pattern == null || lay != null) null else Pattern.Rings(pattern, view, size, moves)
            if (live) tile?.start()
            if (live) rings?.start()
        }
        strength = when (Perk.Option.of(look?.get(Perk.SHOW))) { Perk.Option.FAINT -> 28; Perk.Option.STRONG -> 104; else -> 56 }
        rings?.strength = when (strength) { 28 -> .6f; 104 -> 1.7f; else -> 1.1f }
        val dim = when (Perk.Option.of(look?.get(Perk.DIM))) { Perk.Option.FAINT -> .45f; Perk.Option.STRONG -> 1.5f; else -> 1f }
        if (dim != darkness) {
            darkness = dim
            shadeHeight = 0f
        }
        val first = Palette.of(look?.get(Perk.BACKDROP))
        val second = Palette.of(look?.get(Perk.SECOND))
        val way = Perk.Option.of(look?.get(Perk.POUR))
        val flows = look?.get(Perk.FLOW) != null
        val colors = if (first == null && second == null || second == null && way == null && !flows) null
        else ((first?.deep ?: IntArray(0)) + (second?.deep ?: IntArray(0))).let { if (it.size == 1) it + it else it }
        pour = colors?.let { Pour(it, way, flows) }
        scene = Scene.of(look?.get(Perk.SCENE))
        tint = Palette.of(look?.get(Perk.TINT))
        pace = when (Perk.Option.of(look?.get(Perk.PACE))) { Perk.Option.SLOW -> .5f; Perk.Option.FAST -> 1.9f; else -> 1f }
        view.invalidate()
    }

    fun hasRings() = rings != null

    /** The emoji round the [picture]; they gather to it while the header is rolled up. */
    fun drawRings(canvas: Canvas, width: Int, middle: Float, open: Float, picture: View, alpha: Float) {
        val rings = rings ?: return
        rings.begin()
        org.telegram.ui.Stars.StarGiftPatterns.drawProfileAnimatedPattern(canvas, rings, width, middle, open, picture, alpha)
    }

    internal fun drawRings(canvas: Canvas, width: Int, place: RectF) {
        val rings = rings ?: return
        rings.begin()
        org.telegram.ui.Stars.StarGiftPatterns.drawProfileAnimatedPattern(canvas, rings, width, place.centerY() * 2, 1f, place, 1f)
    }

    /** Down to [bottom]; the picture keeps its size while the header is rolled up. */
    fun draw(canvas: Canvas, width: Int, bottom: Float, alpha: Float) {
        if (alpha <= 0 || key == null && tile == null && pour == null && scene == null) return
        height = maxOf(height, bottom)
        canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), bottom)
        if (key == null) pour?.paint(width.toFloat(), height)?.let {
            it.alpha = (255 * alpha).toInt()
            canvas.drawRect(0f, 0f, width.toFloat(), bottom, it)
        }
        if (key != null) {
            photo.setImageCoords(0f, (bottom - height) * .5f, width.toFloat(), height)
            photo.alpha = alpha
            photo.draw(canvas)
            // the white words must be readable over any photo
            if (shadeHeight != height) {
                shadeHeight = height
                shade.shader = LinearGradient(0f, 0f, 0f, height, intArrayOf(black(.4f), black(.15f), black(.55f)), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
            }
            shade.alpha = (255 * alpha).toInt()
            canvas.drawRect(0f, 0f, width.toFloat(), bottom, shade)
        }
        scene?.draw(canvas, width.toFloat(), height, alpha, dp(1f).toFloat(), tint, pace)
        tile?.ready()?.let {
            it.alpha = (strength * alpha).toInt()
            canvas.drawRect(0f, 0f, width.toFloat(), bottom, it)
        }
        canvas.restore()
        if ((scene != null || key == null && pour?.flows == true) && live && Scene.moves) view.postInvalidateDelayed(Scene.step)
    }
}

/** Small calls from the screens of Telegram. */
object LookHooks {
    private val rowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rowMatrix = Matrix()
    private val rowShaders = HashMap<Palette, Shader>()

    private val circle = Path()

    /** The picture that is drawn next leaves room for the frame around it. What this returns goes back to the canvas after the picture. */
    @JvmStatic
    fun begin(canvas: Canvas, rect: RectF, radius: Float, dialog: Long): Int {
        val saved = canvas.save()
        val frame = Looks.frame(dialog) ?: return saved
        canvas.scale(frame.room, frame.room, rect.centerX(), rect.centerY())
        if (frame.round && radius < rect.width() / 2 - 1) {
            circle.rewind()
            circle.addCircle(rect.centerX(), rect.centerY(), rect.width() / 2, Path.Direction.CW)
            canvas.clipPath(circle)
        }
        return saved
    }

    /** The frame and the thing on it, round the picture whose place is [rect]. */
    @JvmStatic
    fun picture(canvas: Canvas, rect: RectF, radius: Float, dialog: Long, alpha: Float) {
        val look = Looks.of(dialog) ?: return
        val frame = Frame.of(look[Perk.FRAME])
        frame?.draw(canvas, rect.left, rect.top, rect.width(), radius, alpha)
        val room = frame?.room ?: 1f
        val out = rect.width() * (1 - room) / 2
        Decor.of(look[Perk.DECOR])?.draw(canvas, rect.left + out, rect.top + out, rect.width() * room, alpha)
    }

    /** How large the picture in a profile is; [open] is 1 while nothing is pulled or rolled up. */
    @JvmStatic
    fun room(dialog: Long, stories: Boolean, open: Float): Float {
        if (stories) return 1f
        val frame = Looks.frame(dialog) ?: return 1f
        return 1 - (1 - frame.room) * open.coerceIn(0f, 1f)
    }

    /** The frame and the thing on it as they are in a profile; true when they have to be drawn again. */
    internal fun moving(canvas: Canvas, x: Float, y: Float, size: Float, radius: Float, look: Look, alpha: Float): Boolean {
        val frame = Frame.of(look[Perk.FRAME])
        val decor = Decor.of(look[Perk.DECOR])
        val moves = Scene.moves
        val turns = frame != null && look[Perk.TURNING] != null
        val breathes = frame != null && look[Perk.BREATH] != null
        val sways = decor != null && look[Perk.SWAY] != null
        val time = SystemClock.uptimeMillis() % 7_200_000L / 1000f
        if (frame != null) {
            val part = if (breathes && moves) (sin(time * 2.1f) + 1) / 2 else 1f
            val large = if (breathes) .955f + .045f * part else 1f
            canvas.save()
            canvas.scale(large, large, x + size / 2, y + size / 2)
            frame.draw(canvas, x, y, size, radius, alpha * (.6f + .4f * part), if (turns) Frame.turn() else 0f)
            canvas.restore()
        }
        val rim = frame?.rim ?: 1f
        val out = size * (1 - rim) / 2
        if (moves && look[Perk.ORBIT] != null) Runner.orbit(canvas, x + out, y + out, size * rim, radius * rim, alpha, frame?.colour(0) ?: -1)
        if (moves && look[Perk.SPARK] != null) Runner.sparks(canvas, x + out, y + out, size * rim, radius * rim, alpha, frame)
        val room = frame?.room ?: 1f
        val gap = size * (1 - room) / 2
        decor?.draw(canvas, x + gap, y + gap, size * room, alpha, if (sways && moves) sin(time * 2.4f) * 7 else 0f)
        return moves && (turns || breathes || sways || look[Perk.ORBIT] != null || look[Perk.SPARK] != null)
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
        Listening.follow(screen, dialog, renew)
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
        cell.onWall = { screen.presentFragment(WallActivity(dialog, it)) }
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
