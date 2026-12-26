package pl.foxsoftware.batterywatch.domain

import pl.foxsoftware.batterywatch.data.BatteryStatsParser
import pl.foxsoftware.batterywatch.data.BatteryStatsReport
import pl.foxsoftware.batterywatch.data.DozeSessionRecord
import kotlin.math.max
import kotlin.math.roundToInt

/** Per-app Doze/screen-off wakeup and drain attribution merged from `dumpsys batterystats`. */
data class DozeCulpritApp(
    val uid: Int,
    val uidLabel: String,
    val wakeupAlarms: Int,
    val partialWakelockCount: Int,
    val partialWakelockMs: Long,
    val screenOffMah: Double,
    val backgroundMs: Long,
    val fgServiceMs: Long,
    val topWakelockTags: List<String>,
    val dozeResistCount: Int,
) {
    val totalWakeEvents: Int get() = wakeupAlarms + partialWakelockCount
}

/** Complete breakdown of Deep Doze, Light Doze, Screen-Off Awake, and Screen-On since unplug. */
data class DozeBreakdownSummary(
    val totalOnBatteryMs: Long,
    val screenOffMs: Long,
    val screenOnMs: Long,
    val deepDozeMs: Long,
    val lightDozeMs: Long,
    val awakeMs: Long,
    val deepPctOfScreenOff: Double,
    val lightPctOfScreenOff: Double,
    val awakePctOfScreenOff: Double,
    val deepPctOfTotal: Double,
    val lightPctOfTotal: Double,
    val awakePctOfTotal: Double,
    val screenOnPctOfTotal: Double,
    val deepMah: Double,
    val lightMah: Double,
    val awakeMah: Double,
    val screenOffMah: Double,
    val deepMaAvg: Double,
    val awakeMaAvg: Double,
    val totalWakeupAlarms: Int,
    val totalPartialWakelockCount: Int,
    val totalPartialWakelockMs: Long,
    val rating: String, // "Excellent" | "Good" | "Fair" | "Poor"
    val culprits: List<DozeCulpritApp>,
    val recordedDeepSessions: Int,
    val recordedLightSessions: Int,
    val recordedBlockedSessions: Int,
    val recordedResistingFrequency: Map<String, Int>,
)

/** Pure-Kotlin analyzer powering the dedicated Usage → Doze & Wakeups tab. */
object DozeStatsAnalyzer {

