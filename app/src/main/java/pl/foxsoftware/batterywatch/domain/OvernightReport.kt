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
)

/** Builds the detailed morning overnight report without any Android dependencies or wakeups. */
object OvernightReportBuilder {

    /** Local morning delivery window (05:00–13:59) so reports arrive right after waking up. */
    fun isMorningWindow(hourOfDay: Int): Boolean = hourOfDay in 5..13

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

    fun build(input: OvernightReportInput): OvernightReport? {
        val fmtClock = input.clockFormatter
        val sessions = input.dozeSessions
            .filter { it.durationMs >= 60_000L }
            .sortedBy { it.startTs }

        val history = input.historyOvernight
        val totalSessionMs = sessions.sumOf { it.durationMs }

        // Prefer DozeDb telemetry when we captured a meaningful night (or when previewing).
        val useSessions = sessions.isNotEmpty() && (
            totalSessionMs >= input.minWindowMs ||
                (history != null && totalSessionMs >= 30 * 60_000L) ||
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

        if (useSessions) {
            // If a continuous history overnight window exists, clip sessions to it (with 15m slack)
            // so earlier afternoon naps aren't merged into last night's sleep report.
            val relevant = if (history != null) {
                sessions.filter { it.endTs >= history.startTs - 15 * 60_000L && it.startTs <= history.endTs + 15 * 60_000L }
                    .ifEmpty { sessions }
            } else {
                sessions
            }

            startTs = history?.startTs?.let { minOf(it, relevant.first().startTs) } ?: relevant.first().startTs
            endTs = history?.endTs?.let { maxOf(it, relevant.last().endTs) } ?: relevant.last().endTs
            val sessionDur = relevant.sumOf { it.durationMs }
            durationMs = if (history != null) max(history.durationMs, sessionDur) else sessionDur

            if (durationMs < input.minWindowMs && !input.allowShortPreview) return null

            val firstSess = relevant.first()
            val lastSess = relevant.last()
            startLevel = history?.startLevel ?: firstSess.startLevel
            endLevel = history?.endLevel ?: lastSess.endLevel
            dropPct = max(0, startLevel - endLevel)
            val sessMah = relevant.sumOf { it.mahUsed.coerceAtLeast(0.0) }
            dropMah = when {
                sessMah > 0.5 -> sessMah
                history != null -> history.dropMah
                else -> dropPct / 100.0 * input.capacityMah.coerceAtLeast(1000)
            }
            deepMs = relevant
                .filter { it.mode == "FORCED_DEEP" || it.mode == "DEEP" }
                .sumOf { it.durationMs }
            lightOrOffMs = (durationMs - deepMs).coerceAtLeast(0L)
            source = "doze_db"
        } else {
            val h = history!!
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

        val wakelocks = sessions
            .filter { it.endTs >= startTs - 15 * 60_000L && it.startTs <= endTs + 15 * 60_000L }
            .flatMap { it.breakerWakelocks.split(',') }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(5)

        val resistingApps = sessions
            .filter { it.endTs >= startTs - 15 * 60_000L && it.startTs <= endTs + 15 * 60_000L }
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
