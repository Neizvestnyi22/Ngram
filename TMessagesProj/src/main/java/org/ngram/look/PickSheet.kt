/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.content.Context
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AnimatedEmojiDrawable
import org.telegram.ui.Components.EditTextBoldCursor
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RecyclerListView

/** A grid of pictures with names to choose one from, with a search when there are many. */
class PickSheet(context: Context, provider: Theme.ResourcesProvider?, title: String, private val all: List<Choice>, private val many: Boolean = false, private val chosen: (List<Choice>) -> Unit) :
    BottomSheet(context, true, provider) {

    class Choice(val name: String, val value: Any?, val icon: () -> Drawable)

    private var shown = all
    private val marked = LinkedHashSet<Choice>()
    // the sheet first asks how wide the list would like to be, and the columns would keep that narrow answer
    private val list = object : RecyclerListView(context, resourcesProvider) {
        override fun onMeasure(width: Int, height: Int) = super.onMeasure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(width), MeasureSpec.EXACTLY), height)
    }
    private val done = TextView(context)

    init {
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16f), 0, 0)
        }
        column.addView(TextView(context).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f)
            setTextColor(getThemedColor(Theme.key_dialogTextBlack))
            typeface = org.telegram.messenger.AndroidUtilities.bold()
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 0f, 22f, 8f))
        if (all.size > 24) column.addView(EditTextBoldCursor(context).apply {
            hint = getString(R.string.Search)
            background = null
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
            setTextColor(getThemedColor(Theme.key_dialogTextBlack))
            setHintTextColor(getThemedColor(Theme.key_dialogTextHint))
            setLineColors(getThemedColor(Theme.key_dialogInputField), getThemedColor(Theme.key_dialogInputFieldActivated), getThemedColor(Theme.key_text_RedBold))
            maxLines = 1
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val words = s.toString().trim()
                    shown = if (words.isEmpty()) all else all.filter { it.name.contains(words, true) }
                    list.adapter?.notifyDataSetChanged()
                }
            })
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 22f, 0f, 22f, 6f))
        list.layoutManager = GridLayoutManager(context, 4)
        list.adapter = Grid()
        list.setPadding(dp(8f), 0, dp(8f), dp(8f))
        list.clipToPadding = false
        list.setOnItemClickListener { _: View, position: Int ->
            val one = shown.getOrNull(position) ?: return@setOnItemClickListener
            if (!many) {
                dismiss()
                chosen(listOf(one))
            } else {
                if (!marked.remove(one)) marked.add(one)
                list.adapter?.notifyItemChanged(position)
                tell()
            }
        }
        column.addView(list, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, minOf(420, (all.size + 3) / 4 * 92 + 8)))
        if (many) {
            done.gravity = Gravity.CENTER
            done.typeface = org.telegram.messenger.AndroidUtilities.bold()
            done.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
            done.setTextColor(getThemedColor(Theme.key_featuredStickers_buttonText))
            done.background = Theme.createSimpleSelectorRoundRectDrawable(dp(12f), getThemedColor(Theme.key_featuredStickers_addButton), getThemedColor(Theme.key_featuredStickers_addButtonPressed))
            done.setOnClickListener {
                if (marked.isEmpty()) return@setOnClickListener
                dismiss()
                chosen(marked.toList())
            }
            column.addView(done, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16f, 6f, 16f, 10f))
            tell()
        }
        setCustomView(column)
    }

    private fun tell() {
        done.text = getString(R.string.Done) + if (marked.isEmpty()) "" else " · " + marked.size
        done.alpha = if (marked.isEmpty()) .5f else 1f
    }

    override fun canDismissWithSwipe() = !list.canScrollVertically(-1)

    private inner class Grid : RecyclerListView.SelectionAdapter() {
        override fun getItemCount() = shown.size
        override fun isEnabled(holder: RecyclerView.ViewHolder) = true

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = RecyclerListView.Holder(Cell(parent.context).apply { layoutParams = RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, dp(92f)) })

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = (holder.itemView as Cell).set(shown[position])
    }

    private inner class Cell(context: Context) : LinearLayout(context) {
        private val picture = ImageView(context)
        private val words = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f)
            setTextColor(getThemedColor(Theme.key_dialogTextBlack))
            gravity = Gravity.CENTER_HORIZONTAL
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        private var icon: Drawable? = null

        init {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(picture, LayoutHelper.createLinear(44, 44, 0f, 8f, 0f, 4f))
            addView(words, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 4f, 0f, 4f, 0f))
        }

        fun set(choice: Choice) {
            (icon as? AnimatedEmojiDrawable)?.removeView(picture)
            icon = choice.icon().also {
                (it as? AnimatedEmojiDrawable)?.addView(picture)
                picture.setImageDrawable(it)
            }
            words.text = choice.name
            contentDescription = choice.name
            background = if (choice in marked) Theme.createRoundRectDrawable(dp(12f), Theme.multAlpha(getThemedColor(Theme.key_featuredStickers_addButton), .2f)) else null
        }
    }
}
