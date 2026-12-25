package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.data.DozeEventRecord
import pl.foxsoftware.batterywatch.data.DozeSessionRecord
import pl.foxsoftware.batterywatch.domain.OvernightDrainResult
import pl.foxsoftware.batterywatch.domain.OvernightReportBuilder
import pl.foxsoftware.batterywatch.domain.OvernightReportInput

class OvernightReportTest {

    private val baseTs = 1_766_700_000_000L
    private val clock: (Long) -> String = { ts -> "T${(ts - baseTs) / 60_000L}m" }

    @Test
    fun build_withDozeSessions_includesDozeBreakdownWakelocksAndApps() {
        val sessions = listOf(
            DozeSessionRecord(
                startTs = baseTs,
                endTs = baseTs + 6 * 3_600_000L,
                mode = "FORCED_DEEP",
                startLevel = 90,
                endLevel = 88,
                mahUsed = 120.0,
                breakerReason = "Screen On",
                breakerWakelocks = "AlarmManager (1m12s), AudioMix (45s)",
                resistingApps = "com.whatsapp, com.instagram.android",
            ),
            DozeSessionRecord(
                startTs = baseTs + 6 * 3_600_000L,
                endTs = baseTs + 7 * 3_600_000L,
                mode = "LIGHT",
                startLevel = 88,
                endLevel = 87,
                mahUsed = 60.0,
                breakerReason = "Screen On",
                breakerWakelocks = "AudioMix (45s)",
                resistingApps = "com.whatsapp",
            ),
        )
        val events = listOf(
            DozeEventRecord(timestamp = baseTs + 60_000L, eventType = "FORCED_DEEP", state = "IDLE", detail = ""),
            DozeEventRecord(timestamp = baseTs + 2 * 3_600_000L, eventType = "RE_ENFORCE", state = "IDLE", detail = ""),
            DozeEventRecord(timestamp = baseTs + 3 * 3_600_000L, eventType = "MAINTENANCE", state = "IDLE_MAINTENANCE", detail = ""),
            DozeEventRecord(timestamp = baseTs + 10_000L, eventType = "AUTO_CLOSE", state = "SCREEN_OFF", detail = ""),
        )
        val history = OvernightDrainResult(
            startTs = baseTs,
            endTs = baseTs + 7 * 3_600_000L,
            durationMs = 7 * 3_600_000L,
            startLevel = 90,
            endLevel = 87,
            dropPct = 3,
            dropMah = 180.0,
            pctPerHour = 3.0 / 7.0,
            maAvg = 180.0 / 7.0,
            avgTempC = 26.8,
            deepSleepEstimatePct = 88,
            rating = "Good",
        )

        val report = OvernightReportBuilder.build(
            OvernightReportInput(
                dozeSessions = sessions,
                dozeEvents = events,
                historyOvernight = history,
                capacityMah = 6000,
                clockFormatter = clock,
            ),
        )

        assertNotNull(report)
        report!!
        assertEquals("doze_db", report.source)
        assertEquals(3, report.dropPct)
        assertEquals(180.0, report.dropMah, 0.1)
        assertEquals(86, report.deepDozePct)
        assertEquals(1, report.forcedCount)
        assertEquals(1, report.reEnforceCount)
        assertEquals(1, report.maintenanceCount)
        assertEquals(1, report.autoCloseCount)
        assertEquals(listOf("AlarmManager (1m12s)", "AudioMix (45s)"), report.wakelocks)
        assertEquals(listOf("com.whatsapp", "com.instagram.android"), report.resistingApps)
        assertTrue(report.bigText.contains("Deep Doze ON: 6h (86%)"))
        assertTrue(report.bigText.contains("Light/Off: 1h (14%)"))
        assertTrue(report.bigText.contains("Avg temp: 26.8 °C"))
        assertTrue(report.bigText.contains("Wakelocks: AlarmManager (1m12s), AudioMix (45s)"))
        assertTrue(report.bigText.contains("Background apps: com.whatsapp, com.instagram.android"))
    }

    @Test
    fun build_historyOnlyFallback_producesEstimatedReport() {
        val history = OvernightDrainResult(
            startTs = baseTs,
            endTs = baseTs + 8 * 3_600_000L,
            durationMs = 8 * 3_600_000L,
            startLevel = 80,
            endLevel = 78,
            dropPct = 2,
            dropMah = 120.0,
            pctPerHour = 0.25,
            maAvg = 15.0,
            avgTempC = 25.0,
            deepSleepEstimatePct = 95,
            rating = "Excellent",
        )

        val report = OvernightReportBuilder.build(
            OvernightReportInput(
                dozeSessions = emptyList(),
                dozeEvents = emptyList(),
                historyOvernight = history,
                capacityMah = 6000,
                clockFormatter = clock,
            ),
        )

        assertNotNull(report)
        assertEquals("history_only", report!!.source)
        assertTrue(report.title.contains("Excellent"))
        assertTrue(report.bigText.contains("Est. Deep Sleep: ~95%"))
    }

    @Test
    fun build_shortSessionWithoutPreview_returnsNull() {
        val shortSession = listOf(
            DozeSessionRecord(
                startTs = baseTs,
                endTs = baseTs + 45 * 60_000L,
                mode = "FORCED_DEEP",
                startLevel = 70,
                endLevel = 70,
                mahUsed = 10.0,
                breakerReason = "Screen On",
                breakerWakelocks = "",
                resistingApps = "",
            ),
        )
        assertNull(
            OvernightReportBuilder.build(
                OvernightReportInput(
                    dozeSessions = shortSession,
                    dozeEvents = emptyList(),
                    historyOvernight = null,
                    capacityMah = 6000,
                    clockFormatter = clock,
                ),
            ),
        )
        assertNotNull(
            OvernightReportBuilder.build(
                OvernightReportInput(
                    dozeSessions = shortSession,
                    dozeEvents = emptyList(),
                    historyOvernight = null,
                    capacityMah = 6000,
                    clockFormatter = clock,
                    allowShortPreview = true,
                ),
            ),
        )
    }

    @Test
    fun isMorningWindow_matchesExpectedHours() {
        assertFalse(OvernightReportBuilder.isMorningWindow(2))
        assertFalse(OvernightReportBuilder.isMorningWindow(4))
        assertTrue(OvernightReportBuilder.isMorningWindow(5))
        assertTrue(OvernightReportBuilder.isMorningWindow(8))
        assertTrue(OvernightReportBuilder.isMorningWindow(13))
        assertFalse(OvernightReportBuilder.isMorningWindow(14))
        assertFalse(OvernightReportBuilder.isMorningWindow(23))
    }
}
