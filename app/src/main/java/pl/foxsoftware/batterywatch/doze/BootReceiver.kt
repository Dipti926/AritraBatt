package pl.foxsoftware.batterywatch.doze

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import pl.foxsoftware.batterywatch.charging.ChargingTrigger
import pl.foxsoftware.batterywatch.data.HistoryWorker
import pl.foxsoftware.batterywatch.overlay.LiveMonitorService

/**
 * Restores background automation (EnforceDoze, restricted-app blocking, charging trigger,
 * and history sampling) after device reboot or app update.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            HistoryWorker.schedule(context)
            ChargingTrigger.arm(context)
            LiveMonitorService.sync(context)
            EnforceDozeService.sync(context)
            runCatching { pl.foxsoftware.batterywatch.widgets.WidgetUpdater.updateAll(context) }
        }
    }
}
