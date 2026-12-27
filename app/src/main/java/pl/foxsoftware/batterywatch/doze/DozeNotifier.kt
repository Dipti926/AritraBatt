package pl.foxsoftware.batterywatch.doze

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import pl.foxsoftware.batterywatch.MainActivity
import pl.foxsoftware.batterywatch.R
import pl.foxsoftware.batterywatch.data.BatteryAppPrefs
import pl.foxsoftware.batterywatch.data.DeviceReader
import pl.foxsoftware.batterywatch.data.DozeDb
import pl.foxsoftware.batterywatch.data.DozePrefs
import pl.foxsoftware.batterywatch.data.HistoryDb
import pl.foxsoftware.batterywatch.domain.BatteryMath
import pl.foxsoftware.batterywatch.domain.BatteryTopologyDetector
import pl.foxsoftware.batterywatch.domain.OvernightReportBuilder
import pl.foxsoftware.batterywatch.domain.TopologyInput
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Lightweight zero-polling notification helper for:
 * 1. One-shot alert ONLY when EnforceDoze is stopped/disabled by the phone or loses Shizuku access.
 * 2. Detailed morning overnight battery drain report (Doze ON/OFF, wakelocks, resisting apps, mAh & %/h).
 *
 * Uses its own notification group (`aritrabatt_alerts`) so alerts never stack onto or hide
 * the Live Battery Monitor notification (`aritrabatt_live`).
 */
object DozeNotifier {

