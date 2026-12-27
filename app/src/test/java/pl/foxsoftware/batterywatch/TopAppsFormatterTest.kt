package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.data.AppUsage
import pl.foxsoftware.batterywatch.widgets.TopAppsFormatter

class TopAppsFormatterTest {

    private fun app(uid: Int, label: String, onMah: Double, offMah: Double) = AppUsage(
        uid = uid,
        uidLabel = label,
        totalMah = onMah + offMah,
        onBatteryScreenOnMah = onMah,
        onBatteryScreenOffMah = offMah,
        chargingMah = 0.0,
        screenOffComponents = emptyMap(),
    )

    @Test
    fun picksTop3BatteryDrainersAndRoundTripsCleanly() {
        val apps = listOf(
            app(1001, "u0a1", 50.0, 12.0),
            app(1002, "u0a2", 420.0, 80.0), // #1: 500 mAh
            app(1003, "u0a3", 120.0, 80.0), // #2: 200 mAh
            app(1004, "u0a4", 90.0, 60.0),  // #3: 150 mAh
            app(1005, "u0a5", 0.2, 0.1),    // filtered out (< 0.5)
        )
        val names = mapOf(
            1001 to "Maps",
            1002 to "YouTube",
            1003 to "Android\u001FSystem", // delimiter inside label must be sanitized
            1004 to "Chrome",
            1005 to "TinyApp",
        )
        val top3 = TopAppsFormatter.pickTop3(apps, { names[it] ?: "App $it" }, totalDischargeMah = 1000.0)
        assertEquals(3, top3.size)
        assertEquals("YouTube", top3[0].label)
        assertEquals(50, top3[0].sharePct)
        assertEquals(500, top3[0].mah)
        assertEquals("50% · 500 mAh", top3[0].metricText)
        assertEquals("Android System", top3[1].label)
        assertEquals(20, top3[1].sharePct)
        assertEquals("Chrome", top3[2].label)
        assertEquals(15, top3[2].sharePct)

        val encoded = TopAppsFormatter.encode(top3)
        val decoded = TopAppsFormatter.decode(encoded)
        assertEquals(top3, decoded)
        assertTrue(decoded.all { it.exactBatteryStats })
    }
}
