/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.admin

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.PathParser
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.R
import org.ngram.look.Palette
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

private const val RING = "M12 5.6a6.4 6.4 0 1 1 0 12.8a6.4 6.4 0 1 1 0-12.8z"

/**
 * Badges that come with the app: nothing has to be downloaded for them, and the words under them are in the language of
 * whoever looks. The [number] is what is written on the board and never changes; numbers of emoji are far longer.
 */
enum class ReadyBadge(val number: Long, val title: Int, private val top: Long, private val bottom: Long, private val sign: String?, private val line: Float = 0f, private val icon: Int = 0) {
    TEAM(1, R.string.NgramBadgeTeam, 0xFF7A6BFF, 0xFF3D7BFF, "M7.2 17V7h2.7l4.4 5.9V7h2.5v10h-2.7L9.7 11.100V17z"),
    FOUNDER(2, R.string.NgramBadgeFounder, 0xFFFFC83D, 0xFFFF8A1F, "M5.800 15.300L4.800 8.300l4 2.900L12 6.300l3.200 4.900l4-2.900l-1 7z M5.900 16.500h12.200v1.700H5.900z"),
    DEVELOPER(3, R.string.NgramBadgeDeveloper, 0xFF3FC1FF, 0xFF1C7FF0, "M8.600 8.300L5 12l3.600 3.700 M15.400 8.300L19 12l-3.600 3.700 M13.300 6.800l-2.600 10.400", 1.7f),
    TESTER(4, R.string.NgramBadgeTester, 0xFF45D6A8, 0xFF12A57C, "M9.600 5.700h4.800 M10.600 6v4.300L6.900 16.600a1.100 1.100 0 0 0 1 1.700h8.200a1.100 1.100 0 0 0 1-1.700L13.400 10.300V6 M8.700 14.300h6.600", 1.5f),
    HUNTER(5, R.string.NgramBadgeHunter, 0xFFFF7A6B, 0xFFE23D4F, "M12 8.700a3.300 3.300 0 0 1 3.300 3.300v2.500a3.300 3.300 0 0 1-6.600 0V12A3.300 3.300 0 0 1 12 8.700z M10 8.500L8.600 6.300 M14 8.500l1.400-2.200 M8.500 12.900H5.700 M18.300 12.900h-2.800 M8.900 16l-2.300 1.700 M15.100 16l2.300 1.700 M12 9v8.500", 1.4f),
    DESIGNER(6, R.string.NgramBadgeDesigner, 0xFFFF7ED1, 0xFFC03DE0, "M12 5.200c3 3.500 4.900 5.900 4.900 8.400a4.900 4.900 0 0 1-9.800 0C7.100 11.100 9 8.700 12 5.200z"),
    TRANSLATOR(7, R.string.NgramBadgeTranslator, 0xFF5BD0F5, 0xFF2A8FD8, "$RING M5.800 12h12.400 M12 5.700c3.600 3.900 3.600 8.700 0 12.600 M12 5.700c-3.600 3.900-3.600 8.700 0 12.600", 1.4f),
    PLUGINS(8, R.string.NgramBadgePlugins, 0xFF9BDB4D, 0xFF4CA82A, "M10.100 7.400a1.900 1.900 0 1 1 3.800 0h2.900v3.300a1.900 1.900 0 1 1 0 3.800v3.300H7.200v-3.300a1.900 1.900 0 1 0 0-3.800V7.400z"),
    MODERATOR(9, R.string.NgramBadgeModerator, 0xFF6F9BFF, 0xFF3A5BE0, "M12 5.200l5.800 2.200v4.200c0 3.600-2.500 6-5.800 7.300c-3.300-1.300-5.800-3.700-5.800-7.300V7.400z"),
    HELPER(10, R.string.NgramBadgeHelper, 0xFF55D98A, 0xFF1FA95C, "M7 7.300h10a1.700 1.700 0 0 1 1.700 1.700v5a1.700 1.700 0 0 1-1.700 1.700h-4.600l-3.700 2.900v-2.900H7A1.700 1.700 0 0 1 5.300 14V9A1.700 1.700 0 0 1 7 7.300z"),
    SUPPORTER(11, R.string.NgramBadgeSupporter, 0xFFFF6FA0, 0xFFEB2F6B, "M12 18.300C7.200 14.900 5.300 12.600 5.300 10.100A3.300 3.300 0 0 1 11.200 8L12 8.900l.8-.9a3.300 3.300 0 0 1 5.900 2.100c0 2.500-1.900 4.800-6.700 8.200z"),
    FRIEND(12, R.string.NgramBadgeFriend, 0xFFFFD04D, 0xFFF5A31B, "$RING M9.700 10v.7 M14.300 10v.7 M9.200 13.800c1.500 1.800 4.100 1.800 5.600 0", 1.6f),
    VIP(13, R.string.NgramBadgeVip, 0xFF74E3F2, 0xFF23A9D6, "M8.500 6.700h7L18.900 10.500L12 18.300L5.100 10.500z"),
    LEGEND(14, R.string.NgramBadgeLegend, 0xFFFFA63D, 0xFFF0602A, "M12 5l2.100 4.500l4.900.6l-3.600 3.400l.9 4.900L12 16l-4.300 2.400l.9-4.900L5 10.100l4.900-.6z"),
    BLOGGER(15, R.string.NgramBadgeBlogger, 0xFFFF6B6B, 0xFFE0304E, "M9 7.200a.6.600 0 0 1 .9-.5l7.700 4.800a.6.600 0 0 1 0 1l-7.700 4.800a.6.600 0 0 1-.9-.5z"),
    VETERAN(16, R.string.NgramBadgeVeteran, 0xFFB59A7A, 0xFF85674A, "$RING M12 8.700V12l2.500 1.700", 1.7f),
    ACTIVE(17, R.string.NgramBadgeActive, 0xFFFF9A3D, 0xFFF04A23, "M12.500 5c.4 2.700 4.200 4.400 4.200 8.200a4.700 4.700 0 0 1-9.400.2c0-1.800.9-3 1.900-4c.2 1 .7 1.600 1.300 1.900C10.300 9.200 10.900 6.700 12.500 5z"),
    MUSICIAN(18, R.string.NgramBadgeMusician, 0xFFA77BFF, 0xFF6A3DE8, "M10.200 7.300l6.800-1.600v8.500a2.200 1.900 0 1 1-1.600-1.800V9.100l-3.600.8v6a2.200 1.900 0 1 1-1.600-1.800z"),

