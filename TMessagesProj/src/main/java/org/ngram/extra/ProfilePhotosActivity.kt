/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.extra.ServerWork.Companion.quietly
import org.ngram.look.sure
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.FileLoader
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.tgnet.TLRPC
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BackupImageView
import org.telegram.ui.Components.CheckBox2
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** All photos of one's own profile in a grid; the chosen ones are deleted together. */
class ProfilePhotosActivity : BasePreferencesActivity() {
    private var photos: List<TLRPC.Photo> = emptyList()
    private val chosen = LinkedHashSet<Long>()
    private var loaded = false

    override fun getTitle(): String = getString(R.string.FtProfilePhotos)

    override fun onFragmentCreate(): Boolean {
        load()
        return super.onFragmentCreate()
    }

    private fun load() = quietly {
        val all = ArrayList<TLRPC.Photo>()
        while (true) {
            val page = ask { TLRPC.TL_photos_getUserPhotos().apply { user_id = TLRPC.TL_inputUserSelf(); offset = all.size; limit = 100 } } as? TLRPC.photos_Photos ?: break
            all.addAll(page.photos.filterIsInstance<TLRPC.TL_photo>())
            if (page.photos.size < 100) break
        }
        AndroidUtilities.runOnUIThread {
            photos = all
            chosen.retainAll(all.mapTo(HashSet()) { it.id })
            loaded = true
            listView?.adapter?.update(true)
        }
    }

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        if (photos.isEmpty()) {
            items.add(UItem.asShadow(getString(if (loaded) R.string.NgramProfileNoPhotos else R.string.Loading)))
            return
        }
        items.add(UItem.asButton(EVERY, R.drawable.msg_select, getString(if (chosen.size == photos.size) R.string.NgramBlockedNone else R.string.NgramBlockedEvery), photos.size.toString()))
        if (chosen.isNotEmpty()) items.add(UItem.asButton(DELETE, R.drawable.msg_delete, formatString(R.string.NgramPhotosDelete, chosen.size)).red())
        items.add(UItem.asShadow(getString(R.string.NgramPhotosInfo)))
        for (row in photos.chunked(3)) items.add(UItem.asCustom(Row(context, row)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            EVERY -> if (chosen.size == photos.size) chosen.clear() else chosen.addAll(photos.map { it.id })
            DELETE -> sure(getString(R.string.FtProfilePhotos), formatString(R.string.NgramPhotosSure, chosen.size), getString(R.string.Delete)) { delete(photos.filter { it.id in chosen }) }
        }
        listView.adapter.update(true)
    }

    private fun delete(all: List<TLRPC.Photo>) = ServerWork.start(this, getString(R.string.FtProfilePhotos), ::load) {
        for ((i, part) in all.chunked(50).withIndex()) {
            say(formatString(R.string.NgramTracesRemoving, i * 50, all.size))
            ask {
                TLRPC.TL_photos_deletePhotos().apply {
                    part.mapTo(id) { photo -> TLRPC.TL_inputPhoto().apply { id = photo.id; access_hash = photo.access_hash; file_reference = photo.file_reference ?: ByteArray(0) } }
                }
            }
        }
        AndroidUtilities.runOnUIThread {
            all.forEach { messagesController.getDialogPhotos(userConfig.getClientUserId()).removePhoto(it.id) }
            userConfig.currentUser?.let { messagesController.loadFullUser(it, classGuid, true) }
        }
        formatString(R.string.NgramTracesDone, all.size)
    }

    private inner class Row(context: Context, photos: List<TLRPC.Photo>) : LinearLayout(context) {
        init {
            setPadding(dp(8f), dp(2f), dp(8f), dp(2f))
            for (i in 0 until 3) {
                val photo = photos.getOrNull(i)
                addView(if (photo == null) View(context) else Tile(context, photo), LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1f, 2, 0, 2, 0))
            }
        }

        override fun onMeasure(width: Int, height: Int) = super.onMeasure(width, MeasureSpec.makeMeasureSpec((MeasureSpec.getSize(width) - dp(16f)) / 3 + dp(4f), MeasureSpec.EXACTLY))
    }

    private inner class Tile(context: Context, photo: TLRPC.Photo) : FrameLayout(context) {
        private val check = CheckBox2(context, 24, resourceProvider)
        private val picture = BackupImageView(context)

        init {
            picture.setRoundRadius(dp(10f))
            val size = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, 320)
            val small = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, 50)
            picture.setImage(ImageLocation.getForPhoto(size, photo), "160_160", ImageLocation.getForPhoto(small, photo), "50_50_b", 0, photo)
            addView(picture, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
            check.setColor(Theme.key_chat_attachCheckBoxBackground, Theme.key_chat_attachPhotoBackground, Theme.key_chat_attachCheckBoxCheck)
            check.setDrawUnchecked(true)
            check.setChecked(photo.id in chosen, false)
            addView(check, LayoutHelper.createFrame(26, 26f, Gravity.TOP or Gravity.RIGHT, 0f, 6f, 6f, 0f))
            scale(false)
            setOnClickListener {
                if (!chosen.remove(photo.id)) chosen.add(photo.id)
                check.setChecked(photo.id in chosen, true)
                scale(true)
                // the rest of the grid stays where it is
                AndroidUtilities.runOnUIThread({ listView?.adapter?.update(true) }, 180)
            }
        }

        private fun scale(animated: Boolean) {
            val to = if (check.isChecked) .88f else 1f
            if (animated) picture.animate().scaleX(to).scaleY(to).setDuration(160).start() else { picture.scaleX = to; picture.scaleY = to }
        }
    }

    private companion object {
        const val EVERY = 1
        const val DELETE = 2
    }
}
