/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.os.Bundle
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import androidx.core.content.ContextCompat
import com.exteragram.messenger.hideNavigationBarLabels
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ChatActivity
import org.telegram.ui.ContactsActivity
import org.telegram.ui.DialogsActivity

/** Buttons that can be put on the bar below besides Telegram's tabs. A tab is a page there, a button opens a page over it. */
enum class BarButton(val title: Int, val icon: Int, private val feature: Feature? = null, private val page: (BaseFragment) -> BaseFragment?) {
    CLIPS(R.string.FtClips, R.drawable.msg_videocall, Feature.CLIPS, { org.ngram.clips.ClipsActivity() }),
    SAVED(R.string.SavedMessages, R.drawable.msg_saved, null, { ChatActivity.of(it.userConfig.getClientUserId()) }),
    ARCHIVE(R.string.ArchivedChats, R.drawable.msg_archive, null, { DialogsActivity(Bundle().apply { putInt("folderId", 1) }) }),
    FIND(R.string.Search, R.drawable.msg_search, Feature.FIND, { FindActivity(0) }),
    MUSIC(R.string.FtMusic, R.drawable.files_music, Feature.MUSIC, { MusicActivity() }),
    TOGETHER(R.string.NgramBarTogether, R.drawable.msg_groups, Feature.TOGETHER, { org.ngram.watch.Room.visit(it); null }),
    LATER(R.string.NgramBarLater, R.drawable.msg_calendar2, null, { LaterActivity() }),
    WRITE(R.string.NgramBarWrite, R.drawable.msg_edit, null, { ContactsActivity(Bundle().apply { putBoolean("destroyAfterSelect", true) }) }),
    LOOK(R.string.NgramBarLook, R.drawable.msg_customize, Feature.LOOKS, { org.ngram.look.LookActivity() }),
    MEMORY(R.string.NgramBarMemory, R.drawable.msg2_data, null, { org.telegram.ui.CacheControlActivity() }),
    PROXY(R.string.NgramBarProxy, R.drawable.msg2_permissions, null, { org.telegram.ui.ProxyListActivity() }),
    NIGHT(R.string.NgramBarNight, R.drawable.msg_theme, null, { null }),
    NGRAM(R.string.NgramBarFunctions, R.drawable.msg_settings, null, { org.ngram.features.FeaturesActivity() }),
    // new ones go to the end: what the user has chosen is kept by number
    COMMON_WALL(R.string.NgramBarCommon, R.drawable.msg_message, Feature.COMMON_WALL, { org.ngram.look.WallActivity(org.ngram.look.Wall.COMMON) });

    /** Far from the numbers of Telegram's tabs, which grow with its updates. */
    val id get() = FIRST + ordinal

    val there get() = feature == null || Features.on(feature)

    fun press(screen: BaseFragment) {
        if (this == NIGHT) turn() else page(screen)?.let(screen::presentFragment)
    }

    companion object {
        const val FIRST = 50

        @JvmStatic
        fun of(id: Int): BarButton? = entries.getOrNull(id - FIRST)

        /** Day to night and back; the switch by the clock is turned off, or it would turn the theme back at once. */
        private fun turn() {
            val saved = ApplicationLoader.applicationContext.getSharedPreferences("themeconfig", Context.MODE_PRIVATE)
            val toDark = !Theme.getActiveTheme().isDark
            val name = if (toDark) saved.getString("lastDarkTheme", "Dark Blue") else saved.getString("lastDayTheme", "Blue")
            val theme = Theme.getTheme(name)?.takeIf { it.isDark == toDark } ?: Theme.getTheme(if (toDark) "Dark Blue" else "Blue") ?: return
            if (Theme.selectedAutoNightType != Theme.AUTO_NIGHT_TYPE_NONE) {
                Theme.selectedAutoNightType = Theme.AUTO_NIGHT_TYPE_NONE
                Theme.saveAutoNightThemeConfig()
                Theme.cancelAutoNightThemeCallbacks()
            }
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.needSetDayNightTheme, theme, false, null, -1)
        }
    }
}

/** How the bar will look with what is chosen. */
class BarPreview(context: Context, private val provider: Theme.ResourcesProvider?) : View(context) {
    private val ground = Paint(Paint.ANTI_ALIAS_FLAG)
    private val words = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private var tabs: List<Arrange.Tab> = emptyList()

    fun set(tabs: List<Arrange.Tab>) {
        this.tabs = tabs
        invalidate()
    }

    override fun onMeasure(width: Int, height: Int) = setMeasuredDimension(MeasureSpec.getSize(width), dp(84f))

    override fun onDraw(canvas: Canvas) {
        if (tabs.isEmpty()) return
        val left = dp(14f).toFloat()
        val right = width - left
        ground.color = Theme.getColor(Theme.key_windowBackgroundGray, provider)
        canvas.drawRoundRect(left, dp(14f).toFloat(), right, dp(70f).toFloat(), dp(28f).toFloat(), dp(28f).toFloat(), ground)
        val step = (right - left - dp(12f)) / tabs.size
        val bare = hideNavigationBarLabels
        words.textSize = dp(if (tabs.size > 5) 9f else 10.5f).toFloat()
        tabs.forEachIndexed { i, tab ->
            val place = if (layoutDirection == LAYOUT_DIRECTION_RTL) tabs.size - 1 - i else i
            val x = left + dp(6f) + step * (place + .5f)
            val color = Theme.getColor(if (tab.id == 0) Theme.key_glass_tabSelected else Theme.key_glass_tabUnselected, provider)
            val half = dp(12f)
            val y = dp(if (bare) 42f else 34f)
            ContextCompat.getDrawable(context, tab.icon)?.mutate()?.run {
                colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
                setBounds(x.toInt() - half, y - half, x.toInt() + half, y + half)
                draw(canvas)
            }
            if (bare) return@forEachIndexed
            words.color = color
            canvas.drawText(TextUtils.ellipsize(getString(tab.title), words, step - dp(4f), TextUtils.TruncateAt.END).toString(), x, dp(60f).toFloat(), words)
        }
    }
}
