package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import pl.foxsoftware.batterywatch.data.AppUsage
import pl.foxsoftware.batterywatch.data.BatteryStatsParser
import pl.foxsoftware.batterywatch.data.PowerComponent
import pl.foxsoftware.batterywatch.data.TimedEntry
import pl.foxsoftware.batterywatch.domain.ChargeSummary
import pl.foxsoftware.batterywatch.domain.ChargingAnalyzer
import pl.foxsoftware.batterywatch.domain.DeviceSnapshot
import pl.foxsoftware.batterywatch.domain.FindingsEngine
import pl.foxsoftware.batterywatch.domain.FixAction
import pl.foxsoftware.batterywatch.domain.Txt
import pl.foxsoftware.batterywatch.domain.resolve
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Sprawdza tłumaczenia bez Androida: każdy tekst z reguł diagnozy i analizy ładowania
 * formatuje się w obu językach, a pliki strings.xml mają te same klucze i argumenty.
 * Łapie np. %d z liczbą zmiennoprzecinkową, który na telefonie skończyłby się wyjątkiem.
 */
class TranslationsTest {

    private val languages = mapOf("en" to "values", "pl" to "values-pl")
    private val strings = languages.mapValues { (_, dir) -> load(File("src/main/res/$dir/strings.xml")) }
    private val names: Map<Int, String> = R.string::class.java.fields.associate { it.getInt(null) to it.name }
    private val formatArg = Regex("""%(\d+\$)?[-#+0,(]*\d*(\.\d+)?[sdfxc]""")

