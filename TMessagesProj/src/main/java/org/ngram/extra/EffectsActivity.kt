/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.core.NgramCore
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLoader
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MediaController
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.ScaleStateListAnimator
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import java.io.File

/** Effects that the editor of Telegram does not have. The pictures are counted in Rust, see fx.rs; nothing leaves the phone. */
class EffectsActivity(private val source: File, private val chat: ChatActivity) : BasePreferencesActivity() {
    private var small: Bitmap? = null
    private var preview: ImageView? = null
    private var row: View? = null
    private val tiles = ArrayList<Tile>()
    private var kind = -1
    private var strength = 60
    private var seed = 1
    private var turn = 0
    private var wrong = false
    private var closed = false

    override fun getTitle(): String = getString(R.string.FtPhotoFx)

    override fun onFragmentCreate(): Boolean {
        Utilities.globalQueue.postRunnable {
            val picture = try {
                ImageLoader.loadBitmap(source.path, null, 720f, 720f, true)
            } catch (e: Throwable) {
                FileLog.e(e)
                null
            }
            AndroidUtilities.runOnUIThread {
                small = picture
                wrong = picture == null
                if (!closed) {
                    listView?.adapter?.update(true)
                    show()
                    if (picture != null) icons(picture)
                }
            }
        }
        return super.onFragmentCreate()
    }

    override fun onFragmentDestroy() {
        closed = true
        super.onFragmentDestroy()
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        val picture = small ?: return run { items.add(UItem.asShadow(getString(if (wrong) R.string.NgramReshapeWrong else R.string.Loading))) }
        val view = preview ?: ImageView(context).also {
            it.scaleType = ImageView.ScaleType.FIT_CENTER
            it.setImageBitmap(picture)
            preview = it
        }
        items.add(UItem.asCustom(view, 340))
        items.add(UItem.asCustom(row ?: row().also { row = it }))
        items.add(UItem.asShadow(null))
        if (kind >= 0) {
            items.add(UItem.asHeader(getString(R.string.NgramFxStrength)))
            items.add(UItem.asIntSlideView(0, 0, strength, 100, { "$it%" }) { strength = it; show() })
            if (kind in CHANCE) items.add(UItem.asButton(AGAIN, R.drawable.msg_retry, getString(R.string.NgramFxAgain)))
            items.add(UItem.asShadow(null))
            items.add(UItem.asButton(SEND, R.drawable.msg_send, getString(R.string.NgramFxSend)).accent())
            items.add(UItem.asButton(SAVE, R.drawable.msg_download, getString(R.string.NgramSoundSave)).accent())
        }
        items.add(UItem.asShadow(getString(R.string.NgramFxInfo)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            AGAIN -> { seed = seed * 31 + 7; show() }
            SEND -> make { file -> finishFragment(); Reshape.photo(chat, file) }
            SAVE -> make { file -> MediaController.saveFile(file.path, context, 0, null, null) { BulletinFactory.of(this).createDownloadBulletin(BulletinFactory.FileType.PHOTO, resourceProvider).show() } }
        }
    }

    private fun changed(picture: Bitmap, kind: Int, strength: Int, seed: Int): Bitmap {
        val dots = IntArray(picture.width * picture.height)
        picture.getPixels(dots, 0, picture.width, 0, 0, picture.width, picture.height)
        if (kind >= 0 && !NgramCore.fx(dots, picture.width, picture.height, kind, strength / 100f, seed)) throw IllegalStateException("No effect")
        return Bitmap.createBitmap(dots, picture.width, picture.height, Bitmap.Config.ARGB_8888)
    }

    /** Only the newest wish is drawn: while the slider moves, older ones are left out. */
    private fun show() {
        val picture = small ?: return
        val mine = ++turn
        val (k, s, r) = Triple(kind, strength, seed)
        Utilities.globalQueue.postRunnable {
            if (mine != turn || closed) return@postRunnable
            val made = try {
                changed(picture, k, s, r)
            } catch (e: Throwable) {
                FileLog.e(e)
                return@postRunnable
            }
            AndroidUtilities.runOnUIThread { if (mine == turn && !closed) preview?.setImageBitmap(made) }
        }
    }

    private fun make(done: (File) -> Unit) {
        var file: File? = null
        ServerWork.start(this, getString(R.string.FtPhotoFx), { file?.let(done) }, R.string.NgramReshapeWrong) {
            val picture = ImageLoader.loadBitmap(source.path, null, 2048f, 2048f, true) ?: throw IllegalStateException("Not a picture")
            file = File(Sound.folder(), "effect_${System.currentTimeMillis()}.jpg").apply { outputStream().use { changed(picture, kind, strength, seed).compress(Bitmap.CompressFormat.JPEG, 95, it) } }
            null
        }
    }

    private fun icons(picture: Bitmap) = Utilities.globalQueue.postRunnable {
        val side = minOf(picture.width, picture.height)
        val square = Bitmap.createScaledBitmap(Bitmap.createBitmap(picture, (picture.width - side) / 2, (picture.height - side) / 2, side, side), 112, 112, true)
        for (i in -1 until NAMES.size) {
            if (closed) return@postRunnable
            val made = try {
                changed(square, i, 60, 1)
            } catch (e: Throwable) {
                FileLog.e(e)
                continue
            }
            AndroidUtilities.runOnUIThread { tiles.getOrNull(i + 1)?.picture = made }
        }
    }

    private fun row(): View {
        val line = LinearLayout(context)
        for (i in -1 until NAMES.size) line.addView(Tile(context, i).also(tiles::add), LayoutHelper.createLinear(76, 96))
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(dp(10f), dp(6f), dp(10f), 0)
            addView(line)
        }
    }

