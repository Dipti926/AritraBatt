package pl.foxsoftware.batterywatch.widgets

import pl.foxsoftware.batterywatch.data.Sample
import pl.foxsoftware.batterywatch.domain.OvernightReportBuilder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Source backing the Top 3 Draining Apps section of the Unplugged Summary widget. */
enum class AppDrainSource {
    /** Exact mAh estimates from cached or manually-refreshed `dumpsys batterystats`. */
    BATTERY_STATS,
    /** Zero-shell foreground usage duration from Android `UsageStatsManager`. */
    USAGE_TIME,
    /** Neither cached batterystats nor UsageStats access is available yet. */
    NONE,
}

/** Single ranked row displayed inside the widget's Top 3 Apps list. */
data class WidgetTopApp(
    val rank: Int,
    val label: String,
    val packageName: String?,
    val metricText: String,
    val sharePct: Int,
    /** Bar fill ratio relative to the #1 app (0..1) so rows scale expressively. */
    val barFraction: Float,
)

/** Raw candidate entry prior to ranking/capping to top 3. */
data class RawAppBurn(
    val label: String,
    val packageName: String?,
    val mah: Double = 0.0,
    val foregroundMs: Long = 0L,
)

/** Pure-Kotlin snapshot rendered by [UnpluggedSummaryWidgetProvider]. */
data class UnpluggedSummaryStats(
    val unplugTs: Long,
    val nowTs: Long,
    val currentlyCharging: Boolean,
    val startLevelPct: Int,
    val currentLevelPct: Int,
    val dropPct: Int,
    val unpluggedMs: Long,
    val screenOnMs: Long,
    val screenOffMs: Long,
    val pctPerHour: Double?,
    val estBackupLeftMs: Long?,
    val topApps: List<WidgetTopApp>,
    val appSource: AppDrainSource,
    val usedFallbackRate: Boolean = false,
) {
    val lossHeadline: String
        get() = when {
            currentlyCharging -> "Charging"
            dropPct > 0 -> "−$dropPct%"
            else -> "0%"
        }

    val cycleRangeText: String
        get() = when {
            currentlyCharging -> "At $currentLevelPct%"
            unpluggedMs >= 60_000L -> "$startLevelPct% → $currentLevelPct% · ${OvernightReportBuilder.formatDuration(unpluggedMs)}"
            else -> "$currentLevelPct% remaining"
        }

    val backupPillText: String
        get() = when {
            currentlyCharging -> "Plugged · $currentLevelPct%"
            estBackupLeftMs != null -> "~${formatHoursCompact(estBackupLeftMs)} left"
            else -> "Estimating…"
        }

    val backupCaptionText: String
        get() = when {
            currentlyCharging -> "Unplug to track cycle"
            estBackupLeftMs != null && pctPerHour != null ->
                String.format(Locale.US, "est. backup · %.1f %%/\u2060h", pctPerHour)
            else -> "collecting drain rate"
        }

    val sotText: String
        get() = OvernightReportBuilder.formatDuration(screenOnMs)

    val screenOffText: String
        get() = OvernightReportBuilder.formatDuration(screenOffMs)

    val appSourceBadge: String
        get() = when (appSource) {
            AppDrainSource.BATTERY_STATS -> "mAh"
            AppDrainSource.USAGE_TIME -> "active"
            AppDrainSource.NONE -> "tap refresh"
        }

    companion object {
        /** Formats durations into concise hours/minutes suitable for compact widget pills. */
        fun formatHoursCompact(ms: Long): String {
            val safe = ms.coerceAtLeast(0L)
            val totalMin = (safe + 30_000L) / 60_000L
            val h = totalMin / 60L
            val m = totalMin % 60L
            return when {
                h >= 24L -> "${h}h"
                h > 0L && m > 0L -> "${h}h ${m}m"
                h > 0L -> "${h}h"
                else -> "${m}m"
            }
        }
    }
}

/**
 * Pure-Kotlin calculator for the Material Expressive Unplugged Summary widget.
 * Zero Android dependencies so every edge case is unit-tested on the JVM.
 */
object UnpluggedSummaryCalculator {

    private const val MAX_EST_MS = 99L * 3_600_000L
    private const val MAX_GAP_MS = 4L * 3_600_000L

