package pl.foxsoftware.batterywatch.doze

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import pl.foxsoftware.batterywatch.data.DozePrefs
import pl.foxsoftware.batterywatch.data.ShizukuShell
import pl.foxsoftware.batterywatch.domain.DozeParser
import pl.foxsoftware.batterywatch.overlay.LiveMonitorService
import java.util.concurrent.TimeUnit

/**
 * Zero-polling one-shot recovery for EnforceDozeService after Recents swipe / OEM task kill.
 * Uses exponential backoff (`2s -> 10s -> 30s -> 60s`) so a hostile ROM can never trigger a
 * battery-draining restart loop.
 */
object EnforceDozeKeepAlive {
    private const val ACTION_RESTART = "pl.foxsoftware.batterywatch.RESTART_ENFORCE_DOZE"
    private const val WORK_NAME = "enforce-doze-keepalive"
    private const val REQ_CODE = 218

    fun schedule(context: Context, reason: String) {
        val prefs = DozePrefs(context)
        if (!prefs.enabled && !prefs.autoCloseEnabled) return

        val nowWall = System.currentTimeMillis()
        // If the previous run lasted under 2 minutes, increment rapid-kill backoff.
        val lastedMs = if (prefs.lastServiceStartTs > 0L) nowWall - prefs.lastServiceStartTs else Long.MAX_VALUE
        val kills = if (lastedMs < 2 * 60_000L) (prefs.rapidKillCount + 1).coerceAtMost(10) else 0
        prefs.rapidKillCount = kills
        val delayMs = DozeParser.recoveryDelayMs(kills)

        // 1. Primary one-shot wakeup via AlarmManager (survives Recents removal on OriginOS 7).
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = pendingIntent(context, reason)
        if (am != null) {
            runCatching {
                am.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + delayMs,
                    pi,
                )
            }
        }

        // 2. Secondary safety net via WorkManager (survives process death & OEM broadcast throttling).
        val req = OneTimeWorkRequestBuilder<EnforceDozeKeepAliveWorker>()
            .setInitialDelay(maxOf(delayMs, 5_000L), TimeUnit.MILLISECONDS)
            .build()
        runCatching {
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, req)
        }
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        am?.cancel(pendingIntent(context, "cancel"))
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME) }
    }

    internal fun restoreNow(context: Context): Boolean {
        val prefs = DozePrefs(context)
        val needed = prefs.enabled ||
            prefs.autoCloseEnabled ||
            (prefs.enforceRestrictedOnScreenOff && prefs.enforcedRestrictedPackages.isNotEmpty())
        if (!needed) return true

        LiveMonitorService.sync(context)
        val started = EnforceDozeService.start(context)
        if (!started) {
            DozeNotifier.notifyDozeTurnedOff(
                context,
                "EnforceDoze was turned off by phone",
                "OriginOS blocked automatic recovery. Tap Restore or lock AritraBatt in Recents.",
            )
        } else if (prefs.enabled && !ShizukuShell.hasPermission()) {
            DozeNotifier.notifyDozeTurnedOff(
                context,
                "EnforceDoze paused — Shizuku stopped",
                "Shizuku permission was lost on this phone. Re-grant access in Settings to resume Deep Doze.",
            )
        }
        return started
    }

    private fun pendingIntent(context: Context, reason: String): PendingIntent {
        val intent = Intent(context, EnforceDozeRestartReceiver::class.java)
            .setAction(ACTION_RESTART)
            .putExtra("reason", reason)
        return PendingIntent.getBroadcast(
            context,
            REQ_CODE,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

class EnforceDozeRestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        EnforceDozeKeepAlive.restoreNow(context.applicationContext)
    }
}

class EnforceDozeKeepAliveWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!EnforceDozeService.running.value) {
            EnforceDozeKeepAlive.restoreNow(applicationContext)
        }
        return Result.success()
    }
}
