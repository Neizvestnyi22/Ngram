/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import com.exteragram.messenger.api.ApiController
import com.exteragram.messenger.api.dto.NowPlayingDTO
import com.exteragram.messenger.api.dto.ProfileDTO
import com.exteragram.messenger.badges.BadgesController
import okhttp3.ConnectionSpec
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import org.telegram.messenger.UserConfig
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * The server of exteraGram gives the badges of its users. Off until switched on. Only the whole public list is taken, so the
 * server never learns whose profile is looked at, and nothing that could mark this phone is sent along.
 */
object ExteraServer {

    private const val HOST = "api.exteragram.app"
    private const val MOST = 8L * 1024 * 1024
    private val song = Regex("/api/v1/profiles/\\d+/now-playing")
    private val paths = setOf("/api/v1/profiles", "/api/v1/profiles/updates")

    @JvmStatic
    var on: Boolean
        get() = ExtraConfig.flag("extera_server", false)
        private set(value) = ExtraConfig.put("extera_server", value)

    /** The music that the owner of a profile listens to on Last.fm or Stats.fm. The server learns whose profile is open. */
    @JvmStatic
    var music: Boolean
        get() = on && ExtraConfig.flag("extera_music", false)
        set(value) = ExtraConfig.put("extera_music", value)

    /** The month when an account was made, from the bot of exteraGram. The bot learns who is asked about. */
    @JvmStatic
    var dates: Boolean
        get() = on && ExtraConfig.flag("extera_dates", false)
        set(value) = ExtraConfig.put("extera_dates", value)

    /** Whether this account has a badge of exteraGram: its authors give the music and the dates only to those who have one. */
    @JvmStatic
    fun mine(): Boolean {
        val id = UserConfig.getInstance(UserConfig.selectedAccount).clientUserId
        return on && (BadgesController.isSupporter(id) || BadgesController.isDeveloper())
    }

    // covers and samples load by themselves, so a strange address must not learn the address of the phone
    private val sites = listOf(
        "last.fm", "lastfm.freetls.fastly.net", "stats.fm", "scdn.co", "spotify.com", "spotifycdn.com", "mzstatic.com", "apple.com", "dzcdn.net", "deezer.com", "youtube.com", "ytimg.com",
    )

    /** A song whose addresses lead only to known sites of music. */
    fun safe(song: NowPlayingDTO) = song.copy(coverUrl = address(song.coverUrl), previewUrl = address(song.previewUrl), songUrl = address(song.songUrl))

    private fun address(text: String?) = text?.toHttpUrlOrNull()?.takeIf {
        it.isHttps && it.port == 443 && it.username.isEmpty() && it.password.isEmpty() &&
            sites.any { site -> it.host == site || it.host.endsWith(".$site") }
    }?.toString()

    /** [done] gets the number of badges, or null when the server has not answered. */
    fun switch(to: Boolean, done: (Int?) -> Unit) {
        on = to
        if (to) ApiController.connect(done) else ApiController.forget { done(0) }
    }

    fun client(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS)
        .connectionSpecs(listOf(ConnectionSpec.RESTRICTED_TLS))
        .followRedirects(false).followSslRedirects(false).cookieJar(CookieJar.NO_COOKIES)
        .addInterceptor { chain ->
            val asked = chain.request()
            if (!on || !asked.isHttps || asked.url.host != HOST || asked.method != "GET" || (asked.url.encodedPath !in paths && !(music && song.matches(asked.url.encodedPath)))) throw IOException("Not allowed")
            val answer = chain.proceed(asked.newBuilder().header("User-Agent", "Ngram").removeHeader("If-None-Match").build())
            // no more is read than a list of badges can take, whatever the server says
            val body = answer.peekBody(MOST + 1).bytes()
            val type = answer.body.contentType()
            answer.close()
            if (body.size > MOST) throw IOException("Too long")
            answer.newBuilder().body(body.toResponseBody(type)).build()
        }
        .build()

    /** A short line without hidden signs. Half of an emoji at its end would spoil the record of the badge on the phone. */
    internal fun words(text: String): String {
        val line = text.filter { !it.isISOControl() && (it.category != CharCategory.FORMAT || it == '\u200D') }.take(100)
        return line.filterIndexed { i, sign ->
            !sign.isSurrogate() ||
                sign.isHighSurrogate() && line.getOrNull(i + 1)?.isLowSurrogate() == true ||
                sign.isLowSurrogate() && line.getOrNull(i - 1)?.isHighSurrogate() == true
        }
    }

    /** Only what a badge needs: no rights, no music, and words without hidden signs. */
    fun safe(list: List<ProfileDTO>): List<ProfileDTO> {
        // only one's own badge may be changed, through the bot of exteraGram
        val own = (0 until UserConfig.MAX_ACCOUNT_COUNT).map { UserConfig.getInstance(it).clientUserId }.filter { it != 0L }
        return list.filter { it.id > 0 }.map { one -> safe(one, own) }
    }

    private fun safe(one: ProfileDTO, own: List<Long>) =
        one.copy(
            nowPlaying = null, canChangeBadge = one.canChangeBadge == true && one.id in own,
            badge = one.badge?.takeIf { it.documentId != 0L }?.let { badge ->
                badge.copy(text = badge.text?.let(::words))
            },
        )
}
