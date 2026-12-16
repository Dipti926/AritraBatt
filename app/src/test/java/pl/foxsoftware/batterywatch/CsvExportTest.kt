package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.foxsoftware.batterywatch.data.AppUsage
import pl.foxsoftware.batterywatch.data.ChargeSession
import pl.foxsoftware.batterywatch.data.CsvExport
import pl.foxsoftware.batterywatch.data.Sample
import pl.foxsoftware.batterywatch.domain.ChargeSample
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class CsvExportTest {

    private val zone = ZoneId.of("Europe/Warsaw")
    private val ts = ZonedDateTime.of(2026, 12, 16, 14, 30, 0, 0, zone).toInstant().toEpochMilli()

    private fun lines(csv: String) = csv.split("\r\n").dropLast(1)

    @Test
    fun escapesOnlyWhenNeeded() {
        assertEquals("plain", CsvExport.escape("plain"))
        assertEquals("\"a,b\"", CsvExport.escape("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", CsvExport.escape("say \"hi\""))
        assertEquals("\"two\nlines\"", CsvExport.escape("two\nlines"))
    }

    @Test
    fun historyUsesLocalTimeAndDotDecimalsInAnyLocale() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("pl-PL"))
        try {
            val rows = lines(CsvExport.history(listOf(Sample(ts, 87, 240, 31.25, false, 0.5)), zone))
            assertEquals("time,timestamp_ms,level_pct,discharge_ma,temperature_c,charging,screen_on_fraction", rows[0])
            assertEquals("2026-12-16 14:30:00,$ts,87,240,31.3,0,0.500", rows[1])
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun chargingRowCarriesSessionColumnsAndEmptyNulls() {
        val session = ChargeSession(7, ts, ts + 3_600_000, null, null, 20, 80, 35.0, 3000)
        val sample = ChargeSample(ts + 60_000, 21, 2000, 4000, 30.0, true, null, 2)
        val rows = lines(CsvExport.charging(listOf(session to listOf(sample)), zone))
        assertEquals(2, rows.size)
        assertEquals("7,2026-12-16 14:30:00,,,2026-12-16 14:31:00,${ts + 60_000},21,2000,4000,8.00,30.0,1,,2", rows[1])
    }

    @Test
    fun appsSortedByBatteryUseWithQuotedNames() {
        val a = AppUsage(10001, "u0a1", 5.0, 1.0, 1.0, 3.0, emptyMap())
        val b = AppUsage(10002, "u0a2", 9.0, 4.0, 4.0, 1.0, emptyMap())
        val names = mapOf(10001 to "Small", 10002 to "Big, Inc.")
        val rows = lines(CsvExport.apps(listOf(a, b), { names.getValue(it) }, { "pkg.$it" }))
        assertEquals(3, rows.size)
        assert(rows[1].startsWith("10002,\"Big, Inc.\",pkg.10002,8.00,4.00,4.00,1.00,9.00,")) { rows[1] }
        assert(rows[2].startsWith("10001,Small,")) { rows[2] }
    }
}
