/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ImageReceiver
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.SharedConfig
import org.telegram.messenger.UserConfig
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.AvatarDrawable

/** Whole looks round one theme: the colours, what moves behind the name, the frame and the name fit each other. */
class LookSet private constructor(val art: Art, back: String, second: String?, scene: Scene, tint: String?, name: String) {
    val values: Map<Perk, String> = buildMap {
        put(Perk.FRAME, art.written)
        put(Perk.BACKDROP, back)
        if (second != null) put(Perk.SECOND, second)
        put(Perk.SCENE, scene.name)
        if (tint != null) put(Perk.TINT, tint)
        put(Perk.NAME, name)
    }

    /** What a look must not keep from before, or the parts would argue. */
    fun over(old: Look): Look = Look(old.values.filterKeys { it !in CHANGED } + values.mapValues { Look.Value(it.value) }, old.medals, old.photo)

    companion object {
        val CHANGED = setOf(Perk.FRAME, Perk.BACKDROP, Perk.SECOND, Perk.POUR, Perk.SCENE, Perk.TINT, Perk.NAME, Perk.PATTERN, Perk.PHOTO, Perk.DECOR, Perk.TURNING)

        val ALL = listOf(
            LookSet(Art.SAKURA, "SAKURA", null, Scene.BLOSSOMS, null, "PINK"),
            LookSet(Art.NIGHT, "MIDNIGHT", "INDIGO", Scene.STARS, null, "LEMON"),
            LookSet(Art.SEA, "SKY", "TEAL", Scene.BUBBLES, null, "SKY"),
            LookSet(Art.SPACE, "COSMOS", null, Scene.GALAXY, null, "LILAC"),
            LookSet(Art.ROYAL, "WINE", null, Scene.LIGHTS, "GOLD", "GOLD"),
            LookSet(Art.LAUREL, "GRAPHITE", null, Scene.FIREFLIES, null, "GOLD"),
            LookSet(Art.WINTER, "ICE", "SAPPHIRE", Scene.SNOW, null, "ICE"),
            LookSet(Art.AUTUMN, "AUTUMN", null, Scene.LEAVES, null, "AUTUMN"),
            LookSet(Art.ROSES, "BERRY", null, Scene.HEARTS, null, "PINK"),
            LookSet(Art.MEADOW, "FOREST", null, Scene.BUTTERFLIES, null, "SPRING"),
            LookSet(Art.LAVENDER, "LAVENDER", "PURPLE", Scene.FEATHERS, null, "LAVENDER"),
            LookSet(Art.TROPIC, "TURQUOISE", "JADE", Scene.LIGHTS, "TROPIC", "TROPIC"),
            LookSet(Art.CRYSTALS, "MIDNIGHT", "PURPLE", Scene.AURORA, null, "AURORA"),
            LookSet(Art.WINGS, "AZURE", "OCEAN", Scene.FEATHERS, null, "PLATINUM"),
            LookSet(Art.FLAME, "BRICK", "COAL", Scene.FIREFLIES, "FIRE", "FIRE"),
            LookSet(Art.BUTTERFLIES, "PEACOCK", null, Scene.BUTTERFLIES, null, "AZURE"),
            LookSet(Art.HONEY, "AMBER", "CARAMEL", Scene.LIGHTS, "LEMON", "GOLD"),
            LookSet(Art.RAINBOW, "SKY", "OCEAN", Scene.CLOUDS, null, "RAINBOW"),
            LookSet(Art.CAT, "PEACH", "CORAL", Scene.HEARTS, "CREAM", "PEACH"),
            LookSet(Art.MUSIC, "INDIGO", "GRAPE", Scene.NOTES, null, "PURPLE"),
            LookSet(Art.TECH, "STORM", null, Scene.NET, "NEON", "NEON"),
            LookSet(Art.PIXEL, "GRAPE", "MIDNIGHT", Scene.PIXELS, "LIME", "LIME"),
            LookSet(Art.GARLAND, "EMERALD", "JADE", Scene.SNOW, null, "RUBY"),
            LookSet(Art.CANDY, "CANDY", null, Scene.CONFETTI, null, "CANDY"),
        )
    }
}

/** The ready looks beside each other, each as a small profile with one's own picture. */
@SuppressLint("ViewConstructor")
class LookSets(context: Context, private val provider: Theme.ResourcesProvider?, private val chosen: (LookSet) -> Unit) : RecyclerView(context) {
    private var dialog = 0L
    private var now: String? = null

