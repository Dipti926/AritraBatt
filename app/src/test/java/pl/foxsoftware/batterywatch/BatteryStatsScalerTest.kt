package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.data.AppUsage
import pl.foxsoftware.batterywatch.data.BatteryStatsReport
import pl.foxsoftware.batterywatch.domain.BatteryStatsScaler
import pl.foxsoftware.batterywatch.domain.BatteryTopologyDetector
import pl.foxsoftware.batterywatch.domain.ForensicsEngine
import pl.foxsoftware.batterywatch.domain.TopologyInput

class BatteryStatsScalerTest {

    /** Uses exact numbers observed on the user's iQOO 13 (I2401 / OriginOS 7) screenshots. */
    private fun iqoo13RawReport(): BatteryStatsReport = BatteryStatsReport(
        timeOnBatteryMs = (17 * 60 + 12) * 60_000L,
        screenOffTimeMs = (11 * 60 + 23) * 60_000L,
        screenOnTimeMs = (5 * 60 + 49) * 60_000L,
        screenOnCount = 40,
        dischargeMah = 1637.0,
        screenOnDischargeMah = 1011.0,
        screenOffDischargeMah = 626.0,
        deepDozeDischargeMah = 557.0,
        lightDozeDischargeMah = 138.0,
        dischargedPctLower = 69,
        dischargedPctUpper = 70,
        dischargedPctScreenOn = 46,
        dischargedPctScreenOff = 24,
        estimatedCapacityMah = 2350,
        deepIdleMs = (10 * 60 + 21) * 60_000L,
        lightIdleMs = (1 * 60 + 56) * 60_000L,
        connectivityChanges = 10,
        fullWakelockMs = 0L,
        partialWakelockMs = 0L,
        wifiMulticastWakelockMs = 0L,
        brightnessPct = emptyMap(),
        wifiDisconnectedMs = 0L,
        cellPoorSignalPct = 0.0,
        bluetoothScanMs = 0L,
        globalPower = emptyMap(),
        apps = listOf(
            AppUsage(
                uid = 10200,
                uidLabel = "u0a200",
                totalMah = 400.0,
                onBatteryScreenOnMah = 300.0,
                onBatteryScreenOffMah = 100.0,
                chargingMah = 0.0,
                screenOffComponents = emptyMap(),
            ),
        ),
        partialWakelocks = emptyList(),
        kernelWakelocks = emptyList(),
        wakeupReasons = emptyList(),
    )

    @Test
    fun scale_iqoo13OriginOsUnderReportedMah_calibratesToTrue6000MahPack() {
        val raw = iqoo13RawReport()
        val topo = BatteryTopologyDetector.detect(
            TopologyInput(model = "I2401", voltageMv = 3950, levelPct = 30),
        )
        assertEquals(6000, topo.designCapacityMah)

        val scaled = BatteryStatsScaler.scale(raw, topo)
        assertTrue(scaled.wasScaled)
        assertNotNull(scaled.calibrationNote)
        // 69.5% of 6000 mAh = 4170 mAh (instead of raw 1637 mAh!)
        assertEquals(4170.0, scaled.report.dischargeMah, 2.0)
        assertEquals(6000, scaled.report.estimatedCapacityMah)
        assertTrue(scaled.report.screenOnDischargeMah > 2500.0)
        assertTrue(scaled.report.screenOffDischargeMah > 1500.0)
        assertEquals(scaled.report.apps.first().totalMah, 400.0 * scaled.scaleFactor, 0.5)

        // Forensics breakdown clamps overlapping Deep+Light durations/mAh and aligns Screen-On %/h
        val bd = ForensicsEngine.breakdown(scaled.report, topo.designCapacityMah)
        assertEquals(scaled.report.screenOffTimeMs, bd.deepSleepMs + bd.lightDozeMs + bd.screenOffAwakeMs)
        assertEquals(scaled.report.screenOffDischargeMah, bd.deepSleepDrainMah + bd.lightDozeDrainMah + bd.screenOffAwakeDrainMah, 0.5)
        assertEquals(0L, bd.screenOffAwakeMs)
        assertEquals(0.0, bd.screenOffAwakeSharePct, 0.01)
        assertTrue(bd.lightDozeSharePct > 1.0)
        assertEquals(raw.screenOnPctPerHour, bd.screenOnPctPerHour, 0.05)
    }

    @Test
    fun scale_accurateSingleCellPhone_keepsScaleFactorOne() {
        val accurate = iqoo13RawReport().copy(
            dischargeMah = 3500.0,
            screenOnDischargeMah = 2300.0,
            screenOffDischargeMah = 1200.0,
            estimatedCapacityMah = 5000,
        )
        val topo = BatteryTopologyDetector.detect(
            TopologyInput(model = "Pixel 9", voltageMv = 4000, batteryStatsCapacityMah = 5000),
        )
        val scaled = BatteryStatsScaler.scale(accurate, topo)
        assertFalse(scaled.wasScaled)
        assertNull(scaled.calibrationNote)
        assertEquals(3500.0, scaled.report.dischargeMah, 0.01)
    }
}
