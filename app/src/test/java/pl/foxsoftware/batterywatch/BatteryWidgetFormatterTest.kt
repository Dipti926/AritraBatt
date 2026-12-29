package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import pl.foxsoftware.batterywatch.domain.CellTopology
import pl.foxsoftware.batterywatch.widgets.WidgetFormatter

class BatteryWidgetFormatterTest {

    @Test
    fun formatsLiveMetricsCleanlyForDischargingAndCharging() {
        assertEquals("2S", WidgetFormatter.topologyBadge(CellTopology.DUAL_SERIES))
        assertEquals("On Battery", WidgetFormatter.statusLabel(charging = false, levelPct = 78, plugged = null))
        assertEquals("Charging · AC", WidgetFormatter.statusLabel(charging = true, levelPct = 42, plugged = "AC"))
        assertEquals("Full", WidgetFormatter.statusLabel(charging = true, levelPct = 100, plugged = "AC"))

        assertEquals("1.8 W", WidgetFormatter.powerText(1.84, charging = false))
        assertEquals("+45.2 W", WidgetFormatter.powerText(-45.2, charging = true))
        assertEquals("−440 mA", WidgetFormatter.currentText(440))
        assertEquals("+5500 mA", WidgetFormatter.currentText(-5500))
        assertEquals("8.16 V", WidgetFormatter.voltageText(8156))
        assertEquals("33.7 °C", WidgetFormatter.tempText(33.74))
        assertEquals("34°C", WidgetFormatter.tempText(33.74, decimals = false))
    }

    @Test
    fun formatsHealthAndDozeStatesWithoutFormatCrash() {
        assertEquals("Calibrating", WidgetFormatter.healthHeadline(null))
        assertEquals("Charge ≥65% continuously", WidgetFormatter.healthSubLabel(null, 6000, 0))
        assertEquals("96.4%", WidgetFormatter.healthHeadline(96.42))
        assertEquals("5785 / 6000 mAh · 2 full", WidgetFormatter.healthSubLabel(5785.2, 6000, 2))

        assertEquals("EnforceDoze ON", WidgetFormatter.dozeBadge(true))
        assertEquals("EnforceDoze OFF", WidgetFormatter.dozeBadge(false))

        val rate = WidgetFormatter.overnightRateText(0.42)
        assertEquals("0.42 %/\u2060h", rate)
        assertFalse(rate.contains("%%"))
        assertEquals("−3% in 7h 15m", WidgetFormatter.overnightSubText(3, (7 * 60 + 15) * 60_000L))
        assertEquals("Forced Deep · 31m", WidgetFormatter.lastDozeHeadline("FORCED_DEEP", 31 * 60_000L))
        assertEquals("0% drop · Tap for wakeups", WidgetFormatter.lastDozeSubText(0, 31 * 60_000L))
    }
}