    private inner class Tile(context: Context, private val mine: Int) : View(context) {
        var picture: Bitmap? = null
            set(value) { field = value; invalidate() }
        private val rect = RectF()
        private val whole = Rect()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val words = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(11f).toFloat(); textAlign = Paint.Align.CENTER }
        private val name = getString(if (mine < 0) R.string.NgramFxNone else NAMES[mine])
        private val clip = android.graphics.Path()

        init {
            contentDescription = name
            ScaleStateListAnimator.apply(this)
            setOnClickListener {
                val was = kind
                kind = mine
                tiles.forEach { it.invalidate() }
                if ((was < 0) != (mine < 0) || (was in CHANCE) != (mine in CHANCE)) listView?.adapter?.update(true)
                show()
            }
        }

        override fun onDraw(canvas: Canvas) {
            val chosen = kind == mine
            val edge = dp(6f).toFloat()
            rect.set(edge, edge, width - edge, width - edge)
            val round = dp(12f).toFloat()
            paint.color = Theme.getColor(Theme.key_windowBackgroundGray, resourceProvider)
            canvas.drawRoundRect(rect, round, round, paint)
            picture?.let {
                canvas.save()
                clip.rewind()
                clip.addRoundRect(rect, round, round, android.graphics.Path.Direction.CW)
                canvas.clipPath(clip)
                whole.set(0, 0, it.width, it.height)
                canvas.drawBitmap(it, whole, rect, paint)
                canvas.restore()
            }
            if (chosen) {
                paint.color = Theme.getColor(Theme.key_featuredStickers_addButton, resourceProvider)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(2.5f).toFloat()
                rect.inset(-dp(2.5f).toFloat(), -dp(2.5f).toFloat())
                canvas.drawRoundRect(rect, round, round, paint)
                paint.style = Paint.Style.FILL
            }
            words.color = Theme.getColor(if (chosen) Theme.key_featuredStickers_addButton else Theme.key_windowBackgroundWhiteGrayText, resourceProvider)
            canvas.drawText(TextUtils.ellipsize(name, words, width - dp(4f).toFloat(), TextUtils.TruncateAt.END).toString(), width / 2f, width + dp(10f).toFloat(), words)
        }
    }

    companion object {
        private const val AGAIN = 2
        private const val SEND = 3
        private const val SAVE = 4

        /** Those that look different each time. */
        private val CHANCE = setOf(0, 7, 13, 18, 19)

        /** In the order of fx.rs. */
        private val NAMES = intArrayOf(
            R.string.NgramFxGlitch, R.string.NgramFxMelt, R.string.NgramFxComics, R.string.NgramFxPrint, R.string.NgramFxConsole, R.string.NgramFxPixels, R.string.NgramFxHexagons, R.string.NgramFxCassette,
            R.string.NgramFxTube, R.string.NgramFxPrism, R.string.NgramFxSunset, R.string.NgramFxOcean, R.string.NgramFxHeat, R.string.NgramFxNight, R.string.NgramFxNeon, R.string.NgramFxPencil,
            R.string.NgramFxCartoon, R.string.NgramFxMetal, R.string.NgramFxOld, R.string.NgramFxFilm, R.string.NgramFxLights, R.string.NgramFxWater, R.string.NgramFxLens, R.string.NgramFxMirror,
        )

        fun on() = Features.on(Feature.PHOTO_EFFECTS) && NgramCore.available
    }
}
