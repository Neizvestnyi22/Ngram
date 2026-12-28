/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.look

import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.ngram.admin.Board
import org.ngram.admin.ReadyBadge
import org.ngram.admin.TermSheet
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.browser.Browser
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.BottomSheet
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.ChatActivity
import org.telegram.ui.Components.AnimatedEmojiDrawable
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.ProfileActivity

/** All that is known about how somebody looks: every badge and medal with its words, links, questions, the guest book. */
class LookSheet(private val screen: BaseFragment, private val dialog: Long) : BottomSheet(screen.context, false, screen.resourceProvider) {
    private val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(16f), 0, dp(16f))
    }
    private val social = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    internal companion object {
        val FACTS = listOf(Perk.CALLED, Perk.WORK, Perk.CITY, Perk.DOING, Perk.SPEAKS, Perk.HOURS, Perk.RULES, Perk.FAQ, Perk.POSTS, Perk.AGE, Perk.SINCE)
        val LINKS = listOf(Perk.START, Perk.TEAM, Perk.ADS, Perk.SPARE)
    }

    private val self = org.telegram.messenger.UserConfig.getInstance(currentAccount).clientUserId == dialog

    init {
        val look = Looks.of(dialog)
        val prizes = LookFacts.prizes(dialog)
        val given = LookFacts.given(dialog)
        if (prizes.isNotEmpty() || given.isNotEmpty()) head(getString(R.string.NgramShownGiven))
        for (one in prizes) row(one.icon() ?: continue, one.name, one.kind, listOfNotNull(one.words.ifEmpty { null }, one.link)) { one.link?.let(::open) }
        given.forEach(::fact)
        val own = LookFacts.own(dialog).filter { it.perk != Perk.TAGS && it.perk != Perk.LINKS && it.perk !in LINKS }
        if (own.isNotEmpty()) head(getString(R.string.NgramShownOwn))
        own.forEach(::fact)
        val tags = look?.get(Perk.TAGS)?.let(LookCell::tags).orEmpty()
        if (tags.isNotEmpty()) buttons(getString(R.string.NgramLookTags), tags.map { "#$it" to { go(ClubActivity(ClubActivity.Part.PEOPLE, it)) } })
        val links = look?.get(Perk.LINKS)?.lines()?.mapNotNull(Edits::link).orEmpty()
        if (links.isNotEmpty()) buttons(getString(R.string.NgramShownLinks), links.map { it.removePrefix("https://") to { open(it) } })
        for (perk in LINKS) {
            val some = look?.get(perk)?.lines()?.mapNotNull(Edits::link).orEmpty()
            if (some.isNotEmpty()) buttons(getString(perk.title), some.map { it.removePrefix("https://") to { open(it) } })
        }
        val questions = Wall.questions(dialog)
        if (questions.isNotEmpty() && !self) buttons(getString(R.string.NgramLookAsk), questions.map { it to { if (Wall.isOpen(dialog)) go(WallActivity(dialog, it)) else ask(it) } })
        column.addView(social)
        if (Club.there) socialize()
        setCustomView(ScrollView(context).apply { addView(column) })
    }

    private fun words(size: Float, color: Int) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
        setTextColor(getThemedColor(color))
    }

    private fun head(text: String, into: LinearLayout = column) = into.addView(words(19f, Theme.key_dialogTextBlack).apply {
        this.text = text
        typeface = AndroidUtilities.bold()
    }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 4f, 22f, 6f))

    private fun line(text: CharSequence, size: Float, into: LinearLayout = column) =
        words(size, Theme.key_dialogTextBlack).also { it.text = text; into.addView(it, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 4f, 22f, 4f)) }

    /** What it is, and under it what it says. */
    private fun fact(fact: LookFacts.Fact) {
        line(fact.label, 13f).apply {
            setTextColor(getThemedColor(Theme.key_dialogTextGray3))
            setPadding(0, dp(4f), 0, 0)
        }
        line(fact.value, 16f).setTextIsSelectable(true)
    }

    private fun row(icon: Drawable, name: String, kind: String, more: List<String>, action: () -> Unit) {
        val line = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18f), dp(6f), dp(18f), dp(6f))
            background = Theme.getSelectorDrawable(false)
            setOnClickListener { action() }
        }
        val picture = ImageView(context).apply { setImageDrawable(icon) }
        if (icon is AnimatedEmojiDrawable) picture.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = icon.addView(v)
            override fun onViewDetachedFromWindow(v: View) = icon.removeView(v)
        })
        line.addView(picture, LayoutHelper.createLinear(44, 44, 0f, 0f, 14f, 0f))
        line.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(words(13f, Theme.key_dialogTextGray3).apply { text = kind })
            addView(words(16f, Theme.key_dialogTextBlack).apply { text = name; typeface = AndroidUtilities.bold() })
            if (more.isNotEmpty()) addView(words(14f, Theme.key_dialogTextGray3).apply { text = more.joinToString("\n") })
        }, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f))
        column.addView(line, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
    }

    private fun buttons(title: String, all: List<Pair<String, () -> Unit>>, into: LinearLayout = column) {
        into.addView(words(14f, Theme.key_dialogTextBlue2).apply { text = title; typeface = AndroidUtilities.bold() }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22f, 10f, 22f, 4f))
        for ((name, action) in all) into.addView(words(16f, Theme.key_dialogTextLink).apply {
            text = name
            setPadding(dp(22f), dp(10f), dp(22f), dp(10f))
            background = Theme.getSelectorDrawable(false)
            setOnClickListener { action() }
        }, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT))
    }

    private fun go(next: BaseFragment) {
        dismiss()
        screen.presentFragment(next)
    }

    private fun open(url: String) {
        dismiss()
        Browser.openUrl(screen.context, url)
    }

    /** The question is put into the field; it is the person who sends it. */
    private fun ask(question: String) {
        val chat = ChatActivity.of(dialog)
        go(chat)
        AndroidUtilities.runOnUIThread({ chat.chatActivityEnterView?.setFieldText(question) }, 400)
    }

    private fun socialize() {
        Club.count(currentAccount, dialog) { thanks ->
            if (!isShowing) return@count
            social.removeAllViews()
            val all = ArrayList<Pair<String, () -> Unit>>()
            if (Wall.isOpen(dialog)) all.add(getString(R.string.NgramWall) to { go(WallActivity(dialog)) })
            if (!self) all.add(getString(R.string.NgramClubThank) + (if (thanks > 0) " · $thanks" else "") to { agreed { Club.thank(currentAccount, dialog, ::told) } })
            if (self && thanks > 0) line(formatString(R.string.NgramLookThanksIs, thanks), 15f, social)
            if (all.isNotEmpty()) buttons(getString(R.string.NgramClub), all, social)
        }
    }

    private fun agreed(action: () -> Unit) {
        dismiss()
        screen.agreed(action)
    }

    private fun told(result: Club.Result) = screen.told(result)
}

