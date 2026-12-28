/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.fonts

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.util.LruCache
import org.lsposed.hiddenapibypass.HiddenApiBypass
import org.ngram.core.NgramCore
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.ui.Components.Paint.PaintTypeface
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * Fonts of the app. The shop is the public library of Google Fonts, all under free licences; its list lies in the app
 * (Tools/ngram/fonts.py). A name is shown with a tiny file that holds only its letters, the whole font comes when it is chosen.
 */
object Fonts {

    enum class Kind(val mark: Char) { SANS('s'), SERIF('r'), DISPLAY('d'), HAND('h'), MONO('m') }

    /** [medium] and [bold] are null when the font has one weight; the first is of use only without the second. */
    class Font(
        @JvmField val name: String,
        @JvmField val kind: Kind?,
        private val scripts: String,
        internal val base: Int,
        internal val medium: Int?,
        internal val bold: Int?,
        internal val italic: Boolean,
        @JvmField val own: Boolean = false,
    ) {
        @JvmField val id: String = if (own) name else name.replace(' ', '_')
        @JvmField var title: String = name
        val cyrillic get() = 'c' in scripts
        internal val weights get() = listOfNotNull(base, bold ?: medium)
        internal val folder get() = File(root, id)
        val installed get() = File(folder, DONE).exists()
    }

    private const val DONE = "done"
    private const val SHEETS = "https://fonts.googleapis.com/css2"
    private const val FILES = "https://fonts.gstatic.com/"
    private const val LARGEST = 40 shl 20

    private val context get() = ApplicationLoader.applicationContext
    private val root by lazy { File(context.filesDir, "ngram_fonts") }
    private val cache by lazy { File(context.cacheDir, "ngram_fonts") }
    private val preferences by lazy { context.getSharedPreferences("ngram_fonts", Context.MODE_PRIVATE) }
    private val workers = Executors.newFixedThreadPool(4)

    val catalogue: List<Font> by lazy {
        context.assets.open("ngram/fonts.txt").bufferedReader().useLines { lines ->
            lines.filter { it.isNotEmpty() }.map { line ->
                val (name, kinds, base, medium, bold) = line.split('|')
                Font(name, Kind.entries.first { it.mark == kinds[0] }, kinds.substring(1), base.toInt(), medium.toIntOrNull(), bold.toIntOrNull(), line.endsWith("|i"))
            }.toList()
        }
    }

    /** Fonts from the user's own files. */
    fun own(): List<Font> = root.listFiles { f -> f.name.startsWith("own_") && File(f, DONE).exists() }.orEmpty().sortedBy { it.lastModified() }.map { folder ->
        val about = File(folder, DONE).readText().split('|')
        Font(folder.name, null, if (about.getOrNull(1) == "true") "c" else "", 400, null, null, false, own = true).apply { title = about[0] }
    }

    fun installed(): List<Font> = own() + catalogue.filter { it.installed }

    fun find(id: String): Font? = if (id.startsWith("own_")) own().firstOrNull { it.id == id } else catalogue.firstOrNull { it.id == id }

    var favourites: Set<String>
        get() = preferences.getStringSet("favourites", emptySet()).orEmpty()
        set(value) = preferences.edit().putStringSet("favourites", value).apply()

    /** Null: the usual font of Telegram. */
    var current: String?
        get() = preferences.getString("current", null)
        private set(value) = preferences.edit().putString("current", value).apply()

    // region the look of names

    private val looks = object : LruCache<String, Typeface>(120) {}

    /** The font with the letters of [text] only; [done] comes on the main thread, with null when there is no network. */
    fun look(font: Font, text: String, done: (Typeface?) -> Unit): Future<*>? {
        val key = font.id + "|" + text.hashCode()
        looks.get(key)?.let {
            done(it)
            return null
        }
        return workers.submit {
            var face: Typeface? = null
            try {
                face = when {
                    font.installed -> Typeface.createFromFile(File(font.folder, "400"))
                    else -> {
                        val file = File(cache, "${font.id}_${text.hashCode()}")
                        if (!file.exists()) {
                            val letters = text.toSet().sorted().joinToString("")
                            download(files(font.name + ":wght@" + font.base, letters).first().url, file)
                        }
                        checked(file)
                    }
                }
                face?.let { looks.put(key, it) }
            } catch (e: Exception) {
                if (e !is InterruptedException && e !is java.io.InterruptedIOException) FileLog.d("font ${font.name}: $e")
            }
            AndroidUtilities.runOnUIThread { done(face) }
        }
    }