    // the numbers never change: they are what is written on the board
    OFFICIAL(19, R.string.NgramBadgeOfficial, 4, R.drawable.menu_factcheck),
    PARTNER(20, R.string.NgramBadgePartner, 3, R.drawable.menu_feature_links),
    SPONSOR(21, R.string.NgramBadgeSponsor, 0, R.drawable.menu_feature_paid),
    AMBASSADOR(22, R.string.NgramBadgeAmbassador, 1, R.drawable.msg_emoji_flags),
    MANAGER(23, R.string.NgramBadgeManager, 10, R.drawable.msg_jobtitle),
    EDITOR(24, R.string.NgramBadgeEditor, 3, R.drawable.msg_edit),
    WRITER(25, R.string.NgramBadgeWriter, 7, R.drawable.nav_edit_attach),
    ARTIST(26, R.string.NgramBadgeArtist, 8, R.drawable.msg_palette),
    PHOTOGRAPHER(27, R.string.NgramBadgePhotographer, 5, R.drawable.msg_camera),
    VIDEO(28, R.string.NgramBadgeVideo, 1, R.drawable.msg_videocall),
    STREAMER(29, R.string.NgramBadgeStreamer, 6, R.drawable.msg_channel_ny),
    PODCASTER(30, R.string.NgramBadgePodcaster, 11, R.drawable.msg_voice_headphones),
    GAMER(31, R.string.NgramBadgeGamer, 6, R.drawable.menu_random),
    STUDENT(32, R.string.NgramBadgeStudent, 3, R.drawable.msg_emoji_other),
    TEACHER(33, R.string.NgramBadgeTeacher, 2, R.drawable.menu_browser_bookmarks),
    ALCHEMIST(34, R.string.NgramBadgeAlchemist, 9, R.drawable.msg_channel_hw),
    ENGINEER(35, R.string.NgramBadgeEngineer, 10, R.drawable.msg_settings),
    SECURITY(36, R.string.NgramBadgeSecurity, 4, R.drawable.menu_privacy),
    ANALYST(37, R.string.NgramBadgeAnalyst, 2, R.drawable.msg_stats),
    FOODIE(38, R.string.NgramBadgeFoodie, 1, R.drawable.msg_emoji_food),
    TRAVELLER(39, R.string.NgramBadgeTraveller, 2, R.drawable.msg_map),
    ATHLETE(40, R.string.NgramBadgeAthlete, 2, R.drawable.msg_emoji_activities),
    DRIVER(41, R.string.NgramBadgeDriver, 5, R.drawable.msg_emoji_travel),
    STICKERS(42, R.string.NgramBadgeStickers, 0, R.drawable.msg_sticker),
    THEMES(43, R.string.NgramBadgeThemes, 8, R.drawable.msg_colors),
    BOTS(44, R.string.NgramBadgeBots, 3, R.drawable.msg_bot),
    CHANNEL_AUTHOR(45, R.string.NgramBadgeChannel, 4, R.drawable.msg_channel),
    ADMINISTRATOR(46, R.string.NgramBadgeAdministrator, 10, R.drawable.msg_admins),
    FIRST(47, R.string.NgramBadgeFirst, 0, R.drawable.msg_stories_order),
    MORNING(48, R.string.NgramBadgeMorning, 0, R.drawable.msg_brightness_high),
    NIGHT(49, R.string.NgramBadgeNight, 9, R.drawable.ev_minus),
    FAST(50, R.string.NgramBadgeFast, 0, R.drawable.filled_limit_boost),
    WINNER(51, R.string.NgramBadgeWinner, 0, R.drawable.mini_giveaway),
    STAR(52, R.string.NgramBadgeStar, 1, R.drawable.menu_feature_premium),
    HERO(53, R.string.NgramBadgeHero, 6, R.drawable.filled_giveaway_stars),
    IDEA(54, R.string.NgramBadgeIdea, 0, R.drawable.menu_lightbulb),
    GENEROUS(55, R.string.NgramBadgeGenerous, 6, R.drawable.msg_input_gift),
    BIRTHDAY(56, R.string.NgramBadgeBirthday, 8, R.drawable.menu_birthday),
    COMMENTATOR(57, R.string.NgramBadgeCommentator, 2, R.drawable.msg_discuss),
    INVITER(58, R.string.NgramBadgeInviter, 4, R.drawable.msg_contact_add),
    COLLECTOR(59, R.string.NgramBadgeCollector, 7, R.drawable.msg_saved),
    EXPLORER(60, R.string.NgramBadgeExplorer, 3, R.drawable.msg_search),
    CAT(61, R.string.NgramBadgeCat, 1, R.drawable.msg_emoji_cat),
    GHOST(62, R.string.NgramBadgeGhost, 11, R.drawable.ghost),
    ACTOR(63, R.string.NgramBadgeActor, 6, R.drawable.msg_mask),
    AGENT(64, R.string.NgramBadgeAgent, 10, R.drawable.large_hidden),
    GUITARIST(65, R.string.NgramBadgeGuitarist, 1, R.drawable.msg_channel_14),
    WIZARD(66, R.string.NgramBadgeWizard, 9, R.drawable.media_magic_cut),
    HOLIDAY(67, R.string.NgramBadgeHoliday, 5, R.drawable.menu_premium_away),
    SLEEPY(68, R.string.NgramBadgeSleepy, 9, R.drawable.filled_access_sleeping),
    BOMB(69, R.string.NgramBadgeBomb, 6, R.drawable.msg_mini_bomb),
    TUNER(70, R.string.NgramBadgeTuner, 10, R.drawable.msg_photo_settings),
    CLEANER(71, R.string.NgramBadgeCleaner, 2, R.drawable.msg_clear),
    VOICE(72, R.string.NgramBadgeVoice, 1, R.drawable.msg_voice_unmuted),
    LISTENER(73, R.string.NgramBadgeListener, 11, R.drawable.msg_tone_on),
    READER(74, R.string.NgramBadgeReader, 7, R.drawable.msg_log),
    EYE(75, R.string.NgramBadgeEye, 3, R.drawable.msg_views),
    FAVOURITE(76, R.string.NgramBadgeFavourite, 8, R.drawable.menu_feature_reactions),
    WELCOMER(77, R.string.NgramBadgeWelcomer, 2, R.drawable.menu_feature_status),
    APPROVED(78, R.string.NgramBadgeApproved, 4, R.drawable.msg_rate_up),
    TRUSTED(79, R.string.NgramBadgeTrusted, 2, R.drawable.menu_feature_reliable),
    SELLER(80, R.string.NgramBadgeSeller, 1, R.drawable.menu_shop),
    BUSINESS(81, R.string.NgramBadgeBusiness, 10, R.drawable.msg_work),
    KEEPER(82, R.string.NgramBadgeKeeper, 0, R.drawable.msg_permissions),
    TELEGRAMMER(83, R.string.NgramBadgeTelegrammer, 3, R.drawable.msg_send),
    ANDROID(84, R.string.NgramBadgeAndroid, 2, R.drawable.device_phone_android),
    PARTY(85, R.string.NgramBadgeParty, 8, R.drawable.menu_premium_effects),
    UNIQUE(86, R.string.NgramBadgeUnique, 7, R.drawable.filled_access_fingerprint),
    FOREVER(87, R.string.NgramBadgeForever, 7, R.drawable.filled_location_forever),
    SHARP(88, R.string.NgramBadgeSharp, 6, R.drawable.msg_current_location),
    CLIMBER(89, R.string.NgramBadgeClimber, 11, R.drawable.msg_satellite),
    SUPPORT(90, R.string.NgramBadgeSupport, 4, R.drawable.calls_menu_headset),
    ACTIVIST(91, R.string.NgramBadgeActivist, 6, R.drawable.msg_pin),
    SILENT(92, R.string.NgramBadgeSilent, 10, R.drawable.msg_silent),
    LOCAL(93, R.string.NgramBadgeLocal, 2, R.drawable.msg_home),
    POET(94, R.string.NgramBadgePoet, 7, R.drawable.filled_reply_quote),
    TREND(95, R.string.NgramBadgeTrend, 8, R.drawable.menu_hashtag),
    MEME(96, R.string.NgramBadgeMeme, 1, R.drawable.msg_gif),
    SOUND(97, R.string.NgramBadgeSound, 11, R.drawable.msg_noise_on),
    VOTER(98, R.string.NgramBadgeVoter, 4, R.drawable.msg_unvote),
    CORRESPONDENT(99, R.string.NgramBadgeCorrespondent, 3, R.drawable.msg2_email),
    ORGANIZER(100, R.string.NgramBadgeOrganizer, 5, R.drawable.msg_calendar),
    COURIER(101, R.string.NgramBadgeCourier, 1, R.drawable.msg_payment_delivery),
    WAVE(102, R.string.NgramBadgePuzzle, 9, R.drawable.msg_photo_curve),
    MEMORY(103, R.string.NgramBadgeMemory, 11, R.drawable.menu_storage_path),
    DEFENDER(104, R.string.NgramBadgeDefender, 2, R.drawable.msg_policy),
    SCAM_HUNTER(105, R.string.NgramBadgeScamHunter, 4, R.drawable.msg_report),
    WATCHFUL(106, R.string.NgramBadgeWatchful, 6, R.drawable.msg_views),
    HONEST(107, R.string.NgramBadgeHonest, 8, R.drawable.msg_reactions2);

