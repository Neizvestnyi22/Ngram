/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.fonts

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.LocaleController
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.ActionBar.ActionBarMenuItem
import org.telegram.ui.ActionBar.BackDrawable
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.INavigationLayout
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RecyclerListView
import org.telegram.ui.Components.ScaleStateListAnimator
import java.util.concurrent.Future

/** The shop of fonts: names written in their own letters, kinds, search, favourites and fonts from files. */
class FontsActivity : BaseFragment() {

    private enum class Shelf(val title: Int, val kind: Fonts.Kind? = null) {
        ALL(R.string.NgramFontsAll),
        MINE(R.string.NgramFontsMine),
        SANS(R.string.NgramFontsSans, Fonts.Kind.SANS),
        SERIF(R.string.NgramFontsSerif, Fonts.Kind.SERIF),
        DISPLAY(R.string.NgramFontsDisplay, Fonts.Kind.DISPLAY),
        HAND(R.string.NgramFontsHand, Fonts.Kind.HAND),
        MONO(R.string.NgramFontsMono, Fonts.Kind.MONO),
    }

    private val preferences = ApplicationLoader.applicationContext.getSharedPreferences("ngram_fonts", Context.MODE_PRIVATE)
    private var shelf = Shelf.ALL
    private var query = ""
    private var byName = false
    private var cyrillicOnly = preferences.getBoolean("cyrillic", LocaleController.getInstance().currentLocale.language in CYRILLIC)
    private var fonts: List<Fonts.Font> = emptyList()

    private lateinit var list: RecyclerListView
    private lateinit var empty: TextView
    private lateinit var chips: LinearLayout
    private val adapter = Adapter()