    /** Finds the timestamp of the start of the current unplug cycle from history samples. */
    fun findUnplugCycle(samples: List<Sample>): List<Sample> {
        if (samples.isEmpty()) return emptyList()
        val sorted = samples.sortedBy { it.timestamp }
        val lastChargingIdx = sorted.indexOfLast { it.charging }
        return when {
            lastChargingIdx >= 0 && lastChargingIdx < sorted.lastIndex ->
                sorted.subList(lastChargingIdx, sorted.size)
            lastChargingIdx >= 0 -> listOf(sorted[lastChargingIdx])
            else -> sorted
        }
    }

    /**
     * Computes exact unplugged battery loss, screen-on time, screen-off time,
     * estimated backup hours left, and top 3 battery-burning apps.
     */
    fun compute(
        samples: List<Sample>,
        liveLevelPct: Int,
        nowTs: Long,
        currentlyCharging: Boolean = false,
        measuredScreenOnMs: Long? = null,
        batteryStatsApps: List<RawAppBurn> = emptyList(),
        totalDischargeMah: Double? = null,
        usageTimeApps: List<RawAppBurn> = emptyList(),
        historicalPctPerHour: Double? = null,
    ): UnpluggedSummaryStats {
        val cycle = findUnplugCycle(samples)
        val safeLive = liveLevelPct.coerceIn(0, 100)

        val startTs = cycle.firstOrNull()?.timestamp ?: nowTs
        val startLvl = cycle.firstOrNull()?.levelPct?.coerceIn(0, 100) ?: safeLive
        val unpluggedMs = (nowTs - startTs).coerceAtLeast(0L)
        val dropPct = if (currentlyCharging) 0 else (startLvl - safeLive).coerceAtLeast(0)

        // Screen-on time: prefer exact UsageStats events when supplied, else integrate history samples.
        val sampleSotMs = integrateSampleScreenOnMs(cycle, nowTs)
        val screenOnMs = (measuredScreenOnMs ?: sampleSotMs).coerceIn(0L, unpluggedMs)
        val screenOffMs = (unpluggedMs - screenOnMs).coerceAtLeast(0L)

        // Estimate drain rate & remaining hours of backup.
        val hours = unpluggedMs / 3_600_000.0
        var usedFallbackRate = false
        val cycleRate = if (!currentlyCharging && dropPct >= 1 && hours >= 0.2) {
            (dropPct / hours).coerceIn(0.05, 60.0)
        } else null

        val effectiveRate = when {
            currentlyCharging -> null
            cycleRate != null -> cycleRate
            historicalPctPerHour != null && historicalPctPerHour > 0.05 -> {
                usedFallbackRate = true
                historicalPctPerHour.coerceIn(0.05, 60.0)
            }
            else -> null
        }

        val estBackupLeftMs = effectiveRate?.let { rate ->
            ((safeLive / rate) * 3_600_000.0).toLong().coerceIn(0L, MAX_EST_MS)
        }

        val (topApps, source) = when {
            batteryStatsApps.any { it.mah >= 0.5 } ->
                rankByMah(batteryStatsApps, totalDischargeMah) to AppDrainSource.BATTERY_STATS
            usageTimeApps.any { it.foregroundMs >= 60_000L } ->
                rankByUsageTime(usageTimeApps) to AppDrainSource.USAGE_TIME
            else -> emptyList<WidgetTopApp>() to AppDrainSource.NONE
        }

        return UnpluggedSummaryStats(
            unplugTs = startTs,
            nowTs = nowTs,
            currentlyCharging = currentlyCharging,
            startLevelPct = startLvl,
            currentLevelPct = safeLive,
            dropPct = dropPct,
            unpluggedMs = unpluggedMs,
            screenOnMs = screenOnMs,
            screenOffMs = screenOffMs,
            pctPerHour = effectiveRate,
            estBackupLeftMs = estBackupLeftMs,
            topApps = topApps,
            appSource = source,
            usedFallbackRate = usedFallbackRate,
        )
    }