    // endregion
    // region files

    private class Face(val weight: Int, val italic: Boolean, val url: String)

    private val block = Regex("font-style:\\s*(\\w+);\\s*font-weight:\\s*(\\d+);[^}]*?url\\(([^)]+)\\)")

    private fun files(family: String, letters: String?): List<Face> {
        val address = SHEETS + "?family=" + Uri.encode(family, ":@,;") + if (letters == null) "" else "&text=" + Uri.encode(letters)
        val sheet = open(address).use { it.reader().readText() }
        return block.findAll(sheet).map { Face(it.groupValues[2].toInt(), it.groupValues[1] == "italic", it.groupValues[3]) }.toList().ifEmpty { throw IOException("no files") }
    }

    /** The name of the app, not of a browser: for this the library gives whole TrueType files. */
    private fun open(address: String): java.io.InputStream {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.setRequestProperty("User-Agent", "Ngram")
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        if (connection.responseCode != 200) throw IOException("answer ${connection.responseCode}")
        return connection.inputStream
    }

    private fun download(address: String, to: File, more: (Int) -> Unit = {}) {
        if (!address.startsWith(FILES)) throw IOException("strange address")
        to.parentFile?.mkdirs()
        val part = File(to.path + ".part" + Thread.currentThread().id)
        try {
            open(address).use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(16 shl 10)
                    var all = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        all += count
                        if (all > LARGEST) throw IOException("too large")
                        output.write(buffer, 0, count)
                        more(count)
                    }
                }
            }
            if (!part.renameTo(to)) throw IOException("cannot be saved")
        } finally {
            part.delete()
        }
    }

    /** The system is given only what is a whole font. */
    private fun checked(file: File): Typeface? {
        if (NgramCore.available && NgramCore.font(file.path) == null) {
            file.delete()
            return null
        }
        return Typeface.createFromFile(file)
    }

    /** Downloads every weight; [step] tells the part that is ready, [done] the success, both on the main thread. */
    fun install(font: Font, step: (Float) -> Unit, done: (Boolean) -> Unit): Future<*> = workers.submit {
        var well = false
        try {
            val weights = font.weights.distinct().sorted()
            val family = font.name + if (font.italic) ":ital,wght@" + (weights.map { "0,$it" } + "1,${font.base}").joinToString(";") else ":wght@" + weights.joinToString(";")
            val faces = files(family, null)
            faces.forEachIndexed { i, face ->
                val name = if (face.italic) "italic" else when (face.weight) {
                    font.base -> "400"
                    font.bold -> "700"
                    else -> "500"
                }
                val file = File(font.folder, name)
                download(face.url, file)
                if (checked(file) == null) throw IOException("broken file")
                AndroidUtilities.runOnUIThread { step((i + 1f) / faces.size) }
            }
            File(font.folder, DONE).writeText(font.name)
            PaintTypeface.reload()
            well = true
        } catch (e: Exception) {
            FileLog.d("font ${font.name}: $e")
            font.folder.deleteRecursively()
        }
        AndroidUtilities.runOnUIThread { done(well) }
    }

    /** A .ttf or .otf of the user. Null: it is no font. */
    fun add(input: () -> java.io.InputStream?, done: (Font?) -> Unit) {
        workers.submit {
            var font: Font? = null
            val file = File(cache, "own" + System.nanoTime())
            try {
                cache.mkdirs()
                input()?.use { from -> file.outputStream().use { from.copyTo(it) } }
                val about = NgramCore.font(file.path)
                if (about != null && file.length() <= LARGEST) {
                    val id = "own_" + Integer.toHexString(file.readBytes().contentHashCode())
                    val folder = File(root, id)
                    folder.mkdirs()
                    file.copyTo(File(folder, "400"), true)
                    Typeface.createFromFile(File(folder, "400"))
                    File(folder, DONE).writeText(about.family.ifEmpty { "Font" } + "|" + about.cyrillic)
                    font = find(id)
                    PaintTypeface.reload()
                }
            } catch (e: Exception) {
                FileLog.d("own font: $e")
            }
            file.delete()
            AndroidUtilities.runOnUIThread { done(font) }
        }
    }

    /** For the text on photos and stories. */
    fun forEditor(): List<Font> = if (Features.on(Feature.FONTS)) installed() else emptyList()

    fun face(font: Font): Typeface = try {
        Typeface.createFromFile(File(font.folder, "400"))
    } catch (_: RuntimeException) {
        Typeface.DEFAULT
    }

    fun remove(font: Font) {
        if (current == font.id) use(null)
        font.folder.deleteRecursively()
        PaintTypeface.reload()
    }

    // endregion
    // region the font of the app

    private class Faces(val regular: Typeface, val medium: Typeface, val bold: Typeface, val italic: Typeface, val boldItalic: Typeface)

    @Volatile private var set: Faces? = null
    private var loaded = false

    private fun load(id: String?): Faces? {
        val folder = File(root, id ?: return null)
        fun face(name: String) = File(folder, name).takeIf { it.exists() }?.let { Typeface.createFromFile(it) }
        val regular = face("400") ?: return null
        val bold = face("700")
        // a font of one weight gets the bold that the system draws itself
        val medium = bold ?: face("500") ?: Typeface.create(regular, Typeface.BOLD)
        val italic = face("italic") ?: Typeface.create(regular, Typeface.ITALIC)
        return Faces(regular, medium, bold ?: medium, italic, Typeface.create(medium, Typeface.BOLD_ITALIC))
    }

    private fun set(): Faces? {
        if (!loaded) synchronized(this) {
            if (!loaded) {
                set = if (Features.on(Feature.FONTS)) try {
                    load(current)
                } catch (e: Exception) {
                    FileLog.e(e)
                    null
                } else null
                loaded = true
            }
        }
        return set
    }

    /** What the app uses instead of the fonts that it carries; null: the usual one. */
    @JvmStatic
    fun replace(asset: String): Typeface? {
        val set = set() ?: return null
        return when (asset) {
            AndroidUtilities.TYPEFACE_ROBOTO_REGULAR -> set.regular
            AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM -> set.medium
            AndroidUtilities.TYPEFACE_ROBOTO_EXTRA_BOLD -> set.bold
            AndroidUtilities.TYPEFACE_ROBOTO_ITALIC -> set.italic
            AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM_ITALIC -> set.boldItalic
            else -> null
        }
    }

    /** The font is on the phone already. */
    fun use(font: Font?) {
        current = font?.id
        refresh()
    }

    /** After a choice, and when the feature is switched. */
    @JvmStatic
    fun refresh() {
        loaded = false
        AndroidUtilities.clearTypefaceCache()
        start()
    }

    private var before: Array<Any?>? = null

    /**
     * Ordinary text has no font of its own and is drawn with that of the system, so the app replaces it for itself. Should a
     * new Android forbid it, only headings and bold text change.
     */
    @SuppressLint("PrivateApi", "BlockedPrivateApi", "SoonBlockedPrivateApi")
    @JvmStatic
    fun start() {
        val set = set()
        if (set == null && before == null) return
        try {
            if (Build.VERSION.SDK_INT >= 28) HiddenApiBypass.addHiddenApiExemptions("Landroid/graphics/Typeface;")
            val change = Typeface::class.java.getDeclaredMethod("setDefault", Typeface::class.java).apply { isAccessible = true }
            val styles = Typeface::class.java.getDeclaredField("sDefaults").apply { isAccessible = true }.get(null) as Array<Any?>
            @Suppress("UNCHECKED_CAST")
            val named = Typeface::class.java.getDeclaredField("sSystemFontMap").apply { isAccessible = true }.get(null) as MutableMap<String, Typeface?>
            val old = before ?: arrayOf(*styles, *NAMES.map { named[it] }.toTypedArray()).also { before = it }
            val now: List<Any?> = if (set == null) old.toList() else listOf(set.regular, set.medium, set.italic, set.boldItalic, set.regular, set.medium, set.medium, set.regular)
            for (i in styles.indices) styles[i] = now[i]
            change.invoke(null, now[0])
            NAMES.forEachIndexed { i, name -> (now[styles.size + i] as? Typeface)?.let { named[name] = it } }
        } catch (e: Throwable) {
            FileLog.e(e)
        }
    }

    private val NAMES = listOf("sans-serif", "sans-serif-medium", "sans-serif-bold", "roboto")

    // endregion
}
