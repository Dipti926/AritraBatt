package pl.foxsoftware.batterywatch.domain

import pl.foxsoftware.batterywatch.data.BatteryStatsReport
import kotlin.math.max
import kotlin.math.roundToInt

/** Reconciled breakdown of time & energy across Deep Sleep ON, Light Doze, Screen-Off Awake, and Screen On. */
data class SleepStateBreakdown(
    val totalOnBatteryMs: Long,
    val deepSleepMs: Long,
    val lightDozeMs: Long,
    val screenOffAwakeMs: Long,
    val screenOnMs: Long,
    val deepSleepSharePct: Double,
    val lightDozeSharePct: Double,
    val screenOffAwakeSharePct: Double,
    val screenOnSharePct: Double,
    val totalDrainMah: Double,
    val deepSleepDrainMah: Double,
    val lightDozeDrainMah: Double,
    val screenOffAwakeDrainMah: Double,
    val screenOnDrainMah: Double,
    val screenOffDrainMah: Double,
    val deepSleepMaAvg: Double,
    val screenOffAwakeMaAvg: Double,
    val screenOnMaAvg: Double,
    val deepSleepPctPerHour: Double,
    val screenOffAwakePctPerHour: Double,
    val screenOnPctPerHour: Double,
)

data class SubsystemEntry(
    val id: String,
    val label: String,
    val mah: Double,
    val sharePct: Double,
    val durationMs: Long?,
)

/** Saved baseline checkpoint for Sleep Session & Delta tracking. */
data class ForensicsBaseline(
    val timestamp: Long,
    val label: String,
    val levelPct: Int,
    val screenOffMs: Long,
    val deepIdleMs: Long,
    val screenOffDrainMah: Double,
    val appScreenOffMah: Map<Int, Double>,
)

data class AppDeltaEntry(
    val uid: Int,
    val deltaMah: Double,
)

data class ForensicsDelta(
    val baseline: ForensicsBaseline,
    val elapsedMs: Long,
    val deltaDrainMah: Double,
    val deltaLevelPct: Int,
    val deltaDeepSleepMs: Long,
    val deltaScreenOffMs: Long,
    val deltaAwakeMs: Long,
    val deepSleepPct: Double,
    val topApps: List<AppDeltaEntry>,
)

/** Pure-Kotlin energy forensics & deep-sleep delta calculator (JVM unit-testable). */
object ForensicsEngine {

    fun breakdown(r: BatteryStatsReport, designCapacityMah: Int): SleepStateBreakdown {
        val cap = designCapacityMah.coerceAtLeast(1000).toDouble()
        val offCapMs = r.screenOffTimeMs.coerceAtLeast(0L)
        val onMs = r.screenOnTimeMs.coerceAtLeast(0L)
        // Clamp overlapping OEM Doze counters so Deep + Light + Awake == Screen-Off strictly.
        val deepMs = r.deepIdleMs.coerceIn(0L, offCapMs)
        val lightMs = r.lightIdleMs.coerceIn(0L, max(0L, offCapMs - deepMs))
        val awakeMs = max(0L, offCapMs - deepMs - lightMs)
        val totalMs = max(r.timeOnBatteryMs, offCapMs + onMs).coerceAtLeast(1L)

        val offMah = r.screenOffDischargeMah.coerceAtLeast(0.0)
        val rawDeepMah = r.deepDozeDischargeMah.coerceAtLeast(0.0)
        val rawLightMah = r.lightDozeDischargeMah.coerceAtLeast(0.0)
        val dozeSum = rawDeepMah + rawLightMah
        // Normalize proportionally if Android reports overlapping deep+light mAh > screen-off total.
        val (deepMah, lightMah) = if (offMah > 0.0 && dozeSum > offMah) {
            val scale = offMah / dozeSum
            (rawDeepMah * scale) to (rawLightMah * scale)
        } else {
            rawDeepMah to rawLightMah
        }
        val awakeMah = max(0.0, offMah - deepMah - lightMah)
        val onMah = r.screenOnDischargeMah.coerceAtLeast(0.0)
        val totalMah = if (r.dischargeMah > 0) r.dischargeMah else offMah + onMah

        fun ma(mah: Double, ms: Long): Double = if (ms >= 60_000L) mah / (ms / 3_600_000.0) else 0.0
        fun pctH(mah: Double, ms: Long): Double = ma(mah, ms) / cap * 100.0
        fun share(ms: Long): Double = (ms.toDouble() / totalMs * 100.0).coerceIn(0.0, 100.0)

        val screenOnPctH = if (r.dischargedPctScreenOn > 0 && onMs >= 60_000L) {
            r.dischargedPctScreenOn / (onMs / 3_600_000.0)
        } else {
            pctH(onMah, onMs)
        }

        return SleepStateBreakdown(
            totalOnBatteryMs = r.timeOnBatteryMs,
            deepSleepMs = deepMs,
            lightDozeMs = lightMs,
            screenOffAwakeMs = awakeMs,
            screenOnMs = onMs,
            deepSleepSharePct = share(deepMs),
            lightDozeSharePct = share(lightMs),
            screenOffAwakeSharePct = share(awakeMs),
            screenOnSharePct = share(onMs),
            totalDrainMah = totalMah,
            deepSleepDrainMah = deepMah,
            lightDozeDrainMah = lightMah,
            screenOffAwakeDrainMah = awakeMah,
            screenOnDrainMah = onMah,
            screenOffDrainMah = offMah,
            deepSleepMaAvg = ma(deepMah, deepMs),
            screenOffAwakeMaAvg = ma(awakeMah, awakeMs),
            screenOnMaAvg = ma(onMah, onMs),
            deepSleepPctPerHour = pctH(deepMah, deepMs),
            screenOffAwakePctPerHour = pctH(awakeMah, awakeMs),
            screenOnPctPerHour = screenOnPctH,
        )
    }

