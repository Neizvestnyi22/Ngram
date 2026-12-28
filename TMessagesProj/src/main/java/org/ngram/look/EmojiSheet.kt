package org.ngram.look

import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.Emoji
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessageObject
import org.telegram.messenger.R
import org.telegram.tgnet.TLRPC
import org.telegram.tgnet.tl.TL_stars
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AnimatedEmojiDrawable
import org.telegram.ui.Components.EmojiView
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.SelectAnimatedEmojiDialog

/** Several emoji at once, from the two panels of Telegram: the usual ones and those of packs. */
class EmojiSheet(private val screen: BaseFragment, title: String, now: String?, private val chosen: (String?) -> Unit) :
    BottomSheet(screen.parentActivity, true, screen.resourceProvider) {

    private val signs = ArrayList(Pattern.read(now))
    private val row = LinearLayout(context)
    private val scroll = HorizontalScrollView(context)
    private val hint = TextView(context)
    private val done = TextView(context)
    private val place = FrameLayout(context)
    private val tabs = ArrayList<TextView>()
    private val panels = arrayOfNulls<View>(2)

    init {
        setCanDismissWithSwipe(false)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16f), 0, 0)
        }
        column.addView(TextView(context).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f)
            setTextColor(getThemedColor(Theme.key_dialogTextBlack))
            typeface = AndroidUtilities.bold()
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 0f, 22f, 4f))

        row.gravity = Gravity.CENTER_VERTICAL
        scroll.isHorizontalScrollBarEnabled = false
        scroll.clipToPadding = false
        scroll.setPadding(dp(16f), 0, dp(16f), 0)
        scroll.addView(row)
        hint.text = formatString(R.string.NgramEmojiPickHint, Pattern.MOST)
        hint.gravity = Gravity.CENTER_VERTICAL
        hint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        hint.setTextColor(getThemedColor(Theme.key_dialogTextGray3))
        column.addView(FrameLayout(context).apply {
            addView(hint, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat(), Gravity.CENTER, 22f, 0f, 22f, 0f))
            addView(scroll, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48))

        column.addView(LinearLayout(context).apply {
            background = Theme.createRoundRectDrawable(dp(18f), getThemedColor(Theme.key_windowBackgroundGray))
            setPadding(dp(3f), dp(3f), dp(3f), dp(3f))
            for ((at, name) in listOf(R.string.NgramEmojiPlain, R.string.NgramEmojiPremium).withIndex()) {
                val tab = TextView(context).apply {
                    text = getString(name)
                    gravity = Gravity.CENTER
                    isSingleLine = true
                    typeface = AndroidUtilities.bold()
                    setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
                    setOnClickListener { show(at) }
                }
                tabs.add(tab)
                addView(tab, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1f))
            }
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36, 16f, 4f, 16f, 8f))

        val high = (AndroidUtilities.displaySize.y / AndroidUtilities.density * .45f).toInt().coerceIn(220, 380)
        column.addView(place, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, high))

        done.gravity = Gravity.CENTER
        done.typeface = AndroidUtilities.bold()
        done.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
        done.setTextColor(getThemedColor(Theme.key_featuredStickers_buttonText))
        done.background = Theme.createSimpleSelectorRoundRectDrawable(
            dp(12f), getThemedColor(Theme.key_featuredStickers_addButton), getThemedColor(Theme.key_featuredStickers_addButtonPressed))
        done.setOnClickListener {
            dismiss()
            chosen(Pattern.write(signs))
        }
        column.addView(done, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16f, 8f, 16f, 8f))
        setCustomView(column)
        show(if (signs.any { it.id > 0 }) 1 else 0)
        tell()
    }

    private fun show(at: Int) {
        val panel = panels[at] ?: (if (at == 0) plain() else packs()).also {
            panels[at] = it
            place.addView(it, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))
        }
        for (one in panels) one?.visibility = if (one === panel) View.VISIBLE else View.GONE
        for ((n, tab) in tabs.withIndex()) {
            tab.isSelected = n == at
            tab.setTextColor(getThemedColor(if (n == at) Theme.key_dialogTextBlack else Theme.key_dialogTextGray3))
            tab.background = if (n == at) Theme.createRoundRectDrawable(dp(15f), getThemedColor(Theme.key_dialogBackground)) else null
        }
    }

    private fun plain() = EmojiView(screen, false, false, false, context, false, null, null, false, resourcesProvider, false).apply {
        setDelegate(object : EmojiView.EmojiViewDelegate {
            override fun onEmojiSelected(emoji: String?) {
                add(Pattern.Sign(emoji ?: return))
            }

            override fun onBackspace(): Boolean {
                if (signs.isEmpty()) return false
                signs.removeAt(signs.size - 1)
                tell()
                return true
            }
        })
    }

    private fun packs() = object : SelectAnimatedEmojiDialog(
        screen, context, false, null, TYPE_AVATAR_CONSTRUCTOR, false, resourcesProvider, 16, getThemedColor(Theme.key_windowBackgroundWhiteBlackText),
    ) {
        private var first = true

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            if (first) {
                first = false
                onShow(null)
            }
        }

        override fun onEmojiSelected(view: View?, documentId: Long?, document: TLRPC.Document?, gift: TL_stars.TL_starGiftUnique?, until: Int?) {
            val id = documentId ?: document?.id ?: return
            val found = document ?: AnimatedEmojiDrawable.findDocument(currentAccount, id)
            add(Pattern.Sign(MessageObject.findAnimatedEmojiEmoticon(found, "\u2B50").orEmpty().replace(" ", ""), id))
        }
    }

    private fun add(sign: Pattern.Sign) {
        if (signs.size >= Pattern.MOST) {
            done.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            AndroidUtilities.shakeViewSpring(scroll, 4f)
            return
        }
        signs.add(sign)
        tell()
        scroll.post { scroll.fullScroll(View.FOCUS_RIGHT) }
    }

    private fun tell() {
        row.removeAllViews()
        for (one in signs) row.addView(ImageView(context).apply {
            setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = one.text
            background = Theme.createSelectorDrawable(getThemedColor(Theme.key_listSelector), Theme.RIPPLE_MASK_CIRCLE_20DP)
            if (one.id > 0) {
                val picture = AnimatedEmojiDrawable.make(currentAccount, AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW, one.id)
                addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(view: View) = picture.addView(view)
                    override fun onViewDetachedFromWindow(view: View) = picture.removeView(view)
                })
                if (picture.canOverrideColor()) setColorFilter(getThemedColor(Theme.key_dialogTextBlack))
                setImageDrawable(picture)
            } else {
                // the keyboard adds a sign of its own to some of them, and with it the picture is not found
                setImageDrawable(Emoji.getEmojiBigDrawable(one.text) ?: Emoji.getEmojiBigDrawable(one.text.replace("\uFE0F", "")))
            }
            setOnClickListener {
                signs.remove(one)
                tell()
            }
        }, LayoutHelper.createLinear(40, 40))
        hint.visibility = if (signs.isEmpty()) View.VISIBLE else View.GONE
        done.text = getString(R.string.Done) + if (signs.isEmpty()) "" else " \u00B7 ${signs.size}"
    }
}
