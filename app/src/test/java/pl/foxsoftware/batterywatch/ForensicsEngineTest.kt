package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.data.AppUsage
import pl.foxsoftware.batterywatch.data.BatteryStatsReport
import pl.foxsoftware.batterywatch.data.PowerComponent
import pl.foxsoftware.batterywatch.domain.ForensicsEngine

class ForensicsEngineTest {

    private fun sampleReport(): BatteryStatsReport = BatteryStatsReport(
        timeOnBatteryMs = 10 * 3_600_000L,
        screenOffTimeMs = 7 * 3_600_000L,
        screenOnTimeMs = 3 * 3_600_000L,
        screenOnCount = 15,
        dischargeMah = 1500.0,
        screenOnDischargeMah = 1100.0,
        screenOffDischargeMah = 400.0,
        deepDozeDischargeMah = 120.0,
        lightDozeDischargeMah = 40.0,
        dischargedPctLower = 24,
        dischargedPctUpper = 26,
        dischargedPctScreenOn = 18,
        dischargedPctScreenOff = 7,
        estimatedCapacityMah = 6000,
        deepIdleMs = 5 * 3_600_000L,
        lightIdleMs = 1 * 3_600_000L,
        connectivityChanges = 5,
        fullWakelockMs = 0L,
        partialWakelockMs = 30 * 60_000L,
        wifiMulticastWakelockMs = 0L,
        brightnessPct = emptyMap(),
        wifiDisconnectedMs = 0L,
        cellPoorSignalPct = 10.0,
        bluetoothScanMs = 0L,
        globalPower = mapOf(
            BatteryStatsReport.STATE_TOTAL to mapOf(
                "cpu" to PowerComponent(435.0, null),
                "mobile_radio" to PowerComponent(178.0, null),
                "screen" to PowerComponent(115.0, null),
            ),
        ),
        apps = listOf(
            AppUsage(10100, "u0a100", 120.0, 20.0, 100.0, 0.0, emptyMap()),
        ),
        partialWakelocks = emptyList(),
        kernelWakelocks = emptyList(),
        wakeupReasons = emptyList(),
    )

    @Test
    fun reconcilesDeepSleepOnVsAwakeOffBreakdown() {
        val bd = ForensicsEngine.breakdown(sampleReport(), designCapacityMah = 6000)
        assertEquals(50.0, bd.deepSleepSharePct, 0.1)
        assertEquals(10.0, bd.lightDozeSharePct, 0.1)
        assertEquals(10.0, bd.screenOffAwakeSharePct, 0.1)
        assertEquals(30.0, bd.screenOnSharePct, 0.1)
        // Screen-off awake drain = 400 - 120 (deep) - 40 (light) = 240 mAh over 1h!
        assertEquals(240.0, bd.screenOffAwakeDrainMah, 0.1)
        assertEquals(24.0, bd.deepSleepMaAvg, 0.1)
        assertEquals(240.0, bd.screenOffAwakeMaAvg, 0.1)
        assertTrue(bd.screenOffAwakePctPerHour > bd.deepSleepPctPerHour)
    }

    @Test
    fun baselineJsonRoundTripAndDeltaCalculation() {
        val baseReport = sampleReport()
        val base = ForensicsEngine.captureBaseline(baseReport, levelPct = 80, label = "Sleep", timestamp = 1_000L)
        val restored = ForensicsEngine.fromJson(ForensicsEngine.toJson(base))
        assertNotNull(restored)

        val later = baseReport.copy(
            screenOffTimeMs = baseReport.screenOffTimeMs + 2 * 3_600_000L,
            deepIdleMs = baseReport.deepIdleMs + 90 * 60_000L,
            screenOffDischargeMah = baseReport.screenOffDischargeMah + 65.0,
            apps = listOf(AppUsage(10100, "u0a100", 145.0, 20.0, 125.0, 0.0, emptyMap())),
        )
        val delta = ForensicsEngine.computeDelta(restored!!, later, currentLevelPct = 78, nowMs = 1_000L + 2 * 3_600_000L)
        assertEquals(65.0, delta.deltaDrainMah, 0.1)
        assertEquals(2, delta.deltaLevelPct)
        assertEquals(75.0, delta.deepSleepPct, 0.1)
        assertEquals(25.0, delta.topApps.first().deltaMah, 0.1)
    }
}
