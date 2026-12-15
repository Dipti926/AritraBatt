package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.data.BatteryStatsParser
import pl.foxsoftware.batterywatch.data.BatteryStatsReport
import pl.foxsoftware.batterywatch.domain.DeviceSnapshot
import pl.foxsoftware.batterywatch.domain.FindingsEngine
import pl.foxsoftware.batterywatch.domain.Severity
import pl.foxsoftware.batterywatch.data.AppUsage
import pl.foxsoftware.batterywatch.data.PowerComponent
import pl.foxsoftware.batterywatch.domain.FixAction
import pl.foxsoftware.batterywatch.domain.Txt
import pl.foxsoftware.batterywatch.domain.WakeSource
import pl.foxsoftware.batterywatch.domain.WakeupSources

/** Zanonimizowany zrzut z OnePlus CPH2609 (Android 16), na którym zrobiono ręczną diagnozę. */
class BatteryStatsParserTest {

    private val dump = javaClass.classLoader!!.getResource("batterystats_cph2609.txt")!!.readText()
    private val report = BatteryStatsParser.parse(dump)

    @Test
    fun durationsAndNumbers() {
        assertEquals(7_891_572L, BatteryStatsParser.parseDuration("2h 11m 31s 572ms"))
        assertEquals(10456, BatteryStatsParser.parseUid("u0a456"))
        assertEquals(1000, BatteryStatsParser.parseUid("1000"))
        assertEquals((757.28 * 1024 * 1024).toLong(), BatteryStatsParser.parseBytes("757,28MB"))
    }

    @Test
    fun summary() {
        assertEquals(13 * 3_600_000L + 14 * 60_000 + 33_828, report.timeOnBatteryMs)
        assertEquals(3906.0, report.dischargeMah, 0.01)
        assertEquals(1144.0, report.screenOffDischargeMah, 0.01)
        assertEquals(2762.0, report.screenOnDischargeMah, 0.01)
        assertEquals(37, report.dischargedPctScreenOff)
        assertEquals(55, report.dischargedPctScreenOn)
        assertEquals(2304, report.connectivityChanges)
        assertEquals(180, report.screenOnCount)
        assertEquals(5500, report.estimatedCapacityMah)
        assertEquals(48.6, report.brightnessPct["bright"]!!, 0.01)
        assertEquals(11.4, report.cellPoorSignalPct, 0.01)
        assertTrue(report.screenOffPctPerHour in 4.0..5.0)
    }

    @Test
    fun globalFlashlightScreenOff() {
        val f = report.globalOnBatteryScreenOff("flashlight")!!
        assertEquals(137.0, f.mah, 0.5)
        assertEquals(45 * 60_000L + 44_861, f.durationMs)
    }

    @Test
    fun apps() {
        val callSummaries = report.apps.first { it.uid == 10456 }
        assertEquals(2291.0, callSummaries.totalMah, 0.5)
        assertTrue("większość podczas ładowania", callSummaries.chargingMah > 2000)
        assertTrue(callSummaries.onBatteryMah < 20)

        val gesture = report.apps.first { it.uid == 10221 }
        assertEquals(137.0, gesture.screenOffComponents["flashlight"]!!.mah, 0.5)

        val facebook = report.apps.first { it.uid == 10340 }
        assertEquals(5 * 3_600_000L + 42 * 60_000 + 17_749, facebook.backgroundMs)
        assertTrue(facebook.wakeupAlarms >= 62)
    }

    @Test
    fun wakelocksAndWakeups() {
        val top = report.partialWakelocks.first()
        assertEquals("u0a285", top.owner)
        assertEquals("AudioMix", top.name)
        assertTrue(report.partialWakelocks.any { it.name == "WorkManager: ProcessorForegroundLck" })
        assertEquals("PowerManagerService.WakeLocks", report.kernelWakelocks.first().name)
        assertEquals(1345, report.wakeupReasons.first { it.name.contains("[timerfd]") && it.durationMs > 3_600_000 }.count)
    }