    constructor(number: Long, title: Int, tone: Int, icon: Int) : this(number, title, Palette.entries[tone].top.toLong(), Palette.entries[tone].bottom.toLong(), null, 0f, icon)

    val words: String get() = getString(title)

    /** What the badge tells when the author has not written anything of their own. */
    val story: String get() = getString(story())

    private fun story(): Int =
        when (this) {
            TEAM, FOUNDER, DEVELOPER, DESIGNER, TRANSLATOR, PLUGINS, MANAGER, ADMINISTRATOR, MODERATOR, SUPPORT, OFFICIAL -> R.string.NgramStoryTeam
            TESTER, HUNTER, IDEA, TUNER, CLEANER, VOTER -> R.string.NgramStoryTests
            HELPER, SUPPORTER, SPONSOR, GENEROUS, INVITER, WELCOMER, ORGANIZER, COURIER, ACTIVIST, PARTNER, AMBASSADOR -> R.string.NgramStoryHelps
            DEFENDER, SCAM_HUNTER, WATCHFUL, HONEST, SECURITY -> R.string.NgramStoryGuards
            APPROVED, TRUSTED, KEEPER, VIP -> R.string.NgramStoryTrust
            VETERAN, FIRST, FOREVER, LEGEND -> R.string.NgramStoryEarly
            BLOGGER, MUSICIAN, EDITOR, WRITER, ARTIST, PHOTOGRAPHER, VIDEO, STREAMER, PODCASTER, STICKERS, THEMES, BOTS,
            CHANNEL_AUTHOR, ACTOR, GUITARIST, VOICE, POET, MEME, SOUND, CORRESPONDENT -> R.string.NgramStoryMakes
            STUDENT, TEACHER, ALCHEMIST, ENGINEER, ANALYST, SELLER, BUSINESS, ATHLETE, DRIVER, FOODIE, TRAVELLER, EXPLORER,
            COLLECTOR, GAMER, ANDROID, TELEGRAMMER, READER, LISTENER, CLIMBER -> R.string.NgramStorySkill
            WINNER, STAR, HERO, FAST, SHARP, UNIQUE, FAVOURITE, TREND, ACTIVE, COMMENTATOR, EYE, MEMORY -> R.string.NgramStoryWins
            else -> R.string.NgramStoryMood
        }

