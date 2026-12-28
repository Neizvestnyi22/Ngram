/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import org.json.JSONObject
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.LocaleController.formatString
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.R
import org.telegram.messenger.SharedConfig

/** Measures of the connection and what is known about the phone. Everything here runs only after a tap. */
object Net {
    private const val SPEED = "https://speed.cloudflare.com/"
    private const val LONGEST = 8000L
    private const val MOST_DOWN = 60_000_000L
    private const val MOST_UP = 20_000_000L

    class Place(val address: String, val rows: List<Pair<Int, String>>)
    class Site(val code: Int, val ms: Long, val end: String, val until: Long)

    private fun open(address: String, set: HttpURLConnection.() -> Unit = {}) = (URL(address).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8000
        readTimeout = 8000
        setRequestProperty("User-Agent", "Mozilla/5.0")
        useCaches = false
        set()
    }

    /** Megabits a second: [show] is told how it goes, the answer is the best steady half of the time. */
    fun down(stopped: () -> Boolean, show: (Double) -> Unit) = flow(MOST_DOWN, stopped, show) { count, more ->
        val connection = open(SPEED + "__down?bytes=20000000")
        try {
            connection.inputStream.use { input ->
                val buffer = ByteArray(64 * 1024)
                while (more()) {
                    val got = input.read(buffer)
                    if (got < 0) break
                    count(got)
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    fun up(stopped: () -> Boolean, show: (Double) -> Unit) = flow(MOST_UP, stopped, show) { count, more ->
        val connection = open(SPEED + "__up") {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/octet-stream")
            setFixedLengthStreamingMode(5_000_000)
        }
        try {
            val piece = ByteArray(32 * 1024).also { java.util.Random().nextBytes(it) }
            connection.outputStream.use { out ->
                var left = 5_000_000
                while (left > 0 && more()) {
                    val now = minOf(left, piece.size)
                    out.write(piece, 0, now)
                    left -= now
                    count(now)
                }
                if (left == 0) connection.responseCode
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun flow(most: Long, stopped: () -> Boolean, show: (Double) -> Unit, work: (count: (Int) -> Unit, more: () -> Boolean) -> Unit): Double {
        val all = AtomicLong()
        val began = SystemClock.elapsedRealtime()
        val more = { !stopped() && all.get() < most && SystemClock.elapsedRealtime() - began < LONGEST }
        var wrong: Exception? = null
        val hands = List(4) {
            thread(name = "ngram-net") {
                try {
                    while (more()) work({ count -> all.addAndGet(count.toLong()) }, more)
                } catch (e: Exception) {
                    // a line that was cut in the middle has been counted; only when nothing came is it a failure
                    if (more()) wrong = e
                }
            }
        }
        val marks = ArrayList<LongArray>().apply { add(longArrayOf(began, 0)) }
        while (hands.any { it.isAlive } && more()) {
            Thread.sleep(200)
            marks.add(longArrayOf(SystemClock.elapsedRealtime(), all.get()))
            val from = marks[maxOf(0, marks.size - 6)]
            show(rate(from, marks.last()))
        }
        hands.forEach { it.join(1000) }
        marks.add(longArrayOf(SystemClock.elapsedRealtime(), all.get()))
        if (all.get() == 0L) throw wrong ?: java.io.IOException("no data")
        // the beginning, while the connection is only gathering speed, does not count
        val half = marks.size / 2
        return if (marks.size < 5) rate(marks.first(), marks.last()) else (0..marks.size - 1 - half).maxOf { rate(marks[it], marks[it + half]) }
    }

    private fun rate(from: LongArray, to: LongArray) = (to[1] - from[1]) * 8.0 / 1000 / maxOf(1, to[0] - from[0])

    /** What is known about [address], or about the own one when it is empty. */
    fun place(address: String): Place? {
        val json = JSONObject(open("https://ipwho.is/" + java.net.URLEncoder.encode(address, "UTF-8")).run {
            try {
                inputStream.bufferedReader().readText()
            } finally {
                disconnect()
            }
        })
        if (!json.optBoolean("success")) return null
        val line = json.optJSONObject("connection")
        val zone = json.optJSONObject("timezone")
        return Place(
            json.optString("ip"),
            listOf(
                R.string.NgramNetCountry to json.optString("country"),
                R.string.NgramNetCity to listOf(json.optString("city"), json.optString("region")).filter { it.isNotEmpty() }.distinct().joinToString(", "),
                R.string.NgramNetProvider to line?.optString("isp").orEmpty().ifEmpty { line?.optString("org").orEmpty() },
                R.string.NgramNetZone to listOf(zone?.optString("id").orEmpty(), zone?.optString("utc").orEmpty()).filter { it.isNotEmpty() }.joinToString(" "),
            ).filter { it.second.isNotEmpty() },
        )
    }

    fun site(address: String): Site {
        val url = if ("://" in address) address else "https://$address"
        val began = SystemClock.elapsedRealtime()
        val connection = open(url) { requestMethod = "HEAD" }
        try {
            var code = connection.responseCode
            val ms = SystemClock.elapsedRealtime() - began
            val until = ((connection as? javax.net.ssl.HttpsURLConnection)?.serverCertificates?.firstOrNull() as? java.security.cert.X509Certificate)?.notAfter?.time ?: 0
            // some sites know no HEAD
            if (code == 405 || code == 501) code = open(url).run { try { responseCode } finally { disconnect() } }
            return Site(code, ms, connection.url.toString(), until)
        } finally {
            connection.disconnect()
        }
    }

    fun way(context: Context): String {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val has = manager.activeNetwork?.let(manager::getNetworkCapabilities) ?: return getString(R.string.NgramNetOffline)
        val names = ArrayList<String>()
        if (has.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) names.add("Wi-Fi")
        if (has.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) names.add(getString(R.string.NetworkUsageMobileTab))
        if (has.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) names.add("Ethernet")
        if (has.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) names.add("VPN")
        if (SharedConfig.isProxyEnabled()) names.add(getString(R.string.NgramNetProxy))
        return names.joinToString(" · ")
    }

    fun local(): String = try {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }.flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address }?.hostAddress.orEmpty()
    } catch (e: java.net.SocketException) {
        ""
    }

    private fun free(free: Long, all: Long) = formatString(R.string.NgramNetFree, AndroidUtilities.formatFileSize(free, true, false), AndroidUtilities.formatFileSize(all, true, false))

    /** The rows about the phone; nothing that could be used to tell one phone from another of the same model. */
    fun phone(context: Context): List<Pair<Int, String>> {
        val memory = ActivityManager.MemoryInfo().also { (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it) }
        val disk = StatFs(Environment.getDataDirectory().path)
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / maxOf(1, it.getIntExtra(BatteryManager.EXTRA_SCALE, 100)) }
        val warm = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val chip = if (Build.VERSION.SDK_INT >= 31) listOf(Build.SOC_MANUFACTURER, Build.SOC_MODEL).filter { it != Build.UNKNOWN }.joinToString(" ").ifEmpty { Build.HARDWARE } else Build.HARDWARE
        val metrics = context.resources.displayMetrics
        val size = AndroidUtilities.getRealScreenSize()
        return listOf(
            R.string.NgramNetModel to (if (Build.MODEL.startsWith(Build.MANUFACTURER, true)) Build.MODEL else Build.MANUFACTURER.replaceFirstChar(Char::uppercase) + " " + Build.MODEL),
            R.string.NgramNetSystem to "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")",
            R.string.NgramNetChip to chip + " · " + Runtime.getRuntime().availableProcessors() + " × " + Build.SUPPORTED_ABIS.firstOrNull().orEmpty(),
            R.string.NgramNetMemory to free(memory.availMem, memory.totalMem),
            R.string.NgramNetStorage to free(disk.availableBytes, disk.totalBytes),
            R.string.NgramNetScreen to "${size.x} × ${size.y}, ${metrics.densityDpi} dpi, ${AndroidUtilities.screenRefreshRate.toInt()} Hz",
            R.string.NgramNetBattery to (level?.let { "$it%" }.orEmpty() + if (warm > 0) " · ${warm / 10} °C" else ""),
        )
    }
}