    @Test
    fun findingsMatchManualDiagnosis() {
        val snapshot = DeviceSnapshot(
            screenOffTimeoutMs = 1_800_000, autoBrightness = false, wifiScanAlways = true,
            bleScanAlways = true, screenOffGestures = true, levelPct = 45, chargeCounterUah = 1_912_000,
        )
        val findings = FindingsEngine.evaluate(report, snapshot, appName = { uid -> "uid$uid" })
        assertTrue(findings.any { it.id == "screen_off_drain" && it.severity == Severity.HIGH })
        assertTrue(findings.any { it.id == "flashlight_screen_off" })
        assertTrue(findings.any { it.id == "connectivity" })
        assertTrue(findings.any { it.id == "timeout" })
        assertTrue(findings.any { it.id == "charging_heavy_10456" })
        assertTrue(findings.any { it.id == "bg_10340" })
        assertTrue("oplus.gesture to latarka, nie praca w tle", findings.none { it.id == "bg_10221" })
        assertTrue(findings.any { it.id == "alarms_10442" })
        assertTrue(findings.any { it.id == "battery_health" })
        assertEquals(findings.sortedBy { it.severity.ordinal }, findings)
    }

    private val snapshot = DeviceSnapshot(bleScanAlways = true, gesturesShortcut = FixAction.OpenSettings(FindingsEngine.ACTION_OPLUS_GESTURES, Txt.Raw("gesty")))

    @Test
    fun screenOffDrainListsCausesWithPlan() {
        val causes = FindingsEngine.screenOffCauses(report, { "uid$it" }, { "pkg$it" })
        assertEquals(3, causes.size)
        assertEquals(causes.sortedByDescending { it.mah }, causes)
        assertTrue("udział nie może przekroczyć zmierzonego %/h", causes.sumOf { it.pctPerHour } <= report.screenOffPctPerHour)
        assertTrue("latarka jako osobna przyczyna", causes.any { it.name is Txt.Res && it.packageName == null })
        assertTrue("aplikacja gestów liczona bez latarki", causes.none { it.name == Txt.Raw("uid10221") })

        val f = FindingsEngine.evaluate(report, snapshot, { "uid$it" }, restrictablePackage = { "pkg$it" })
            .first { it.id == "screen_off_drain" }
        assertEquals(causes.count { it.packageName != null }, f.actions.count { it is FixAction.RestrictApp })
        assertTrue("latarka prowadzi do gestów", f.actions.any { it is FixAction.OpenSettings && it.intentAction == FindingsEngine.ACTION_OPLUS_GESTURES })
    }

    @Test
    fun wakeupSourcesAreClassified() {
        fun c(n: String) = WakeupSources.classify(n)
        assertEquals(WakeSource.MODEM, c("Abort: Pending Wakeup Sources: qcom_rx_wakelock"))
        assertEquals(WakeSource.MODEM, c("-1 IRQ 384, glink-native-modem"))
        assertEquals(WakeSource.MODEM, c("243 ipa"))
        assertEquals(WakeSource.SENSORS, c("-1 IRQ 367, glink-native-adsp"))
        assertEquals(WakeSource.BLUETOOTH, c("898000.qcom,qup_uart"))
        assertEquals(WakeSource.WIFI, c("wlan_rx_wake"))
        assertEquals(WakeSource.ALARMS, c("Abort: Pending Wakeup Sources: [timerfd]"))
        assertEquals(WakeSource.ALARMS, c("271 pm8xxx_rtc_alarm"))
        assertEquals(null, c("PowerManagerService.WakeLocks"))

        assertEquals("qcom_rx_wakelock", WakeupSources.shortName("Abort: Pending Wakeup Sources: qcom_rx_wakelock"))
        assertEquals("glink-native-modem", WakeupSources.shortName("-1 IRQ 384, glink-native-modem"))
        assertEquals("alarmtimer.0.auto", WakeupSources.shortName("Abort: Callback failed on alarmtimer.0.auto in platform_pm_suspend+0x0 returned -16"))

        val findings = FindingsEngine.evaluate(report, snapshot, { "uid$it" }, restrictablePackage = { "pkg$it" })
        val modem = findings.first { it.id == "wake_modem" }
        assertEquals(Severity.MEDIUM, modem.severity)
        assertTrue(modem.actions.isNotEmpty())
        val alarms = findings.first { it.id == "wake_alarms" }
        assertTrue("plan alarmów ogranicza konkretne aplikacje", alarms.actions.any { it is FixAction.RestrictApp })
        assertTrue(findings.any { it.id == "wake_sensors" })
        assertTrue(findings.any { it.id == "wake_bluetooth" })
    }

