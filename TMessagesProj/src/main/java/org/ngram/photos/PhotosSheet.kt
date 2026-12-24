/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.photos

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.FileLoader
import org.telegram.messenger.ImageLocation
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BackupImageView
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RecyclerListView

/** The photos that were found, as a grid. A tap goes to the message. */
class PhotosSheet(private val chat: ChatActivity, query: String) : BottomSheet(chat.context, false, chat.resourceProvider), PhotoFinder.Listener {
    private val found = ArrayList<Pair<MessageObject, String>>()
    private val status = TextView(context)
    private val list = RecyclerListView(context, resourcesProvider)
    private val finder = PhotoFinder(currentAccount, chat.dialogId, this)

    init {
        setTitle(formatString(R.string.NgramPhotosTitle, query), true)
        val column = LinearLayout(context)
        column.orientation = LinearLayout.VERTICAL
        status.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        status.setTextColor(getThemedColor(Theme.key_dialogTextGray3))
        column.addView(status, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 0f, 22f, 10f))
        list.layoutManager = GridLayoutManager(context, 3)
        list.adapter = Photos()
        list.setPadding(dp(6f), 0, dp(6f), dp(8f))
        list.clipToPadding = false
        list.setOnItemClickListener { _: View, position: Int ->
            val message = found.getOrNull(position)?.first ?: return@setOnItemClickListener
            dismiss()
            chat.scrollToMessageId(message.id, 0, true, 0, true, 0)
        }
        column.addView(list, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 360))
        setCustomView(column)
        if (PhotoWords.knows(query)) {
            finder.start(query)
        } else {
            status.text = getString(R.string.NgramPhotosWord)
        }
    }

    override fun onFound(message: MessageObject, seen: String) {
        found.add(message to seen)
        list.adapter?.notifyItemInserted(found.size - 1)
    }

    override fun onProgress(done: Int, total: Int) {
        status.text = formatString(R.string.NgramPhotosProgress, done, total, found.size)
    }

    override fun onEnd(failed: Boolean) {
        status.text = when {
            failed -> getString(R.string.NgramPhotosFailed)
            found.isEmpty() -> getString(R.string.NgramPhotosNone)
            else -> formatString(R.string.NgramPhotosFound, found.size)
        }
    }

    override fun dismissInternal() {
        finder.stop()
        super.dismissInternal()
    }

    private class Cell(context: Context) : FrameLayout(context) {
        val image = BackupImageView(context)
        val label = TextView(context)

        init {
            image.setRoundRadius(dp(10f))
            addView(image, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat(), Gravity.CENTER, 3f, 3f, 3f, 3f))
            label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f)
            label.typeface = AndroidUtilities.bold()
            label.setTextColor(-1)
            label.maxLines = 1
            label.setPadding(dp(6f), dp(2f), dp(6f), dp(2f))
            label.background = Theme.createRoundRectDrawable(dp(9f), 0x80000000.toInt())
            addView(label, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.BOTTOM or Gravity.LEFT, 8f, 8f, 8f, 8f))
        }

        override fun onMeasure(widthSpec: Int, heightSpec: Int) = super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthSpec), MeasureSpec.EXACTLY))
    }

    private inner class Photos : RecyclerListView.SelectionAdapter() {
        override fun isEnabled(holder: RecyclerView.ViewHolder) = true
        override fun getItemCount() = found.size

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder {
            val cell = Cell(parent.context)
            cell.layoutParams = RecyclerView.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT)
            return RecyclerListView.Holder(cell)
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val (message, seen) = found[position]
            val cell = holder.itemView as Cell
            val photo = message.messageOwner.media.photo
            val size = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, 320)
            cell.image.setImage(ImageLocation.getForPhoto(size, photo), "120_120", null as ImageLocation?, null, 0, message)
            cell.label.text = seen
        }
    }
}
