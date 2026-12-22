package pl.foxsoftware.batterywatch.data

import android.content.Context
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.foxsoftware.batterywatch.domain.SysfsBatterySnapshot
import java.io.File
import kotlin.math.roundToInt

/** Thermal snapshot combining Android PowerManager APIs and kernel thermal zones. */
data class ThermalSnapshot(
    val batteryTempC: Double,
    val cpuTempC: Double?,
    val thermalStatus: Int,
    val thermalStatusLabel: String,
    val headroomPctBeforeThrottle: Int?,
)

/**
 * Read-only elevated hardware/kernel probe for `dumpsys battery`, `/sys/class/power_supply` nodes,
 * and CPU thermal zones. Runs directly if allowed, or through Shizuku (shell uid) when available.
 * Never writes to any system node.
 */
object SysfsReader {

    /** Strict read-only shell command reading standard and OEM (including vivo/iQOO/OriginOS 7) dual-cell nodes. */
    private const val POWER_SUPPLY_PROBE_CMD =
        "ls /sys/class/power_supply 2>/dev/null | sed 's/^/__PS__:/'; " +
            "for d in /sys/class/power_supply/battery /sys/class/power_supply/bms " +
            "/sys/class/power_supply/vivo_chg /sys/class/power_supply/cms " +
            "/sys/class/power_supply/fg_master /sys/class/power_supply/fg_slave " +
            "/sys/class/power_supply/batt_main /sys/class/power_supply/batt_slave " +
            "/sys/class/power_supply/primary_bms /sys/class/power_supply/secondary_bms " +
            "/sys/class/power_supply/sub_batt /sys/class/power_supply/battery2; do " +
            "if [ -d \"\$d\" ]; then " +
            "n=\$(basename \"\$d\"); " +
            "for f in charge_full charge_full_design energy_full energy_full_design " +
            "voltage_now voltage_max voltage_max_design vbat_avg vbat1 vbat2 primary_vol slave_vol " +
            "current_now ibat_avg cycle_count technology status health capacity temp " +
            "battery_num dual_cell cell_count sub_batt_present " +
            "batt_soh battery_soh fg_soh soh mSavedBatteryAsoc chg_type fastchg_mode ffc_flag; do " +
            "if [ -r \"\$d/\$f\" ]; then " +
            "echo \"\$n/\$f=\$(head -n1 \"\$d/\$f\" 2>/dev/null)\"; " +
            "fi; done; fi; done"

    private const val THERMAL_PROBE_CMD =
        "for z in /sys/class/thermal/thermal_zone*; do " +
            "if [ -r \"\$z/type\" ] && [ -r \"\$z/temp\" ]; then " +
            "echo \"\$(head -n1 \"\$z/type\" 2>/dev/null)=\$(head -n1 \"\$z/temp\" 2>/dev/null)\"; " +
            "fi; done"

    private val SECONDARY_GAUGE_NAMES = setOf(
        "fg_slave", "sub_batt", "batt_slave", "battery2", "slave_batt", "sub_battery", "bms_slave", "secondary_bms",
    )

    suspend fun probe(): SysfsBatterySnapshot = withContext(Dispatchers.IO) {
        val dumpsysOut = try {
            ShellRunner.dumpsys("battery")
        } catch (_: Exception) {
            ""
        }
        val sysfsOut = if (ShizukuShell.hasPermission()) {
            try {
                ShizukuShell.capture(POWER_SUPPLY_PROBE_CMD).stdout
            } catch (_: Throwable) {
                readDirectPowerSupply()
            }
        } else {
            readDirectPowerSupply()
        }
        parseCombined(dumpsysOut, sysfsOut)
    }