    const val CHANNEL_ALERTS = "doze_alerts"
    const val CHANNEL_MORNING = "morning_report"
    const val CHANNEL_CALIBRATION = "calibration_reminder"
    private const val GROUP_ALERTS = "aritrabatt_alerts"
    private const val ALERT_DOZE_OFF_ID = 213
    private const val MORNING_REPORT_ID = 214
    private const val CALIBRATION_REMINDER_ID = 215
    private const val DOZE_OFF_COOLDOWN_MS = 15 * 60_000L

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ALERTS,
                "EnforceDoze System Alerts",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Alerts only when the system stops EnforceDoze or revokes Shizuku access"
                setShowBadge(true)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_MORNING,
                "Morning Overnight Report",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Detailed overnight battery drain, Deep Doze time, wakelocks & background apps"
                setShowBadge(false)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_CALIBRATION,
                "Weekly Health Calibration Reminder",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Reminds once a week to charge from below 15% to 100% (≥85%) for accurate battery health"
                setShowBadge(false)
            },
        )
    }

    /** Posts a one-shot alert when the phone turns off EnforceDoze (rate-limited to avoid spam). */
    fun notifyDozeTurnedOff(context: Context, title: String, body: String) {
        val prefs = DozePrefs(context)
        if (!prefs.enabled) return
        val now = System.currentTimeMillis()
        if (now - prefs.dozeOffAlertShownAt < DOZE_OFF_COOLDOWN_MS) return
        prefs.dozeOffAlertShownAt = now

        createChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val openSettings = PendingIntent.getActivity(
            context, 213,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, 4),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val restoreIntent = Intent(context, EnforceDozeService::class.java)
            .setAction(EnforceDozeService.ACTION_RESTORE)
        val restore = PendingIntent.getService(
            context, 214,
            restoreIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_tab_health)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setGroup(GROUP_ALERTS)
            .setAutoCancel(true)
            .setContentIntent(openSettings)
            .addAction(Notification.Action.Builder(null, "Restore", restore).build())
            .build()
        runCatching { nm.notify(ALERT_DOZE_OFF_ID, n) }
    }

    /** Clears any lingering "EnforceDoze was turned off" alert once protection is healthy again. */
    fun clearDozeTurnedOffAlert(context: Context) {
        DozePrefs(context).dozeOffAlertShownAt = 0L
        context.getSystemService(NotificationManager::class.java)?.cancel(ALERT_DOZE_OFF_ID)
    }

    /**
     * Checks once per local morning (piggybacking on screen-on or the existing 15-min HistoryWorker —
     * zero extra alarms or wakeups) and posts the detailed overnight drain report.
     *
     * @return true if a report notification was posted.
     */
    fun maybeSendMorningReport(context: Context, forcePreview: Boolean = false): Boolean {
        val dozePrefs = DozePrefs(context)
        if (!forcePreview && !dozePrefs.morningReportEnabled) return false

        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val dayKey = "%04d-%02d-%02d".format(
            Locale.US,
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
        )
        if (!forcePreview) {
            if (!OvernightReportBuilder.isMorningWindow(hour)) return false
            if (dozePrefs.lastMorningReportDay == dayKey) return false
        }

        val now = System.currentTimeMillis()
        val lookbackStart = now - 16 * 3_600_000L
        val dozeDb = DozeDb(context)
        val historyDb = HistoryDb(context)
        val appPrefs = BatteryAppPrefs(context)
        val live = runCatching { DeviceReader(context).live() }.getOrNull()

        val sessions = runCatching {
            dozeDb.sessions(40).filter { it.endTs >= lookbackStart }
        }.getOrDefault(emptyList())
        val events = runCatching {
            dozeDb.events(150).filter { it.timestamp >= lookbackStart }
        }.getOrDefault(emptyList())
        val samples = runCatching {
            historyDb.since(now - if (forcePreview) 72 * 3_600_000L else 18 * 3_600_000L)
        }.getOrDefault(emptyList())

        val topo = BatteryTopologyDetector.detect(
            TopologyInput(
                manufacturer = Build.MANUFACTURER,
                model = Build.MODEL,
                device = Build.DEVICE,
                product = Build.PRODUCT,
                buildDisplay = Build.DISPLAY,
                levelPct = live?.levelPct ?: 50,
                voltageMv = live?.voltageMv ?: 0,
                chargeCounterUah = live?.chargeCounterUah,
                userMode = appPrefs.topologyMode,
                userDesignCapacityMah = appPrefs.designCapacityOverrideMah.takeIf { it > 0 },
            ),
        )

        val historyOvernight = buildTrueOvernightDrain(
            context = context,
            samples = samples,
            capacityMah = topo.designCapacityMah,
            now = now,
            liveLevelPct = live?.levelPct,
            strictNightOnly = !forcePreview,
        )
        val clockFmt = SimpleDateFormat("h:mm a", Locale.getDefault())
        val report = OvernightReportBuilder.build(
            pl.foxsoftware.batterywatch.domain.OvernightReportInput(
                dozeSessions = sessions,
                dozeEvents = events,
                historyOvernight = historyOvernight,
                capacityMah = topo.designCapacityMah,
                clockFormatter = { ts -> clockFmt.format(Date(ts)) },
                minWindowMs = 3 * 3_600_000L,
                allowShortPreview = forcePreview,
                strictNightOnly = !forcePreview,
            ),
        ) ?: return false

        createChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        val openUsage = PendingIntent.getActivity(
            context, 215,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, 2),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(context, CHANNEL_MORNING)
            .setSmallIcon(R.drawable.ic_tab_usage)
            .setContentTitle(report.title)
            .setContentText(report.summary)
            .setStyle(Notification.BigTextStyle().bigText(report.bigText).setBigContentTitle(report.title))
            .setGroup(GROUP_ALERTS)
            .setAutoCancel(true)
            .setContentIntent(openUsage)
            .build()
        runCatching { nm.notify(MORNING_REPORT_ID, n) }
        if (!forcePreview) {
            dozePrefs.lastMorningReportDay = dayKey
        }
        return true
    }

    /**
     * Reminds the user once per week (during daytime 08:00–20:59, zero extra wakeups) to perform a
     * full <15% -> 100% (>=85%) calibration charge for accurate Real Battery Health.
     */
    fun maybeSendWeeklyCalibrationReminder(context: Context): Boolean {
        val appPrefs = BatteryAppPrefs(context)
        if (!appPrefs.calibrationReminderEnabled) return false

        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        if (hour !in 8..20) return false

        val now = System.currentTimeMillis()
        if (!pl.foxsoftware.batterywatch.domain.BatteryMath.isWeeklyCalibrationReminderDue(
                nowTs = now,
                lastCalibrationTs = appPrefs.lastFullChargeCalibrationTs,
                lastReminderTs = appPrefs.lastCalibrationReminderTs,
            )
        ) {
            return false
        }

        createChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        val openHealth = PendingIntent.getActivity(
            context, 216,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, 0),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val body = "Discharge below 15% and charge uninterrupted to 100% (≥85%) so Real Battery Health stays accurate. Quick top-ups are ignored."
        val n = Notification.Builder(context, CHANNEL_CALIBRATION)
            .setSmallIcon(R.drawable.ic_tab_health)
            .setContentTitle("Weekly battery health calibration")
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setGroup(GROUP_ALERTS)
            .setAutoCancel(true)
            .setContentIntent(openHealth)
            .build()
        runCatching { nm.notify(CALIBRATION_REMINDER_ID, n) }
        appPrefs.lastCalibrationReminderTs = now
        return true
    }

    /**
     * Computes true overnight drain from the exact minute the user put the phone down at night
     * (SCREEN_NON_INTERACTIVE) until the morning wake-up (SCREEN_INTERACTIVE, prioritizing >= 7 AM)
     * using zero-shell UsageStatsManager events, falling back to HistoryDb night-window detection.
     */
    private fun buildTrueOvernightDrain(
        context: Context,
        samples: List<pl.foxsoftware.batterywatch.data.Sample>,
        capacityMah: Int,
        now: Long,
        liveLevelPct: Int?,
        strictNightOnly: Boolean,
    ): pl.foxsoftware.batterywatch.domain.OvernightDrainResult? {
        val usm = context.getSystemService(android.app.usage.UsageStatsManager::class.java)
        val screenEvents = runCatching {
            val evs = usm?.queryEvents(now - 18 * 3_600_000L, now) ?: return@runCatching emptyList()
            val list = mutableListOf<Pair<Long, Boolean>>()
            val e = android.app.usage.UsageEvents.Event()
            while (evs.hasNextEvent()) {
                evs.getNextEvent(e)
                when (e.eventType) {
                    android.app.usage.UsageEvents.Event.SCREEN_INTERACTIVE -> list += e.timeStamp to true
                    android.app.usage.UsageEvents.Event.SCREEN_NON_INTERACTIVE -> list += e.timeStamp to false
                }
            }
            list
        }.getOrDefault(emptyList())

        val sleepWindow = OvernightReportBuilder.findSleepWindowFromScreenEvents(screenEvents)
        if (sleepWindow != null && samples.isNotEmpty()) {
            val (bedTs, wakeTs) = sleepWindow
            val durMs = wakeTs - bedTs
            val windowSamples = samples.filter { it.timestamp in (bedTs - 45 * 60_000L)..(wakeTs + 45 * 60_000L) }
            // Skip if the phone was plugged in charging through the sleep window.
            val chargedDuringSleep = windowSamples.count { it.timestamp in bedTs..wakeTs && it.charging } > 0
            if (!chargedDuringSleep && durMs >= 3 * 3_600_000L) {
                val startSample = windowSamples.minByOrNull { kotlin.math.abs(it.timestamp - bedTs) }
                val endSample = windowSamples.minByOrNull { kotlin.math.abs(it.timestamp - wakeTs) }
                if (startSample != null && kotlin.math.abs(startSample.timestamp - bedTs) <= 60 * 60_000L) {
                    val endLvl = when {
                        endSample != null && kotlin.math.abs(endSample.timestamp - wakeTs) <= 45 * 60_000L -> endSample.levelPct
                        liveLevelPct != null && kotlin.math.abs(now - wakeTs) <= 20 * 60_000L -> liveLevelPct
                        else -> endSample?.levelPct
                    }
                    if (endLvl != null) {
                        val dropPct = (startSample.levelPct - endLvl).coerceAtLeast(0)
                        val hours = durMs / 3_600_000.0
                        val pctPerHour = dropPct / hours
                        val dropMah = capacityMah * dropPct / 100.0
                        val temps = windowSamples.filter { it.timestamp in bedTs..wakeTs }.map { it.temperatureC }
                        val avgTemp = if (temps.isNotEmpty()) temps.average() else (endSample?.temperatureC ?: startSample.temperatureC)
                        val deepSleepEst = when {
                            pctPerHour <= 0.35 -> 95
                            pctPerHour <= 0.7 -> 88
                            pctPerHour <= 1.2 -> 75
                            else -> 58
                        }
                        val rating = when {
                            pctPerHour <= 0.4 -> "Excellent"
                            pctPerHour <= 0.8 -> "Good"
                            pctPerHour <= 1.5 -> "Fair"
                            else -> "High"
                        }
                        return pl.foxsoftware.batterywatch.domain.OvernightDrainResult(
                            startTs = bedTs,
                            endTs = wakeTs,
                            durationMs = durMs,
                            startLevel = startSample.levelPct,
                            endLevel = endLvl,
                            dropPct = dropPct,
                            dropMah = dropMah,
                            pctPerHour = pctPerHour,
                            maAvg = dropMah / hours,
                            avgTempC = avgTemp,
                            deepSleepEstimatePct = deepSleepEst,
                            rating = rating,
                        )
                    }
                }
            }
        }

        return BatteryMath.detectOvernightDrain(
            samples = samples,
            capacityMah = capacityMah,
            minDurationHours = 3.0,
            preferNightWindow = strictNightOnly,
        )
    }
}
