/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import org.json.JSONObject
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.AndroidUtilities.dp
import org.telegram.messenger.FileLog
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.sin
import kotlin.random.Random

/** Snow, rain or stars over the wallpaper of chats: as chosen, or as it is now in the city that the user has written. */
object Sky {
    enum class Kind(val title: Int) {
        CITY(R.string.NgramSkyCity), SNOW(R.string.NgramSkySnow), RAIN(R.string.NgramSkyRain), STARS(R.string.NgramSkyStars), LEAVES(R.string.NgramSkyLeaves)
    }

    private const val HOUR = 60 * 60 * 1000L

    var kind: Kind
        get() = Kind.entries.getOrElse(ExtraConfig.int("sky", Kind.SNOW.ordinal)) { Kind.SNOW }
        set(value) { ExtraConfig.put("sky", value.ordinal); drawn = null }
    val city get() = ExtraConfig.text("sky_city", "")
    var amount: Int
        get() = ExtraConfig.int("sky_amount", 40)
        set(value) { ExtraConfig.put("sky_amount", value) }

    @Volatile private var drawn: Kind? = null
    @Volatile private var asking = false
    private var tried = 0L

    /** What to draw now; null when the weather is plain or not known. */
    private fun now(): Kind? {
        val chosen = kind
        if (chosen != Kind.CITY) return chosen
        val at = System.currentTimeMillis()
        if (city.isNotEmpty() && !asking && at - ExtraConfig.long("sky_time", 0) > HOUR && at - tried > 10 * 60 * 1000) {
            asking = true
            tried = at
            Utilities.globalQueue.postRunnable { try { ask() } catch (e: Exception) { FileLog.e(e) } finally { asking = false } }
        }
        if (at - ExtraConfig.long("sky_time", 0) > 6 * HOUR) return null
        return Kind.entries.getOrNull(ExtraConfig.int("sky_now", -1))
    }

    private fun get(address: String): JSONObject {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10000
            connection.readTimeout = 10000
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw java.io.IOException("Weather answered ${connection.responseCode}")
            return JSONObject(connection.inputStream.use { stream -> stream.bufferedReader().readText().take(200_000) })
        } finally {
            connection.disconnect()
        }
    }

    /** Only the name of the city goes to the open weather service, no account and no place of the phone. */
    private fun find(name: String): Pair<Double, Double>? =
        get("https://geocoding-api.open-meteo.com/v1/search?count=1&name=" + URLEncoder.encode(name, "UTF-8")).optJSONArray("results")?.optJSONObject(0)?.let { it.getDouble("latitude") to it.getDouble("longitude") }

    private fun ask() {
        val (north, east) = find(city) ?: return
        val now = get("https://api.open-meteo.com/v1/forecast?latitude=$north&longitude=$east&current=weather_code,is_day").getJSONObject("current")
        val code = now.getInt("weather_code")
        val kind = when {
            code in 71..77 || code in 85..86 -> Kind.SNOW
            code in 51..67 || code in 80..82 || code >= 95 -> Kind.RAIN
            now.getInt("is_day") == 0 && code <= 2 -> Kind.STARS
            else -> null
        }
        ExtraConfig.put("sky_now", kind?.ordinal ?: -1)
        ExtraConfig.put("sky_time", System.currentTimeMillis())
    }

    fun setCity(name: String, done: (Boolean) -> Unit) = Utilities.globalQueue.postRunnable {
        val found = try { find(name) != null } catch (e: Exception) { FileLog.e(e); false }
        if (found) {
            ExtraConfig.put("sky_city", name)
            ExtraConfig.put("sky_time", 0L)
            tried = 0
        }
        AndroidUtilities.runOnUIThread { done(found) }
    }

    private class Bit(var x: Float, var y: Float, val speed: Float, val size: Float, val phase: Float, val color: Int)

    /** One for each background. */
    /** [always] is for a preview: also while it is off. */
    class Painter(private val always: Boolean = false) {
        private val bits = ArrayList<Bit>()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        private var kind: Kind? = null
        private var last = 0L
        private var looked = 0L
        private var wanted: Kind? = null

        fun draw(view: View, canvas: Canvas) {
            val time = SystemClock.uptimeMillis()
            if (time - looked > 1000 || looked == 0L) {
                looked = time
                wanted = if (always || Features.on(Feature.SKY)) now() else null
            }
            val now = wanted ?: return bits.clear()
            val width = view.measuredWidth.toFloat()
            val height = view.measuredHeight.toFloat()
            if (width <= 0 || height <= 0) return
            if (kind != now) { bits.clear(); kind = now }
            val many = (amount.coerceIn(5, 100) * if (now == Kind.LEAVES) .4f else 1f).toInt().coerceAtLeast(3)
            while (bits.size < many) bits.add(Bit(Random.nextFloat() * width, Random.nextFloat() * height, .6f + Random.nextFloat() * .8f, .6f + Random.nextFloat() * .8f, Random.nextFloat() * 6.28f, LEAVES[Random.nextInt(LEAVES.size)]))
            while (bits.size > many) bits.removeAt(bits.size - 1)
            val passed = (time - last).coerceIn(0, 60) / 1000f
            last = time
            for (bit in bits) when (now) {
                Kind.SNOW -> {
                    bit.y += dp(38f) * bit.speed * passed
                    bit.x += sin(time / 900f + bit.phase) * dp(9f) * passed
                    paint.color = 0xC8FFFFFF.toInt()
                    canvas.drawCircle(bit.x, bit.y, dp(1.8f) * bit.size, paint)
                }
                Kind.RAIN -> {
                    bit.y += dp(420f) * bit.speed * passed
                    bit.x -= dp(50f) * bit.speed * passed
                    paint.color = 0x78BFD9FF
                    paint.strokeWidth = dp(1f) * bit.size
                    canvas.drawLine(bit.x, bit.y, bit.x + dp(1.6f), bit.y - dp(13f) * bit.size, paint)
                }
                Kind.LEAVES -> {
                    bit.y += dp(30f) * bit.speed * passed
                    bit.x += sin(time / 700f + bit.phase) * dp(26f) * passed
                    paint.color = bit.color
                    canvas.save()
                    canvas.rotate((time / 12f * bit.speed + bit.phase * 57f) % 360f, bit.x, bit.y)
                    canvas.scale(1f, .45f + .3f * sin(time / 500f + bit.phase), bit.x, bit.y)
                    canvas.drawOval(bit.x - dp(5f) * bit.size, bit.y - dp(3.4f) * bit.size, bit.x + dp(5f) * bit.size, bit.y + dp(3.4f) * bit.size, paint)
                    canvas.restore()
                }
                else -> {
                    paint.color = 0xFFFFFFFF.toInt()
                    paint.alpha = (110 + 110 * sin(time / 800f * bit.speed + bit.phase)).toInt().coerceIn(0, 255)
                    canvas.drawCircle(bit.x, bit.y, dp(1.1f) * bit.size, paint)
                    paint.alpha = 255
                }
            }
            for (bit in bits) {
                if (bit.y > height + dp(16f)) { bit.y = -dp(12f).toFloat(); bit.x = Random.nextFloat() * (width + dp(40f)) }
                if (bit.x < -dp(12f)) bit.x = width + dp(8f) else if (bit.x > width + dp(44f)) bit.x = 0f
            }
            view.postInvalidateDelayed(if (now == Kind.STARS) 50 else 16)
        }
    }

    private val LEAVES = intArrayOf(0xD0D9822B.toInt(), 0xD0C4532D.toInt(), 0xD0E3B23C.toInt(), 0xD0A8652A.toInt())
}