    /** Fallback when Shizuku isn't running — attempts direct read of world-readable sysfs nodes. */
    private fun readDirectPowerSupply(): String = buildString {
        val root = File("/sys/class/power_supply")
        val entries = try {
            root.listFiles()?.map { it.name }.orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        entries.forEach { append("__PS__:").appendLine(it) }
        val dirs = listOf(
            "battery", "bms", "vivo_chg", "cms", "fg_master", "fg_slave",
            "batt_main", "batt_slave", "primary_bms", "secondary_bms", "sub_batt", "battery2",
        )
        val keys = listOf(
            "charge_full", "charge_full_design", "energy_full", "energy_full_design",
            "voltage_now", "voltage_max", "voltage_max_design", "vbat_avg", "vbat1", "vbat2",
            "primary_vol", "slave_vol", "current_now", "ibat_avg", "cycle_count",
            "technology", "status", "health", "capacity", "temp", "battery_num", "dual_cell",
            "cell_count", "sub_batt_present", "batt_soh", "battery_soh", "fg_soh", "soh",
            "mSavedBatteryAsoc", "chg_type", "fastchg_mode", "ffc_flag",
        )
        for (d in dirs) {
            val dir = File(root, d)
            if (!dir.isDirectory) continue
            for (k in keys) {
                val f = File(dir, k)
                try {
                    if (f.canRead()) {
                        val v = f.bufferedReader().use { it.readLine()?.trim() }
                        if (!v.isNullOrEmpty()) appendLine("$d/$k=$v")
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    /** Pure parser for `dumpsys battery` + sysfs probe output (unit-testable on JVM). */
    fun parseCombined(dumpsysOut: String, sysfsOut: String): SysfsBatterySnapshot {
        val rawNodes = linkedMapOf<String, String>()
        val psNames = mutableSetOf<String>()

        var dVoltage: Int? = null
        var dLevel: Int? = null
        var dTemp: Int? = null
        var dCounterUah: Long? = null
        var dCycle: Int? = null
        var dSoh: Int? = null
        var dTech: String? = null
        var dBatteryNum: Int? = null

        for (rawLine in dumpsysOut.lineSequence()) {
            val line = rawLine.trim()
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            val key = line.substring(0, idx).trim().lowercase()
            val value = line.substring(idx + 1).trim()
            if (value.isEmpty()) continue
            when (key) {
                "level" -> dLevel = value.toIntOrNull()
                "voltage" -> dVoltage = value.toIntOrNull()
                "temperature" -> dTemp = value.toIntOrNull()
                "charge counter" -> dCounterUah = value.toLongOrNull()
                "cycle count", "cyclecount" -> dCycle = value.toIntOrNull()
                "state of health", "soh", "battery_soh", "msavedbatteryasoc" -> dSoh = value.toIntOrNull()?.takeIf { it in 1..100 }
                "technology" -> dTech = value
                "battery_num", "battery num" -> dBatteryNum = value.toIntOrNull()
            }
            if (key in setOf(
                    "level", "voltage", "temperature", "charge counter", "cycle count",
                    "state of health", "soh", "battery_soh", "max charging current",
                    "max charging voltage", "technology", "charge full", "design capacity",
                )
            ) {
                rawNodes["dumpsys/$key"] = value
            }
        }

        for (rawLine in sysfsOut.lineSequence()) {
            val line = rawLine.trim()
            if (line.startsWith("__PS__:")) {
                psNames += line.removePrefix("__PS__:").trim()
                continue
            }
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val key = line.substring(0, eq).trim()
            val value = line.substring(eq + 1).trim()
            if (value.isNotEmpty()) rawNodes[key] = value
        }

        fun longNode(vararg suffixes: String): Long? =
            suffixes.firstNotNullOfOrNull { s ->
                rawNodes.entries.firstOrNull { it.key.endsWith("/$s") }?.value?.toLongOrNull()
            }

        fun intNode(vararg suffixes: String): Int? = longNode(*suffixes)?.toInt()

        val secondary = psNames.firstOrNull { name ->
            val low = name.lowercase()
            low in SECONDARY_GAUGE_NAMES || low.contains("slave") || low.contains("sub_batt") ||
                low.contains("secondary_bms") || low == "battery2"
        }

        val dualFlagVal = intNode("dual_cell", "sub_batt_present")
        val battNum = intNode("battery_num", "cell_count") ?: dBatteryNum
        val soh = intNode("batt_soh", "battery_soh", "fg_soh", "soh", "mSavedBatteryAsoc")?.takeIf { it in 1..100 } ?: dSoh

        return SysfsBatterySnapshot(
            sourceAvailable = rawNodes.isNotEmpty(),
            chargeFullUah = longNode("charge_full"),
            chargeFullDesignUah = longNode("charge_full_design"),
            energyFullUwh = longNode("energy_full"),
            energyFullDesignUwh = longNode("energy_full_design"),
            voltageNowUv = longNode("voltage_now"),
            voltageMaxUv = longNode("voltage_max", "voltage_max_design"),
            currentNowUa = longNode("current_now"),
            cycleCount = intNode("cycle_count")?.takeIf { it >= 0 } ?: dCycle,
            stateOfHealthPct = soh,
            batteryNum = battNum,
            dualCellFlag = dualFlagVal?.let { it >= 1 },
            hasSecondaryFuelGauge = secondary != null,
            secondaryNodeName = secondary,
            technology = rawNodes.entries.firstOrNull { it.key.endsWith("/technology") }?.value ?: dTech,
            rawChargeCounterUah = dCounterUah,
            dumpsysVoltageMv = dVoltage,
            dumpsysLevelPct = dLevel,
            dumpsysTempDeciC = dTemp,
            rawNodes = rawNodes,
        )
    }

    suspend fun readThermal(context: Context, batteryTempC: Double): ThermalSnapshot = withContext(Dispatchers.IO) {
        val pm = context.getSystemService(PowerManager::class.java)
        val status = try {
            pm.currentThermalStatus
        } catch (_: Exception) {
            PowerManager.THERMAL_STATUS_NONE
        }
        val statusLabel = when (status) {
            PowerManager.THERMAL_STATUS_NONE -> "Normal"
            PowerManager.THERMAL_STATUS_LIGHT -> "Light"
            PowerManager.THERMAL_STATUS_MODERATE -> "Moderate"
            PowerManager.THERMAL_STATUS_SEVERE -> "Severe"
            PowerManager.THERMAL_STATUS_CRITICAL -> "Critical"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergency"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "Shutdown"
            else -> "Normal"
        }
        val headroomPct = if (Build.VERSION.SDK_INT >= 30) {
            try {
                val h = pm.getThermalHeadroom(10)
                if (h.isFinite() && h > 0f && h <= 2f) {
                    ((1.0f - h).coerceIn(0f, 1f) * 100f).roundToInt()
                } else null
            } catch (_: Exception) {
                null
            }
        } else null

        val cpuTemp = readCpuTempC()
        ThermalSnapshot(
            batteryTempC = batteryTempC,
            cpuTempC = cpuTemp,
            thermalStatus = status,
            thermalStatusLabel = statusLabel,
            headroomPctBeforeThrottle = headroomPct,
        )
    }

    private suspend fun readCpuTempC(): Double? {
        val direct = readDirectThermalZones()
        parseCpuTempFromZones(direct)?.let { return it }
        if (ShizukuShell.hasPermission()) {
            return try {
                parseCpuTempFromZones(ShizukuShell.capture(THERMAL_PROBE_CMD).stdout)
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    private fun readDirectThermalZones(): String = buildString {
        val root = File("/sys/class/thermal")
        val zones = try {
            root.listFiles { f -> f.name.startsWith("thermal_zone") }.orEmpty()
        } catch (_: Exception) {
            emptyArray()
        }
        for (z in zones) {
            try {
                val typeF = File(z, "type")
                val tempF = File(z, "temp")
                if (typeF.canRead() && tempF.canRead()) {
                    val t = typeF.bufferedReader().use { it.readLine()?.trim() }
                    val v = tempF.bufferedReader().use { it.readLine()?.trim() }
                    if (!t.isNullOrEmpty() && !v.isNullOrEmpty()) appendLine("$t=$v")
                }
            } catch (_: Exception) {
            }
        }
    }

    fun parseCpuTempFromZones(output: String): Double? {
        val cpuCandidates = mutableListOf<Double>()
        for (rawLine in output.lineSequence()) {
            val eq = rawLine.indexOf('=')
            if (eq <= 0) continue
            val type = rawLine.substring(0, eq).trim().lowercase()
            val raw = rawLine.substring(eq + 1).trim().toDoubleOrNull() ?: continue
            val isCpu = type.contains("cpu") || type.contains("cpuss") || type.contains("soc") ||
                type.contains("ap_therm") || type.contains("tsens_tz") || type.contains("big") || type.contains("core")
            if (!isCpu) continue
            val c = when {
                raw > 1000.0 -> raw / 1000.0
                raw > 200.0 -> raw / 10.0
                else -> raw
            }
            if (c in 15.0..115.0) cpuCandidates += c
        }
        return cpuCandidates.takeIf { it.isNotEmpty() }?.maxOrNull()
    }
}
