package org.ngram.look

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.text.StaticLayout
import android.text.Layout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.DialogObject
import org.telegram.messenger.ImageReceiver
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AvatarDrawable

/** How a profile and a line in the list of chats will look; it changes together with every choice. */
class LookPreview(context: Context, private val provider: Theme.ResourcesProvider?) : View(context) {
    private val header = LookHeader(this)
    private val picture = ImageReceiver(this)
    private val back = Paint(Paint.ANTI_ALIAS_FLAG)
    private val name = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = AndroidUtilities.bold(); textSize = dp(20f).toFloat() }
    private val words = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = dp(14f).toFloat() }
    private val rect = RectF()
    private var dialog = 0L
    private var title: CharSequence = ""
    private var colors: MessagesController.PeerColor? = null

    fun set(dialog: Long) {
        this.dialog = dialog
        val one = MessagesController.getInstance(UserConfig.selectedAccount).getUserOrChat(dialog)
        picture.setForUserOrChat(one, AvatarDrawable().apply { setInfo(UserConfig.selectedAccount, one) })
        title = one?.let { DialogObject.getName(it) }.orEmpty()
        colors = Looks.colors(dialog, null)
        header.set(dialog)
        back.shader = null
        invalidate()
    }

    override fun onMeasure(width: Int, height: Int) = setMeasuredDimension(MeasureSpec.getSize(width), dp(TOP + ROW))

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        picture.onAttachedToWindow()
        header.attach()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        picture.onDetachedFromWindow()
        header.detach()
    }

    private fun line(canvas: Canvas, text: CharSequence, paint: TextPaint, x: Float, y: Float, wide: Int, align: Layout.Alignment) {
        val cut = TextUtils.ellipsize(text, paint, wide.toFloat(), TextUtils.TruncateAt.END)
        val layout = StaticLayout.Builder.obtain(cut, 0, cut.length, paint, wide).setAlignment(align).setMaxLines(1).build()
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
    }

    override fun onDraw(canvas: Canvas) {
        val wide = width.toFloat()
        val top = dp(TOP).toFloat()
        if (back.shader == null) {
            val now = colors
            val usual = Theme.getColor(Theme.key_actionBarDefault, provider)
            back.shader = LinearGradient(0f, 0f, 0f, top, now?.getBgColor2(Theme.isCurrentThemeDark()) ?: usual, now?.getBgColor1(Theme.isCurrentThemeDark()) ?: usual, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, wide, top, back)
        header.draw(canvas, width, top, 1f)
        val light = if (colors != null) 0xFFFFFFFF.toInt() else Theme.getColor(Theme.key_actionBarDefaultTitle, provider)

        val size = dp(76f).toFloat()
        picture.setRoundRadius((size / 2).toInt())
        picture.setImageCoords(wide / 2 - size / 2, dp(20f).toFloat(), size, size)
        rect.set(wide / 2 - size / 2, dp(20f).toFloat(), wide / 2 + size / 2, dp(20f) + size)
        canvas.save()
        canvas.clipRect(0f, 0f, wide, top)
        header.drawRings(canvas, width, rect)
        canvas.restore()
        val large = LookHooks.begin(canvas, rect, size / 2, dialog)
        picture.draw(canvas)
        canvas.restoreToCount(large)
        val look = Looks.of(dialog)
        if (look != null && LookHooks.moving(canvas, rect.left, rect.top, size, size / 2, look, 1f)) postInvalidateDelayed(Scene.step)
        name.color = light
        name.textSize = dp(20f).toFloat()
        val shown = Looks.name(title, dialog) ?: title
        val live = Looks.name(title, dialog, true) ?: title
        Lively.next(this, live)
        line(canvas, live, name, dp(24f).toFloat(), dp(104f).toFloat(), width - dp(48f), Layout.Alignment.ALIGN_CENTER)
        words.color = Theme.multAlpha(light, .75f)
        val status = Looks.value(dialog, Perk.STATUS) ?: getString(R.string.Online)
        line(canvas, status, words, dp(24f).toFloat(), dp(131f).toFloat(), width - dp(48f), Layout.Alignment.ALIGN_CENTER)

        // the line in the list
        canvas.save()
        canvas.translate(0f, top)
        canvas.clipRect(0f, 0f, wide, dp(ROW).toFloat())
        LookHooks.row(canvas, width, dp(ROW), dialog)
        val rtl = LocaleController.isRTL
        val small = dp(48f).toFloat()
        val x = if (rtl) wide - dp(16f) - small else dp(16f).toFloat()
        picture.setRoundRadius((small / 2).toInt())
        picture.setImageCoords(x, dp(10f).toFloat(), small, small)
        rect.set(x, dp(10f).toFloat(), x + small, dp(10f) + small)
        val little = LookHooks.begin(canvas, rect, small / 2, dialog)
        picture.draw(canvas)
        canvas.restoreToCount(little)
        LookHooks.picture(canvas, rect, small / 2, dialog, 1f)
        val from = if (rtl) dp(16f).toFloat() else dp(76f).toFloat()
        name.textSize = dp(16f).toFloat()
        name.color = Theme.getColor(Theme.key_chats_name, provider)
        line(canvas, shown, name, from, dp(12f).toFloat(), width - dp(92f), Layout.Alignment.ALIGN_NORMAL)
        words.color = Theme.getColor(Theme.key_chats_message, provider)
        line(canvas, getString(R.string.NgramLookSample), words, from, dp(36f).toFloat(), width - dp(92f), Layout.Alignment.ALIGN_NORMAL)
        canvas.restore()
    }

    private companion object {
        const val TOP = 164f
        const val ROW = 68f
    }
}
