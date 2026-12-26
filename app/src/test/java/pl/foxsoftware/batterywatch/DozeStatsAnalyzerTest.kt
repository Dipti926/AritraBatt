package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.data.AppUsage
import pl.foxsoftware.batterywatch.data.BatteryStatsReport
import pl.foxsoftware.batterywatch.data.DozeSessionRecord
import pl.foxsoftware.batterywatch.data.TimedEntry
import pl.foxsoftware.batterywatch.domain.DozeStatsAnalyzer

class DozeStatsAnalyzerTest {

    @Test
    fun analyze_computesLightDeepAwakeAndRanksWakeupCulprits() {
        val report = BatteryStatsReport(
            timeOnBatteryMs = 10 * 3_600_000L,
            screenOffTimeMs = 8 * 3_600_000L,
            screenOnTimeMs = 2 * 3_600_000L,
            screenOnCount = 12,
            dischargeMah = 1200.0,
            screenOnDischargeMah = 900.0,
            screenOffDischargeMah = 300.0,
            deepDozeDischargeMah = 120.0,
            lightDozeDischargeMah = 80.0,
            dischargedPctLower = 20,
            dischargedPctUpper = 20,
            dischargedPctScreenOn = 15,
            dischargedPctScreenOff = 5,
            estimatedCapacityMah = 6000,
            deepIdleMs = 6 * 3_600_000L,
            lightIdleMs = 1 * 3_600_000L,
            connectivityChanges = 4,
            fullWakelockMs = 0L,
            partialWakelockMs = 10 * 60_000L,
            wifiMulticastWakelockMs = 0L,
            brightnessPct = emptyMap(),
            wifiDisconnectedMs = 0L,
            cellPoorSignalPct = 0.0,
            bluetoothScanMs = 0L,
            globalPower = emptyMap(),
            apps = listOf(
                AppUsage(
                    uid = 10200, uidLabel = "u0a200", totalMah = 80.0,
                    onBatteryScreenOnMah = 40.0, onBatteryScreenOffMah = 40.0,
                    chargingMah = 0.0, screenOffComponents = emptyMap(),
                    wakeupAlarms = 42,
                ),
                AppUsage(
                    uid = 10201, uidLabel = "u0a201", totalMah = 20.0,
                    onBatteryScreenOnMah = 10.0, onBatteryScreenOffMah = 10.0,
                    chargingMah = 0.0, screenOffComponents = emptyMap(),
                    wakeupAlarms = 5,
                ),
            ),
            partialWakelocks = listOf(
                TimedEntry("u0a200", "WakeTagA", 6 * 60_000L, 19),
                TimedEntry("u0a201", "WakeTagB", 2 * 60_000L, 3),
            ),
            kernelWakelocks = emptyList(),
            wakeupReasons = emptyList(),
        )
        val sessions = listOf(
            DozeSessionRecord(
                startTs = 0L, endTs = 6 * 3_600_000L, mode = "FORCED_DEEP",
                startLevel = 90, endLevel = 88, mahUsed = 120.0,
                breakerReason = "Screen On", breakerWakelocks = "WakeTagA",
                resistingApps = "com.example.hog (exempt)",
            ),
        )

        val summary = DozeStatsAnalyzer.analyze(
            report = report,
            designCapacityMah = 6000,
            dozeSessions = sessions,
            packageToUid = { pkg -> if (pkg == "com.example.hog") 10200 else null },
        )

        assertEquals(6 * 3_600_000L, summary.deepDozeMs)
        assertEquals(1 * 3_600_000L, summary.lightDozeMs)
        assertEquals(1 * 3_600_000L, summary.awakeMs)
        assertEquals(75.0, summary.deepPctOfScreenOff, 0.1)
        assertEquals("Excellent", summary.rating)
        assertEquals(47, summary.totalWakeupAlarms)
        assertEquals(22, summary.totalPartialWakelockCount)
        assertEquals(10200, summary.culprits.first().uid)
        assertEquals(19, summary.culprits.first().partialWakelockCount)
        assertEquals(1, summary.culprits.first().dozeResistCount)
        assertTrue(summary.culprits.first().topWakelockTags.contains("WakeTagA"))
        assertEquals("75% off · 120 mAh", DozeStatsAnalyzer.formatOffSummary(summary.deepPctOfScreenOff, summary.deepMah))
        assertEquals("0% off · 0 mAh", DozeStatsAnalyzer.formatOffSummary(0.0, 0.0))
    }
}
