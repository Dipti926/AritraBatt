package pl.foxsoftware.batterywatch.widgets

import pl.foxsoftware.batterywatch.data.Sample
import pl.foxsoftware.batterywatch.domain.OvernightReportBuilder
import java.util.Locale

/** Pure-Kotlin discharge curve + endurance projection since the phone was last unplugged. */
data class UnpluggedDrainStats(
    val unplugTs: Long,
    val nowTs: Long,
    val startLevelPct: Int,
    val currentLevelPct: Int,
    val dropPct: Int,
    val unpluggedMs: Long,
    val screenOnMs: Long,
    val pctPerHour: Double?,
    val estTimeLeftMs: Long?,
    val estSotLeftMs: Long?,
    val estTotalSotMs: Long?,
    val points: List<Pair<Long, Int>>,
) {
    val etaHeadline: String
        get() = estTimeLeftMs?.let { "~${OvernightReportBuilder.formatDuration(it)} left" } ?: "Estimating…"

    val screenOffMs: Long
        get() = (unpluggedMs - screenOnMs).coerceAtLeast(0L)

    val sotSoFarText: String
        get() = OvernightReportBuilder.formatDuration(screenOnMs)

    val screenOffText: String
        get() = OvernightReportBuilder.formatDuration(screenOffMs)

    val sotLeftText: String
        get() = estSotLeftMs?.let { "~${OvernightReportBuilder.formatDuration(it)}" } ?: "–"

    val drainRateText: String
        get() = pctPerHour?.let { String.format(Locale.US, "%.1f %%/\u2060h", it) } ?: "– %/\u2060h"
}

/**
 * Pure-Kotlin calculator for the Battery Drain Graph & Endurance widget.
 * Zero Android dependencies so all curve and projection math is JVM unit-tested.
 */
object DrainStatsCalculator {

    fun compute(
        samples: List<Sample>,
        liveLevelPct: Int,
        nowTs: Long,
        currentlyCharging: Boolean = false,
    ): UnpluggedDrainStats {
        val sorted = samples.sortedBy { it.timestamp }
        // Find the last sample that was charging; everything strictly after it is the current unplug cycle.
        val lastChargingIdx = sorted.indexOfLast { it.charging }
        val cycle = when {
            lastChargingIdx >= 0 && lastChargingIdx < sorted.lastIndex -> sorted.subList(lastChargingIdx, sorted.size)
            lastChargingIdx >= 0 -> listOf(sorted[lastChargingIdx])
            else -> sorted
        }

        val pts = mutableListOf<Pair<Long, Int>>()
        var screenOnMs = 0L
        if (cycle.isNotEmpty()) {
            // If first item was the last charging sample at e.g. 100%, anchor right there.
            pts += cycle.first().timestamp to cycle.first().levelPct.coerceIn(0, 100)
            for ((a, b) in cycle.zipWithNext()) {
                val dt = (b.timestamp - a.timestamp).coerceAtLeast(0L)
                if (dt <= 4 * 3_600_000L && !b.charging) {
                    screenOnMs += (dt * b.screenOnFraction.coerceIn(0.0, 1.0)).toLong()
                }
                pts += b.timestamp to b.levelPct.coerceIn(0, 100)
            }
        }
        val safeLive = liveLevelPct.coerceIn(0, 100)
        if (pts.isEmpty() || nowTs > pts.last().first) {
            pts += nowTs to safeLive
        }

        val startTs = pts.first().first
        val startLvl = pts.first().second
        val unpluggedMs = (nowTs - startTs).coerceAtLeast(0L)
        val dropPct = (startLvl - safeLive).coerceAtLeast(0)
        val hours = unpluggedMs / 3_600_000.0

        val pctPerHour = if (!currentlyCharging && dropPct >= 1 && hours >= 0.2) {
            (dropPct / hours).coerceIn(0.05, 60.0)
        } else null

        val maxEstMs = 99L * 3_600_000L
        val estTimeLeftMs = pctPerHour?.let { rate ->
            val h = (safeLive / rate).coerceAtLeast(0.0)
            (h * 3_600_000.0).toLong().coerceIn(0L, maxEstMs)
        }

        // Extrapolate remaining Screen-On Time cleanly when we have real SoT and meaningful drop.
        val estTotalSotMs = if (!currentlyCharging && dropPct >= 3 && screenOnMs >= 10 * 60_000L) {
            ((screenOnMs.toDouble() / dropPct) * startLvl).toLong().coerceIn(screenOnMs, maxEstMs)
        } else null

        val estSotLeftMs = estTotalSotMs?.let { (it - screenOnMs).coerceAtLeast(0L) }

        // Downsample to at most 40 points so the Bitmap curve stays silky & fast.
        val compactPts = if (pts.size <= 40) pts else {
            val step = (pts.size - 1) / 39.0
            (0 until 40).map { i -> pts[(i * step).toInt().coerceAtMost(pts.lastIndex)] }
        }

        return UnpluggedDrainStats(
            unplugTs = startTs,
            nowTs = nowTs,
            startLevelPct = startLvl,
            currentLevelPct = safeLive,
            dropPct = dropPct,
            unpluggedMs = unpluggedMs,
            screenOnMs = screenOnMs,
            pctPerHour = pctPerHour,
            estTimeLeftMs = estTimeLeftMs,
            estSotLeftMs = estSotLeftMs,
            estTotalSotMs = estTotalSotMs,
            points = compactPts,
        )
    }
}
