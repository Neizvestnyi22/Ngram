/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.app.Activity
import android.content.Intent
import android.view.View
import com.exteragram.messenger.preferences.BasePreferencesActivity
import org.ngram.features.Feature
import org.ngram.features.Features
import org.ngram.look.Field
import org.ngram.look.PickSheet
import org.ngram.look.fields
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.UserConfig
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.UItem
import org.telegram.ui.Components.UniversalAdapter

/** The choices of the additions; a function that is off has none here. With [only] those of one function. */
class ExtrasActivity(private val only: Feature? = null) : BasePreferencesActivity() {
    private var shapes: org.ngram.look.ShapeRow? = null
    private var card: CardPhoto.Preview? = null
    private var sky: SkyPreview? = null

    override fun getTitle(): String = getString(only?.title ?: R.string.NgramExtras)

    private fun shows(one: Feature) = Features.on(one) && (only == null || only == one)

    private fun speed(percent: Int) = if (percent == AnimationSpeed.AT_ONCE) getString(R.string.NgramAnimationsNone) else "$percent%"

    override fun fillItems(items: ArrayList<UItem>, adapter: UniversalAdapter) {
        if (shows(Feature.LIVING_STATUS)) {
            items.add(UItem.asButton(STATUS, R.drawable.msg_customize, getString(R.string.FtLivingStatus), getString(STATUSES[LivingStatus.mode])))
            items.add(UItem.asShadow(getString(R.string.NgramStatusInfo)))
        }
        if (shows(Feature.ANIMATION_SPEED)) {
            items.add(UItem.asButton(SPEED, R.drawable.msg_speed, getString(R.string.FtAnimationSpeed), speed(AnimationSpeed.percent)))
            items.add(UItem.asShadow(getString(R.string.NgramAnimationsInfo)))
        }
        if (shows(Feature.BOT_LINKS)) {
            items.add(UItem.asHeader(getString(R.string.FtBotLinks)))
            items.add(UItem.asButton(LINK_LEVEL, R.drawable.msg_link, getString(R.string.NgramLinkWarn), getString(LEVELS[LinkCheck.level])))
            items.add(uCheck(LINK_MARKS, getString(R.string.NgramLinkMarks), LinkCheck.cleaning, getString(R.string.NgramLinkMarksInfo), searchable = false))
            items.add(UItem.asShadow(getString(R.string.NgramLinkInfo)))
            items.add(UItem.asHeader(getString(R.string.NgramBotLink)))
            items.add(UItem.asRadio(LINKS_ASK, getString(R.string.NgramBotLinksAsk)).setChecked(BotLinks.mode == BotLinks.ASK))
            items.add(UItem.asRadio(LINKS_CLEAN, getString(R.string.NgramBotLinksClean)).setChecked(BotLinks.mode == BotLinks.ALWAYS_CLEAN))
            val trusted = BotLinks.trusted() + LinkCheck.trusted()
            if (trusted.isNotEmpty()) items.add(UItem.asButton(LINKS_FORGET, R.drawable.msg_clear, getString(R.string.NgramBotLinksForget), trusted.size.toString()))
            items.add(UItem.asShadow(getString(R.string.NgramBotLinksInfo)))
        }
        if (shows(Feature.NOTICE_REACTION)) {
            items.add(UItem.asHeader(getString(R.string.FtNoticeReaction)))
            items.add(UItem.asButton(REACTION, R.drawable.msg_reactions, getString(R.string.NgramReaction), NoticeReaction.own.ifEmpty { getString(R.string.NgramReactionQuick) }))
            items.add(uCheck(REACTION_READ, getString(R.string.NgramReactionRead), NoticeReaction.markRead, searchable = false))
            items.add(UItem.asShadow(null))
        }
        if (shows(Feature.AVATAR_SHAPES)) {
            items.add(UItem.asHeader(getString(R.string.FtAvatarShapes)))
            items.add(UItem.asCustom(shapes ?: org.ngram.look.ShapeRow(context).also { shapes = it }))
            items.add(UItem.asShadow(getString(R.string.NgramShapeInfo)))
        }
        if (shows(Feature.PHOTO_QUALITY)) {
            items.add(UItem.asHeader(getString(R.string.FtPhotoQuality)))
            items.add(UItem.asIntSlideView(0, 49, MessageFacts.photoQuality.coerceAtLeast(49), 100, { if (it < 50) getString(R.string.NgramQualityUsual) else "$it%" }) { MessageFacts.photoQuality = if (it < 50) 0 else it })
            items.add(UItem.asShadow(getString(R.string.NgramQualityInfo)))
        }
        if (shows(Feature.FLOATING_ROUND) && !org.telegram.utils.pip.PipEnvironment.canDrawOverlays(context)) {
            items.add(UItem.asButton(OVERLAY, R.drawable.msg_videocall, getString(R.string.FtFloatingRound), getString(R.string.NgramAllow)).accent())
            items.add(UItem.asShadow(getString(R.string.NgramOverlayInfo)))
        }
        if (shows(Feature.LETTER_MOTION)) {
            items.add(UItem.asHeader(getString(R.string.FtLetters)))
            items.add(UItem.asButton(LETTERS, R.drawable.msg_edit, getString(R.string.NgramLettersWay), getString(LetterMotion.way.title)))
            items.add(uCheck(SPARKS, getString(R.string.NgramLettersSparks), LetterMotion.sparkling, searchable = false))
            items.add(uCheck(WEAK, getString(R.string.NgramLettersWeak), LetterMotion.everywhere, searchable = false))
            items.add(UItem.asShadow(null))
        }
        if (shows(Feature.SKY)) {
            items.add(UItem.asHeader(getString(R.string.FtSky)))
            items.add(UItem.asCustom((sky ?: SkyPreview(context, resourceProvider).also { sky = it }).also { it.invalidate() }))
            items.add(UItem.asButton(SKY, R.drawable.msg_theme, getString(R.string.NgramSkyKind), getString(Sky.kind.title)))
            if (Sky.kind == Sky.Kind.CITY) items.add(UItem.asButton(CITY, R.drawable.msg_location, getString(R.string.NgramSkyCityName), Sky.city))
            items.add(UItem.asIntSlideView(0, 5, Sky.amount, 100, { "$it" }) { Sky.amount = it })
            items.add(UItem.asShadow(if (Sky.kind == Sky.Kind.CITY) getString(R.string.NgramSkyCityInfo) else null))
        }
        if (shows(Feature.STRANGERS)) {
            items.add(UItem.asButton(STRANGERS, R.drawable.msg_report, getString(R.string.FtStrangers), Strangers.words.take(20)))
            items.add(UItem.asShadow(getString(R.string.NgramStrangersInfo)))
        }
        if (shows(Feature.DISCORD_BIO)) {
            items.add(UItem.asHeader(getString(R.string.FtDiscord)))
            items.add(UItem.asButton(DISCORD, R.drawable.msg_openprofile, getString(R.string.NgramDiscordId), DiscordBio.id))
            items.add(UItem.asButton(DISCORD_WORDS, R.drawable.msg_edit, getString(R.string.NgramDiscordWords), DiscordBio.template))
            items.add(UItem.asShadow(getString(R.string.NgramDiscordInfo)))
        }
        if (shows(Feature.CARD_LOOK)) {
            items.add(UItem.asHeader(getString(R.string.FtCardLook)))
            items.add(UItem.asCustom((card ?: CardPhoto.Preview(context).also { card = it }).also { it.renew() }))
            items.add(UItem.asButton(CARD, R.drawable.msg_theme, getString(R.string.NgramCardColor), getString(CardLook.ALL[CardLook.chosen].title)))
            items.add(UItem.asButton(CARD_PHOTO, R.drawable.msg_photos, getString(R.string.NgramCardOwn)))
            if (CardPhoto.on) items.add(UItem.asButton(CARD_CLEAR, R.drawable.msg_delete, getString(R.string.NgramCardOwnClear)).red())
            items.add(UItem.asShadow(getString(R.string.NgramCardLookInfo)))
        }
        if (shows(Feature.HOLD_TIME)) {
            items.add(UItem.asHeader(getString(R.string.FtHold)))
            items.add(UItem.asIntSlideView(0, 9, (Hold.wait / 10).coerceAtLeast(9), 100, { if (it < 10) getString(R.string.NgramQualityUsual) else formatString(R.string.NgramHoldMs, it * 10) }) { Hold.wait = if (it < 10) Hold.USUAL else it * 10 })
            items.add(UItem.asShadow(getString(R.string.NgramHoldInfo)))
        }
        if (shows(Feature.OWED_RING)) {
            items.add(UItem.asButton(OWED, R.drawable.msg_recent, getString(R.string.NgramOwedAfter), formatString(R.string.NgramMinutes, OwedRing.after)))
            items.add(UItem.asShadow(getString(R.string.NgramOwedInfo)))
        }
        if (shows(Feature.LONG_ROUND)) {
            items.add(UItem.asButton(ROUND, R.drawable.msg_videocall, getString(R.string.FtLongRound), formatString(R.string.NgramMinutes, LongRound.minutes)))
            items.add(UItem.asShadow(getString(R.string.NgramRoundInfo)))
        }
        if (shows(Feature.FLASH_COLORS)) {
            items.add(UItem.asHeader(getString(R.string.FtFlashColors)))
            items.add(UItem.asCustom(FlashColors.Row(context) { listView?.adapter?.update(true) }))
            items.add(UItem.asButton(TURN, R.drawable.msg_retry, getString(R.string.NgramFlashTurn), if (FlashColors.turn == 0) getString(R.string.NgramFlashStill) else formatString(R.string.NgramSecondsShort, FlashColors.turn)))
            items.add(UItem.asShadow(null))
        }
        if (items.isEmpty()) items.add(UItem.asShadow(getString(R.string.NgramExtrasNone)))
    }

