package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.data.SysfsReader

class SysfsReaderTest {

    @Test
    fun parsesDumpsysBatteryAndSysfsDualCellNodes() {
        val dumpsys = """
            Current Battery Service state:
              AC powered: false
              USB powered: false
              status: 3
              health: 2
              level: 83
              scale: 100
              voltage: 4076
              temperature: 292
              technology: Li-ion
              Charge counter: 1929000
              Cycle count: 560
              state of health: 84
        """.trimIndent()

        val sysfs = """
            __PS__:battery
            __PS__:fg_master
            __PS__:fg_slave
            battery/charge_full_design=3000000
            battery/voltage_max=8900000
            battery/battery_num=2
        """.trimIndent()

        val snap = SysfsReader.parseCombined(dumpsys, sysfs)
        assertTrue(snap.sourceAvailable)
        assertEquals(83, snap.dumpsysLevelPct)
        assertEquals(4076, snap.dumpsysVoltageMv)
        assertEquals(1_929_000L, snap.rawChargeCounterUah)
        assertEquals(560, snap.cycleCount)
        assertEquals(84, snap.stateOfHealthPct)
        assertEquals(3_000_000L, snap.chargeFullDesignUah)
        assertEquals(8_900_000L, snap.voltageMaxUv)
        assertEquals(2, snap.batteryNum)
        assertTrue(snap.hasSecondaryFuelGauge)
        assertEquals("fg_slave", snap.secondaryNodeName)
    }

    @Test
    fun parsesCpuThermalZoneTemperatures() {
        val output = """
            battery=29200
            cpuss-0-usr=43600
            cpu-1-0-usr=41200
            skin-therm=35100
        """.trimIndent()
        val cpu = SysfsReader.parseCpuTempFromZones(output)
        assertEquals(43.6, cpu!!, 0.01)
    }

    @Test
    fun parsesVivoOriginOs7DualCellNodes() {
        val sysfs = """
            __PS__:battery
            __PS__:vivo_chg
            __PS__:secondary_bms
            vivo_chg/battery_soh=84
            vivo_chg/sub_batt_present=1
            battery/charge_full_design=3000000
        """.trimIndent()
        val snap = SysfsReader.parseCombined("", sysfs)
        assertEquals(84, snap.stateOfHealthPct)
        assertEquals(true, snap.dualCellFlag)
        assertTrue(snap.hasSecondaryFuelGauge)
        assertEquals("secondary_bms", snap.secondaryNodeName)
    }
}
