/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.text.SpannableString
import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.sure
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.FileLog
import org.telegram.messenger.ImageLoader
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.Stories.recorder.StoryEntry
import org.telegram.ui.Stories.recorder.StoryPrivacyBottomSheet
import java.io.File
import kotlin.math.roundToInt

/** One photo becomes several stories that make the whole picture again in the profile, three in a row. */
class MosaicActivity(private val source: File) : BasePreferencesActivity() {
    private var picture: Bitmap? = null
    private var wrong = false
    private var rows = 2
    private var preview: View? = null

    override fun getTitle(): String = getString(R.string.FtMosaic)

    override fun onFragmentCreate(): Boolean {
        Utilities.globalQueue.postRunnable {
            val read = try {
                ImageLoader.loadBitmap(source.path, null, 2160f, 2880f, true)
            } catch (e: Throwable) {
                FileLog.e(e)
                null
            }
            AndroidUtilities.runOnUIThread {
                picture = read
                wrong = read == null
                if (read != null) rows = (read.height.toFloat() / read.width * 3 / TALL).roundToInt().coerceIn(1, MOST)
                listView?.adapter?.update(true)
            }
        }
        return super.onFragmentCreate()
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        if (picture == null) return run { items.add(UItem.asShadow(getString(if (wrong) R.string.NgramReshapeWrong else R.string.Loading))) }
        items.add(UItem.asCustom(preview ?: Grid().also { preview = it }, 380))
        items.add(UItem.asShadow(null))
        items.add(UItem.asHeader(getString(R.string.NgramMosaicRows)))
        items.add(UItem.asIntSlideView(0, 1, rows, MOST, { "$it × 3" }) { rows = it; preview?.invalidate() })
        items.add(UItem.asShadow(getString(R.string.NgramMosaicInfo)))
        items.add(UItem.asButton(SEND, R.drawable.msg_send, getString(R.string.NgramMosaicSend)).accent())
        items.add(UItem.asShadow(null))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id == SEND) sure(getString(R.string.FtMosaic), formatString(R.string.NgramMosaicSure, rows * 3), getString(R.string.NgramMosaicSend)) { send() }
    }

    /** The part of the photo that all pieces cover together, in its middle. */
    private fun whole(photo: Bitmap): Rect {
        val ratio = rows * TALL / 3f
        val wide = minOf(photo.width.toFloat(), photo.height / ratio)
        val high = wide * ratio
        val left = ((photo.width - wide) / 2).toInt()
        val top = ((photo.height - high) / 2).toInt()
        return Rect(left, top, left + wide.toInt(), top + high.toInt())
    }

    private fun send() {
        val photo = picture ?: return
        val all = whole(photo)
        val many = rows
        ServerWork.start(this, getString(R.string.FtMosaic), {}, R.string.NgramReshapeWrong) {
            val limit = messagesController.storiesController.checkStoryLimit()
            if (limit != null) return@start getString(R.string.NgramMosaicLimit)
            val files = ArrayList<File>()
            for (n in many * 3 - 1 downTo 0) {
                say("${many * 3 - n} / ${many * 3}")
                val w = all.width() / 3f
                val h = all.height() / many.toFloat()
                val from = Rect((all.left + n % 3 * w).toInt(), (all.top + n / 3 * h).toInt(), (all.left + (n % 3 + 1) * w).toInt(), (all.top + (n / 3 + 1) * h).toInt())
                val story = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(story)
                canvas.drawColor(0xFF101014.toInt())
                val high = 1080 * TALL
                canvas.drawBitmap(photo, from, RectF(0f, (1920 - high) / 2, 1080f, (1920 + high) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
                files.add(File(Sound.folder(), "story_${System.currentTimeMillis()}_$n.jpg").apply { outputStream().use { story.compress(Bitmap.CompressFormat.JPEG, 95, it) } })
                story.recycle()
            }
            // the last piece goes first: a profile shows the newest story at the top left
            AndroidUtilities.runOnUIThread {
                for (file in files) {
                    val entry = StoryEntry.fromPhotoShoot(file, 0)
                    entry.caption = SpannableString("")
                    entry.privacy = StoryPrivacyBottomSheet.StoryPrivacy()
                    entry.privacyRules.clear()
                    entry.privacyRules.addAll(entry.privacy.rules)
                    entry.pinned = true
                    messagesController.storiesController.uploadStory(entry, true)
                }
            }
            getString(R.string.NgramMosaicStarted)
        }
    }

    private inner class Grid : View(context) {
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private val part = Rect()

        override fun onDraw(canvas: Canvas) {
            val photo = picture ?: return
            val all = whole(photo)
            val room = dp(12f).toFloat()
            val scale = minOf((width - room * 2) / all.width(), (height - room * 2) / all.height())
            val w = all.width() * scale / 3
            val h = all.height() * scale / rows
            val left = (width - w * 3) / 2
            val top = (height - h * rows) / 2
            paint.color = Theme.getColor(Theme.key_windowBackgroundGray, resourceProvider)
            for (n in 0 until rows * 3) {
                rect.set(left + n % 3 * w + dp(1f), top + n / 3 * h + dp(1f), left + (n % 3 + 1) * w - dp(1f), top + (n / 3 + 1) * h - dp(1f))
                part.set(all.left + n % 3 * all.width() / 3, all.top + n / 3 * all.height() / rows, all.left + (n % 3 + 1) * all.width() / 3, all.top + (n / 3 + 1) * all.height() / rows)
                canvas.drawBitmap(photo, part, rect, paint)
            }
        }
    }

    companion object {
        private const val SEND = 1
        private const val MOST = 5

        /** A story in the grid of a profile is this much higher than wide. */
        private const val TALL = 1.25f

        fun on() = Features.on(Feature.MOSAIC)
    }
}
