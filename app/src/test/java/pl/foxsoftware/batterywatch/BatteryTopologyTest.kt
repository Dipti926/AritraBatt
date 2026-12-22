package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.domain.BatteryTopologyDetector
import pl.foxsoftware.batterywatch.domain.CellTopology
import pl.foxsoftware.batterywatch.domain.Confidence
import pl.foxsoftware.batterywatch.domain.SysfsBatterySnapshot
import pl.foxsoftware.batterywatch.domain.TopologyInput
import pl.foxsoftware.batterywatch.domain.TopologyMode

class BatteryTopologyTest {

    @Test
    fun detectsIqoo13DualCellSeriesFromExactScreenshotValues() {
        // Exact telemetry from the user's iQOO 13 (I2401 / PD2408F) screenshots:
        // 83%, raw charge_counter 1,929 mAh, raw voltage 4.076 V, raw current -257 mA, SoH 84%.
        val result = BatteryTopologyDetector.detect(
            TopologyInput(
                manufacturer = "vivo",
                model = "I2401",
                buildDisplay = "PD2408F_EX_A_17.2.12.1.W30",
                levelPct = 83,
                voltageMv = 4076,
                chargeCounterUah = 1_929_000L,
                systemStateOfHealthPct = 84,
                cycleCount = 560,
            ),
        )
        assertEquals(CellTopology.DUAL_SERIES, result.topology)
        assertEquals(2, result.cellCount)
        assertEquals(6000, result.designCapacityMah)
        assertEquals(2.0, result.capacityMultiplier, 1e-6)
        assertEquals(2.0, result.voltageMultiplier, 1e-6)
        assertEquals(Confidence.HIGH, result.confidence)
        assertTrue(result.isSiliconCarbon)

        // True pack voltage = 2 * 4.076 V = 8.152 V
        assertEquals(8152, result.packVoltageMv(4076))
        assertEquals(4076, result.cellVoltageMv(4076))

        // Exact pack power = 8.152 V * 0.257 A = 2.095 W (NOT halved 1.047 W!)
        assertEquals(2.095064, result.packPowerW(257, 4076), 1e-3)

        // Corrected full capacity from 2,440 mAh raw reading = 4,880 mAh (81.3%, NOT 40.7%!)
        assertEquals(4880.0, result.correctedChargeMah(2_440_000L), 1e-3)
        assertEquals(4880.0 / 6000.0 * 100.0, 81.333, 0.05)
    }

    @Test
    fun doesNotDoubleCountPreScaled2SHal() {
        // OnePlus 13 / 2S HAL where charge_counter already reports full 1S-equivalent (5,400 / 6,000 mAh).
        val result = BatteryTopologyDetector.detect(
            TopologyInput(
                model = "CPH2653",
                levelPct = 50,
                voltageMv = 3950,
                chargeCounterUah = 2_700_000L, // 5,400 mAh full (already 1S-equivalent!)
            ),
        )
        assertEquals(CellTopology.DUAL_SERIES, result.topology)
        assertEquals(1.0, result.capacityMultiplier, 1e-6)
        assertTrue(result.currentAlreadyScaledTo1S)
        // Power must NOT be doubled when HAL already reports 1S-equivalent current & per-cell voltage.
        assertEquals(3.950 * 2.0, result.packPowerW(2000, 3950), 1e-3)
    }

    @Test
    fun detectsDirectHighPackVoltageAs2SWithoutDoubleScalingVoltage() {
        val result = BatteryTopologyDetector.detect(
            TopologyInput(
                model = "UNKNOWN_PHONE",
                levelPct = 80,
                voltageMv = 8240, // >= 5.4 V directly proves 2S pack!
                chargeCounterUah = 2_200_000L,
                batteryStatsCapacityMah = 5500,
            ),
        )
        assertEquals(CellTopology.DUAL_SERIES, result.topology)
        assertEquals(1.0, result.voltageMultiplier, 1e-6)
        assertEquals(2.0, result.capacityMultiplier, 1e-6)
        assertEquals(8240, result.packVoltageMv(8240))
        assertEquals(4120, result.cellVoltageMv(8240))
        assertEquals(8.240 * 1.5, result.packPowerW(1500, 8240), 1e-3)
    }

    @Test
    fun detectsDualCellFromSysfsSecondaryGauge() {
        val result = BatteryTopologyDetector.detect(
            TopologyInput(
                model = "CUSTOM_OEM_X",
                levelPct = 60,
                voltageMv = 4000,
                batteryStatsCapacityMah = 6000,
                sysfs = SysfsBatterySnapshot(
                    sourceAvailable = true,
                    chargeFullDesignUah = 3_000_000L,
                    hasSecondaryFuelGauge = true,
                    secondaryNodeName = "fg_slave",
                ),
            ),
        )
        assertEquals(CellTopology.DUAL_SERIES, result.topology)
        assertEquals(2.0, result.capacityMultiplier, 1e-6)
        assertEquals(Confidence.HIGH, result.confidence)
    }

    @Test
    fun standardSingleCellStays1X() {
        val result = BatteryTopologyDetector.detect(
            TopologyInput(
                model = "Pixel 9",
                levelPct = 70,
                voltageMv = 4050,
                chargeCounterUah = 3_220_000L, // 4,600 mAh full
                batteryStatsCapacityMah = 4700,
            ),
        )
        assertEquals(CellTopology.SINGLE_CELL, result.topology)
        assertEquals(1, result.cellCount)
        assertEquals(1.0, result.capacityMultiplier, 1e-6)
        assertEquals(1.0, result.voltageMultiplier, 1e-6)
        assertEquals(4.050 * 0.5, result.packPowerW(500, 4050), 1e-3)
    }

    @Test
    fun respectsManualOverrides() {
        val forced1S = BatteryTopologyDetector.detect(
            TopologyInput(
                model = "I2401",
                levelPct = 80,
                voltageMv = 4050,
                chargeCounterUah = 2_000_000L,
                userMode = TopologyMode.FORCE_1S,
                userDesignCapacityMah = 5800,
            ),
        )
        assertEquals(CellTopology.SINGLE_CELL, forced1S.topology)
        assertEquals(1.0, forced1S.capacityMultiplier, 1e-6)
        assertEquals(5800, forced1S.designCapacityMah)
    }
}