    @Test
    fun gpsAndMobileDataPerApp() {
        val findings = FindingsEngine.evaluate(report, snapshot, { "uid$it" }, packageOf = { "pkg$it" })
        val gps = findings.first { it.id == "gps_10119" }
        assertEquals(FixAction.OpenSettings(FindingsEngine.ACTION_APP_DETAILS, gps.actions.first().label, "pkg10119"), gps.actions.first())

        val app = AppUsage(
            uid = 10999, uidLabel = "u0a999", totalMah = 30.0, onBatteryScreenOnMah = 0.0, onBatteryScreenOffMah = 30.0,
            chargingMah = 0.0, screenOffComponents = mapOf("mobile_radio" to PowerComponent(25.0, null)),
            mobileRxBytes = 50L * 1024 * 1024,
        )
        val f = FindingsEngine.evaluate(report.copy(apps = listOf(app)), snapshot, packageOf = { "pkg$it" }, restrictablePackage = { "pkg$it" })
            .first { it.id == "mobile_data_10999" }
        assertEquals(Severity.MEDIUM, f.severity)
        assertEquals(listOf(FixAction.OpenSettings::class, FixAction.RestrictApp::class), f.actions.map { it::class })
    }

    @Test
    fun emptyReportDoesNotCrash() {
        val r = BatteryStatsParser.parse("Statistics since last charge:\n  Time on battery: 1m 0s 0ms (1%) realtime\n")
        assertEquals(60_000L, r.timeOnBatteryMs)
        assertEquals(0.0, BatteryStatsReport.perHour(5.0, 0), 0.0)
    }

    /** Id zasobów zdań w opisie ustalenia, żeby sprawdzić, co do niego trafiło. */
    private fun ids(t: Txt): List<Int> = when (t) {
        is Txt.Res -> listOf(t.id)
        is Txt.Join -> t.parts.flatMap(::ids)
        is Txt.Raw -> emptyList()
    }

    @Test
    fun weakSignalFromRealDump() {
        // OnePlus 12R: RSRP poor 10,8% + very poor 0,6%, bez "Signal scanning time"
        assertEquals(11.4, report.cellPoorSignalPct, 0.01)
        assertEquals(0L, report.signalScanningMs)
        val findings = FindingsEngine.evaluate(report, DeviceSnapshot(activeSims = 2), { "uid$it" })
        assertTrue("11% słabego sygnału to jeszcze nie problem", findings.none { it.id == "weak_signal" })
    }

    @Test
    fun weakSignalFromAospSignalLevels() {
        // Pixel / AOSP: zamiast rozkładu RSRP są "Phone signal levels" i "Signal scanning time"
        val aosp = dump.replace("Cellular Rx signal strength (RSRP):", "Cellular Rx signal strength (removed):")
            .replace(
                "  Connectivity changes: 2304\n",
                "  Connectivity changes: 2304\n" +
                    "  Phone signal levels:\n" +
                    "    none 10m 0s 0ms (1,3%) 3x\n" +
                    "    poor 3h 0m 0s 0ms (22,6%) 40x\n" +
                    "    moderate 5h 0m 0s 0ms (37,7%) 50x\n" +
                    "    good 5h 0m 0s 0ms (37,7%) 20x\n" +
                    "  Signal scanning time: 1h 0m 0s 0ms\n",
            )
        val r = BatteryStatsParser.parse(aosp)
        assertEquals(23.9, r.cellPoorSignalPct, 0.01)
        assertEquals(3_600_000L, r.signalScanningMs)
    }

    @Test
    fun weakSignalFindingWithDualSimAndScanning() {
        val weak = report.copy(cellPoorSignalPct = 35.0, signalScanningMs = 2 * 3_600_000L)
        val dual = FindingsEngine.evaluate(weak, DeviceSnapshot(activeSims = 2), { "uid$it" }).first { it.id == "weak_signal" }
        // 2 h szukania sieci na 13 h baterii (15%) to już wysoka waga
        assertEquals(Severity.HIGH, dual.severity)
        assertTrue(ids(dual.detail).containsAll(listOf(R.string.finding_weak_signal_dual_sim, R.string.finding_weak_signal_scanning)))
        assertEquals(
            listOf(FindingsEngine.ACTION_MOBILE_NETWORK, FindingsEngine.ACTION_AIRPLANE_MODE_SETTINGS),
            dual.actions.map { (it as FixAction.OpenSettings).intentAction },
        )

        val single = FindingsEngine.evaluate(report.copy(cellPoorSignalPct = 25.0), DeviceSnapshot(activeSims = 1), { "uid$it" })
            .first { it.id == "weak_signal" }
        assertEquals(Severity.MEDIUM, single.severity)
        assertTrue(R.string.finding_weak_signal_dual_sim !in ids(single.detail))
        assertTrue(R.string.finding_weak_signal_scanning !in ids(single.detail))
        assertTrue(R.string.finding_weak_signal_wifi_calling in ids(single.detail))
    }
}