/** The first time it is said that the group is open to everybody. */
internal fun BaseFragment.agreed(action: () -> Unit) {
    if (Club.joined(currentAccount)) return action()
    sure(getString(R.string.NgramClub), getString(R.string.NgramClubSure), getString(R.string.Continue), action)
}

internal fun BaseFragment.told(result: Club.Result) {
    if (parentActivity == null) return
    val factory = BulletinFactory.of(this)
    when (result) {
        Club.Result.DONE -> factory.createSimpleBulletin(R.raw.done, getString(R.string.NgramClubDone)).show()
        Club.Result.ALREADY -> factory.createSimpleBulletin(R.raw.chats_infotip, getString(R.string.NgramClubAlready)).show()
        Club.Result.NO_NETWORK -> factory.createErrorBulletin(getString(R.string.NgramSyncNoNetwork)).show()
        Club.Result.WAITS -> factory.createSimpleBulletin(R.raw.chats_infotip, getString(R.string.NgramLookWaits)).show()
        Club.Result.TOO_OFTEN -> factory.createErrorBulletin(getString(R.string.NgramWallOften)).show()
        Club.Result.TOO_LONG -> factory.createErrorBulletin(getString(R.string.NgramLookTooLong)).show()
        Club.Result.TOO_BIG -> factory.createErrorBulletin(getString(R.string.NgramWallTooBig)).show()
        Club.Result.REFUSED -> factory.createErrorBulletin(getString(R.string.NgramClubRefused)).show()
    }
}
