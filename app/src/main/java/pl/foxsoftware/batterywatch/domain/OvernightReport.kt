package pl.foxsoftware.batterywatch.domain

import pl.foxsoftware.batterywatch.data.DozeEventRecord
import pl.foxsoftware.batterywatch.data.DozeSessionRecord
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** Pure-Kotlin morning overnight battery drain summary, ready for a rich expandable notification. */
data class OvernightReport(
    val startTs: Long,
    val endTs: Long,
    val durationMs: Long,
    val startLevel: Int,
    val endLevel: Int,
    val dropPct: Int,
    val dropMah: Double,
    val pctPerHour: Double,
    val avgMa: Double,
    val avgTempC: Double?,
    val rating: String,
    val deepDozeMs: Long,
    val lightOrOffMs: Long,
    val deepDozePct: Int,
    val forcedCount: Int,
    val reEnforceCount: Int,
    val maintenanceCount: Int,
    val autoCloseCount: Int,
    val wakelocks: List<String>,
    val resistingApps: List<String>,
    val title: String,
    val summary: String,
    val bigText: String,
    val source: String, // "doze_db" | "history_only"
)

data class OvernightReportInput(
    val dozeSessions: List<DozeSessionRecord>,
    val dozeEvents: List<DozeEventRecord>,
    val historyOvernight: OvernightDrainResult?,
    val capacityMah: Int,
    val clockFormatter: (Long) -> String,
    val minWindowMs: Long = 3 * 3_600_000L,
    val allowShortPreview: Boolean = false,
    /** When true, strictly reject disjoint daytime/afternoon sessions and anchor to real night sleep. */
    val strictNightOnly: Boolean = false,
    val zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
)

/** Builds the detailed morning overnight report without any Android dependencies or wakeups. */
object OvernightReportBuilder {

    /** Local morning delivery window (07:00–13:59) so reports arrive after actually waking up. */
    fun isMorningWindow(hourOfDay: Int): Boolean = hourOfDay in 7..13

    fun formatDuration(ms: Long): String {
        val totalMin = (ms.coerceAtLeast(0L) / 60_000L)
        val h = totalMin / 60L
        val m = totalMin % 60L
        return when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }

    /**
     * Groups sorted Doze sessions into contiguous sleep clusters (splitting whenever the screen was
     * used for more than [maxGapMs] between sessions so afternoon naps never merge with night sleep).
     */
    fun clusterSessions(
        sessions: List<DozeSessionRecord>,
        maxGapMs: Long = 20 * 60_000L,
    ): List<List<DozeSessionRecord>> {
        if (sessions.isEmpty()) return emptyList()
        val sorted = sessions.sortedBy { it.startTs }
        val clusters = mutableListOf(mutableListOf(sorted.first()))
        for (s in sorted.drop(1)) {
            val prevEnd = clusters.last().maxOf { it.endTs }
            if (s.startTs - prevEnd > maxGapMs) {
                clusters += mutableListOf(s)
            } else {
                clusters.last() += s
            }
        }
        return clusters
    }

    /**
     * True when a sleep span looks like a real overnight sleep (started evening/night, woke morning).
     */
    fun isNightSpan(startTs: Long, endTs: Long, zone: java.time.ZoneId): Boolean {
        val startHour = java.time.Instant.ofEpochMilli(startTs).atZone(zone).hour
        val endHour = java.time.Instant.ofEpochMilli(endTs).atZone(zone).hour
        val startedAtNight = startHour >= 19 || startHour < 5
        val wokeInMorning = endHour in 4..13
        val midTs = startTs + (endTs - startTs) / 2
        val midHour = java.time.Instant.ofEpochMilli(midTs).atZone(zone).hour
        return startedAtNight && wokeInMorning && (midHour >= 21 || midHour <= 7)
    }