    /** What the row [item] says on its right is the present choice. */
    private fun choose(item: UItem, title: Int, names: List<String>, done: (Int) -> Unit) {
        org.ngram.ui.Pick.one(context, resourceProvider, getString(title), names, names.indexOf(item.textValue?.toString())) {
            done(it)
            listView?.adapter?.update(true)
        }?.show()
    }

    override fun onClick(item: UItem, view: View, position: Int, x: Float, y: Float) {
        when (item.id) {
            CARD -> PickSheet(parentActivity ?: return, resourceProvider, getString(R.string.NgramCardColor), CardLook.ALL.mapIndexed { i, look -> PickSheet.Choice(getString(look.title), i) { CardPhoto.Sample(look) } }) { (one) ->
                CardLook.chosen = one.value as Int
                listView?.adapter?.update(true)
            }.show()
            CARD_PHOTO -> try {
                startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), PICTURE)
            } catch (e: android.content.ActivityNotFoundException) {
                org.telegram.messenger.FileLog.e(e)
            }
            CARD_CLEAR -> CardPhoto.clear()
            STRANGERS -> fields(getString(R.string.FtStrangers), getString(R.string.NgramStrangersInfo), listOf(Field(getString(R.string.NgramStrangersWords), 1000, lines = 5)), start = listOf(Strangers.words)) { (text) ->
                Strangers.words = text
                listView?.adapter?.update(true)
            }
            DISCORD -> fields(getString(R.string.NgramDiscordId), getString(R.string.NgramDiscordInfo), listOf(Field(getString(R.string.NgramDiscordId), 20, number = true)), start = listOf(DiscordBio.id)) { (text) ->
                DiscordBio.id = text
                ExtraConfig.put("discord_account", currentAccount)
                DiscordBio.renew()
                listView?.adapter?.update(true)
            }
            DISCORD_WORDS -> fields(getString(R.string.NgramDiscordWords), getString(R.string.NgramDiscordWordsInfo), listOf(Field(getString(R.string.NgramDiscordWords), 60)), start = listOf(DiscordBio.template)) { (text) ->
                DiscordBio.template = text
                DiscordBio.renew()
                listView?.adapter?.update(true)
            }
            LETTERS -> choose(item, R.string.NgramLettersWay, LetterMotion.Way.entries.map { getString(it.title) }) { LetterMotion.way = LetterMotion.Way.entries[it] }
            SKY -> choose(item, R.string.NgramSkyKind, Sky.Kind.entries.map { getString(it.title) }) { Sky.kind = Sky.Kind.entries[it]; listView?.adapter?.update(true) }
            CITY -> fields(getString(R.string.NgramSkyCityName), getString(R.string.NgramSkyCityInfo), listOf(Field(getString(R.string.NgramSkyCityName), 60)), start = listOf(Sky.city)) { (text) ->
                Sky.setCity(text.trim()) { found ->
                    if (!found) BulletinFactory.of(this).createErrorBulletin(getString(R.string.NgramSkyCityWrong)).show()
                    listView?.adapter?.update(true)
                }
            }
            SPARKS -> toggleBooleanSettingAndRefresh(item) { LetterMotion.sparkling = it }
            WEAK -> toggleBooleanSettingAndRefresh(item) { LetterMotion.everywhere = it }
            OWED -> fields(getString(R.string.NgramOwedAfter), getString(R.string.NgramOwedInfo), listOf(Field("1 – 1440", 4, number = true)), start = listOf(OwedRing.after.toString())) { (text) ->
                OwedRing.after = (text.toIntOrNull() ?: 30).coerceIn(1, 1440)
                listView?.adapter?.update(true)
            }
            OVERLAY -> try {
                parentActivity?.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + context.packageName)))
            } catch (e: android.content.ActivityNotFoundException) {
                org.telegram.messenger.FileLog.e(e)
            }
            STATUS ->
                if (!UserConfig.getInstance(currentAccount).isPremium) BulletinFactory.of(this).createErrorBulletin(getString(R.string.NgramStatusPremium)).show()
                else choose(item, R.string.FtLivingStatus, STATUSES.map { getString(it) }) { LivingStatus.mode = it }
            SPEED -> choose(item, R.string.FtAnimationSpeed, AnimationSpeed.CHOICES.map(::speed)) { AnimationSpeed.percent = AnimationSpeed.CHOICES[it] }
            LINKS_ASK -> BotLinks.mode = BotLinks.ASK
            LINKS_CLEAN -> BotLinks.mode = BotLinks.ALWAYS_CLEAN
            LINKS_FORGET -> {
                BotLinks.forgetTrusted()
                LinkCheck.forgetTrusted()
            }
            LINK_LEVEL -> choose(item, R.string.NgramLinkWarn, LEVELS.map { getString(it) }) { LinkCheck.level = it }
            LINK_MARKS -> toggleBooleanSettingAndRefresh(item) { LinkCheck.cleaning = it }
            REACTION -> choose(item, R.string.NgramReaction, listOf(getString(R.string.NgramReactionQuick)) + NoticeReaction.CHOICES) { NoticeReaction.own = if (it == 0) "" else NoticeReaction.CHOICES[it - 1] }
            REACTION_READ -> toggleBooleanSettingAndRefresh(item) { NoticeReaction.markRead = it }
            ROUND -> fields(getString(R.string.FtLongRound), getString(R.string.NgramRoundInfo), listOf(Field("1 – 10", 2, number = true)), start = listOf(LongRound.minutes.toString())) { (text) ->
                LongRound.minutes = (text.toIntOrNull() ?: 1).coerceIn(1, 10)
                listView?.adapter?.update(true)
            }
            TURN -> choose(item, R.string.NgramFlashTurn, TURNS.map { if (it == 0) getString(R.string.NgramFlashStill) else formatString(R.string.NgramSecondsShort, it) }) { FlashColors.turn = TURNS[it] }
            else -> return
        }
        listView?.adapter?.update(true)
    }

    override fun onActivityResultFragment(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (requestCode != PICTURE || resultCode != Activity.RESULT_OK) return
        CardPhoto.set(uri) { done ->
            if (parentActivity == null) return@set
            if (done) listView?.adapter?.update(true) else BulletinFactory.of(this).createErrorBulletin(getString(R.string.NgramLookPhotoWrong)).show()
        }
    }

    companion object {
        /** The functions that have choices of their own here. */
        val WITH_CHOICES = setOf(
            Feature.LIVING_STATUS, Feature.ANIMATION_SPEED, Feature.BOT_LINKS, Feature.NOTICE_REACTION, Feature.AVATAR_SHAPES, Feature.PHOTO_QUALITY, Feature.LETTER_MOTION,
            Feature.SKY, Feature.STRANGERS, Feature.DISCORD_BIO, Feature.CARD_LOOK, Feature.HOLD_TIME, Feature.OWED_RING, Feature.LONG_ROUND, Feature.FLASH_COLORS, Feature.FLOATING_ROUND,
        )
        private val STATUSES = intArrayOf(R.string.NgramStatusOff, R.string.NgramStatusBattery, R.string.NgramStatusHour, R.string.NgramStatusDay)
        private val LEVELS = intArrayOf(R.string.NgramLinkSuspicious, R.string.NgramLinkShortToo, R.string.NgramLinkEvery)
        private val TURNS = intArrayOf(0, 2, 4, 8, 15, 30)
        private const val STATUS = 3
        private const val SPEED = 4
        private const val LINKS_ASK = 5
        private const val LINKS_CLEAN = 6
        private const val LINKS_FORGET = 7
        private const val REACTION = 8
        private const val REACTION_READ = 9
        private const val ROUND = 10
        private const val TURN = 11
        private const val LINK_LEVEL = 12
        private const val LINK_MARKS = 13
        private const val LETTERS = 22
        private const val SPARKS = 23
        private const val WEAK = 24
        private const val OWED = 25
        private const val SKY = 26
        private const val CITY = 27
        private const val OVERLAY = 17
        private const val CARD = 30
        private const val STRANGERS = 31
        private const val DISCORD = 32
        private const val DISCORD_WORDS = 33
        private const val CARD_PHOTO = 34
        private const val CARD_CLEAR = 35
        private const val PICTURE = 4211
    }
}
