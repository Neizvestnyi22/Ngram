/*
 * This is the source code of Ngram for Android.
 * Licensed under the GNU GPL v. 3 or later.
 */
package org.ngram.extra

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import org.ngram.features.Feature
import org.ngram.features.Features
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.MessagesController
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.TLRPC
import java.util.Calendar

/**
 * The Premium status next to the name shows the charge of the phone, the hour or the day. It is asked of the server only
 * when the picture has to change, and it ends by itself if Ngram does not run for long.
 */
object LivingStatus : BroadcastReceiver() {
    const val OFF = 0
    const val BATTERY = 1
    const val HOUR = 2
    const val DAY = 3
    private const val LASTS = 12 * 3600

    private val CHARGE = longArrayOf(5260344793019491282, 5258186464579074221, 5258071685873054764, 5260222523890511053, 5258157864391850699)
    private val NUMBERS = longArrayOf(
        5260264816433472584, 5260265327534583763, 5260651835936518485, 5260549817578336584, 5260498664517842041, 5260224817403048639, 5260732040155803797, 5260317919409121391,
        5260258124874426849, 5260578971816339809, 5260209093527775236, 5260222090098814393, 5260364060242784018, 5260645183032175702, 5260720851766000295, 5260291123108163110,
        5260226930526957860, 5260731086673066070, 5260691865031716464, 5260748446930872658, 5260734522646900196, 5260598659946429346, 5260371022384767626, 5260283551080819324,
        5260275261793938229, 5260719790909075140, 5260377911512312137, 5260588021312436332, 5260310214237796067, 5260425783217796727, 5260561577198793263, 5260447378313358640,
    )

    private var listening = false
    private var charge = -1

    var mode: Int
        get() = ExtraConfig.int("living_status", OFF)
        set(value) {
            val account = UserConfig.selectedAccount
            if (mode == OFF && value != OFF) remember(account)
            ExtraConfig.put("living_status", value)
            ExtraConfig.put("living_status_owner", if (value == OFF) null else UserConfig.getInstance(account).clientUserId.toString())
            if (value == OFF) restore() else start()
        }

    private fun account(): Int {
        val owner = ExtraConfig.text("living_status_owner").toLongOrNull() ?: return -1
        return (0 until UserConfig.MAX_ACCOUNT_COUNT).firstOrNull { UserConfig.getInstance(it).isClientActivated && UserConfig.getInstance(it).clientUserId == owner } ?: -1
    }

    fun battery(percent: Int) = CHARGE[when { percent >= 81 -> 4; percent >= 61 -> 3; percent >= 41 -> 2; percent >= 21 -> 1; else -> 0 }]

    /** Called whenever the app comes to the front; the clock and the charge are heard from then on. */
    @JvmStatic
    fun start() {
        if (mode == OFF || !Features.on(Feature.LIVING_STATUS)) return
        if (!listening) {
            listening = true
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply { addAction(Intent.ACTION_TIME_TICK) }
            ApplicationLoader.applicationContext.registerReceiver(this, filter)
        }
        show()
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BATTERY_CHANGED) {
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            charge = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / scale
        }
        show()
    }

    private fun show() {
        if (mode == OFF || !Features.on(Feature.LIVING_STATUS)) return
        val account = account()
        if (account < 0 || !UserConfig.getInstance(account).isPremium) return
        val time = Calendar.getInstance()
        val wanted = when (mode) {
            BATTERY -> if (charge < 0) return else battery(charge)
            HOUR -> NUMBERS[time.get(Calendar.HOUR_OF_DAY)]
            else -> NUMBERS[time.get(Calendar.DAY_OF_MONTH)]
        }
        val now = (System.currentTimeMillis() / 1000).toInt()
        // sent again halfway, so that it does not end while the app lives
        if (ExtraConfig.text("living_status_shown") == wanted.toString() && ExtraConfig.int("living_status_until", 0) - now > LASTS / 2) return
        ExtraConfig.put("living_status_shown", wanted.toString())
        ExtraConfig.put("living_status_until", now + LASTS)
        send(account, wanted, now + LASTS)
    }

    private fun send(account: Int, document: Long, until: Int) = try {
        MessagesController.getInstance(account).updateEmojiStatus(
            if (document == 0L) TLRPC.TL_emojiStatusEmpty() else TLRPC.TL_emojiStatus().apply {
                document_id = document
                if (until > 0) {
                    flags = flags or 1
                    this.until = until
                }
            }
        )
    } catch (e: Exception) {
        FileLog.e(e)
    }

    private fun remember(account: Int) {
        val now = UserConfig.getInstance(account).currentUser?.emoji_status as? TLRPC.TL_emojiStatus
        ExtraConfig.put("living_status_before", now?.document_id?.toString())
        ExtraConfig.put("living_status_before_until", now?.until ?: 0)
    }

    /** Puts back what the user had chosen themself. */
    fun restore() {
        val account = account().takeIf { it >= 0 } ?: UserConfig.selectedAccount
        ExtraConfig.put("living_status_shown", null)
        if (!UserConfig.getInstance(account).isPremium) return
        val until = ExtraConfig.int("living_status_before_until", 0)
        val before = ExtraConfig.text("living_status_before").toLongOrNull() ?: 0L
        send(account, if (until != 0 && until < System.currentTimeMillis() / 1000) 0L else before, until)
    }
}
