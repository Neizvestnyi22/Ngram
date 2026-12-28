/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.content.Context
import android.text.SpannableStringBuilder
import android.text.Spanned
import androidx.core.content.edit
import com.exteragram.messenger.badges.BadgesController
import org.ngram.admin.Board
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessagesController
import org.telegram.messenger.UserConfig
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * How people look for those who use Ngram: what the author has given them, and what they have chosen themselves and
 * shown in the open group ([Club]). Lists of chats ask for it on every line, so all of it lies ready in one table.
 */
object Looks {
    private val store by lazy { ApplicationLoader.applicationContext.getSharedPreferences("ngram_look", Context.MODE_PRIVATE) }
    private val others = ConcurrentHashMap<Long, Look>()
    private val shown = ConcurrentHashMap<Long, Look>()

    @JvmStatic
    fun of(dialog: Long): Look? = if (Features.on(Feature.LOOKS)) shown[dialog] else null

    @JvmStatic
    fun value(dialog: Long, perk: Perk): String? = of(dialog)?.get(perk)

    /**
     * Whether this person may choose it. Nobody may until the author of Ngram allows it. Every phone asks its own copy of the
     * board about whomever it shows, so a changed app gains nothing: what it writes is not shown by the others.
     */
    fun may(dialog: Long, perk: Perk): Boolean =
        dialog != 0L && may(perk, Board.isFree(perk), Board.isAdmin(dialog), Board.person(dialog)?.look, now())

    internal fun may(perk: Perk, free: Boolean, admin: Boolean, given: Look?, now: Long): Boolean {
        fun has(one: Perk) = given?.values?.get(one)?.let { it.until == 0L || it.until > now } == true
        return !perk.given && (free || admin || has(Perk.MAKER) || has(if (perk.inner) Perk.GUESTS else perk))
    }

    /** For a channel, a group or a bot the right of the one who dresses it up is enough. */
    internal fun may(dialog: Long, by: Long, perk: Perk) = may(dialog, perk) || by != dialog && may(by, perk)

    private fun now() = System.currentTimeMillis() / 1000

    private fun merge(dialog: Long, own: Look?): Look? {
        val given = Board.person(dialog)?.look?.alive(now())
        if (given == null && own == null) return null
        // a gift without a value is the right to choose
        val values = HashMap(given?.values.orEmpty().filterValues { it.text != CHOOSE })
        own?.values?.forEach { (perk, value) -> if (may(dialog, own.by, perk)) values[perk] = value }
        return Look(values, given?.medals.orEmpty(), own?.photo?.takeIf { may(dialog, own.by, Perk.PHOTO) }).takeIf { !it.empty }
    }

    private fun put(dialog: Long, look: Look?) {
        // what the user does not want to see of others; one's own stays
        val left = if (look == null || dialog in me() || dialog in places()) look else See.left(dialog, look)
        if (left == null) shown.remove(dialog) else shown[dialog] = left
    }

    /** After the board has changed. */
    internal fun renew() {
        val mine = me() + places()
        for (dialog in shown.keys + others.keys + Board.everybody() + mine) put(dialog, merge(dialog, if (dialog in mine) own(dialog) else others[dialog]))
        BadgesController.notifyBadgesChanged()
    }

    /** Everybody whose look is known on this phone. */
    internal fun everybody(): Set<Long> = shown.keys.toSet()

    /** What was read in the group. */
    internal fun found(dialog: Long, look: Look?) {
        val old = others[dialog]
        if (look == null) others.remove(dialog) else others[dialog] = look
        if (dialog in me() || dialog in places()) return adopt(dialog, look)
        if (old == null && look == null) return
        put(dialog, merge(dialog, look))
    }

    /** What was read long ago stands until the group is read again: the list of chats is right from the first moment. */
    internal fun keep(file: File) {
        val all = org.json.JSONObject()
        for ((dialog, look) in others.entries.take(MOST_KEPT)) all.put(dialog.toString(), look.write().put(BY, look.by))
        val new = File(file.path + ".new")
        new.writeText(all.toString())
        if (!new.renameTo(file)) new.delete()
    }

    internal fun remember(file: File) {
        if (!file.exists()) return
        val all = org.json.JSONObject(file.readText())
        for (key in all.keys()) {
            val dialog = key.toLongOrNull() ?: continue
            val one = all.optJSONObject(key) ?: continue
            if (!others.containsKey(dialog)) others[dialog] = Look.parse(one).with(null, one.optLong(BY))
        }
    }

    /** Those who have taken their look back. */
    internal fun forget(still: Set<Long>) = others.keys.filter { it !in still }.forEach { found(it, null) }

    private const val MOST_KEPT = 4000
    private const val BY = "_by"

    // one's own

    private fun me() = (0 until UserConfig.MAX_ACCOUNT_COUNT).map { UserConfig.getInstance(it).clientUserId }.filter { it != 0L }.toSet()

    /** Channels, groups and bots that were changed on this phone. */
    internal fun places(): Set<Long> = store.getStringSet("places", null).orEmpty().mapNotNullTo(HashSet()) { it.toLongOrNull() }

    /** One's own look as it stands in the group: another phone of the same person, or another admin, may have changed it. */
    private val seen = ConcurrentHashMap<Long, Look>()

    private fun adopt(dialog: Long, look: Look?) {
        if (look != null) seen[dialog] = look
        if (look != null && !changed(dialog)) {
            synchronized(made) { made[dialog] = Look(look.values) }
            store.edit { putString("mine_$dialog", look.write().toString()); putBoolean("public_$dialog", true) }
        }
        put(dialog, merge(dialog, own(dialog)))
    }

