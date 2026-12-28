/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.telegram.messenger.BuildConfig
import org.telegram.messenger.DialogObject
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter
import org.telegram.ui.ProfileActivity

/** What people who use Ngram do together in the open group: ideas with votes, thanks, looking for people with the same interests. */
class ClubActivity(private val part: Part = Part.MAIN, private var words: String = "") : BasePreferencesActivity() {
    enum class Part(val title: Int, val icon: Int, val info: Int) {
        MAIN(R.string.NgramClub, 0, R.string.NgramClubInfo),
        PEOPLE(R.string.NgramClubPeople, R.drawable.msg_contacts, R.string.NgramClubPeopleInfo),
        IDEAS(R.string.NgramClubIdeas, R.drawable.msg_log, R.string.NgramClubIdeasInfo),
        BEST(R.string.NgramClubBest, R.drawable.msg_reactions, R.string.NgramClubBestInfo),
    }

    private var people: List<Pair<Long, Look>>? = null
    private var ideas: List<Club.Entry>? = null
    private var best: List<Pair<Long, Int>>? = null
    private var failed = false
    private var loading = false

    override fun getTitle(): String = getString(part.title)

    override fun onFragmentCreate(): Boolean {
        load()
        return super.onFragmentCreate()
    }

    private fun <T> got(found: T?, take: (T) -> Unit) {
        loading = false
        failed = found == null
        found?.let(take)
        if (fragmentView != null) listView?.adapter?.update(true)
    }

    private fun load() {
        loading = part != Part.MAIN
        when (part) {
            Part.MAIN -> Wall.load(currentAccount, Wall.COMMON, false) { if (it && fragmentView != null) listView?.adapter?.update(true) }
            Part.PEOPLE -> Club.people(currentAccount, words) { got(it) { people = it } }
            Part.IDEAS -> Club.ideas(currentAccount) { got(it) { ideas = it } }
            Part.BEST -> Club.best(currentAccount) { got(it) { best = it } }
        }
    }

    private fun named(dialog: Long) = messagesController.getUserOrChat(dialog)?.let { DialogObject.getName(it) } ?: dialog.toString()

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        when (part) {
            Part.MAIN -> {
                items.add(UItem.asButton(LOOK, R.drawable.msg_theme, getString(R.string.NgramLook)).accent())
                if (Wall.isOpen(Wall.COMMON)) {
                    val fresh = Wall.fresh(currentAccount, Wall.COMMON)
                    items.add(UItem.asButton(COMMON, R.drawable.msg_message, getString(R.string.NgramCommon), if (fresh > 0) "+$fresh" else ""))
                }
                if (Club.there) {
                    for (one in Part.entries.drop(1)) items.add(UItem.asButton(OPEN + one.ordinal, one.icon, getString(one.title)))
                    if (Wish.there(currentAccount)) items.add(UItem.asButton(WISH, R.drawable.msg_premium_badge, getString(R.string.NgramWish)))
                    items.add(UItem.asButton(REPORT, R.drawable.msg_report, getString(R.string.NgramClubReport)))
                    items.add(UItem.asButton(GROUP, R.drawable.msg_groups, getString(R.string.NgramClubOpen)))
                }
                items.add(UItem.asShadow(getString(if (Club.there) part.info else R.string.NgramLookNoClub)))
                return
            }
            Part.PEOPLE -> items.add(UItem.asButton(FIND, R.drawable.msg_search, getString(R.string.Search), words))
            Part.IDEAS -> items.add(UItem.asButton(ADD, R.drawable.msg_add, getString(R.string.NgramClubIdeaAdd)).accent())
            Part.BEST -> {}
        }
        items.add(UItem.asShadow(getString(if (loading) R.string.Loading else if (failed) R.string.NgramSyncNoNetwork else part.info)))
        people?.forEach { (from, look) ->
            items.add(UItem.asButton(ONE + (from.hashCode() and 0xFFFFFF), R.drawable.msg_openprofile, listOfNotNull(named(from), look[Perk.STATUS] ?: look[Perk.TAGS]).joinToString(" · ").take(90)).also { it.object2 = from })
        }
        best?.forEachIndexed { i, (who, count) -> items.add(UItem.asButton(ONE + (who.hashCode() and 0xFFFFFF), "${i + 1}.  " + named(who), "♥ $count").also { it.object2 = who }) }
        ideas?.forEach { idea ->
            items.add(UItem.asButton(ONE + idea.id, if (idea.voted) R.drawable.msg_reactions_filled else R.drawable.msg_reactions, idea.text.replace('\n', ' ').take(120), idea.votes.toString()).also { it.object2 = idea })
        }
        if (!loading && listOf(people, best, ideas).any { it?.isEmpty() == true }) items.add(UItem.asShadow(getString(R.string.NgramClubEmpty)))
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            LOOK -> presentFragment(LookActivity())
            WISH -> Wish.open(this)
            COMMON -> presentFragment(WallActivity(Wall.COMMON))
            GROUP -> Club.place?.let { messagesController.openByUserName(it.name, this, 1) }
            REPORT -> write(R.string.NgramClubReport, R.string.NgramClubReportInfo, Club.Tag.REPORT) { "Ngram ${BuildConfig.NGRAM_VERSION}, Android ${android.os.Build.VERSION.RELEASE}, ${android.os.Build.MODEL}\n$it" }
            ADD -> write(R.string.NgramClubIdeaAdd, R.string.NgramClubPublic, Club.Tag.IDEA) { it }
            FIND -> fields(getString(R.string.Search), null, listOf(Field(getString(R.string.NgramLookTags), 40, needed = false)), start = listOf(words)) { (text) ->
                words = text.replace("#", "")
                load()
                if (fragmentView != null) listView?.adapter?.update(true)
            }
            in OPEN until OPEN + 10 -> presentFragment(ClubActivity(Part.entries[item.id - OPEN]))
            else -> when (val one = item.object2) {
                is Long -> presentFragment(ProfileActivity.of(one))
                is Club.Entry -> sure(formatString(R.string.NgramClubIdeaBy, one.name, one.votes), one.text, getString(if (one.voted) R.string.NgramClubUnvote else R.string.NgramClubVote)) {
                    agreed {
                        Club.vote(currentAccount, one) {
                            told(it)
                            load()
                        }
                    }
                }
            }
        }
    }

    private fun write(title: Int, info: Int, tag: Club.Tag, made: (String) -> String) = agreed {
        fields(getString(title), getString(info), listOf(Field(getString(R.string.NgramClubWords), 1000, lines = 8))) { (text) ->
            Club.write(currentAccount, tag, made(text)) {
                told(it)
                load()
            }
        }
    }

    private companion object {
        const val LOOK = 1
        const val GROUP = 2
        const val REPORT = 3
        const val ADD = 4
        const val FIND = 5
        const val WISH = 6
        const val COMMON = 7
        const val OPEN = 20
        const val ONE = 1000
    }
}