    override fun createView(context: Context): View {
        actionBar.setBackButtonDrawable(BackDrawable(false))
        actionBar.setAllowOverlayTitle(false)
        actionBar.setTitle(getString(R.string.FtFonts))
        actionBar.setActionBarMenuOnItemClick(object : ActionBar.ActionBarMenuOnItemClick() {
            override fun onItemClick(id: Int) {
                when (id) {
                    -1 -> finishFragment()
                    FILE -> pick()
                    RANDOM -> Fonts.catalogue.filter { !cyrillicOnly || it.cyrillic }.randomOrNull()?.let { FontSheet(this@FontsActivity, it).show() }
                    NAME -> {
                        byName = !byName
                        fill()
                    }
                    RESET -> choose(null)
                }
            }
        })
        val menu = actionBar.createMenu()
        menu.addItem(SEARCH, R.drawable.outline_header_search).setIsSearchField(true).setActionBarMenuItemSearchListener(object : ActionBarMenuItem.ActionBarMenuItemSearchListener() {
            override fun onSearchCollapse() {
                query = ""
                fill()
            }

            override fun onTextChanged(field: EditText) {
                query = field.text.toString().trim()
                fill()
            }
        }).setSearchFieldHint(getString(R.string.Search))
        menu.addItem(OTHER, R.drawable.ic_ab_other).apply {
            addSubItem(FILE, R.drawable.msg_download, getString(R.string.NgramFontsFile))
            addSubItem(RANDOM, R.drawable.msg_retry, getString(R.string.NgramFontsRandom))
            addSubItem(NAME, R.drawable.msg_list, getString(R.string.NgramFontsByName))
            addSubItem(RESET, R.drawable.msg_reset, getString(R.string.NgramFontsReset))
        }

        val root = FrameLayout(context)
        root.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite))
        chips = LinearLayout(context).apply { setPadding(dp(12f), 0, dp(6f), 0) }
        root.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        }, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 48f))
        list = RecyclerListView(context)
        list.layoutManager = LinearLayoutManager(context)
        list.adapter = adapter
        list.clipToPadding = false
        list.setPadding(0, 0, 0, dp(16f) + AndroidUtilities.navigationBarHeight)
        list.setOnItemClickListener { _, position -> fonts.getOrNull(position)?.let { FontSheet(this, it).show() } }
        list.setOnItemLongClickListener { _, position ->
            fonts.getOrNull(position)?.let { favourite(it) }
            true
        }
        root.addView(list, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat(), Gravity.TOP, 0f, 48f, 0f, 0f))
        empty = TextView(context).apply {
            gravity = Gravity.CENTER
            textSize = 15f
            setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText))
            text = getString(R.string.NgramFontsNone)
        }
        root.addView(empty, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), Gravity.CENTER, 32f, 0f, 32f, 0f))
        fragmentView = root
        fillChips()
        fill()
        return root
    }

    private fun fillChips() {
        chips.removeAllViews()
        fun chip(text: String, on: Boolean, click: () -> Unit) = chips.addView(TextView(chips.context).apply {
            this.text = text
            textSize = 14f
            typeface = AndroidUtilities.bold()
            gravity = Gravity.CENTER
            setPadding(dp(14f), 0, dp(14f), 0)
            val accent = getThemedColor(Theme.key_featuredStickers_addButton)
            setTextColor(if (on) getThemedColor(Theme.key_featuredStickers_buttonText) else accent)
            background = Theme.createRoundRectDrawable(dp(16f), if (on) accent else Theme.multAlpha(accent, .1f))
            ScaleStateListAnimator.apply(this, .04f, 1.2f)
            setOnClickListener { click() }
        }, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 32, 0f, 8f, 6f, 8f))
        chip("Аа Яя", cyrillicOnly) {
            cyrillicOnly = !cyrillicOnly
            preferences.edit().putBoolean("cyrillic", cyrillicOnly).apply()
            fillChips()
            fill()
            BulletinFactory.of(this).createSimpleBulletin(R.raw.info, getString(if (cyrillicOnly) R.string.NgramFontsCyrillic else R.string.NgramFontsAnyLetters)).show()
        }
        for (one in Shelf.entries) chip(getString(one.title), one == shelf) {
            shelf = one
            fillChips()
            fill()
        }
    }

    private fun fill() {
        val favourites = Fonts.favourites
        val from = if (shelf == Shelf.MINE) (Fonts.installed() + Fonts.catalogue.filter { it.id in favourites }).distinctBy { it.id } else Fonts.catalogue
        // what is searched for by name is wanted with any letters
        val found = from.filter { font ->
            (shelf.kind == null || font.kind == shelf.kind) &&
                (query.isEmpty() || font.title.contains(query, true)) &&
                (!cyrillicOnly || font.cyrillic || shelf == Shelf.MINE || query.length > 2)
        }
        val now = Fonts.current
        fonts = (if (byName) found.sortedBy { it.title.lowercase() } else found).sortedByDescending { it.id == now }
        adapter.notifyDataSetChanged()
        list.scrollToPosition(0)
        empty.visibility = if (fonts.isEmpty()) View.VISIBLE else View.GONE
    }

    fun changed() = fill()

    fun favourite(font: Fonts.Font) {
        val now = Fonts.favourites
        val on = font.id !in now
        Fonts.favourites = if (on) now + font.id else now - font.id
        BulletinFactory.of(this).createSimpleBulletin(R.raw.star_premium_2, getString(if (on) R.string.NgramFontsLiked else R.string.NgramFontsUnliked)).show()
        val position = fonts.indexOf(font)
        if (shelf == Shelf.MINE) fill() else if (position >= 0) adapter.notifyItemChanged(position)
    }

    /** The whole app is built anew: every text on every screen changes. */
    fun choose(font: Fonts.Font?) {
        Fonts.use(font)
        Theme.createCommonMessageResources()
        parentLayout?.rebuildFragments(INavigationLayout.REBUILD_FLAG_REBUILD_LAST)
        BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, if (font == null) getString(R.string.NgramFontsUsual) else formatString(R.string.NgramFontsChosen, font.title)).show()
    }

    private fun pick() {
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK)
        } catch (_: android.content.ActivityNotFoundException) {
        }
    }

    override fun onActivityResultFragment(code: Int, result: Int, data: Intent?) {
        val address = data?.data ?: return
        if (code != PICK || result != Activity.RESULT_OK) return
        Fonts.add({ parentActivity?.contentResolver?.openInputStream(address) }) { added(this, it) }
    }

    private inner class Adapter : RecyclerListView.SelectionAdapter() {
        override fun getItemCount() = fonts.size
        override fun isEnabled(holder: RecyclerView.ViewHolder) = true
        override fun onCreateViewHolder(parent: ViewGroup, type: Int) = RecyclerListView.Holder(Row(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(76f))
        })
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = (holder.itemView as Row).show(fonts[position])
        override fun onViewRecycled(holder: RecyclerView.ViewHolder) = (holder.itemView as Row).forget()
    }

    private inner class Row(context: Context) : FrameLayout(context) {
        private val name = TextView(context).apply {
            textSize = 21f
            setSingleLine()
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText))
            includeFontPadding = false
            gravity = Gravity.CENTER_VERTICAL
        }
        private val about = TextView(context).apply {
            textSize = 13f
            setSingleLine()
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText))
        }
        private val mark = TextView(context).apply {
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(getThemedColor(Theme.key_featuredStickers_addButton))
        }
        private var font: Fonts.Font? = null
        private var wait: Future<*>? = null

        init {
            addView(name, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 38f, Gravity.TOP, 20f, 10f, 64f, 0f))
            addView(about, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 20f, Gravity.TOP, 20f, 49f, 64f, 0f))
            addView(mark, LayoutHelper.createFrame(48, 48f, Gravity.CENTER_VERTICAL or Gravity.RIGHT, 0f, 0f, 10f, 0f))
        }

        fun show(font: Fonts.Font) {
            forget()
            this.font = font
            val sample = if (font.cyrillic && LocaleController.getInstance().currentLocale.language in CYRILLIC) getString(R.string.NgramFontsSample) else SAMPLE
            name.text = sample
            name.typeface = Typeface.DEFAULT
            name.alpha = .25f
            wait = Fonts.look(font, sample) { face ->
                if (this.font === font) {
                    wait = null
                    if (face != null) name.typeface = face
                    name.animate().alpha(1f).setDuration(120).start()
                }
            }
            val kind = Shelf.entries.firstOrNull { it.kind != null && it.kind == font.kind }?.let { getString(it.title) } ?: getString(R.string.NgramFontsOwn)
            about.text = listOfNotNull(font.title, kind, getString(R.string.NgramFontsNoCyrillic).takeIf { !font.cyrillic && !font.own && LocaleController.getInstance().currentLocale.language in CYRILLIC }).joinToString(" · ")
            mark.text = when {
                font.id == Fonts.current -> "✓"
                font.id in Fonts.favourites -> "♥"
                font.installed -> "↓"
                else -> ""
            }
            contentDescription = about.text
        }

        fun forget() {
            wait?.cancel(true)
            wait = null
            font = null
            name.animate().cancel()
        }
    }

    companion object {
        private const val SEARCH = 1
        private const val OTHER = 2
        private const val FILE = 3
        private const val RANDOM = 4
        private const val NAME = 5
        private const val RESET = 6
        private const val PICK = 731
        internal const val SAMPLE = "Hello, how are you?"
        internal val CYRILLIC = setOf("ru", "uk", "be", "bg", "sr", "mk", "kk", "ky", "mn", "tg")

        /** A font from a file, chosen here or tapped in a chat. */
        @JvmStatic
        fun added(fragment: BaseFragment, font: Fonts.Font?) {
            if (font == null) {
                BulletinFactory.of(fragment).createErrorBulletin(getString(R.string.NgramFontsBroken)).show()
                return
            }
            (fragment as? FontsActivity)?.changed()
            FontSheet(fragment, font).show()
        }

        @JvmStatic
        fun isFont(name: String) = name.endsWith(".ttf") || name.endsWith(".otf")
    }
}
