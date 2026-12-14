package pl.foxsoftware.batterywatch.domain

import androidx.annotation.StringRes
import pl.foxsoftware.batterywatch.R
import pl.foxsoftware.batterywatch.data.TimedEntry

/** Sprzętowe źródło wybudzeń, rozpoznane po nazwie wakelocka jądra albo powodu wybudzenia. */
enum class WakeSource(@StringRes val label: Int, @StringRes val plan: Int, val patterns: List<String>) {
    // Kolejność ma znaczenie: pierwsza pasująca grupa wygrywa (np. "wlan" przed ogólnym "ipa").
    BLUETOOTH(R.string.wake_bluetooth, R.string.wake_bluetooth_plan, listOf("bluetooth", "btpower", "bt_", "hs_uart", "qup_uart")),
    WIFI(R.string.wake_wifi, R.string.wake_wifi_plan, listOf("wlan", "wcnss", "cnss", "wifi", "wow_wl")),
    MODEM(R.string.wake_modem, R.string.wake_modem_plan, listOf("qcom_rx_wakelock", "rmnet", "ipa", "modem", "radio", "rilj", "ccci", "qmi")),
    SENSORS(R.string.wake_sensors, R.string.wake_sensors_plan, listOf("adsp", "slpi", "sensor")),
    ALARMS(R.string.wake_alarms, R.string.wake_alarms_plan, listOf("alarm", "timerfd")),
}

data class WakeStats(
    val source: WakeSource,
    /** Liczba wybudzeń (z powodów wybudzenia). */
    val wakeups: Int,
    /** Najdłuższy pojedynczy wpis: wakelock jądra albo czas czuwania po wybudzeniu. */
    val longestMs: Long,
    /** Najczęstsze wpisy, nazwy skrócone do pokazania. */
    val top: List<String>,
)

object WakeupSources {

    fun classify(name: String): WakeSource? {
        val n = name.lowercase()
        return WakeSource.entries.firstOrNull { s -> s.patterns.any { it in n } }
    }

    /** "Abort: Pending Wakeup Sources: qcom_rx_wakelock" -> "qcom_rx_wakelock", "-1 IRQ 384, glink-native-modem" -> "glink-native-modem". */
    fun shortName(name: String): String {
        val n = name
            .substringAfter("Callback failed on ", name).substringBefore(" in ")
            .removePrefix("Abort: Pending Wakeup Sources: ")
            .removePrefix("Abort: Last active Wakeup Source: ")
            .replace(Regex("""^-?\d+ (IRQ \d+, )?"""), "")
        return if (n.length > 40) n.take(39) + "…" else n
    }

    fun group(kernelWakelocks: List<TimedEntry>, wakeupReasons: List<TimedEntry>): List<WakeStats> {
        val reasons = wakeupReasons.groupBy { classify(it.name) }
        val kernel = kernelWakelocks.groupBy { classify(it.name) }
        return WakeSource.entries.mapNotNull { s ->
            val r = reasons[s].orEmpty()
            val k = kernel[s].orEmpty()
            if (r.isEmpty() && k.isEmpty()) return@mapNotNull null
            WakeStats(
                source = s,
                wakeups = r.sumOf { it.count },
                longestMs = (r + k).maxOf { it.durationMs },
                top = (r.sortedByDescending { it.count } + k.sortedByDescending { it.durationMs })
                    .map { shortName(it.name) }.distinct().take(3),
            )
        }
    }
}