    private fun load(f: File): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f)
        val nodes = doc.getElementsByTagName("string")
        return (0 until nodes.length).associate { i ->
            val e = nodes.item(i) as Element
            e.getAttribute("name") to e.textContent.replace("\\'", "'").replace("\\\"", "\"").replace("\\n", "\n")
        }
    }

    private fun render(t: Txt, lang: String): String = t.resolve { id, args ->
        val text = strings.getValue(lang)[names.getValue(id)] ?: error("Brak ${names[id]} w $lang")
        if (args.isEmpty()) text else String.format(Locale.forLanguageTag(lang), text, *args)
    }

    private fun assertRenders(texts: List<Txt>) {
        assertTrue(texts.isNotEmpty())
        for (lang in languages.keys) for (t in texts) {
            val out = render(t, lang)
            assertFalse("$lang: niesformatowany argument w \"$out\"", out.contains(formatArg) || out.contains("%%"))
        }
    }

    @Test
    fun sameKeysAndArgumentsInAllLanguages() {
        val en = strings.getValue("en")
        for ((lang, map) in strings) {
            assertEquals("klucze w $lang", en.keys, map.keys)
            for ((k, v) in map) {
                assertEquals("argumenty $k w $lang", formatArg.findAll(en.getValue(k).replace("%%", "")).map { it.value }.sorted().toList(),
                    formatArg.findAll(v.replace("%%", "")).map { it.value }.sorted().toList())
            }
        }
    }

    @Test
    fun findingsRenderInAllLanguages() {
        val dump = javaClass.classLoader!!.getResource("batterystats_cph2609.txt")!!.readText()
        val report = BatteryStatsParser.parse(dump)
        val snapshot = DeviceSnapshot(
            screenOffTimeoutMs = 1_800_000, autoBrightness = false, wifiScanAlways = true,
            bleScanAlways = true, screenOffGestures = true, levelPct = 45, chargeCounterUah = 1_912_000,
        )
        val findings = FindingsEngine.evaluate(report, snapshot, { "App $it" }, { "com.example.gesture" }, { "com.example.app" })
        assertTrue("za mało ustaleń do sprawdzenia", findings.size >= 10)
        assertRenders(findings.flatMap { f -> listOf(f.title, f.detail) + f.actions.map { it.label } })
    }

    /** Bez skrótu do gestów ustalenie o latarce nie ma przycisku, tylko ścieżkę w menu danego producenta. */
    @Test
    fun flashlightWithoutShortcutPointsToVendorMenu() {
        val report = BatteryStatsParser.parse(javaClass.classLoader!!.getResource("batterystats_cph2609.txt")!!.readText())
        val expected = mapOf(
            "samsung" to "Ruchy i gesty", "motorola" to "Moto", "Google" to "System → Gesty",
            "Xiaomi" to "Skróty gestów", "Fairphone" to "wyszukiwarce Ustawień", null to "wyszukiwarce Ustawień",
        )
        for ((manufacturer, fragment) in expected) {
            val f = FindingsEngine.evaluate(report, DeviceSnapshot(manufacturer = manufacturer), { "App $it" }, { "com.example.app" })
                .first { it.id == "flashlight_screen_off" }
            assertTrue("$manufacturer: przycisk bez skrótu", f.actions.isEmpty())
            val pl = render(f.detail, "pl")
            assertTrue("$manufacturer: \"$pl\"", pl.contains(fragment))
        }
        // Ze skrótem: przycisk zamiast tekstu o menu
        val shortcut = FixAction.OpenSettings("android.intent.action.MAIN", Txt.Raw("Gesty Moto"), component = "com.motorola.actions/.Main")
        val f = FindingsEngine.evaluate(report, DeviceSnapshot(gesturesShortcut = shortcut, manufacturer = "motorola"), { "App $it" }, { "com.example.app" })
            .first { it.id == "flashlight_screen_off" }
        assertEquals(listOf(shortcut), f.actions)
        assertFalse(render(f.detail, "pl").contains("siekania"))
    }

    /** Ścieżki, których nie uruchamia zrzut z CPH2609: dane komórkowe w tle, Wi-Fi w jądrze, zużycie bez winnych aplikacji. */
    @Test
    fun extraFindingsRenderInAllLanguages() {
        val report = BatteryStatsParser.parse(javaClass.classLoader!!.getResource("batterystats_cph2609.txt")!!.readText())
        val app = AppUsage(
            uid = 10999, uidLabel = "u0a999", totalMah = 30.0, onBatteryScreenOnMah = 0.0, onBatteryScreenOffMah = 30.0,
            chargingMah = 0.0, screenOffComponents = mapOf("mobile_radio" to PowerComponent(25.0, null)),
            mobileRxBytes = 50L * 1024 * 1024,
        )
        val withData = report.copy(
            apps = report.apps + app,
            wakeupReasons = report.wakeupReasons + TimedEntry(null, "wlan_rx_wake", 1_800_000, 400),
        )
        val noApps = report.copy(apps = emptyList(), globalPower = emptyMap())
        val weakSignal = report.copy(cellPoorSignalPct = 35.0, signalScanningMs = 2 * 3_600_000L)
        val findings = listOf(withData, noApps, weakSignal).flatMap {
            FindingsEngine.evaluate(it, DeviceSnapshot(activeSims = 2), { "App $it" }, { "com.example.app" }, { "com.example.app" })
        }
        val ids = findings.map { it.id }.toSet()
        assertTrue(ids.containsAll(setOf("mobile_data_10999", "wake_wifi", "screen_off_drain", "weak_signal")))
        assertRenders(findings.flatMap { f -> listOf(f.title, f.detail) + f.actions.map { it.label } })
    }

    @Test
    fun chargingNotesRenderInAllLanguages() {
        val hot = summary(maxTempC = 46.0)
        val warm = summary(maxTempC = 42.0, mahFromCounter = false)
        val notes = ChargingAnalyzer.notes(hot, 33.0, 5500, wired = true) + ChargingAnalyzer.notes(warm, null, 5500, wired = true)
        val ids = notes.map { it.id }.toSet()
        assertEquals(setOf("temp_high", "temp_warm", "throttled", "at_full", "screen_use", "slow", "paused", "capacity"), ids)
        assertRenders(notes.flatMap { listOf(it.title, it.detail) })
    }

    private fun summary(maxTempC: Double, mahFromCounter: Boolean = true) = ChargeSummary(
        durationMs = 7_200_000, startLevel = 20, endLevel = 100, pctPerHour = 40.0, mahAdded = 4400.0,
        mahFromCounter = mahFromCounter, estimatedCapacityMah = 5200, avgCurrentMa = 1500, peakCurrentMa = 2000,
        avgPowerW = 6.0, peakPowerW = 8.0, maxTempC = maxTempC, avgTempC = 36.0, minutesAbove40C = 12.0,
        minutesAtFull = 90.0, minutesPaused = 15.0, throttledMinutes = 5.0, screenOnFraction = 0.5,
        avgMaScreenOn = 800, avgMaScreenOff = 1800, timeTo80Ms = 3_600_000, etaFullMs = null,
    )
}
