/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.content.Context
import android.graphics.Canvas
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.children
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ImageReceiver
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AvatarDrawable
import org.telegram.ui.Components.LayoutHelper

/** Makes a frame: from ready colours, one's own, emoji or a picture. What comes out is seen at once on one's own photo. */
class FrameSheet(private val screen: BaseFragment, now: String?, private val picture: (() -> Unit)?, private val chosen: (String?) -> Unit) :
    BottomSheet(screen.parentActivity, true, screen.resourceProvider) {

    private enum class From(val title: Int) { ART(R.string.NgramFrameArt), READY(R.string.NgramFrameLines), OWN(R.string.NgramFrameOwn), EMOJI(R.string.NgramFrameEmoji), PICTURE(R.string.NgramFramePicture) }

    private var from = when {
        now?.startsWith("#") == true -> From.OWN
        now?.startsWith("E.") == true -> From.EMOJI
        now?.startsWith("P.") == true -> From.PICTURE
        now == null || now.startsWith("A.") -> From.ART
        else -> From.READY
    }
    private var art = now?.takeIf { it.startsWith("A.") }?.let { Art.of(it.drop(2)) } ?: Art.SAKURA
    private var style = Frame.Style.entries.firstOrNull { it.name == now?.substringAfter('.', "") } ?: Frame.Style.RING
    private var palette = Palette.of(now?.substringBefore('.')) ?: Palette.OCEAN
    private val colors = ArrayList<Int>().apply {
        if (from == From.OWN) addAll(Palette.read(now?.substringBefore('.')))
        if (isEmpty()) addAll(palette.colors.take(2))
    }
    private var emoji = now?.takeIf { from == From.EMOJI }?.removePrefix("E.")
    private val image = now?.takeIf { from == From.PICTURE }

    private val preview = Preview(context)
    private val tabs = ArrayList<Pair<From, TextView>>()
    private val tones = line()
    private val styles = line()
    private val hint = TextView(context)
    private val arts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val drawn = android.widget.ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(arts) }
    private val place = FrameLayout(context)
    private val pick = TextView(context)
    private val done = TextView(context)

    init {
        setCanDismissWithSwipe(false)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16f), 0, 0)
        }
        column.addView(TextView(context).apply {
            text = getString(R.string.NgramLookFrame)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f)
            setTextColor(getThemedColor(Theme.key_dialogTextBlack))
            typeface = AndroidUtilities.bold()
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 0f, 22f, 4f))
        column.addView(preview, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 132))
        column.addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; isFillViewport = true; addView(LinearLayout(context).apply {
            background = Theme.createRoundRectDrawable(dp(18f), getThemedColor(Theme.key_windowBackgroundGray))
            setPadding(dp(3f), dp(3f), dp(3f), dp(3f))
            for (one in From.entries) {
                if (one == From.PICTURE && picture == null) continue
                val tab = TextView(context).apply {
                    text = getString(one.title)
                    gravity = Gravity.CENTER
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(12f), 0, dp(12f), 0)
                    typeface = AndroidUtilities.bold()
                    setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
                    setOnClickListener { show(one) }
                }
                tabs.add(one to tab)
                addView(tab, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            }
        }) }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36, 16f, 8f, 16f, 8f))

        place.addView(drawn, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        place.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(tones.parent as View, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 56))
            addView(styles.parent as View, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 92))
        }, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat()))
        place.addView(pick, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 44f, Gravity.CENTER, 0f, 0f, 0f, 0f))
        column.addView(place, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 148))

        hint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
        hint.setTextColor(getThemedColor(Theme.key_dialogTextGray3))
        hint.gravity = Gravity.CENTER
        hint.minLines = 2
        column.addView(hint, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 0f, 22f, 4f))
        button(pick, false)
        pick.setPadding(dp(20f), 0, dp(20f), 0)
        pick.setOnClickListener { if (from == From.EMOJI) signs() else { dismiss(); picture?.invoke() } }
        button(done, true)
        done.text = getString(R.string.Done)
        done.setOnClickListener {
            dismiss()
            chosen(text())
        }
        column.addView(done, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16f, 8f, 16f, if (now == null) 8f else 0f))
        if (now != null) column.addView(TextView(context).apply {
            text = getString(R.string.NgramFrameNone)
            gravity = Gravity.CENTER
            typeface = AndroidUtilities.bold()
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
            setTextColor(getThemedColor(Theme.key_text_RedBold))
            setOnClickListener {
                dismiss()
                chosen(null)
            }
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16f, 0f, 16f, 4f))
        setCustomView(column)
        if (from == From.PICTURE && picture == null) from = From.READY
        show(from)
    }

    private fun button(view: TextView, main: Boolean) {
        view.gravity = Gravity.CENTER
        view.typeface = AndroidUtilities.bold()
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
        view.setTextColor(getThemedColor(if (main) Theme.key_featuredStickers_buttonText else Theme.key_featuredStickers_addButton))
        view.background = if (main) Theme.createSimpleSelectorRoundRectDrawable(
            dp(12f), getThemedColor(Theme.key_featuredStickers_addButton), getThemedColor(Theme.key_featuredStickers_addButtonPressed))
        else getThemedColor(Theme.key_featuredStickers_addButton).let { Theme.createSimpleSelectorRoundRectDrawable(dp(12f), Theme.multAlpha(it, .1f), Theme.multAlpha(it, .2f)) }
    }

    private fun line() = LinearLayout(context).also { row ->
        row.gravity = Gravity.CENTER_VERTICAL
        HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(dp(14f), 0, dp(14f), 0)
            addView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    /** What is written in a look. Null while there is nothing to make it of. */
    private fun text() = when (from) {
        From.ART -> art.written
        From.READY -> palette.name + "." + style.name
        From.OWN -> Frame.write(colors, style)
        From.EMOJI -> emoji?.let { "E.$it" }
        From.PICTURE -> image
    }

    private fun show(one: From) {
        from = one
        for ((kind, tab) in tabs) {
            tab.isSelected = kind == one
            tab.setTextColor(getThemedColor(if (kind == one) Theme.key_dialogTextBlack else Theme.key_dialogTextGray3))
            tab.background = if (kind == one) Theme.createRoundRectDrawable(dp(15f), getThemedColor(Theme.key_dialogBackground)) else null
        }
        val lines = one == From.READY || one == From.OWN
        for (row in listOf(tones, styles)) (row.parent as View).visibility = if (lines) View.VISIBLE else View.GONE
        pick.visibility = if (one == From.EMOJI || one == From.PICTURE) View.VISIBLE else View.GONE
        drawn.visibility = if (one == From.ART) View.VISIBLE else View.GONE
        place.layoutParams.height = dp(if (one == From.ART) 236f else 148f)
        place.requestLayout()
        pick.text = getString(if (one == From.EMOJI) R.string.NgramFramePickEmoji else R.string.NgramFramePickPicture)
        hint.text = when (one) {
            From.ART, From.READY -> ""
            From.OWN -> getString(R.string.NgramFrameOwnHint)
            From.EMOJI -> getString(R.string.NgramFrameEmojiHint)
            From.PICTURE -> getString(R.string.NgramFramePictureHint)
        }
        hint.visibility = if (hint.text.isEmpty()) View.GONE else View.VISIBLE
        tell(true)
    }

    private fun tell(all: Boolean) {
        if (all) fill()
        preview.frame = text()
        val ready = preview.frame != null
        done.isEnabled = ready
        done.alpha = if (ready) 1f else .5f
    }

    /** All the drawings, four in a line. */
    private fun fillArts() {
        arts.removeAllViews()
        for (four in Art.entries.chunked(4)) arts.addView(LinearLayout(context).apply {
            setPadding(dp(10f), 0, dp(10f), 0)
            for (i in 0 until 4) {
                val one = four.getOrNull(i)
                addView(if (one == null) View(context) else LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(0, dp(6f), 0, dp(6f))
                    background = if (one == art) Theme.createRoundRectDrawable(dp(14f), Theme.multAlpha(getThemedColor(Theme.key_featuredStickers_addButton), .12f))
                    else Theme.createRadSelectorDrawable(getThemedColor(Theme.key_listSelector), 14, 14)
                    contentDescription = getString(one.title)
                    addView(ImageView(context).apply { Frame.of(one.written)?.let { setImageDrawable(Sample.frame(it)) } }, LayoutHelper.createLinear(66, 66))
                    addView(TextView(context).apply {
                        text = getString(one.title)
                        isSingleLine = true
                        ellipsize = TextUtils.TruncateAt.END
                        gravity = Gravity.CENTER
                        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
                        setTextColor(getThemedColor(if (one == art) Theme.key_featuredStickers_addButton else Theme.key_dialogTextGray3))
                        if (one == art) typeface = AndroidUtilities.bold()
                    }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 2f, 3f, 2f, 0f))
                    setOnClickListener {
                        art = one
                        tell(true)
                    }
                }, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f))
            }
        })
        // the drawings are made one after another away from this thread
        for (wait in 1..4) AndroidUtilities.runOnUIThread({ arts.children.forEach { row -> (row as ViewGroup).children.forEach { cell -> ((cell as? ViewGroup)?.getChildAt(0))?.invalidate() } } }, 250L * wait * wait)
    }

    private fun fill() {
        if (from == From.ART) return fillArts()
        tones.removeAllViews()
        if (from == From.READY) for (one in Palette.entries) tones.addView(colorDot(context, Sample.tone(one), getString(one.title), one == palette, getThemedColor(Theme.key_featuredStickers_addButton)) {
            palette = one
            tell(true)
        }, LayoutHelper.createLinear(48, 48))
        if (from == From.OWN) ownColors(tones, colors, resourcesProvider) { tell(true) }
        styles.removeAllViews()
        if (from == From.READY || from == From.OWN) for (one in Frame.Style.entries) {
            val frame = Frame.of(if (from == From.READY) palette.name + "." + one.name else Frame.write(colors, one)) ?: continue
            styles.addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(4f), dp(8f), dp(4f), 0)
                background = Theme.createRadSelectorDrawable(getThemedColor(Theme.key_listSelector), 10, 10)
                contentDescription = getString(one.title)
                addView(ImageView(context).apply { setImageDrawable(Sample.frame(frame)) }, LayoutHelper.createLinear(48, 48))
                addView(TextView(context).apply {
                    text = getString(one.title)
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f)
                    setTextColor(getThemedColor(if (one == style) Theme.key_featuredStickers_addButton else Theme.key_dialogTextGray3))
                    if (one == style) typeface = AndroidUtilities.bold()
                }, LayoutHelper.createLinear(66, LayoutHelper.WRAP_CONTENT, 0f, 5f, 0f, 0f))
                setOnClickListener {
                    style = one
                    tell(true)
                }
            }, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 88))
        }
    }

    private fun signs() = EmojiSheet(screen, getString(R.string.NgramFrameEmoji), emoji) {
        emoji = it
        tell(false)
    }.show()

    private class Preview(context: Context) : View(context) {
        private val photo = ImageReceiver(this).apply {
            val one = UserConfig.getInstance(UserConfig.selectedAccount).currentUser
            setForUserOrChat(one, AvatarDrawable().apply { setInfo(UserConfig.selectedAccount, one) })
            setRoundRadius(dp(SIZE / 2))
        }
        var frame: String? = null
            set(value) {
                field = value
                invalidate()
            }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            photo.onAttachedToWindow()
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            photo.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            val size = dp(SIZE).toFloat()
            val x = (width - size) / 2
            val y = (height - size) / 2
            val now = Frame.of(frame)
            val room = size * (now?.room ?: 1f)
            photo.setRoundRadius((room / 2).toInt())
            photo.setImageCoords(x + (size - room) / 2, y + (size - room) / 2, room, room)
            photo.draw(canvas)
            now?.draw(canvas, x, y, size, size / 2)
            // drawings, emoji and pictures come a little later
            if (frame?.getOrNull(1) == '.') postInvalidateDelayed(300)
        }
    }

    private companion object {
        const val SIZE = 104f
    }
}
