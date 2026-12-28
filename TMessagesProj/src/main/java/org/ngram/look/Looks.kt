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

    /** Whether this person may choose it. */
    fun may(dialog: Long, perk: Perk): Boolean =
        !perk.given && (Board.isFree(perk) || Board.person(dialog)?.look?.values?.get(perk)?.let { it.until == 0L || it.until > now() } == true)

    private fun now() = System.currentTimeMillis() / 1000

    private fun merge(dialog: Long, own: Look?): Look? {
        val given = Board.person(dialog)?.look?.alive(now())
        if (given == null && own == null) return null
        // a gift without a value is the right to choose
        val values = HashMap(given?.values.orEmpty().filterValues { it.text != CHOOSE })
        own?.values?.forEach { (perk, value) -> if (may(dialog, perk)) values[perk] = value }
        return Look(values, given?.medals.orEmpty(), own?.photo?.takeIf { may(dialog, Perk.PHOTO) }).takeIf { !it.empty }
    }

    private fun put(dialog: Long, look: Look?) {
        if (look == null) shown.remove(dialog) else shown[dialog] = look
    }

    /** After the board has changed. */
    internal fun renew() {
        val mine = (0 until UserConfig.MAX_ACCOUNT_COUNT).map { UserConfig.getInstance(it).clientUserId }.filter { it != 0L }
        for (dialog in shown.keys + others.keys + Board.everybody() + mine) put(dialog, merge(dialog, if (dialog in mine) mine(dialog) else others[dialog]))
        BadgesController.notifyBadgesChanged()
    }

    /** What was read in the group. */
    /** Everybody whose look is known on this phone. */
    internal fun everybody(): Set<Long> = shown.keys.toSet()

    internal fun found(dialog: Long, look: Look?) {
        val old = others[dialog]
        if (look == null) others.remove(dialog) else others[dialog] = look
        if (old == null && look == null || (0 until UserConfig.MAX_ACCOUNT_COUNT).any { UserConfig.getInstance(it).clientUserId == dialog }) return
        put(dialog, merge(dialog, look))
    }

    // one's own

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
    }

    /** There is something that the others do not see yet. */
    fun changed(user: Long) = store.getBoolean("changed_$user", false)

    internal fun published(user: Long) = store.edit { putBoolean("changed_$user", false); putBoolean("public_$user", !mine(user).empty) }

    fun public(user: Long) = store.getBoolean("public_$user", false)

    fun photo(user: Long) = File(ApplicationLoader.applicationContext.filesDir, "ngram_look_$user.jpg")

    // for the lists and the headers

    /** The name in its colours and with its sign. The same object comes back when there is nothing to change. */
    @JvmStatic
    fun name(name: CharSequence?, dialog: Long): CharSequence? {
        if (name.isNullOrEmpty()) return name
        val look = of(dialog) ?: return name
        val palette = Palette.of(look[Perk.NAME])
        val sign = look[Perk.SIGN]
        if (palette == null && sign == null) return name
        val text = SpannableStringBuilder(name)
        if (palette != null) text.setSpan(palette.span, 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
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
        return Palette.of(look[Perk.BACKDROP])?.profile ?: if (look.photo != null || localPhoto(dialog) != null) Palette.PHOTO else usual
    }

    /** One's own photo comes from the phone. */
    fun localPhoto(dialog: Long): File? {
        if (!Features.on(Feature.LOOKS) || !may(dialog, Perk.PHOTO) || (0 until UserConfig.MAX_ACCOUNT_COUNT).none { UserConfig.getInstance(it).clientUserId == dialog }) return null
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