    /** Ranks top 3 apps by exact `onBatteryMah`, reporting `%` share against total discharge. */
    fun rankByMah(candidates: List<RawAppBurn>, totalDischargeMah: Double? = null): List<WidgetTopApp> {
        val valid = candidates
            .filter { it.label.isNotBlank() && it.mah >= 0.5 }
            .sortedByDescending { it.mah }
            .take(3)
        if (valid.isEmpty()) return emptyList()

        val maxMah = valid.first().mah.coerceAtLeast(1.0)
        val denom = (totalDischargeMah?.takeIf { it > 0.0 } ?: candidates.sumOf { it.mah.coerceAtLeast(0.0) })
            .coerceAtLeast(maxMah)

        return valid.mapIndexed { idx, app ->
            val share = ((app.mah / denom) * 100.0).roundToInt().coerceIn(1, 100)
            val mahInt = app.mah.roundToInt().coerceAtLeast(1)
            val metric = if (abs(app.mah) < 10.0) {
                String.format(Locale.US, "%.1f mAh · %d%%", app.mah, share)
            } else {
                "$mahInt mAh · $share%"
            }
            WidgetTopApp(
                rank = idx + 1,
                label = shortenLabel(app.label),
                packageName = app.packageName,
                metricText = metric,
                sharePct = share,
                barFraction = (app.mah / maxMah).toFloat().coerceIn(0.08f, 1f),
            )
        }
    }

    /** Zero-shell fallback ranking top 3 apps by foreground active time since unplug. */
    fun rankByUsageTime(candidates: List<RawAppBurn>): List<WidgetTopApp> {
        val valid = candidates
            .filter { it.label.isNotBlank() && it.foregroundMs >= 60_000L }
            .sortedByDescending { it.foregroundMs }
            .take(3)
        if (valid.isEmpty()) return emptyList()

        val maxMs = valid.first().foregroundMs.coerceAtLeast(1L).toDouble()
        val totalMs = candidates.sumOf { it.foregroundMs.coerceAtLeast(0L) }.coerceAtLeast(1L).toDouble()

        return valid.mapIndexed { idx, app ->
            val share = ((app.foregroundMs / totalMs) * 100.0).roundToInt().coerceIn(1, 100)
            WidgetTopApp(
                rank = idx + 1,
                label = shortenLabel(app.label),
                packageName = app.packageName,
                metricText = "${OvernightReportBuilder.formatDuration(app.foregroundMs)} · $share%",
                sharePct = share,
                barFraction = (app.foregroundMs / maxMs).toFloat().coerceIn(0.08f, 1f),
            )
        }
    }

    /** Computes a blended recent discharge rate (%/h) from non-charging history intervals. */
    fun fallbackHistoricalRate(samples: List<Sample>): Double? {
        var totalDrop = 0.0
        var totalHours = 0.0
        for ((a, b) in samples.sortedBy { it.timestamp }.zipWithNext()) {
            if (a.charging || b.charging) continue
            val dt = b.timestamp - a.timestamp
            if (dt <= 0L || dt > MAX_GAP_MS) continue
            val drop = (a.levelPct - b.levelPct).toDouble()
            if (drop < 0.0) continue
            totalDrop += drop
            totalHours += dt / 3_600_000.0
        }
        if (totalHours < 1.0 || totalDrop < 1.0) return null
        return (totalDrop / totalHours).coerceIn(0.05, 60.0)
    }

    private fun integrateSampleScreenOnMs(cycle: List<Sample>, nowTs: Long): Long {
        if (cycle.isEmpty()) return 0L
        var onMs = 0L
        for ((a, b) in cycle.zipWithNext()) {
            val dt = (b.timestamp - a.timestamp).coerceAtLeast(0L)
            if (dt <= MAX_GAP_MS && !b.charging) {
                onMs += (dt * b.screenOnFraction.coerceIn(0.0, 1.0)).toLong()
            }
        }
        val last = cycle.last()
        if (nowTs > last.timestamp && !last.charging) {
            val tail = (nowTs - last.timestamp).coerceAtMost(MAX_GAP_MS)
            onMs += (tail * last.screenOnFraction.coerceIn(0.0, 1.0)).toLong()
        }
        return onMs
    }

    private fun shortenLabel(raw: String): String {
        val clean = raw.trim().replace(Regex("""\s+"""), " ")
        return if (clean.length <= 22) clean else clean.take(21).trimEnd() + "…"
    }
}