    /**
     * Finds the exact bedtime (last screen-off at night) → morning wake-up (first sustained
     * screen-on in the morning, ignoring brief clock-check glances < [ignoreGlanceMs]) from raw
     * `(timestamp, screenOn)` transitions.
     */
    fun findSleepWindowFromScreenEvents(
        events: List<Pair<Long, Boolean>>,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
        minSleepMs: Long = 3 * 3_600_000L,
        ignoreGlanceMs: Long = 45_000L,
    ): Pair<Long, Long>? {
        if (events.size < 2) return null
        val sorted = events.sortedBy { it.first }
        // Collapse brief screen-on glances (< ignoreGlanceMs) inside sleep so checking time at 3 AM
        // doesn't split one real night into two short fragments.
        val mergedOff = mutableListOf<Pair<Long, Long>>()
        var offStart: Long? = null
        var i = 0
        while (i < sorted.size) {
            val (ts, on) = sorted[i]
            if (!on) {
                if (offStart == null) offStart = ts
            } else {
                val start = offStart
                if (start != null) {
                    val next = sorted.getOrNull(i + 1)
                    val isGlance = next != null && !next.second && (next.first - ts) <= ignoreGlanceMs
                    if (!isGlance) {
                        if (ts - start >= minSleepMs) mergedOff += start to ts
                        offStart = null
                    }
                }
            }
            i++
        }
        val nightSpans = mergedOff.filter { (s, e) -> isNightSpan(s, e, zone) }
        if (nightSpans.isEmpty()) return null
        val after7 = nightSpans.filter { (_, e) -> java.time.Instant.ofEpochMilli(e).atZone(zone).hour >= 7 }
        return after7.maxByOrNull { it.second - it.first } ?: nightSpans.maxByOrNull { it.second - it.first }
    }

