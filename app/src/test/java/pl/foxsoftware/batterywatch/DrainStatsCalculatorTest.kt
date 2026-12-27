package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.data.Sample
import pl.foxsoftware.batterywatch.widgets.DrainStatsCalculator

class DrainStatsCalculatorTest {

    @Test
    fun computesCurveSotAndEnduranceSinceLastUnplug() {
        val base = 1_766_800_000_000L
        val samples = listOf(
            // Earlier charging session ending at 100%
            Sample(base, 95, -2000, 32.0, charging = true, screenOnFraction = 0.0),
            Sample(base + 15 * 60_000L, 100, -400, 31.0, charging = true, screenOnFraction = 0.0),
            // Discharging for 4 hours: drops 100 -> 80 (20% = 5.0%/h), 50% SoT = 2h SoT
            Sample(base + 75 * 60_000L, 95, 300, 30.0, charging = false, screenOnFraction = 0.5),
            Sample(base + 135 * 60_000L, 90, 320, 30.5, charging = false, screenOnFraction = 0.5),
            Sample(base + 195 * 60_000L, 85, 310, 31.0, charging = false, screenOnFraction = 0.5),
            Sample(base + 255 * 60_000L, 80, 330, 31.5, charging = false, screenOnFraction = 0.5),
        )
        val res = DrainStatsCalculator.compute(
            samples = samples,
            liveLevelPct = 80,
            nowTs = base + 255 * 60_000L,
            currentlyCharging = false,
        )

        assertEquals(100, res.startLevelPct)
        assertEquals(80, res.currentLevelPct)
        assertEquals(20, res.dropPct)
        assertEquals(4 * 3_600_000L, res.unpluggedMs)
        assertEquals(2 * 3_600_000L, res.screenOnMs)
        assertEquals(2 * 3_600_000L, res.screenOffMs)
        assertEquals("2h", res.sotSoFarText)
        assertEquals("2h", res.screenOffText)
        assertNotNull(res.pctPerHour)
        assertEquals(5.0, res.pctPerHour!!, 0.05)
        // At 5%/h with 80% left => ~16h left
        assertEquals("~16h left", res.etaHeadline)
        // 2h SoT per 20% => 10h total SoT => ~8h SoT left
        assertEquals("~8h", res.sotLeftText)
        assertTrue(res.points.size >= 5)
    }
}
