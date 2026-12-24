/*

 This is the source code of exteraGram for Android.

 We do not and cannot prevent the use of our code,
 but be respectful and credit the original author.

 Copyright @exteraGram, 2022-2026

 Licensed under the GNU GPL v. 3 or later, with the additional terms
 in ADDITIONAL_TERMS.md at the root of the repository.

*/

package com.exteragram.messenger.plugins.utils

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.edit
import com.exteragram.messenger.plugins.Plugin
import com.exteragram.messenger.plugins.PluginsController
import com.exteragram.messenger.plugins.pip.PipController
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.FileLog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.LaunchActivity
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

/**
 * Notices plugins that keep a thread busy for more than five seconds. Runs around every hook call, so the usual path
 * takes no locks and starts no timers: a single check is armed while something runs and looks at all threads at once.
 */
class PluginsWatchdog(private val controller: PluginsController) {
    private class Execution(val pluginId: String, val outer: Execution?) {
        val depth: Int = if (outer == null) 0 else outer.depth + 1

        @Volatile
        var startedAt = System.nanoTime()

        @Volatile
        var frozen = false
    }

    private class Slot(val thread: Thread) {
        @Volatile
        var current: Execution? = null
    }

    private val slots = ConcurrentHashMap.newKeySet<Slot>()
    private val slot = object : ThreadLocal<Slot>() {
        override fun initialValue() = Slot(Thread.currentThread())
    }
    private val armed = AtomicBoolean()

    /** Guarded by itself. */
    private val frozenExecutions = HashSet<Execution>()

    @Volatile
    private var scheduler: ScheduledExecutorService? = null

    fun start() {
        val currentScheduler = scheduler
        if (currentScheduler != null && !currentScheduler.isShutdown) {
            return
        }

        armed.set(false)
        scheduler = ScheduledThreadPoolExecutor(1).apply {
            removeOnCancelPolicy = true
        }
    }

    fun stop() {
        scheduler?.shutdownNow()
        scheduler = null
        for (slot in slots) {
            slot.current = null
        }
        slots.clear()
        synchronized(frozenExecutions) {
            for (execution in frozenExecutions) {
                controller.plugins[execution.pluginId]?.setNotResponding(false)
            }
            frozenExecutions.clear()
        }
    }

    fun onPluginExecutionStarted(pluginId: String?) {
        if (pluginId == null || scheduler == null) {
            return
        }
        val slot = slot.get()!!
        val outer = slot.current?.takeIf { it.depth < MAX_DEPTH }
        slot.current = Execution(pluginId, outer)
        if (outer == null) {
            slots.add(slot)
        } else if (outer.frozen && outer.pluginId != pluginId) {
            // it has called something else, so it is alive
            thaw(outer)
        }
        arm(TIMEOUT)
    }

    fun onPluginExecutionFinished(pluginId: String) {
        val slot = slot.get()!!
        val current = slot.current ?: return
        var finished = current
        while (finished.pluginId != pluginId) {
            finished = finished.outer ?: return
        }
        val outer = finished.outer
        if (outer != null) {
            // the time of the inner call does not count for the outer one
            outer.startedAt = System.nanoTime()
        }
        slot.current = outer
        var execution: Execution? = current
        while (execution != null && execution !== outer) {
            if (execution.frozen) {
                thaw(execution)
            }
            execution = execution.outer
        }
        if (outer != null) {
            arm(TIMEOUT)
        }
    }

    private fun arm(delay: Long) {
        if (armed.get() || !armed.compareAndSet(false, true)) {
            return
        }
        try {
            scheduler?.schedule(::check, delay, TimeUnit.NANOSECONDS) ?: armed.set(false)
        } catch (_: RejectedExecutionException) {
            armed.set(false)
        }
    }

    private fun check() {
        // before looking: whoever starts later arms the next check
        armed.set(false)
        try {
            val now = System.nanoTime()
            var next = Long.MAX_VALUE
            for (slot in slots) {
                val execution = slot.current
                if (execution == null) {
                    if (!slot.thread.isAlive) {
                        slots.remove(slot)
                    }
                    continue
                }
                if (execution.frozen) {
                    continue
                }
                val left = TIMEOUT - (now - execution.startedAt)
                if (left > 0) {
                    next = minOf(next, left)
                } else {
                    freeze(slot, execution)
                }
            }
            if (next != Long.MAX_VALUE) {
                arm(next)
            }
        } catch (e: Exception) {
            FileLog.e(e)
        }
    }