    fun build(input: OvernightReportInput): OvernightReport? {
        val fmtClock = input.clockFormatter
        val sessions = input.dozeSessions
            .filter { it.durationMs >= 60_000L }
            .sortedBy { it.startTs }

        val history = input.historyOvernight
        val clusters = clusterSessions(sessions)
        val nightCluster = if (input.strictNightOnly) {
            clusters
                .filter { c -> isNightSpan(c.first().startTs, c.last().endTs, input.zone) }
                .maxByOrNull { c -> c.last().endTs - c.first().startTs }
        } else {
            clusters.maxByOrNull { c -> c.last().endTs - c.first().startTs }
        }

        // Prefer sessions clipped to the exact bedtime→wakeup history window when available;
        // otherwise use ONLY the single contiguous night cluster (never stitch afternoon + night!).
        val clippedToHistory = if (history != null && sessions.isNotEmpty()) {
            sessions.filter {
                it.endTs >= history.startTs - 15 * 60_000L && it.startTs <= history.endTs + 15 * 60_000L
            }
        } else emptyList()

        val activeCluster = when {
            clippedToHistory.isNotEmpty() -> clippedToHistory
            nightCluster != null -> nightCluster
            else -> emptyList()
        }

        val activeSpanMs = if (activeCluster.isNotEmpty()) {
            activeCluster.last().endTs - activeCluster.first().startTs
        } else 0L

        val useSessions = activeCluster.isNotEmpty() && (
            activeSpanMs >= input.minWindowMs ||
                (history != null && activeCluster.sumOf { it.durationMs } >= 30 * 60_000L) ||
                input.allowShortPreview
            )

        if (!useSessions && history == null) return null

        val startTs: Long
        val endTs: Long
        val durationMs: Long
        val startLevel: Int
        val endLevel: Int
        val dropPct: Int
        val dropMah: Double
        val deepMs: Long
        val lightOrOffMs: Long
        val source: String
        val relevant: List<DozeSessionRecord>

        if (useSessions) {
            relevant = activeCluster
            // Anchor strictly to the bedtime→morning wakeup window (wall-clock span, never disjoint sum).
            startTs = history?.startTs ?: relevant.first().startTs
            endTs = history?.endTs ?: relevant.last().endTs
            durationMs = (endTs - startTs).coerceAtLeast(relevant.sumOf { it.durationMs })

            if (durationMs < input.minWindowMs && !input.allowShortPreview) return null
            if (input.strictNightOnly && !isNightSpan(startTs, endTs, input.zone)) return null

            startLevel = history?.startLevel ?: relevant.first().startLevel
            endLevel = history?.endLevel ?: relevant.last().endLevel
            dropPct = max(0, startLevel - endLevel)
            val sessMah = relevant.sumOf { it.mahUsed.coerceAtLeast(0.0) }
            dropMah = when {
                history != null -> history.dropMah
                sessMah > 0.5 -> sessMah
                else -> dropPct / 100.0 * input.capacityMah.coerceAtLeast(1000)
            }
            deepMs = relevant
                .filter { it.mode == "FORCED_DEEP" || it.mode == "DEEP" }
                .sumOf { it.durationMs }
                .coerceAtMost(durationMs)
            lightOrOffMs = (durationMs - deepMs).coerceAtLeast(0L)
            source = "doze_db"
        } else {
            val h = history!!
            if (input.strictNightOnly && !isNightSpan(h.startTs, h.endTs, input.zone)) return null
            relevant = emptyList()
            startTs = h.startTs
            endTs = h.endTs
            durationMs = h.durationMs
            startLevel = h.startLevel
            endLevel = h.endLevel
            dropPct = h.dropPct
            dropMah = h.dropMah
            deepMs = (durationMs * (h.deepSleepEstimatePct.coerceIn(0, 100) / 100.0)).toLong()
            lightOrOffMs = (durationMs - deepMs).coerceAtLeast(0L)
            source = "history_only"
        }

        val hours = (durationMs / 3_600_000.0).coerceAtLeast(1.0 / 60.0)
        val pctPerHour = dropPct / hours
        val avgMa = dropMah / hours
        val deepPct = if (durationMs > 0L) ((deepMs * 100.0) / durationMs).roundToInt().coerceIn(0, 100) else 0
        val rating = when {
            pctPerHour <= 0.4 -> "Excellent"
            pctPerHour <= 0.8 -> "Good"
            pctPerHour <= 1.5 -> "Fair"
            else -> "High"
        }

        val windowEvents = input.dozeEvents.filter { it.timestamp in (startTs - 5 * 60_000L)..(endTs + 5 * 60_000L) }
        val forcedCount = windowEvents.count { it.eventType == "FORCED_DEEP" }
        val reEnforceCount = windowEvents.count { it.eventType == "RE_ENFORCE" }
        val maintenanceCount = windowEvents.count { it.eventType == "MAINTENANCE" }
        val autoCloseCount = windowEvents.count { it.eventType == "AUTO_CLOSE" }

        val wakelocks = relevant
            .flatMap { it.breakerWakelocks.split(',') }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(5)

        val resistingApps = relevant
            .flatMap { it.resistingApps.split(',') }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(5)

        val avgTempC = history?.avgTempC
        val rateText = String.format(Locale.US, "%.2f%%/h", pctPerHour)
        val mahText = String.format(Locale.US, "%.0f mAh", dropMah)
        val maText = String.format(Locale.US, "%.1f mA", avgMa)
        val windowStr = "${fmtClock(startTs)} → ${fmtClock(endTs)} (${formatDuration(durationMs)})"

        val title = "Overnight drain: $dropPct% (−$rateText · $rating)"
        val summary = "$windowStr · $startLevel% → $endLevel% (−$mahText)"

        val lines = buildList {
            add("Window: $windowStr")
            add("Battery: $startLevel% → $endLevel% (−$dropPct% · −$mahText · $rateText · ~$maText)")
            if (source == "doze_db") {
                add("Deep Doze ON: ${formatDuration(deepMs)} ($deepPct%) · Light/Off: ${formatDuration(lightOrOffMs)} (${100 - deepPct}%)")
                val evParts = buildList {
                    if (forcedCount > 0) add("${forcedCount}× forced")
                    if (reEnforceCount > 0) add("${reEnforceCount}× re-enforced")
                    if (maintenanceCount > 0) add("${maintenanceCount}× maint.")
                    if (autoCloseCount > 0) add("${autoCloseCount}× auto-closed")
                }
                if (evParts.isNotEmpty()) add("Doze events: ${evParts.joinToString(" · ")}")
            } else {
                add("Est. Deep Sleep: ~$deepPct% (${formatDuration(deepMs)}) · Awake/Light: ${formatDuration(lightOrOffMs)}")
            }
            avgTempC?.let { add("Avg temp: ${String.format(Locale.US, "%.1f °C", it)}") }
            if (wakelocks.isNotEmpty()) {
                add("Wakelocks: ${wakelocks.joinToString(", ")}")
            } else if (source == "doze_db") {
                add("Wakelocks: None captured")
            }
            if (resistingApps.isNotEmpty()) {
                add("Background apps: ${resistingApps.joinToString(", ")}")
            } else if (source == "doze_db") {
                add("Background apps: None blocked Doze")
            }
        }

        return OvernightReport(
            startTs = startTs,
            endTs = endTs,
            durationMs = durationMs,
            startLevel = startLevel,
            endLevel = endLevel,
            dropPct = dropPct,
            dropMah = dropMah,
            pctPerHour = pctPerHour,
            avgMa = avgMa,
            avgTempC = avgTempC,
            rating = rating,
            deepDozeMs = deepMs,
            lightOrOffMs = lightOrOffMs,
            deepDozePct = deepPct,
            forcedCount = forcedCount,
            reEnforceCount = reEnforceCount,
            maintenanceCount = maintenanceCount,
            autoCloseCount = autoCloseCount,
            wakelocks = wakelocks,
            resistingApps = resistingApps,
            title = title,
            summary = summary,
            bigText = lines.joinToString("\n"),
            source = source,
        )
    }
}
