package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.data.BatteryStatsParser
import pl.foxsoftware.batterywatch.domain.DeviceSnapshot
import pl.foxsoftware.batterywatch.domain.Finding
import pl.foxsoftware.batterywatch.domain.FindingsEngine
import pl.foxsoftware.batterywatch.domain.FixAction
import pl.foxsoftware.batterywatch.domain.RepairPlanner
import pl.foxsoftware.batterywatch.domain.Severity
import pl.foxsoftware.batterywatch.domain.Txt

class RepairPlanTest {

    private val report = BatteryStatsParser.parse(javaClass.classLoader!!.getResource("batterystats_cph2609.txt")!!.readText())
    private val t = Txt.Raw("x")

    private fun plan(
        findings: List<Finding>,
        device: DeviceSnapshot = DeviceSnapshot(),
        restricted: Set<String> = emptySet(),
        marked: Set<String> = emptySet(),
        shizuku: Boolean = false,
        offRate: Double? = 2.0,
    ) = RepairPlanner.build(findings, offRate, device, restricted, emptySet(), marked, shizuku)

    @Test
    fun cycleIdFromDump() {
        assertEquals("2026-10-30-18-05-05", report.startClockTime)
    }

    @Test
    fun realDumpSplitsIntoSummaryStepsAndInfo() {
        val device = DeviceSnapshot(screenOffTimeoutMs = 1_800_000, autoBrightness = false, bleScanAlways = true,
            gesturesShortcut = FixAction.OpenSettings(FindingsEngine.ACTION_OPLUS_GESTURES, Txt.Raw("gesty")),
        )
        val findings = FindingsEngine.evaluate(report, device, { "uid$it" }, { "pkg$it" }, { "pkg$it" })
        val p = plan(findings, device, offRate = report.screenOffPctPerHour)

        assertEquals("screen_off_drain", p.summary?.id)
        assertTrue(p.steps.none { it.finding.id == "screen_off_drain" })
        assertTrue(p.steps.all { it.finding.actions.isNotEmpty() })
        assertTrue(p.info.all { it.actions.isEmpty() })
        assertEquals(findings.size - 1, p.steps.size + p.info.size)
        assertEquals(p.steps.sortedBy { it.finding.severity.ordinal }, p.steps)

        val target = p.offRateTarget!!
        assertTrue(target < report.screenOffPctPerHour && target >= 0)
        // Ustawienia hurtem: wygaszanie (najłagodniejszy wariant), auto-jasność, skan BT; bez ograniczania aplikacji
        assertTrue(p.safeActions.none { it is FixAction.RestrictApp || it is FixAction.OpenSettings })
        assertEquals(60_000, p.safeActions.filterIsInstance<FixAction.SetSystem>().single { it.key == "screen_off_timeout" }.value)
        assertTrue(p.safeActions.any { it is FixAction.SetGlobal && it.key == "ble_scan_always_enabled" })
    }

    @Test
    fun doneIsReadFromPhoneState() {
        val timeout = Finding(
            "timeout", Severity.MEDIUM, t, t,
            listOf(FixAction.SetSystem("screen_off_timeout", 30_000, t), FixAction.SetSystem("screen_off_timeout", 60_000, t)),
        )
        val bg = Finding("bg_1", Severity.HIGH, t, t, listOf(FixAction.RestrictApp("com.a")))
        val gps = Finding("gps_1", Severity.LOW, t, t, listOf(FixAction.OpenSettings("x", t, "com.a")))

        val before = plan(listOf(timeout, bg, gps), DeviceSnapshot(screenOffTimeoutMs = 600_000))
        assertEquals(0, before.doneCount)
        assertEquals(listOf("bg_1", "timeout", "gps_1"), before.steps.map { it.finding.id })

        val after = plan(
            listOf(timeout, bg, gps), DeviceSnapshot(screenOffTimeoutMs = 60_000), restricted = setOf("com.a"), marked = setOf("gps_1"),
        )
        assertEquals(3, after.doneCount)
        assertFalse("wykryte, nie oznaczone", after.steps.first { it.finding.id == "timeout" }.markedByUser)
        assertTrue(after.steps.first { it.finding.id == "gps_1" }.markedByUser)
        assertTrue("zrobione nie trafiają do zestawu ustawień", after.safeActions.isEmpty())

        // Otwarcie ustawień nie jest wykrywalne: bez oznaczenia krok zostaje do zrobienia
        assertFalse(plan(listOf(gps)).steps.single().done)

        // Stan wygaszania czytamy z telefonu: ręczne oznaczenie go nie zmienia
        val marked = plan(listOf(timeout), DeviceSnapshot(screenOffTimeoutMs = 600_000), marked = setOf("timeout")).steps.single()
        assertFalse(marked.done)
        assertFalse(marked.markedByUser)
        assertTrue(marked.detectable)
        assertFalse(plan(listOf(gps)).steps.single().detectable)
    }

    @Test
    fun gainsOfOneAppAreNotAddedTwice() {
        val bg = Finding("bg_1", Severity.HIGH, t, t, listOf(FixAction.RestrictApp("com.a")), gainPctPerHour = 0.4, appUid = 1)
        val gps = Finding("gps_1", Severity.LOW, t, t, listOf(FixAction.OpenSettings("x", t)), gainPctPerHour = 0.1, appUid = 1)
        val flash = Finding("flashlight_screen_off", Severity.HIGH, t, t, listOf(FixAction.OpenSettings("y", t)), gainPctPerHour = 0.5)
        assertEquals(2.0 - 0.4 - 0.5, plan(listOf(bg, gps, flash)).offRateTarget!!, 1e-9)
        assertNull("bez oszacowań nie ma celu", plan(listOf(gps.copy(gainPctPerHour = null))).offRateTarget)
        assertNull(plan(listOf(bg), offRate = null).offRateTarget)
    }

    @Test
    fun shellCommandsNeedShizukuForBatch() {
        val scan = Finding(
            "scanning", Severity.LOW, t, t,
            listOf(FixAction.ShellCommand("cmd wifi set-scan-always-available disabled", "cmd wifi set-scan-always-available enabled", t, null)),
        )
        assertTrue(plan(listOf(scan), DeviceSnapshot(wifiScanAlways = true)).safeActions.isEmpty())
        assertEquals(1, plan(listOf(scan), DeviceSnapshot(wifiScanAlways = true), shizuku = true).safeActions.size)
        assertTrue(plan(listOf(scan), DeviceSnapshot(wifiScanAlways = false), shizuku = true).steps.single().done)
    }
}
