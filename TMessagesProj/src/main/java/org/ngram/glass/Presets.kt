/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.glass

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONException
import org.ngram.extra.ExtraConfig
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.ScaleStateListAnimator

/** Ready sets of the glass and the motion, and the user's own ones. The layout of the screens is not touched. */
class Preset(val title: Int, val own: String, val glass: Boolean, val bend: Int, val rainbow: Int, val frost: Int, val light: Int, val motion: Boolean, val strength: Int, val drop: Boolean) {
    val name: String get() = if (title != 0) getString(title) else own

    private fun numbers() = listOf(if (glass) 1 else 0, bend, rainbow, frost, light, if (motion) 1 else 0, strength, if (drop) 1 else 0)

    /** With the glass off its sliders say nothing, and so with the motion. */
    fun same(other: Preset) = glass == other.glass && motion == other.motion && drop == other.drop &&
        (!glass || bend == other.bend && rainbow == other.rainbow && frost == other.frost && light == other.light) && (!motion || strength == other.strength)

    fun apply() {
        IosStyle.glass = glass
        IosStyle.bend = bend
        IosStyle.rainbow = rainbow
        IosStyle.frost = frost
        IosStyle.light = light
        IosStyle.motion = motion
        IosStyle.strength = strength
        IosStyle.drop = drop
    }

    companion object {
        private fun of(title: Int, own: String, all: List<Int>) = Preset(title, own, all[0] == 1, all[1].coerceIn(0, 10), all[2].coerceIn(0, 10), all[3].coerceIn(0, 10), all[4].coerceIn(0, 10), all[5] == 1, all[6].coerceIn(0, 10), all[7] == 1)

        // glass, bend, rainbow, frost, light, motion, strength, drop
        val READY = listOf(
            of(R.string.NgramPresetUsual, "", listOf(1, 6, 5, 3, 5, 1, 6, 1)),
            of(R.string.NgramPresetClear, "", listOf(1, 7, 2, 0, 4, 1, 6, 1)),
            of(R.string.NgramPresetFrosted, "", listOf(1, 3, 1, 8, 3, 1, 5, 1)),
            of(R.string.NgramPresetCrystal, "", listOf(1, 10, 8, 1, 7, 1, 7, 1)),
            of(R.string.NgramPresetWater, "", listOf(1, 8, 4, 2, 5, 1, 10, 1)),
            of(R.string.NgramPresetCalm, "", listOf(1, 4, 0, 5, 2, 1, 2, 0)),
            of(R.string.NgramPresetEasy, "", listOf(0, 0, 0, 5, 2, 1, 3, 0)),
        )

        fun now() = IosStyle.run { of(0, "", listOf(if (glass) 1 else 0, bend, rainbow, frost, light, if (motion) 1 else 0, strength, if (drop) 1 else 0)) }

        fun own(): List<Preset> = try {
            JSONArray(ExtraConfig.text("ios_presets", "[]")).let { all -> List(all.length()) { i -> all.getJSONArray(i).let { one -> of(0, one.getString(0), List(8) { one.getInt(it + 1) }) } } }
        } catch (e: JSONException) {
            emptyList()
        }

        private fun keep(all: List<Preset>) = ExtraConfig.put("ios_presets", JSONArray(all.map { JSONArray(listOf<Any>(it.own) + it.numbers()) }).toString())
        fun save(name: String) = keep(own().filter { it.own != name } + of(0, name, now().numbers()))
        fun forget(one: Preset) = keep(own().filter { it.own != one.own })
    }
}

/** The sets in a row; the one in use is filled. */
@SuppressLint("ViewConstructor")
class PresetRow(context: Context, private val chosen: (Preset) -> Unit, private val add: () -> Unit, private val held: (Preset) -> Unit) : HorizontalScrollView(context) {
    private val line = LinearLayout(context)

    init {
        isHorizontalScrollBarEnabled = false
        clipToPadding = false
        setPadding(dp(15f), dp(10f), dp(15f), dp(12f))
        setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite))
        addView(line)
        renew()
    }

    private fun chip(text: String, on: Boolean, press: () -> Unit) = TextView(context).apply {
        this.text = text
        gravity = Gravity.CENTER
        maxLines = 1
        maxWidth = dp(180f)
        ellipsize = TextUtils.TruncateAt.END
        typeface = AndroidUtilities.bold()
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        setPadding(dp(14f), 0, dp(14f), 0)
        val accent = Theme.getColor(Theme.key_featuredStickers_addButton)
        setTextColor(if (on) Theme.getColor(Theme.key_featuredStickers_buttonText) else Theme.getColor(Theme.key_windowBackgroundWhiteBlackText))
        background = GradientDrawable().apply { cornerRadius = dp(18f).toFloat(); setColor(if (on) accent else Theme.getColor(Theme.key_windowBackgroundGray)) }
        isSelected = on
        ScaleStateListAnimator.apply(this, .04f, 1.2f)
        setOnClickListener { press() }
        line.addView(this, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 36, 0f, 0f, 8f, 0f))
    }

    fun renew() {
        val now = Preset.now()
        line.removeAllViews()
        for (one in Preset.READY + Preset.own()) chip(one.name, one.same(now)) { chosen(one) }.also {
            if (one.title == 0) it.setOnLongClickListener { held(one); true }
        }
        chip("+", false, add).contentDescription = getString(R.string.NgramPresetSave)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && line.width > width) parent?.requestDisallowInterceptTouchEvent(true)
        return super.onInterceptTouchEvent(event)
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) = super.onMeasure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthSpec), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dp(58f), MeasureSpec.EXACTLY))
}