    init {
        layoutManager = LinearLayoutManager(context, HORIZONTAL, false)
        clipToPadding = false
        overScrollMode = OVER_SCROLL_NEVER
        setPadding(dp(12f), dp(6f), dp(12f), dp(8f))
        adapter = object : Adapter<ViewHolder>() {
            override fun getItemCount() = LookSet.ALL.size
            override fun onCreateViewHolder(parent: ViewGroup, type: Int) = object : ViewHolder(Card(context).apply { layoutParams = LayoutParams(dp(112f), dp(148f)) }) {}
            override fun onBindViewHolder(holder: ViewHolder, position: Int) = (holder.itemView as Card).show(LookSet.ALL[position])
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    fun set(dialog: Long, look: Look) {
        if (this.dialog == dialog && now == look[Perk.FRAME]) return
        this.dialog = dialog
        now = look[Perk.FRAME]
        adapter?.notifyDataSetChanged()
    }

    // a row to the side inside a list that goes down
    override fun onInterceptTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.action == android.view.MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(canScrollHorizontally(1) || canScrollHorizontally(-1))
        return super.onInterceptTouchEvent(event)
    }

    override fun onMeasure(width: Int, height: Int) = super.onMeasure(width, MeasureSpec.makeMeasureSpec(dp(162f), MeasureSpec.EXACTLY))

    private inner class Card(context: Context) : View(context) {
        private val face = ImageReceiver(this)
        private val ground = Paint(Paint.ANTI_ALIAS_FLAG)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2f).toFloat() }
        private val words = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = dp(13f).toFloat(); typeface = AndroidUtilities.bold() }
        private val rect = RectF()
        private val clip = Path()
        private var set: LookSet? = null
        private var scene: Scene? = null
        private var tint: Palette? = null
        private var frame: Frame? = null
        private var title = ""

        init {
            isClickable = true
            setOnClickListener { set?.let(chosen) }
            org.telegram.ui.Components.ScaleStateListAnimator.apply(this, .04f, 1.2f)
        }

        fun show(set: LookSet) {
            this.set = set
            val one = MessagesController.getInstance(UserConfig.selectedAccount).getUserOrChat(dialog)
            face.setForUserOrChat(one, AvatarDrawable().apply { setInfo(UserConfig.selectedAccount, one) })
            scene = Scene.of(set.values[Perk.SCENE])
            tint = Palette.of(set.values[Perk.TINT])
            frame = Frame.of(set.values[Perk.FRAME])
            title = getString(set.art.title)
            contentDescription = title
            isSelected = now == set.art.written
            ground.shader = null
            invalidate()
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            face.onAttachedToWindow()
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            face.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            Drawn.watch(this)
            val set = set ?: return
            val edge = dp(4f).toFloat()
            rect.set(edge, edge, width - edge, height - edge)
            if (ground.shader == null) {
                val colors = (Palette.of(set.values[Perk.BACKDROP])?.deep ?: return) + (Palette.of(set.values[Perk.SECOND])?.deep ?: IntArray(0))
                ground.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), colors, null, Shader.TileMode.CLAMP)
            }
            val round = dp(16f).toFloat()
            clip.rewind()
            clip.addRoundRect(rect, round, round, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clip)
            canvas.drawRect(rect, ground)
            scene?.draw(canvas, width.toFloat(), height.toFloat(), 1f, dp(1f) * .8f, tint)
            canvas.restore()

            val size = dp(62f).toFloat()
            val x = (width - size) / 2
            val y = dp(27f).toFloat()
            val room = size * (frame?.room ?: 1f)
            face.setRoundRadius((room / 2).toInt())
            face.setImageCoords(x + (size - room) / 2, y + (size - room) / 2, room, room)
            face.draw(canvas)
            frame?.draw(canvas, x, y, size, size / 2)
            words.color = 0xFFFFFFFF.toInt()
            canvas.drawText(TextUtils.ellipsize(title, words, width - dp(22f).toFloat(), TextUtils.TruncateAt.END).toString(), width / 2f, height - dp(21f).toFloat(), words)
            if (isSelected) {
                line.color = Theme.getColor(Theme.key_featuredStickers_addButton, provider)
                rect.inset(-dp(1.5f).toFloat(), -dp(1.5f).toFloat())
                canvas.drawRoundRect(rect, round + dp(1.5f), round + dp(1.5f), line)
            }
            // on a slow phone only the chosen one moves
            if (Scene.moves && (isSelected || SharedConfig.getDevicePerformanceClass() != SharedConfig.PERFORMANCE_CLASS_LOW)) postInvalidateDelayed(33)
        }
    }
}