    fun analyze(
        report: BatteryStatsReport,
        designCapacityMah: Int,
        dozeSessions: List<DozeSessionRecord> = emptyList(),
        packageToUid: (String) -> Int? = { null },
    ): DozeBreakdownSummary {
        val bd = ForensicsEngine.breakdown(report, designCapacityMah)
        val offMs = (bd.deepSleepMs + bd.lightDozeMs + bd.screenOffAwakeMs).coerceAtLeast(0L)
        fun offShare(ms: Long): Double = if (offMs > 0L) (ms.toDouble() / offMs * 100.0).coerceIn(0.0, 100.0) else 0.0

        val deepOffPct = offShare(bd.deepSleepMs)
        val lightOffPct = offShare(bd.lightDozeMs)
        val awakeOffPct = offShare(bd.screenOffAwakeMs)

        val rating = when {
            offMs < 5 * 60_000L -> "Fair"
            deepOffPct >= 75.0 -> "Excellent"
            deepOffPct >= 50.0 -> "Good"
            deepOffPct >= 25.0 -> "Fair"
            else -> "Poor"
        }

        // Group partial wakelocks by resolved numeric UID
        val wlByUid = mutableMapOf<Int, MutableList<pl.foxsoftware.batterywatch.data.TimedEntry>>()
        for (wl in report.partialWakelocks) {
            val owner = wl.owner ?: continue
            val uid = BatteryStatsParser.parseUid(owner)
            if (uid >= 0) {
                wlByUid.getOrPut(uid) { mutableListOf() }.add(wl)
            }
        }

        // Count how many recorded DozeDb sessions each package resisted Deep Doze
        val resistFreq = mutableMapOf<String, Int>()
        val resistByUid = mutableMapOf<Int, Int>()
        var recDeep = 0
        var recLight = 0
        var recBlocked = 0
        for (s in dozeSessions) {
            when (s.mode) {
                "FORCED_DEEP", "DEEP" -> recDeep++
                "LIGHT" -> recLight++
                else -> recBlocked++
            }
            s.resistingApps.split(',')
                .map { it.substringBefore(" (").trim() }
                .filter { it.isNotEmpty() && !it.startsWith("UID ") }
                .distinct()
                .forEach { pkg ->
                    resistFreq[pkg] = (resistFreq[pkg] ?: 0) + 1
                    packageToUid(pkg)?.let { uid ->
                        resistByUid[uid] = (resistByUid[uid] ?: 0) + 1
                    }
                }
        }

        val appByUid = report.apps.associateBy { it.uid }
        val allUids = buildSet {
            addAll(appByUid.keys)
            addAll(wlByUid.keys)
            addAll(resistByUid.keys)
        }

        val culprits = allUids.mapNotNull { uid ->
            val app = appByUid[uid]
            val wls = wlByUid[uid].orEmpty()
            val wlCount = wls.sumOf { it.count }
            val wlMs = wls.sumOf { it.durationMs }
            val alarms = app?.wakeupAlarms ?: 0
            val offMah = app?.onBatteryScreenOffMah ?: 0.0
            val bgMs = app?.backgroundMs ?: 0L
            val fgsMs = app?.fgServiceMs ?: 0L
            val resistCount = resistByUid[uid] ?: 0

            if (alarms == 0 && wlCount == 0 && offMah < 0.5 && resistCount == 0) {
                null
            } else {
                DozeCulpritApp(
                    uid = uid,
                    uidLabel = app?.uidLabel ?: wls.firstOrNull()?.owner ?: uid.toString(),
                    wakeupAlarms = alarms,
                    partialWakelockCount = wlCount,
                    partialWakelockMs = wlMs,
                    screenOffMah = offMah,
                    backgroundMs = bgMs,
                    fgServiceMs = fgsMs,
                    topWakelockTags = wls.sortedByDescending { max(it.durationMs, it.count.toLong()) }
                        .map { it.name }
                        .distinct()
                        .take(2),
                    dozeResistCount = resistCount,
                )
            }
        }.sortedWith(
            compareByDescending<DozeCulpritApp> { it.wakeupAlarms }
                .thenByDescending { it.partialWakelockCount }
                .thenByDescending { it.screenOffMah },
        )

        return DozeBreakdownSummary(
            totalOnBatteryMs = bd.totalOnBatteryMs,
            screenOffMs = offMs,
            screenOnMs = bd.screenOnMs,
            deepDozeMs = bd.deepSleepMs,
            lightDozeMs = bd.lightDozeMs,
            awakeMs = bd.screenOffAwakeMs,
            deepPctOfScreenOff = deepOffPct,
            lightPctOfScreenOff = lightOffPct,
            awakePctOfScreenOff = awakeOffPct,
            deepPctOfTotal = bd.deepSleepSharePct,
            lightPctOfTotal = bd.lightDozeSharePct,
            awakePctOfTotal = bd.screenOffAwakeSharePct,
            screenOnPctOfTotal = bd.screenOnSharePct,
            deepMah = bd.deepSleepDrainMah,
            lightMah = bd.lightDozeDrainMah,
            awakeMah = bd.screenOffAwakeDrainMah,
            screenOffMah = bd.screenOffDrainMah,
            deepMaAvg = bd.deepSleepMaAvg,
            awakeMaAvg = bd.screenOffAwakeMaAvg,
            totalWakeupAlarms = report.apps.sumOf { it.wakeupAlarms },
            totalPartialWakelockCount = report.partialWakelocks.sumOf { it.count },
            totalPartialWakelockMs = report.partialWakelockMs,
            rating = rating,
            culprits = culprits,
            recordedDeepSessions = recDeep,
            recordedLightSessions = recLight,
            recordedBlockedSessions = recBlocked,
            recordedResistingFrequency = resistFreq.entries
                .sortedByDescending { it.value }
                .associate { it.key to it.value },
        )
    }

    fun pctInt(value: Double): String = "${value.roundToInt().coerceIn(0, 100)}%"

    /** Formats screen-off share and mAh safely without passing an interpolated `%` into String.format. */
    fun formatOffSummary(pct: Double, mah: Double): String =
        "${pctInt(pct)} off · " + String.format(java.util.Locale.US, "%.0f mAh", mah)
}
