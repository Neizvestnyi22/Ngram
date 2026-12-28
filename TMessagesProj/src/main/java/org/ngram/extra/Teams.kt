/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import org.json.JSONArray
import org.json.JSONObject
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.Field
import org.ngram.look.fields
import org.ngram.look.menu
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.messenger.UserObject
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.UsersSelectActivity

/** Groups of people who are called together. The names are put into the field, so that nothing is sent by itself. */
object Teams {
    private const val MOST_PEOPLE = 20

    class Team(val name: String, val people: List<Long>)

    fun on(chat: ChatActivity) = Features.on(Feature.TEAMS) && chat.dialogId < 0 && chat.chatActivityEnterView != null

    private fun key(account: Int) = "teams_" + UserConfig.getInstance(account).getClientUserId()

    fun all(account: Int): List<Team> = try {
        val list = JSONArray(ExtraConfig.text(key(account), "[]"))
        List(list.length()) { i -> list.getJSONObject(i).let { one -> Team(one.getString("n"), one.getJSONArray("p").let { p -> List(p.length()) { p.getLong(it) } }) } }
    } catch (e: org.json.JSONException) {
        emptyList()
    }

    private fun save(account: Int, all: List<Team>) = ExtraConfig.put(key(account), JSONArray(all.map { JSONObject().put("n", it.name).put("p", JSONArray(it.people)) }).toString())

    fun open(chat: ChatActivity) {
        val all = all(chat.currentAccount)
        chat.menu(getString(R.string.FtTeams), all.map { team -> Triple(R.string.NgramTeam, R.drawable.msg_groups) { one(chat, team) } } + Triple(R.string.NgramTeamNew, R.drawable.msg_addcontact) { create(chat, null) }, all.map { formatString(R.string.NgramTeam, it.name, it.people.size) })
    }

    private fun one(chat: ChatActivity, team: Team) = chat.menu(team.name, listOf(
        Triple(R.string.NgramTeamCall, R.drawable.msg_mention) { call(chat, team) },
        Triple(R.string.NgramTeamPeople, R.drawable.msg_edit) { create(chat, team) },
        Triple(R.string.Delete, R.drawable.msg_delete) { save(chat.currentAccount, all(chat.currentAccount).filterNot { it.name == team.name }) },
    ))

    private fun call(chat: ChatActivity, team: Team) {
        val controller = MessagesController.getInstance(chat.currentAccount)
        val field = chat.chatActivityEnterView ?: return
        val text = android.text.SpannableStringBuilder(field.fieldText ?: "")
        if (text.isNotEmpty() && !text.endsWith(" ")) text.append(' ')
        for (user in team.people.mapNotNull { controller.getUser(it) }) {
            val name = UserObject.getPublicUsername(user)
            if (!name.isNullOrEmpty()) text.append("@$name ") else {
                val from = text.length
                text.append(UserObject.getFirstName(user))
                text.setSpan(org.telegram.ui.Components.URLSpanUserMention(user.id.toString(), 1), from, text.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                text.append(' ')
            }
        }
        field.setFieldText(text)
        field.openKeyboard()
    }

    private fun create(chat: BaseFragment, team: Team?) {
        val account = chat.currentAccount
        val choice = UsersSelectActivity(false, ArrayList(team?.people.orEmpty()), 0)
        choice.setDelegate { ids, _ ->
            val people = ids.filter { it > 0 && it != UserConfig.getInstance(account).getClientUserId() }.take(MOST_PEOPLE)
            if (people.isEmpty()) return@setDelegate
            org.telegram.messenger.AndroidUtilities.runOnUIThread({
                chat.fields(getString(R.string.NgramTeamNew), getString(R.string.NgramTeamInfo), listOf(Field(getString(R.string.NgramTeamName), 30, needed = true)), start = listOf(team?.name.orEmpty())) { (name) ->
                    save(account, all(account).filterNot { it.name == name || it.name == team?.name } + Team(name, people))
                    BulletinFactory.of(chat).createSimpleBulletin(R.raw.contact_check, formatString(R.string.NgramTeamSaved, name, people.size)).show()
                }
            }, 350)
        }
        chat.presentFragment(choice)
    }
}