    private fun freeze(slot: Slot, execution: Execution) {
        synchronized(frozenExecutions) {
            execution.frozen = true
            if (slot.current !== execution) {
                // finished in the meantime
                return
            }
            frozenExecutions.add(execution)
            val plugin = controller.plugins[execution.pluginId]
            if (plugin == null || plugin.isNotResponding()) {
                return
            }
            plugin.setNotResponding(true)
        }
        notifyChanged()
    }

    private fun thaw(execution: Execution) {
        synchronized(frozenExecutions) {
            execution.frozen = false
            if (!frozenExecutions.remove(execution) || frozenExecutions.any { it.pluginId == execution.pluginId }) {
                return
            }
            controller.plugins[execution.pluginId]?.setNotResponding(false)
        }
        notifyChanged()
    }

    private fun notifyChanged() {
        NotificationCenter.getGlobalInstance()
            .postNotificationNameOnUIThread(NotificationCenter.pluginIsNotResponding)
    }

    fun forceDisablePlugin(pluginId: String, activity: Activity?) {
        disablePluginPref(pluginId)
        restartApp(activity)
    }

    fun forceDeletePlugin(pluginId: String, activity: Activity?) {
        disablePluginPref(pluginId)
        PluginsController.setPluginPinned(pluginId, false)
        controller.cleanupPlugin(pluginId)
        try {
            PipController.uninstallDependencies(pluginId)
        } catch (e: Exception) {
            FileLog.e("Failed to uninstall dependencies for frozen plugin $pluginId", e)
        }
        controller.clearPluginSettingsPreferences(pluginId, true)
        File(controller.pluginsDir, "$pluginId.py").delete()
        controller.plugins.remove(pluginId)
        controller.notifyPluginsChanged()
        restartApp(activity)
    }

    private fun disablePluginPref(pluginId: String) {
        controller.preferences.edit {
            putBoolean(PluginsController.PREF_PLUGIN_ENABLED_KEY_PREFIX + pluginId, false)
        }
    }

    private fun restartApp(activity: Activity?) {
        AndroidUtilities.runOnUIThread({
            if (activity != null) {
                val pm: PackageManager = activity.packageManager
                val intent: Intent? = pm.getLaunchIntentForPackage(activity.packageName)
                activity.finishAffinity()
                if (intent != null) {
                    activity.startActivity(intent)
                }
            }
            exitProcess(0)
        }, 200)
    }

    companion object {
        private val TIMEOUT = TimeUnit.SECONDS.toNanos(5)
        private const val MAX_DEPTH = 64

        @JvmStatic
        fun showNotRespondingAlert(plugin: Plugin) {
            val fragment = LaunchActivity.getSafeLastFragment() ?: return
            val activity = fragment.parentActivity
            val builder = AlertDialog.Builder(activity, fragment.resourceProvider)
                .setTitle(
                    LocaleController.formatString(
                        R.string.PluginIsNotRespondingAlert,
                        plugin.getName()
                    )
                )
                .setItems(
                    arrayOf(
                        LocaleController.getString(R.string.WaitMore),
                        LocaleController.getString(R.string.Disable),
                        LocaleController.getString(R.string.Delete)
                    ),
                    intArrayOf(
                        R.drawable.msg_recent,
                        R.drawable.msg_block,
                        R.drawable.msg_delete
                    )
                ) { _, which ->
                    if (which == 1) {
                        PluginsController.getInstance().watchdog.forceDisablePlugin(
                            plugin.getId(),
                            activity
                        )
                    } else if (which == 2) {
                        PluginsController.getInstance().watchdog.forceDeletePlugin(
                            plugin.getId(),
                            activity
                        )
                    }
                }

            val dialog = builder.create()
            dialog.show()
            dialog.setItemColor(
                dialog.itemsCount - 1,
                Theme.getColor(Theme.key_text_RedBold),
                Theme.getColor(Theme.key_text_RedRegular)
            )
        }
    }
}