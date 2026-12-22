package pl.foxsoftware.batterywatch

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.overlay.LiveNotifFormatter
import pl.foxsoftware.batterywatch.overlay.LiveNotifMetric
import pl.foxsoftware.batterywatch.overlay.LiveNotifSnapshot

class LiveNotifFormatterTest {

    private val snap = LiveNotifSnapshot(
        levelPct = 79,
        charging = false,
        equivCurrentMa = -514.0,
        packVoltageV = 8.15,
        tempC = 30.4,
        powerW = 4.19,
        ratePctPerHour = 8.6,
        avgDrainPctPerHour = 6.2,
        avgDrainMa = 372.0,
        etaMs = 9 * 3_600_000L + 12 * 60_000L,
        isDualCell = true,
    )

    @Test
    fun includesOnlySelectedMetrics() {
        val allTitle = LiveNotifFormatter.formatTitle(snap, LiveNotifMetric.entries.toSet())
        val allBody = LiveNotifFormatter.formatBody(snap, LiveNotifMetric.entries.toSet())
        assertTrue(allTitle.contains("79%"))
        assertTrue(allTitle.contains("-514 mA"))
        assertTrue(allTitle.contains("4.2 W"))
        assertTrue(allTitle.contains("8.6%/h"))
        assertTrue(allBody.contains("8.15V (2S)"))
        assertTrue(allBody.contains("30.4°C"))
        assertTrue(allBody.contains("Avg 6.2%/h"))
        assertTrue(allBody.contains("~9h 12m left"))

        val minimalTitle = LiveNotifFormatter.formatTitle(snap, setOf(LiveNotifMetric.PERCENT))
        val minimalBody = LiveNotifFormatter.formatBody(snap, setOf(LiveNotifMetric.PERCENT))
        assertTrue(minimalTitle.contains("79%"))
        assertFalse(minimalTitle.contains("mA"))
        assertTrue(minimalBody.isEmpty())
    }
}