    private fun own(dialog: Long) = mine(dialog).let { mine ->
        mine.with(seen[dialog]?.photo?.takeIf { mine[Perk.PHOTO] != null && !photo(dialog).exists() }, if (dialog in me()) dialog else seen[dialog]?.by ?: maker(dialog))
    }

    internal fun maker(dialog: Long) = store.getLong("by_$dialog", 0)

    /** The look of a channel, a group or a bot is opened to be changed by [user]. */
    fun begin(dialog: Long, user: Long) {
        if (dialog == user || dialog in places()) return
        val now = others[dialog]
        if (now != null) seen[dialog] = now
        synchronized(made) { made[dialog] = Look(now?.values.orEmpty()) }
        store.edit {
            putStringSet("places", places().mapTo(HashSet()) { it.toString() } + dialog.toString())
            putString("mine_$dialog", mine(dialog).write().toString())
            putBoolean("public_$dialog", now != null)
            putLong("by_$dialog", user)
        }
    }

    private val made = HashMap<Long, Look>()

    /** What was chosen on this phone; it is seen here before it is shown to the others. */
    fun mine(user: Long): Look = synchronized(made) {
        made.getOrPut(user) { store.getString("mine_$user", null)?.let(Look::parse) ?: Look(emptyMap()) }
    }

    fun choose(user: Long, perk: Perk, value: String?) {
        val values = HashMap(mine(user).values)
        if (value.isNullOrEmpty()) values.remove(perk) else values[perk] = Look.Value(value)
        save(user, Look(values))
    }

    internal fun save(user: Long, look: Look) {
        synchronized(made) { made[user] = look }
        store.edit { putString("mine_$user", look.write().toString()); putBoolean("changed_$user", true) }
        renew()
        if (public(user)) Club.soon(user)
    }

    /** There is something that the others do not see yet. */
    fun changed(user: Long) = store.getBoolean("changed_$user", false)

    internal fun published(user: Long) = store.edit { putBoolean("changed_$user", false); putBoolean("public_$user", !mine(user).empty) }

    fun public(user: Long) = store.getBoolean("public_$user", false)

    /** The picture of a frame was sent: from now on it is known by the number of its message. */
    internal fun framed(dialog: Long, name: String, id: Int): Look {
        val now = mine(dialog)
        // another frame was chosen while this one was on its way
        if (now[Perk.FRAME] != "P.$name") return now
        val look = Look(now.values + (Perk.FRAME to Look.Value("P.$id")))
        synchronized(made) { made[dialog] = look }
        store.edit { putString("mine_$dialog", look.write().toString()) }
        return look
    }

    fun photo(user: Long) = File(ApplicationLoader.applicationContext.filesDir, "ngram_look_$user.jpg")

    // for the lists and the headers

    /** The name in its colours and with its sign. The same object comes back when there is nothing to change. */
    @JvmStatic
    @JvmOverloads
    fun name(name: CharSequence?, dialog: Long, live: Boolean = false): CharSequence? {
        if (name.isNullOrEmpty()) return name
        val look = of(dialog) ?: return name
        val palette = Palette.of(look[Perk.NAME])
        val sign = look[Perk.SIGN]
        val font = NameFont.of(look[Perk.FONT])
        val runs = live && look[Perk.SHINE] != null
        val jumps = live && look[Perk.JUMP] != null && Hopping.fits(name)
        if (palette == null && sign == null && font == null && !runs && !jumps) return name
        val text = SpannableStringBuilder(name)
        if (jumps) {
            var from = 0
            while (from < text.length) {
                val to = from + Character.charCount(Character.codePointAt(text, from))
                text.setSpan(Hopping.of(from), from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                from = to
            }
        }
        if (runs) text.setSpan(Running.of(palette), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        else if (palette != null) text.setSpan(palette.span, 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (font != null) text.setSpan(font, 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (sign != null && !text.endsWith(" $sign")) text.append(' ').append(sign)
        return text
    }

    @JvmStatic
    fun frame(dialog: Long): Frame? = Frame.of(value(dialog, Perk.FRAME))

    @JvmStatic
    fun decor(dialog: Long): Decor? = Decor.of(value(dialog, Perk.DECOR))

    /** The colours of a profile: chosen ones go before those of Telegram. */
    @JvmStatic
    fun colors(dialog: Long, usual: MessagesController.PeerColor?): MessagesController.PeerColor? {
        val look = of(dialog) ?: return usual
        return (Palette.of(look[Perk.BACKDROP]) ?: Palette.of(look[Perk.SECOND]))?.profile ?: when {
            look.photo != null || localPhoto(dialog) != null -> Palette.PHOTO
            // what moves there is white and would not be seen on a white ground
            usual == null && (look[Perk.SCENE] != null || look[Perk.PATTERN] != null) -> Palette.OCEAN.profile
            else -> usual
        }
    }

    /** One's own photo comes from the phone. */
    fun localPhoto(dialog: Long): File? {
        if (!Features.on(Feature.LOOKS) || !may(dialog, maker(dialog), Perk.PHOTO) || (dialog !in me() && dialog !in places())) return null
        return photo(dialog).takeIf { mine(dialog)[Perk.PHOTO] != null && it.exists() }
    }

    const val CHOOSE = "*"

    internal inline fun <T> attempt(action: () -> T): T? = try {
        action()
    } catch (e: Exception) {
        FileLog.e(e)
        null
    }
}