    /** With a [metal] it is a medal on a ribbon. */
    fun drawable(metal: Palette? = null): Drawable = Seal(this, metal)

    /** What the badge is about can be told by its outline. */
    private val shape: Path get() = when (story()) {
        R.string.NgramStoryGuards -> SHIELD
        R.string.NgramStoryTrust, R.string.NgramStoryEarly -> ROSETTE
        R.string.NgramStoryMakes -> SQUIRCLE
        R.string.NgramStorySkill -> HEXAGON
        R.string.NgramStoryWins -> SUN
        R.string.NgramStoryHelps, R.string.NgramStoryTests -> ROUND
        else -> RIM
    }

    /** An enamelled badge: a darker rim, a lighter field and a sign that lies on it; all in a field of 24 by 24. */
    class Seal internal constructor(val badge: ReadyBadge, private val metal: Palette? = null) : Drawable() {
        private val top = badge.top.toInt()
        private val bottom = badge.bottom.toInt()
        private val outline = if (metal == null) badge.shape else ROUND
        private val field = Matrix().run {
            setScale(INSIDE, INSIDE, 12f, 12f)
            Path(outline).also { it.transform(this) }
        }
        private val light = metal?.colors?.maxByOrNull(ColorUtils::calculateLuminance) ?: top
        private val dark = metal?.colors?.minByOrNull(ColorUtils::calculateLuminance) ?: bottom
        private val rim = fill(shade(light, if (metal == null) .10f else 0f), shade(dark, if (metal == null) .30f else .22f))
        private val back = if (metal == null) fill(top, bottom) else fill(shade(dark, .12f), light)
        private val hair = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = .5f
            shader = LinearGradient(0f, 2f, 0f, 14f, 0x8CFFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP)
        }
        private val ribbon by lazy { Paint(Paint.ANTI_ALIAS_FLAG) }

