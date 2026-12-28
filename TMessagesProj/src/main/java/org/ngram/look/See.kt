/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.json.JSONArray
import org.ngram.extra.ExtraConfig
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.ProfileActivity

/** What of the looks of others is shown on this phone. They do not know about it, and one's own look stays as it is. */
enum class See(val title: Int, val icon: Int, vararg val perks: Perk) {
    BACK(R.string.NgramSeeBack, R.drawable.msg_photos, Perk.PHOTO, Perk.BLUR, Perk.DIM, Perk.BACKDROP, Perk.SECOND, Perk.POUR, Perk.PATTERN, Perk.SIZE, Perk.LAY, Perk.SHOW),
    MOTION(R.string.NgramSeeMotion, R.drawable.msg2_animations, Perk.SCENE, Perk.TINT, Perk.PACE, Perk.FLOW, Perk.MOVE, Perk.SHINE, Perk.JUMP, Perk.TURNING, Perk.BREATH, Perk.SWAY, Perk.ORBIT, Perk.SPARK),
    NAME(R.string.NgramSeeName, R.drawable.msg_text_outlined, Perk.NAME, Perk.FONT, Perk.SIGN),
    PICTURE(R.string.NgramSeePicture, R.drawable.msg_openprofile, Perk.FRAME, Perk.DECOR),
    LINE(R.string.NgramSeeLine, R.drawable.msg_list, Perk.ROW, Perk.CARD),
    EFFECT(R.string.NgramSeeEffect, R.drawable.menu_feature_premium, Perk.EFFECT, Perk.CHAT, Perk.GREETING),
    WORDS(
        R.string.NgramSeeWords, R.drawable.msg_message, Perk.STATUS, Perk.QUOTE, Perk.TITLE, Perk.LINKS, Perk.TAGS, Perk.ASK, Perk.DAY, Perk.ZONE, Perk.TYPES,
        *LookSheet.FACTS.toTypedArray(), *LookSheet.LINKS.toTypedArray(),
    ),
    WALL(R.string.NgramSeeWall, R.drawable.msg_message, Perk.GUESTS),
    SONG(R.string.NgramSeeSong, R.drawable.msg_filled_data_music);

    val on get() = this !in off

    companion object {
        private var off: Set<See> = ExtraConfig.text("see_off", "").split(',').mapNotNullTo(HashSet()) { name -> entries.firstOrNull { it.name == name } }

        /** Nothing of anybody is shown. */
        var none = ExtraConfig.flag("see_none", false)
            private set

        fun nothing(none: Boolean) {
            this.none = none
            ExtraConfig.put("see_none", none)
            Looks.renew()
        }

        /** Those whose look is not shown at all. */
        var plain: Set<Long> = try {
            JSONArray(ExtraConfig.text("see_plain", "[]")).let { list -> (0 until list.length()).mapTo(LinkedHashSet()) { list.getLong(it) } }
        } catch (e: org.json.JSONException) {
            emptySet()
        }
            private set

        fun set(one: See, on: Boolean) {
            off = if (on) off - one else off + one
            ExtraConfig.put("see_off", off.joinToString(",") { it.name })
            Looks.renew()
        }

        fun plain(dialog: Long, plain: Boolean) {
            this.plain = if (plain) this.plain + dialog else this.plain - dialog
            ExtraConfig.put("see_plain", JSONArray(this.plain.toList()).toString())
            Looks.renew()
        }

        /** What is left of [look]; what the author has given stays, for it says who somebody is. */
        fun left(dialog: Long, look: Look): Look? {
            val whole = none || dialog in plain
            if (!whole && off.isEmpty()) return look
            val gone = off.flatMapTo(HashSet()) { it.perks.asList() }
            val values = look.values.filterKeys { it.given || !whole && it !in gone }
            return Look(values, look.medals, look.photo?.takeIf { !whole && Perk.PHOTO !in gone }).takeIf { !it.empty }
        }
    }
}

class SeeActivity : BasePreferencesActivity() {
    override fun getTitle(): String = getString(R.string.NgramSee)

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        items.add(UItem.asHeader(getString(R.string.NgramSeeWhat)))
        items.add(UItem.asCheck(ALL, getString(R.string.NgramSeeAll)).setChecked(!See.none))
        if (!See.none) for (one in See.entries) items.add(UItem.asCheck(KIND + one.ordinal, getString(one.title), one.icon).setChecked(one.on))
        items.add(UItem.asShadow(getString(R.string.NgramSeeInfo)))
        val plain = See.plain.toList()
        if (plain.isNotEmpty()) {
            items.add(UItem.asHeader(getString(R.string.NgramSeePlain)))
            for ((i, dialog) in plain.withIndex()) items.add(UItem.asFilterChat(true, dialog).apply { id = ONE + i })
        }
        items.add(UItem.asShadow(getString(R.string.NgramSeePlainInfo)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        if (item.id == ALL) {
            See.nothing(!See.none)
            listView?.adapter?.update(true)
            return
        }
        See.entries.getOrNull(item.id - KIND)?.let {
            See.set(it, !it.on)
            listView?.adapter?.update(true)
            return
        }
        val dialog = See.plain.toList().getOrNull(item.id - ONE) ?: return
        menu(messagesController.getUserOrChat(dialog)?.let { org.telegram.messenger.DialogObject.getName(it) }.orEmpty(), listOf(
            Triple(R.string.NgramSeeAgain, R.drawable.msg_customize) {
                See.plain(dialog, false)
                listView?.adapter?.update(true)
            },
            Triple(R.string.OpenProfile, R.drawable.msg_openprofile) { presentFragment(ProfileActivity.of(dialog)); Unit },
        ))
    }

    private companion object {
        const val ALL = 1
        const val KIND = 10
        const val ONE = 100
    }
}
