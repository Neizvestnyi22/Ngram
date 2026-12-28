/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.watch

import android.os.SystemClock
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import org.telegram.messenger.Utilities
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import kotlin.math.abs

/**
 * One clock for all phones: the time of public time servers, so that "play from 1:20 at 12:00:03.500" means the same moment
 * everywhere, however long the message with it was on its way. The clocks of phones themselves may differ by seconds.
 */
object Clock {
    private const val EPOCH = 2_208_988_800L // from 1900, where the protocol counts from, to 1970
    private val SERVERS = listOf("time.google.com", "time.cloudflare.com", "pool.ntp.org")

    /** What to add to the time since the phone was started. */
    @Volatile
    private var shift = System.currentTimeMillis() - SystemClock.elapsedRealtime()

    /** Half of the way there and back: the clock is not off by more. Below zero: no server has answered. */
    @Volatile
    var error = -1
        private set
    private var asked = 0L

    fun now() = SystemClock.elapsedRealtime() + shift

    class Sample(val offset: Long, val trip: Long)

    /** [sent] and [got] by the own clock, [received] and [answered] by the server's. */
    fun sample(sent: Long, received: Long, answered: Long, got: Long) = Sample(((received - sent) + (answered - got)) / 2, (got - sent) - (answered - received))

    fun millis(seconds: Long, part: Long) = (seconds - EPOCH) * 1000 + ((part * 1000) ushr 32)

    fun tune(done: () -> Unit) {
        if (error >= 0 && SystemClock.elapsedRealtime() - asked < 600_000) return done()
        Utilities.externalNetworkQueue.postRunnable {
            val best = SERVERS.firstNotNullOfOrNull { ask(it) }
            if (best != null) {
                shift = best.offset
                error = (best.trip / 2).toInt()
                asked = SystemClock.elapsedRealtime()
            }
            AndroidUtilities.runOnUIThread(done)
        }
    }

    /** The quickest of several answers is the most exact one. */
    private fun ask(server: String): Sample? = try {
        DatagramSocket().use { socket ->
            socket.soTimeout = 1500
            val address = InetAddress.getByName(server)
            (0 until 5).mapNotNull {
                try {
                    val packet = ByteArray(48).also { it[0] = 0x23 } // version 4, a client
                    val sent = SystemClock.elapsedRealtime()
                    socket.send(DatagramPacket(packet, 48, address, 123))
                    socket.receive(DatagramPacket(packet, 48))
                    val got = SystemClock.elapsedRealtime()
                    val time = ByteBuffer.wrap(packet)
                    fun at(place: Int) = millis(time.getInt(place).toLong() and 0xffffffffL, time.getInt(place + 4).toLong() and 0xffffffffL)
                    if (packet[1].toInt() == 0 || time.getInt(40) == 0) null else sample(sent, at(32), at(40), got).takeIf { it.trip in 0..1500 }
                } catch (e: java.net.SocketTimeoutException) {
                    null
                }
            }.minByOrNull { it.trip }
        }
    } catch (e: Exception) {
        FileLog.e(e)
        null
    }
}

/** Where everybody is: at [pos] at the moment [at] of the common clock, going on with [speed] if it [plays]. */
class Beat(val step: Int, val at: Long, val pos: Long, val speed: Float, val plays: Boolean) {
    /** Before [at] everybody stands ready at [pos]. */
    fun position(now: Long): Long = if (plays && now > at) pos + ((now - at) * speed.toDouble()).toLong() else pos

    fun newer(other: Beat?) = other == null || step > other.step || step == other.step && at > other.at

    fun list() = listOf(step.toLong(), at, pos, (speed * 100).toInt().toLong(), if (plays) 1L else 0L)

    companion object {
        /** Nothing from a message is taken as it is: a wrong number must not stop the player or run away with it. */
        fun of(all: List<Long>, now: Long): Beat? {
            if (all.size != 5) return null
            val (step, at, pos, speed, plays) = all
            if (step !in 0..1_000_000 || abs(at - now) > 48L * 3600_000 || pos !in 0..48L * 3600_000) return null
            return Beat(step.toInt(), at, pos, speed.coerceIn(50, 200) / 100f, plays == 1L)
        }
    }
}

/** How a player that is off by [drift] gets back: small steps by speed, which nobody hears, big ones by a jump. */
object Pace {
    const val JUMP = 700L
    const val FINE = 20L

    sealed interface Step
    class Speed(val value: Float) : Step
    object Jump : Step

    /** [drift] above zero: the player is ahead. */
    fun step(drift: Long, speed: Float): Step = when {
        abs(drift) > JUMP -> Jump
        abs(drift) <= FINE -> Speed(speed)
        else -> Speed(speed * (1f - (drift / 2000f).coerceIn(-.06f, .06f)))
    }

    /** For players that know only big steps of speed: for how long to go faster or slower by a quarter. 0: leave it. */
    fun burst(drift: Long): Long = if (abs(drift) < 120) 0 else (abs(drift) * 4).coerceAtMost(3000)
}