        // on metal the sign is cut in, on enamel it lies on top
        private val ink = if (metal == null) -1 else shade(dark, .62f)
        private val under = if (metal == null) ColorUtils.setAlphaComponent(shade(bottom, .55f), 110) else 0x80FFFFFF.toInt()
        private val sign: Path? = badge.sign?.let(PathParser::createPathFromPathData)
        private val front = pen(ink)
        private val below = pen(under)
        private val icon = icon(ink)
        private val iconBelow = icon(under)
        private var alpha = 255

        private fun fill(from: Int, to: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, 1.5f, 0f, 22.5f, from, to, Shader.TileMode.CLAMP) }

        private fun shade(color: Int, part: Float) = ColorUtils.blendARGB(color, 0xFF14102A.toInt(), part)

        private fun pen(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            if (badge.line > 0) {
                style = Paint.Style.STROKE
                strokeWidth = badge.line
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
        }

        private fun icon(color: Int): Drawable? = if (badge.icon == 0) null else ApplicationLoader.applicationContext.getDrawable(badge.icon)?.mutate()?.apply {
            setTint(color)
            setBounds(0, 0, ICON, ICON)
        }

        override fun draw(canvas: Canvas) {
            val size = minOf(bounds.width(), bounds.height())
            if (size <= 0 || alpha == 0) return
            val saved = if (alpha < 255) canvas.saveLayerAlpha(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(), alpha) else canvas.save()
            canvas.translate(bounds.exactCenterX() - size / 2f, bounds.exactCenterY() - size / 2f)
            canvas.scale(size / 24f, size / 24f)
            if (metal != null) {
                band(canvas)
                canvas.translate(0f, 3.2f)
                canvas.scale(.76f, .76f, 12f, 12f)
            }
            canvas.drawPath(outline, rim)
            canvas.drawPath(field, back)
            if (metal != null) canvas.drawPath(BEADS, below)
            canvas.drawPath(field, hair)
            val small = if (metal != null) .8f else if (outline === SHIELD || outline === HEXAGON) .84f else .9f
            canvas.scale(small, small, 12f, 12f)
            if (outline === SHIELD) canvas.translate(0f, -.7f)
            canvas.save()
            canvas.translate(0f, if (metal == null) .7f else .5f)
            sign(canvas, below, iconBelow)
            canvas.restore()
            sign(canvas, front, icon)
            canvas.restoreToCount(saved)
        }

        private fun sign(canvas: Canvas, paint: Paint, icon: Drawable?) {
            if (sign != null) canvas.drawPath(sign, paint)
            if (icon == null) return
            // drawn large and made smaller, so that nothing is lost to whole pixels
            canvas.save()
            canvas.translate(12 - SIGN / 2, 12 - SIGN / 2)
            canvas.scale(SIGN / ICON, SIGN / ICON)
            icon.draw(canvas)
            canvas.restore()
        }

        /** Two ends of a ribbon, one over the other, with a pale stripe along each. */
        private fun band(canvas: Canvas) {
            for (side in 0..1) {
                canvas.save()
                if (side == 0) canvas.scale(-1f, 1f, 12f, 12f)
                ribbon.color = if (side == 0) shade(bottom, .28f) else ColorUtils.blendARGB(top, bottom, .45f)
                canvas.drawPath(RIBBON, ribbon)
                ribbon.color = 0x66FFFFFF
                canvas.drawPath(STRIPE, ribbon)
                canvas.restore()
            }
        }

        // a row of a list asks for its size
        override fun getIntrinsicWidth() = AndroidUtilities.dp(24f)

        override fun getIntrinsicHeight() = AndroidUtilities.dp(24f)

        override fun setAlpha(alpha: Int) {
            this.alpha = alpha
        }

        override fun getAlpha() = alpha

        // the colours say which badge it is, so they do not follow the theme
        override fun setColorFilter(filter: ColorFilter?) {}

        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    companion object {
        private val RIBBON = PathParser.createPathFromPathData("M4.200 .6h6.200l5.200 9.400l-5.400 2.600z")
        private val STRIPE = PathParser.createPathFromPathData("M6.500 .6h1.600l5.200 10.500l-1.500 .7z")
        private const val ICON = 96
        private const val SIGN = 14.2f
        private const val INSIDE = .87f

        private fun around(radius: (Double) -> Double) = Path().apply {
            val steps = 180
            for (i in 0 until steps) {
                val angle = 2 * PI * i / steps
                val far = radius(angle)
                val x = (12 + far * sin(angle)).toFloat()
                val y = (12 - far * cos(angle)).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }

        private val RIM = around { 10.6 + .5 * cos(it * 12) }
        private val ROUND = around { 10.9 }
        private val ROSETTE = around { 10.3 + .8 * cos(it * 8) }
        private val SUN = around { 10.5 + .55 * cos(it * 18) }
        private val SQUIRCLE = around { 10.3 / (abs(sin(it)).pow(4.2) + abs(cos(it)).pow(4.2)).pow(1 / 4.2) }

        // the sides of a hexagon with its corners taken off
        private val HEXAGON = around { angle ->
            (0 until 6).sumOf { max(0.0, cos(angle - PI / 6 - it * PI / 3)).pow(22) }.pow(-1 / 22.0) * 10.1
        }
        private val SHIELD = PathParser.createPathFromPathData(
            "M10.900 1.500Q12 .9 13.100 1.500Q16.200 3.300 19.800 3.700Q21.400 3.900 21.400 5.500V11.200C21.400 17.200 17.700 21 12.900 23Q12 23.400 11.100 23C6.300 21 2.600 17.200 2.600 11.200V5.500Q2.600 3.900 4.200 3.700Q7.800 3.300 10.900 1.500z"
        )

        /** Small dots along the edge of a medal. */
        private val BEADS = Path().apply {
            for (i in 0 until 28) addCircle((12 + 8.500 * sin(2 * PI * i / 28)).toFloat(), (12 - 8.500 * cos(2 * PI * i / 28)).toFloat(), .28f, Path.Direction.CW)
        }

        @JvmStatic
        fun of(number: Long): ReadyBadge? = if (number in 1..entries.size) entries.firstOrNull { it.number == number } else null
    }
}
