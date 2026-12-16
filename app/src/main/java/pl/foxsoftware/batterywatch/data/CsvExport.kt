package pl.foxsoftware.batterywatch.data

import pl.foxsoftware.batterywatch.domain.ChargeSample
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Zapis odczytanych danych do CSV (RFC 4180: przecinek, kropka dziesiętna, CRLF).
 * Czysty Kotlin, bez Androida, żeby dało się testować. Kolumna time w strefie telefonu,
 * timestamp_ms do łączenia z innymi danymi.
 */
object CsvExport {

    private val timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun history(samples: List<Sample>, zone: ZoneId = ZoneId.systemDefault()): String = csv(
        listOf("time", "timestamp_ms", "level_pct", "discharge_ma", "temperature_c", "charging", "screen_on_fraction"),
        samples.map {
            listOf(
                time(it.timestamp, zone), it.timestamp, it.levelPct, it.dischargeMa,
                num(it.temperatureC, 1), bool(it.charging), num(it.screenOnFraction, 3),
            )
        },
    )

    /** Jedna tabela dla wszystkich sesji: każdy wiersz to próbka z kolumnami sesji. */
    fun charging(sessions: List<Pair<ChargeSession, List<ChargeSample>>>, zone: ZoneId = ZoneId.systemDefault()): String = csv(
        listOf(
            "session_id", "session_start", "plug", "max_charger_w", "time", "timestamp_ms", "level_pct",
            "current_ma", "voltage_mv", "power_w", "temperature_c", "screen_on", "charge_counter_uah", "status",
        ),
        sessions.flatMap { (s, samples) ->
            samples.map {
                listOf(
                    s.id, time(s.startTs, zone), s.plug, s.maxChargerW?.let { w -> num(w, 1) },
                    time(it.timestamp, zone), it.timestamp, it.levelPct, it.currentMa, it.voltageMv,
                    num(it.powerW, 2), num(it.temperatureC, 1), bool(it.screenOn), it.chargeCounterUah, it.status,
                )
            }
        },
    )

    /** Zużycie aplikacji od ostatniego pełnego ładowania, malejąco wg mAh na baterii. */
    fun apps(apps: List<AppUsage>, name: (Int) -> String, packageOf: (Int) -> String?): String = csv(
        listOf(
            "uid", "app", "package", "on_battery_mah", "screen_on_mah", "screen_off_mah", "charging_mah", "total_mah",
            "foreground_ms", "fg_service_ms", "background_ms", "cached_ms", "wakeup_alarms",
            "cpu_user_ms", "cpu_system_ms", "wifi_rx_bytes", "mobile_rx_bytes",
        ),
        apps.sortedByDescending { it.onBatteryMah }.map {
            listOf(
                it.uid, name(it.uid), packageOf(it.uid),
                num(it.onBatteryMah, 2), num(it.onBatteryScreenOnMah, 2), num(it.onBatteryScreenOffMah, 2),
                num(it.chargingMah, 2), num(it.totalMah, 2),
                it.topMs, it.fgServiceMs, it.backgroundMs, it.cachedMs, it.wakeupAlarms,
                it.cpuUserMs, it.cpuSystemMs, it.wifiRxBytes, it.mobileRxBytes,
            )
        },
    )

    internal fun csv(header: List<String>, rows: List<List<Any?>>): String = buildString {
        (listOf(header) + rows).forEach { row ->
            row.joinTo(this, ",") { escape(it?.toString().orEmpty()) }
            append("\r\n")
        }
    }

    internal fun escape(v: String): String =
        if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v

    private fun time(ts: Long, zone: ZoneId) = timeFormat.format(Instant.ofEpochMilli(ts).atZone(zone))
    private fun num(v: Double, decimals: Int) = String.format(Locale.ROOT, "%.${decimals}f", v)
    private fun bool(v: Boolean) = if (v) 1 else 0
}