    /** Returns sorted subsystem energy breakdown for a given batterystats power state. */
    fun subsystems(r: BatteryStatsReport, state: String = BatteryStatsReport.STATE_TOTAL): List<SubsystemEntry> {
        val map = r.globalPower[state] ?: return emptyList()
        val entries = map.entries
            .filter { it.value.mah > 0.05 }
            .sortedByDescending { it.value.mah }
        val total = entries.sumOf { it.value.mah }.coerceAtLeast(1e-6)
        return entries.map { (key, comp) ->
            SubsystemEntry(
                id = key,
                label = prettyComponent(key),
                mah = comp.mah,
                sharePct = (comp.mah / total * 100.0).coerceIn(0.0, 100.0),
                durationMs = comp.durationMs,
            )
        }
    }

    fun prettyComponent(key: String): String = when (key.lowercase()) {
        "cpu" -> "CPU"
        "mobile_radio" -> "Cellular Radio"
        "screen" -> "Display"
        "wifi" -> "Wi-Fi"
        "bluetooth" -> "Bluetooth"
        "audio" -> "Audio"
        "video" -> "Video"
        "camera" -> "Camera"
        "flashlight" -> "Flashlight"
        "gnss", "gps" -> "GPS / GNSS"
        "sensors" -> "Sensors"
        "idle" -> "Idle / Base"
        "phone" -> "Phone Call"
        "system_services" -> "System Services"
        "ambient_display" -> "Always-On Display"
        "wakelock" -> "Wakelocks"
        else -> key.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

    fun captureBaseline(
        report: BatteryStatsReport,
        levelPct: Int,
        label: String,
        timestamp: Long = System.currentTimeMillis(),
    ): ForensicsBaseline = ForensicsBaseline(
        timestamp = timestamp,
        label = label,
        levelPct = levelPct,
        screenOffMs = report.screenOffTimeMs,
        deepIdleMs = report.deepIdleMs,
        screenOffDrainMah = report.screenOffDischargeMah,
        appScreenOffMah = report.apps.filter { it.onBatteryScreenOffMah >= 0.2 }
            .associate { it.uid to it.onBatteryScreenOffMah },
    )

    fun computeDelta(
        baseline: ForensicsBaseline,
        current: BatteryStatsReport,
        currentLevelPct: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): ForensicsDelta {
        val dOffMs = max(0L, current.screenOffTimeMs - baseline.screenOffMs)
        val dDeepMs = max(0L, current.deepIdleMs - baseline.deepIdleMs)
        val dAwakeMs = max(0L, dOffMs - dDeepMs)
        val dDrain = max(0.0, current.screenOffDischargeMah - baseline.screenOffDrainMah)
        val dLvl = max(0, baseline.levelPct - currentLevelPct)
        val deepPct = if (dOffMs > 0) (dDeepMs.toDouble() / dOffMs * 100.0).coerceIn(0.0, 100.0) else 0.0
        val appDeltas = current.apps.mapNotNull { app ->
            val prev = baseline.appScreenOffMah[app.uid] ?: 0.0
            val diff = app.onBatteryScreenOffMah - prev
            if (diff >= 0.2) AppDeltaEntry(app.uid, diff) else null
        }.sortedByDescending { it.deltaMah }.take(8)

        return ForensicsDelta(
            baseline = baseline,
            elapsedMs = max(0L, nowMs - baseline.timestamp),
            deltaDrainMah = dDrain,
            deltaLevelPct = dLvl,
            deltaDeepSleepMs = dDeepMs,
            deltaScreenOffMs = dOffMs,
            deltaAwakeMs = dAwakeMs,
            deepSleepPct = deepPct,
            topApps = appDeltas,
        )
    }

    /** Pure-Kotlin compact serialization (no Android org.json dependency). */
    fun toJson(b: ForensicsBaseline): String {
        val safeLabel = b.label.replace('|', ' ').replace('\n', ' ')
        val apps = b.appScreenOffMah.entries.joinToString(",") { "${it.key}:${it.value}" }
        return listOf(
            "v1",
            b.timestamp.toString(),
            safeLabel,
            b.levelPct.toString(),
            b.screenOffMs.toString(),
            b.deepIdleMs.toString(),
            b.screenOffDrainMah.toString(),
            apps,
        ).joinToString("|")
    }

    fun fromJson(raw: String): ForensicsBaseline? = runCatching {
        val p = raw.split("|", limit = 8)
        if (p.size < 8 || p[0] != "v1") return null
        val apps = if (p[7].isBlank()) emptyMap() else p[7].split(",").mapNotNull { pair ->
            val kv = pair.split(":")
            if (kv.size == 2) {
                val u = kv[0].toIntOrNull()
                val m = kv[1].toDoubleOrNull()
                if (u != null && m != null) u to m else null
            } else null
        }.toMap()
        ForensicsBaseline(
            timestamp = p[1].toLong(),
            label = p[2],
            levelPct = p[3].toInt(),
            screenOffMs = p[4].toLong(),
            deepIdleMs = p[5].toLong(),
            screenOffDrainMah = p[6].toDouble(),
            appScreenOffMah = apps,
        )
    }.getOrNull()

    fun pctText(v: Double): String = "${v.roundToInt()}%"
}
