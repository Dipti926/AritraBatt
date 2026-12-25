package pl.foxsoftware.batterywatch.domain

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Physical cell arrangement of the battery pack.
 *
 * - [SINGLE_CELL] (1S): V_pack = V_cell (~3.0–4.5 V), Q_pack = Q_cell.
 * - [DUAL_SERIES] (2S): V_pack = 2 × V_cell (~6.0–9.0 V), true loop charge Q_series = Q_cell,
 *   while marketing "1S-equivalent" capacity is 2 × Q_cell (same energy E = V_nom × Q).
 *   Example: iQOO 13 (I2401) is 2 × 3000 mAh in series (7.74 V, ~23.2 Wh) marketed as 6000 mAh.
 * - [DUAL_PARALLEL] (2P): V_pack = V_cell (~3.0–4.5 V), Q_pack = Q_1 + Q_2 ≈ 2 × Q_cell.
 */
enum class CellTopology {
    SINGLE_CELL,
    DUAL_SERIES,
    DUAL_PARALLEL,
    UNKNOWN,
}

enum class TopologyMode {
    AUTO,
    FORCE_1S,
    FORCE_2S,
    FORCE_2P,
}

enum class Confidence {
    HIGH,
    MEDIUM,
    LOW,
}

enum class SignalVerdict {
    PASS_2S,
    PASS_2P,
    PASS_1S,
    INCONCLUSIVE,
}

data class TopologySignal(
    val name: String,
    val observed: String,
    val verdict: SignalVerdict,
    val detail: String,
)

/** Hardware specification for known dual-cell (and notable silicon-carbon) phones. */
data class KnownDeviceSpec(
    val brand: String,
    val marketingName: String,
    val modelPrefixes: List<String>,
    val topology: CellTopology,
    val designCapacityMah: Int,
    val nominalCellV: Double = 3.87,
    val siliconCarbon: Boolean = false,
    val note: String = "",
)

/** Parsed snapshot from `dumpsys battery` and `/sys/class/power_supply` nodes (via ADB/Shizuku). */
data class SysfsBatterySnapshot(
    val sourceAvailable: Boolean = false,
    val chargeFullUah: Long? = null,
    val chargeFullDesignUah: Long? = null,
    val energyFullUwh: Long? = null,
    val energyFullDesignUwh: Long? = null,
    val voltageNowUv: Long? = null,
    val voltageMaxUv: Long? = null,
    val currentNowUa: Long? = null,
    val cycleCount: Int? = null,
    val stateOfHealthPct: Int? = null,
    val batteryNum: Int? = null,
    val dualCellFlag: Boolean? = null,
    val hasSecondaryFuelGauge: Boolean = false,
    val secondaryNodeName: String? = null,
    val technology: String? = null,
    val rawChargeCounterUah: Long? = null,
    val dumpsysVoltageMv: Int? = null,
    val dumpsysLevelPct: Int? = null,
    val dumpsysTempDeciC: Int? = null,
    val rawNodes: Map<String, String> = emptyMap(),
)

data class TopologyInput(
    val manufacturer: String? = null,
    val model: String? = null,
    val device: String? = null,
    val product: String? = null,
    val buildDisplay: String? = null,
    val levelPct: Int? = null,
    val voltageMv: Int? = null,
    val chargeCounterUah: Long? = null,
    val batteryStatsCapacityMah: Int? = null,
    val systemStateOfHealthPct: Int? = null,
    val cycleCount: Int? = null,
    val healthGood: Boolean = true,
    val sysfs: SysfsBatterySnapshot = SysfsBatterySnapshot(),
    val userMode: TopologyMode = TopologyMode.AUTO,
    val userDesignCapacityMah: Int? = null,
    /**
     * Optional ratio of (integrated raw current mAh) / (raw charge counter delta mAh)
     * from a recorded charging or discharging session. Used to confirm whether the HAL
     * reports series current (~1.0) or 1S-equivalent current (~2.0) on a 2S pack.
     */
    val currentToCounterRatio: Double? = null,
)

data class BatteryTopologyResult(
    val topology: CellTopology,
    val cellCount: Int,
    /** Multiplies raw `charge_counter` / `charge_full` to match 1S-equivalent [designCapacityMah]. */
    val capacityMultiplier: Double,
    /** Multiplies raw `EXTRA_VOLTAGE` to obtain true pack voltage (2.0 on 2S phones that halve voltage). */
    val voltageMultiplier: Double,
    /** Multiplies raw `current_now` to obtain true 1S-equivalent current (never double-count power!). */
    val currentMultiplierForEquiv: Double,
    /** True when raw `current_now` is already 1S-equivalent (2× series current) while voltage is per-cell. */
    val currentAlreadyScaledTo1S: Boolean,
    val designCapacityMah: Int,
    val designCapacitySource: String,
    val nominalCellV: Double,
    val isSiliconCarbon: Boolean,
    val confidence: Confidence,
    val matchedDeviceName: String?,
    val summary: String,
    val signals: List<TopologySignal>,
) {
    val isDualCell: Boolean get() = cellCount == 2

    /** True pack terminal voltage in mV (e.g., ~8152 mV for a 2S phone at 4076 mV/cell). */
    fun packVoltageMv(rawVoltageMv: Int): Int = (rawVoltageMv * voltageMultiplier).roundToInt()

    /** Single-cell equivalent voltage in mV (always ~3.0–4.55 V). */
    fun cellVoltageMv(rawVoltageMv: Int): Int =
        if (rawVoltageMv >= 5400) (rawVoltageMv / 2.0).roundToInt() else rawVoltageMv

    /** Charge counter converted to mAh scaled consistently with [designCapacityMah]. */
    fun correctedChargeMah(rawChargeCounterUah: Long): Double =
        (rawChargeCounterUah / 1000.0) * capacityMultiplier

    /** Current in mA expressed as 1S-equivalent (consistent with [designCapacityMah]). */
    fun equivalentCurrentMa(rawCurrentMa: Int): Double =
        rawCurrentMa * currentMultiplierForEquiv

    /**
     * Exact electrical pack power in Watts (conservation of energy: P = V_pack × I_series).
     *
     * On a 2S series battery where HAL reports per-cell voltage (V_cell ≈ 4.076 V) and series
     * current (I_series ≈ 0.257 A):
     *   P = (2 × V_cell) × I_series = 8.152 V × 0.257 A = 2.095 W.
     *
     * If HAL already scaled current to 1S-equivalent (I_raw ≈ 2 × I_series) while reporting
     * per-cell voltage:
     *   P = V_cell × I_raw (NO extra ×2!).
     *
     * If HAL reports pack voltage directly (V_raw >= 5.4 V):
     *   P = V_raw × I_series (NO extra ×2!).
     */
    fun packPowerW(rawCurrentMa: Int, rawVoltageMv: Int): Double {
        val vMv = rawVoltageMv.toDouble()
        val iMa = rawCurrentMa.toDouble()
        if (vMv <= 0.0 || iMa == 0.0) return 0.0
        val effectiveVmv = when {
            vMv >= 5400.0 -> vMv // Already pack voltage
            topology == CellTopology.DUAL_SERIES && !currentAlreadyScaledTo1S -> vMv * 2.0
            else -> vMv
        }
        return (effectiveVmv * iMa) / 1_000_000.0
    }

    /** Pack energy in Watt-hours from a 1S-equivalent capacity in mAh. */
    fun energyWh(equivMah: Double): Double = (equivMah / 1000.0) * nominalCellV
}

/**
 * Multi-signal dual-cell detector (pure Kotlin, JVM-testable).
 *
 * Combines:
 * 1. Direct pack voltage signature (≥ 5.4 V → definitely 2S series)
 * 2. Kernel sysfs / `dumpsys battery` nodes (`battery_num`, `dual_cell`, `fg_slave`, `voltage_max`, `charge_full_design`)
 * 3. Known dual-cell device database (iQOO 13/12/11/Neo, OnePlus 13/12/11/10, realme GT, OPPO Find X, vivo X, etc.)
 * 4. System State of Health (`BATTERY_PROPERTY_STATE_OF_HEALTH`) cross-validation against raw `charge_counter / level`
 * 5. Physical capacity-ratio check (`Q_raw_full / Q_design` near 0.5× → single-cell counter on dual-cell pack)
 * 6. User manual override
 */
object BatteryTopologyDetector {

    private const val PACK_VOLTAGE_2S_THRESHOLD_MV = 5400
    private const val DEFAULT_DESIGN_CAPACITY_MAH = 5000
    private const val DEFAULT_NOMINAL_CELL_V = 3.87

    /** Curated list of dual-cell (2S series and 2P parallel) smartphones. */
    val knownDevices: List<KnownDeviceSpec> = listOf(
        // iQOO 13 (Global / India I2401 = 6000 mAh Si-C 2S; CN V2408A = 6150 mAh Si-C 2S)
        KnownDeviceSpec(
            brand = "iQOO", marketingName = "iQOO 13 (India/Global)",
            modelPrefixes = listOf("I2401", "PD2408F"),
            topology = CellTopology.DUAL_SERIES, designCapacityMah = 6000,
            nominalCellV = 3.87, siliconCarbon = true,
            note = "Dual-cell series (2×3000 mAh Si-C, 7.74 V nominal). HAL often reports 1-cell voltage and counter.",
        ),
        KnownDeviceSpec(
            brand = "iQOO", marketingName = "iQOO 13 (CN)",
            modelPrefixes = listOf("V2408A", "PD2408"),
            topology = CellTopology.DUAL_SERIES, designCapacityMah = 6150,
            nominalCellV = 3.87, siliconCarbon = true,
            note = "Dual-cell series (2×3075 mAh Si-C, 7.74 V nominal).",
        ),
        // iQOO 12 / 11 / 10 / 9 / Neo series
        KnownDeviceSpec("iQOO", "iQOO 12", listOf("I2220", "V2307A", "PD2307"), CellTopology.DUAL_SERIES, 5000, 3.87),
        KnownDeviceSpec("iQOO", "iQOO 12 Pro", listOf("V2329A", "PD2329"), CellTopology.DUAL_SERIES, 5100, 3.87),
        KnownDeviceSpec("iQOO", "iQOO 11", listOf("I2212", "V2243A", "PD2243"), CellTopology.DUAL_SERIES, 5000, 3.87),
        KnownDeviceSpec("iQOO", "iQOO 11 Pro", listOf("V2254A", "PD2254"), CellTopology.DUAL_SERIES, 4700, 3.87),
        KnownDeviceSpec("iQOO", "iQOO Neo 10 Pro", listOf("V2426A", "PD2426"), CellTopology.DUAL_SERIES, 6100, 3.87, siliconCarbon = true),
        KnownDeviceSpec("iQOO", "iQOO Neo 10", listOf("V2425A", "PD2425", "I2405"), CellTopology.DUAL_SERIES, 6100, 3.87, siliconCarbon = true),
        KnownDeviceSpec("iQOO", "iQOO Neo 9 Pro / 9", listOf("I2219", "V2338A", "V2339A"), CellTopology.DUAL_SERIES, 5160, 3.87),
        KnownDeviceSpec("iQOO", "iQOO 9T", listOf("I2201", "V2217A"), CellTopology.DUAL_SERIES, 4700, 3.87),
        KnownDeviceSpec("iQOO", "iQOO 9 Pro", listOf("I2022", "V2172A"), CellTopology.DUAL_SERIES, 4700, 3.87),
        KnownDeviceSpec("iQOO", "iQOO 9", listOf("I2017", "V2171A"), CellTopology.DUAL_SERIES, 4350, 3.87),
        KnownDeviceSpec("iQOO", "iQOO Z9 Turbo+", listOf("V2417A"), CellTopology.DUAL_SERIES, 6400, 3.87, siliconCarbon = true),
        // vivo X series (dual-cell Si-C / fast charge)
        KnownDeviceSpec("vivo", "vivo X200 Pro", listOf("V2413", "V2405A", "PD2405"), CellTopology.DUAL_SERIES, 6000, 3.87, siliconCarbon = true),
        KnownDeviceSpec("vivo", "vivo X200", listOf("V2415", "V2415A", "PD2415"), CellTopology.DUAL_SERIES, 5800, 3.87, siliconCarbon = true),
        KnownDeviceSpec("vivo", "vivo X100 Pro", listOf("V2324", "V2309A"), CellTopology.DUAL_SERIES, 5400, 3.87),
        KnownDeviceSpec("vivo", "vivo X100", listOf("V2309", "V2308A"), CellTopology.DUAL_SERIES, 5000, 3.87),
        // OnePlus dual-cell series
        KnownDeviceSpec("OnePlus", "OnePlus 13", listOf("CPH2653", "CPH2655", "CPH2649", "PJZ110"), CellTopology.DUAL_SERIES, 6000, 3.87, siliconCarbon = true),
        KnownDeviceSpec("OnePlus", "OnePlus 13R / Ace 5", listOf("CPH2645", "CPH2691", "PKG110"), CellTopology.DUAL_SERIES, 6000, 3.87, siliconCarbon = true),
        KnownDeviceSpec("OnePlus", "OnePlus 12", listOf("CPH2573", "CPH2581", "CPH2583", "PJD110"), CellTopology.DUAL_SERIES, 5400, 3.87),
        KnownDeviceSpec("OnePlus", "OnePlus 12R / Ace 3", listOf("CPH2585", "CPH2609", "PJE110"), CellTopology.DUAL_SERIES, 5500, 3.87),
        KnownDeviceSpec("OnePlus", "OnePlus 11", listOf("CPH2449", "CPH2447", "CPH2451", "PHB110"), CellTopology.DUAL_SERIES, 5000, 3.87),
        KnownDeviceSpec("OnePlus", "OnePlus 11R / Ace 2", listOf("CPH2487", "PHK110"), CellTopology.DUAL_SERIES, 5000, 3.87),
        KnownDeviceSpec("OnePlus", "OnePlus 10 Pro", listOf("NE2213", "NE2215", "NE2211", "NE2210"), CellTopology.DUAL_SERIES, 5000, 3.87),
        KnownDeviceSpec("OnePlus", "OnePlus 10T / Ace Pro", listOf("CPH2415", "CPH2417", "CPH2413", "PGP110"), CellTopology.DUAL_SERIES, 4800, 3.87),
        KnownDeviceSpec("OnePlus", "OnePlus 9 Pro", listOf("LE2123", "LE2125", "LE2121", "LE2120"), CellTopology.DUAL_SERIES, 4500, 3.87),
        KnownDeviceSpec("OnePlus", "OnePlus 9", listOf("LE2113", "LE2115", "LE2111", "LE2110"), CellTopology.DUAL_SERIES, 4500, 3.87),
        KnownDeviceSpec("OnePlus", "OnePlus 8T", listOf("KB2003", "KB2005", "KB2001", "KB2000"), CellTopology.DUAL_SERIES, 4500, 3.87),
        // realme GT dual-cell series
        KnownDeviceSpec("realme", "realme GT 7 Pro", listOf("RMX5010", "RMX5011"), CellTopology.DUAL_SERIES, 6500, 3.87, siliconCarbon = true),
        KnownDeviceSpec("realme", "realme GT 6", listOf("RMX3851", "RMX3800"), CellTopology.DUAL_SERIES, 5500, 3.87),
        KnownDeviceSpec("realme", "realme GT 5 Pro", listOf("RMX3888"), CellTopology.DUAL_SERIES, 5400, 3.87),
        KnownDeviceSpec("realme", "realme GT 3 / Neo 5", listOf("RMX3709", "RMX3708", "RMX3706"), CellTopology.DUAL_SERIES, 4600, 3.87),
        KnownDeviceSpec("realme", "realme GT 2 Pro", listOf("RMX3301", "RMX3300"), CellTopology.DUAL_SERIES, 5000, 3.87),
        // OPPO Find X / Reno dual-cell series
        KnownDeviceSpec("OPPO", "OPPO Find X8 Pro", listOf("CPH2659", "PKC110"), CellTopology.DUAL_SERIES, 5910, 3.87, siliconCarbon = true),
        KnownDeviceSpec("OPPO", "OPPO Find X8", listOf("CPH2651", "PKB110"), CellTopology.DUAL_SERIES, 5630, 3.87, siliconCarbon = true),
        KnownDeviceSpec("OPPO", "OPPO Find X7 Ultra", listOf("PHY110"), CellTopology.DUAL_SERIES, 5000, 3.87),
        KnownDeviceSpec("OPPO", "OPPO Find X6 Pro", listOf("PGEM10"), CellTopology.DUAL_SERIES, 5000, 3.87),
        KnownDeviceSpec("OPPO", "OPPO Find X5 Pro", listOf("CPH2305", "PFEM10"), CellTopology.DUAL_SERIES, 5000, 3.87),
        // Gaming / fast-charge dual-cell phones
        KnownDeviceSpec("RedMagic", "RedMagic 10 Pro", listOf("NX789J"), CellTopology.DUAL_SERIES, 7050, 3.87, siliconCarbon = true),
        KnownDeviceSpec("RedMagic", "RedMagic 9 Pro", listOf("NX769J"), CellTopology.DUAL_SERIES, 6500, 3.87),
        KnownDeviceSpec("ASUS", "ROG Phone 9", listOf("ASUS_AI2501"), CellTopology.DUAL_SERIES, 5800, 3.87),
        KnownDeviceSpec("ASUS", "ROG Phone 8", listOf("ASUS_AI2401"), CellTopology.DUAL_SERIES, 5500, 3.87),
        KnownDeviceSpec("Motorola", "Motorola Edge 50 Ultra", listOf("XT2401"), CellTopology.DUAL_SERIES, 4500, 3.87),
        // Dual-cell parallel examples
        KnownDeviceSpec("Samsung", "Galaxy Z Fold / Flip", listOf("SM-F956", "SM-F946", "SM-F936", "SM-F741", "SM-F731"), CellTopology.DUAL_PARALLEL, 4400, 3.88),
    )

    fun matchDevice(
        model: String?,
        device: String?,
        product: String?,
        buildDisplay: String?,
    ): KnownDeviceSpec? {
        val candidates = listOfNotNull(model, device, product, buildDisplay)
            .map { it.trim().uppercase() }
            .filter { it.isNotEmpty() }
        if (candidates.isEmpty()) return null
        // Check exact prefix matches first, prioritizing longer prefixes (e.g. PD2408F before PD2408).
        return knownDevices
            .flatMap { spec -> spec.modelPrefixes.map { it.uppercase() to spec } }
            .sortedByDescending { it.first.length }
            .firstOrNull { (prefix, _) ->
                candidates.any { c -> c == prefix || c.startsWith(prefix) || c.contains(prefix) }
            }?.second
    }

    fun detect(input: TopologyInput): BatteryTopologyResult {
        val signals = mutableListOf<TopologySignal>()
        val matched = matchDevice(input.model, input.device, input.product, input.buildDisplay)
        val sysfs = input.sysfs

        // --- 1. Resolve Design Capacity (user override > device DB > sysfs > batterystats > default) ---
        val sysfsDesignMah = sysfs.chargeFullDesignUah?.takeIf { it > 0 }?.let { (it / 1000.0).roundToInt() }
        val bsCapMah = input.batteryStatsCapacityMah?.takeIf { it >= 1000 }
        val (designMah, designSource) = resolveDesignCapacity(
            userOverride = input.userDesignCapacityMah,
            matched = matched,
            sysfsDesignMah = sysfsDesignMah,
            batteryStatsMah = bsCapMah,
        )

        // --- 2. Evaluate Voltage Signature ---
        val rawMv = input.voltageMv?.takeIf { it > 0 }
            ?: sysfs.dumpsysVoltageMv?.takeIf { it > 0 }
            ?: sysfs.voltageNowUv?.takeIf { it > 0 }?.let { if (it > 100_000) (it / 1000).toInt() else it.toInt() }
        val sysfsMaxMv = sysfs.voltageMaxUv?.takeIf { it > 0 }?.let { if (it > 100_000) (it / 1000).toInt() else it.toInt() }

        var directPackVoltage2S = false
        if (rawMv != null) {
            when {
                rawMv >= PACK_VOLTAGE_2S_THRESHOLD_MV -> {
                    directPackVoltage2S = true
                    signals += TopologySignal(
                        name = "Pack Voltage",
                        observed = "%.3f V".format(rawMv / 1000.0),
                        verdict = SignalVerdict.PASS_2S,
                        detail = "Voltage ≥ 5.4 V directly proves a 2-cell series (2S) pack.",
                    )
                }
                rawMv in 2800..4650 -> {
                    signals += TopologySignal(
                        name = "Reported Voltage",
                        observed = "%.3f V".format(rawMv / 1000.0),
                        verdict = if (matched?.topology == CellTopology.DUAL_SERIES) SignalVerdict.INCONCLUSIVE else SignalVerdict.PASS_1S,
                        detail = if (matched?.topology == CellTopology.DUAL_SERIES) {
                            "Single-cell range on a known 2S device — HAL divides pack voltage by 2."
                        } else {
                            "Single-cell voltage range (may still be halved by a 2S HAL)."
                        },
                    )
                }
            }
        }
        if (sysfsMaxMv != null && sysfsMaxMv >= PACK_VOLTAGE_2S_THRESHOLD_MV) {
            directPackVoltage2S = true
            signals += TopologySignal(
                name = "Sysfs voltage_max",
                observed = "%.3f V".format(sysfsMaxMv / 1000.0),
                verdict = SignalVerdict.PASS_2S,
                detail = "Kernel max design voltage ≥ 5.4 V confirms 2S series configuration.",
            )
        }

        // --- 3. Evaluate Sysfs Dual-Cell Flags ---
        if (sysfs.batteryNum != null && sysfs.batteryNum >= 2) {
            signals += TopologySignal(
                name = "Sysfs battery_num",
                observed = "${sysfs.batteryNum}",
                verdict = SignalVerdict.PASS_2S,
                detail = "Kernel reports ${sysfs.batteryNum} battery cells.",
            )
        }
        if (sysfs.dualCellFlag == true) {
            signals += TopologySignal(
                name = "Sysfs dual_cell",
                observed = "true",
                verdict = SignalVerdict.PASS_2S,
                detail = "Kernel dual-cell flag is active.",
            )
        }
        if (sysfs.hasSecondaryFuelGauge) {
            signals += TopologySignal(
                name = "Secondary Fuel Gauge",
                observed = sysfs.secondaryNodeName ?: "detected",
                verdict = SignalVerdict.PASS_2S,
                detail = "Dual fuel-gauge/sub-battery node found under /sys/class/power_supply.",
            )
        }
        if (sysfsDesignMah != null && designMah > 0) {
            val sysfsRatio = sysfsDesignMah.toDouble() / designMah
            if (sysfsRatio in 0.40..0.58) {
                signals += TopologySignal(
                    name = "Sysfs charge_full_design",
                    observed = "$sysfsDesignMah mAh vs $designMah mAh (${(sysfsRatio * 100).roundToInt()}%)",
                    verdict = SignalVerdict.PASS_2S,
                    detail = "Kernel reports ~half of pack design capacity (1 cell of a 2-cell pack).",
                )
            }
        }

        // --- 4. Evaluate Device Database ---
        if (matched != null) {
            signals += TopologySignal(
                name = "Device Database",
                observed = "${matched.marketingName} (${matched.designCapacityMah} mAh)",
                verdict = if (matched.topology == CellTopology.DUAL_PARALLEL) SignalVerdict.PASS_2P else SignalVerdict.PASS_2S,
                detail = matched.note.ifBlank { "Known ${matched.topology.name} hardware architecture." },
            )
        }

        // --- 5. Evaluate Charge Counter / Level Capacity Ratio (physics check!) ---
        val level = input.levelPct?.takeIf { it in 15..100 } ?: sysfs.dumpsysLevelPct?.takeIf { it in 15..100 }
        val counterUah = input.chargeCounterUah?.takeIf { it > 0 } ?: sysfs.rawChargeCounterUah?.takeIf { it > 0 }
        val rawImpliedFullMah = if (level != null && counterUah != null) {
            (counterUah / 1000.0) / (level / 100.0)
        } else null
        val counterRatio = if (rawImpliedFullMah != null && designMah > 0) rawImpliedFullMah / designMah else null

        val soh = input.systemStateOfHealthPct?.takeIf { it in 1..100 } ?: sysfs.stateOfHealthPct?.takeIf { it in 1..100 }
        var ratioSuggestsHalfCounter = false
        var sohStronglyConfirms2x = false

        if (counterRatio != null && rawImpliedFullMah != null) {
            val doubledRatio = counterRatio * 2.0
            when {
                soh != null && abs(doubledRatio * 100.0 - soh) + 15.0 < abs(counterRatio * 100.0 - soh) -> {
                    ratioSuggestsHalfCounter = true
                    sohStronglyConfirms2x = true
                    signals += TopologySignal(
                        name = "Counter vs System SoH",
                        observed = "${rawImpliedFullMah.roundToInt()} mAh (×1=${(counterRatio * 100).roundToInt()}%, ×2=${(doubledRatio * 100).roundToInt()}%) vs SoH $soh%",
                        verdict = SignalVerdict.PASS_2S,
                        detail = "Doubling raw counter matches system-reported SoH ($soh%) far better than ×1.",
                    )
                }
                counterRatio in 0.28..0.58 && doubledRatio in 0.60..1.18 && designMah >= 3800 && (soh == null || soh >= 60) -> {
                    ratioSuggestsHalfCounter = true
                    signals += TopologySignal(
                        name = "Charge Counter Ratio",
                        observed = "${rawImpliedFullMah.roundToInt()} / $designMah mAh (${(counterRatio * 100).roundToInt()}%)",
                        verdict = SignalVerdict.PASS_2S,
                        detail = "Implied full capacity is ~half of rated capacity — classic single-cell fuel-gauge readout on a dual-cell pack (×2 = ${(rawImpliedFullMah * 2).roundToInt()} mAh).",
                    )
                }
                counterRatio in 0.62..1.15 -> {
                    signals += TopologySignal(
                        name = "Charge Counter Ratio",
                        observed = "${rawImpliedFullMah.roundToInt()} / $designMah mAh (${(counterRatio * 100).roundToInt()}%)",
                        verdict = SignalVerdict.PASS_1S,
                        detail = "Counter already matches full 1S-equivalent pack capacity (no ×2 needed on capacity).",
                    )
                }
                else -> {
                    signals += TopologySignal(
                        name = "Charge Counter Ratio",
                        observed = "${rawImpliedFullMah.roundToInt()} / $designMah mAh (${(counterRatio * 100).roundToInt()}%)",
                        verdict = SignalVerdict.INCONCLUSIVE,
                        detail = "Ratio is outside normal 1× or 0.5× bands; wait for a fuller charge reading.",
                    )
                }
            }
        }

        // --- 6. Check current-to-counter ratio (when session data exists) ---
        val ratioIndicatesScaledCurrent = input.currentToCounterRatio?.let { r -> r in 1.65..2.35 }
        if (input.currentToCounterRatio != null) {
            signals += TopologySignal(
                name = "Current/Counter Integral",
                observed = "%.2f×".format(input.currentToCounterRatio),
                verdict = if (ratioIndicatesScaledCurrent == true) SignalVerdict.PASS_2S else SignalVerdict.INCONCLUSIVE,
                detail = if (ratioIndicatesScaledCurrent == true) {
                    "Current integral is ~2× raw counter delta — HAL reports 1S-equivalent current."
                } else {
                    "Current integral matches raw counter delta (~1×)."
                },
            )
        }

        // --- 7. Combine signals (or honor user override) ---
        val sysfsSaysDual = (sysfs.batteryNum ?: 0) >= 2 || sysfs.dualCellFlag == true || sysfs.hasSecondaryFuelGauge ||
            (sysfsDesignMah != null && designMah > 0 && sysfsDesignMah.toDouble() / designMah in 0.40..0.58)
        val has2SProof = directPackVoltage2S || (matched?.topology == CellTopology.DUAL_SERIES) || sysfsSaysDual
        val has2PProof = matched?.topology == CellTopology.DUAL_PARALLEL && !directPackVoltage2S

        val topology: CellTopology
        val confidence: Confidence
        when (input.userMode) {
            TopologyMode.FORCE_1S -> {
                topology = CellTopology.SINGLE_CELL
                confidence = Confidence.HIGH
            }
            TopologyMode.FORCE_2S -> {
                topology = CellTopology.DUAL_SERIES
                confidence = Confidence.HIGH
            }
            TopologyMode.FORCE_2P -> {
                topology = CellTopology.DUAL_PARALLEL
                confidence = Confidence.HIGH
            }
            TopologyMode.AUTO -> {
                when {
                    directPackVoltage2S || (matched?.topology == CellTopology.DUAL_SERIES && (ratioSuggestsHalfCounter || sysfsSaysDual)) || sohStronglyConfirms2x -> {
                        topology = CellTopology.DUAL_SERIES
                        confidence = Confidence.HIGH
                    }
                    has2SProof -> {
                        topology = CellTopology.DUAL_SERIES
                        confidence = if (sysfsSaysDual || matched != null) Confidence.HIGH else Confidence.MEDIUM
                    }
                    has2PProof -> {
                        topology = CellTopology.DUAL_PARALLEL
                        confidence = Confidence.HIGH
                    }
                    ratioSuggestsHalfCounter -> {
                        topology = CellTopology.DUAL_SERIES
                        confidence = Confidence.MEDIUM
                    }
                    rawMv != null || counterRatio != null -> {
                        topology = CellTopology.SINGLE_CELL
                        confidence = if (counterRatio != null && counterRatio in 0.65..1.12) Confidence.HIGH else Confidence.MEDIUM
                    }
                    else -> {
                        topology = CellTopology.UNKNOWN
                        confidence = Confidence.LOW
                    }
                }
            }
        }

        // --- 8. Determine exact multipliers so capacity and power are mathematically consistent! ---
        val cellCount = if (topology == CellTopology.DUAL_SERIES || topology == CellTopology.DUAL_PARALLEL) 2 else 1

        val capacityMultiplier = when {
            input.userMode == TopologyMode.FORCE_1S -> 1.0
            input.userMode == TopologyMode.FORCE_2S || input.userMode == TopologyMode.FORCE_2P -> {
                // Even if user forces 2S/2P, don't double if counter already reports full 1S-equivalent pack!
                if (counterRatio != null && counterRatio in 0.68..1.20) 1.0 else 2.0
            }
            cellCount == 2 -> {
                when {
                    sohStronglyConfirms2x || ratioSuggestsHalfCounter -> 2.0
                    counterRatio != null && counterRatio in 0.72..1.20 -> 1.0
                    sysfsDesignMah != null && designMah > 0 && sysfsDesignMah.toDouble() / designMah in 0.40..0.58 -> 2.0
                    matched?.topology == CellTopology.DUAL_SERIES -> 2.0 // Conservative default for 2S when counter is ambiguous/unavailable
                    else -> 1.0
                }
            }
            else -> 1.0
        }

        // If a 2S HAL reports full 1S-equivalent counter (capacityMultiplier == 1.0) and per-cell voltage,
        // it typically also reports 1S-equivalent current — avoid double-counting power unless session ratio proves otherwise.
        val currentAlreadyScaled = ratioIndicatesScaledCurrent
            ?: (topology == CellTopology.DUAL_SERIES && capacityMultiplier == 1.0 && !directPackVoltage2S)

        val voltageMultiplier = when {
            rawMv != null && rawMv >= PACK_VOLTAGE_2S_THRESHOLD_MV -> 1.0 // Already pack voltage
            topology == CellTopology.DUAL_SERIES -> 2.0
            else -> 1.0
        }

        val currentMultiplierForEquiv = when {
            topology == CellTopology.DUAL_SERIES && !currentAlreadyScaled -> 2.0
            topology == CellTopology.DUAL_PARALLEL && capacityMultiplier == 2.0 && !currentAlreadyScaled -> 2.0
            else -> 1.0
        }

        val summary = when {
            input.userMode != TopologyMode.AUTO -> when (topology) {
                CellTopology.DUAL_SERIES -> "Dual-Cell Series (2S) · Manual override"
                CellTopology.DUAL_PARALLEL -> "Dual-Cell Parallel (2P) · Manual override"
                else -> "Single-Cell (1S) · Manual override"
            }
            topology == CellTopology.DUAL_SERIES && capacityMultiplier == 2.0 ->
                "Dual-Cell Series (2S) · ×2 pack scaling"
            topology == CellTopology.DUAL_SERIES ->
                "Dual-Cell Series (2S) · HAL pre-scaled"
            topology == CellTopology.DUAL_PARALLEL && capacityMultiplier == 2.0 ->
                "Dual-Cell Parallel (2P) · ×2 pack scaling"
            topology == CellTopology.DUAL_PARALLEL ->
                "Dual-Cell Parallel (2P) · HAL pre-scaled"
            topology == CellTopology.SINGLE_CELL -> "Single-Cell (1S)"
            else -> "Detecting cell topology…"
        }

        return BatteryTopologyResult(
            topology = topology,
            cellCount = cellCount,
            capacityMultiplier = capacityMultiplier,
            voltageMultiplier = voltageMultiplier,
            currentMultiplierForEquiv = currentMultiplierForEquiv,
            currentAlreadyScaledTo1S = currentAlreadyScaled,
            designCapacityMah = designMah,
            designCapacitySource = designSource,
            nominalCellV = matched?.nominalCellV ?: DEFAULT_NOMINAL_CELL_V,
            isSiliconCarbon = matched?.siliconCarbon == true,
            confidence = confidence,
            matchedDeviceName = matched?.marketingName,
            summary = summary,
            signals = signals,
        )
    }

    private fun resolveDesignCapacity(
        userOverride: Int?,
        matched: KnownDeviceSpec?,
        sysfsDesignMah: Int?,
        batteryStatsMah: Int?,
    ): Pair<Int, String> {
        if (userOverride != null && userOverride in 1000..15000) {
            return userOverride to "User Override"
        }
        if (matched != null) {
            return matched.designCapacityMah to "Device Spec (${matched.marketingName})"
        }
        if (batteryStatsMah != null && sysfsDesignMah != null) {
            // On 2S phones sysfs charge_full_design is often 1 cell (e.g. 3000) while batterystats is 6000.
            val ratio = sysfsDesignMah.toDouble() / batteryStatsMah
            if (ratio in 0.42..0.58) {
                return batteryStatsMah to "BatteryStats (2-cell pack)"
            }
        }
        if (batteryStatsMah != null && batteryStatsMah >= 2000) {
            return batteryStatsMah to "BatteryStats"
        }
        if (sysfsDesignMah != null && sysfsDesignMah >= 1500) {
            return sysfsDesignMah to "Sysfs charge_full_design"
        }
        return DEFAULT_DESIGN_CAPACITY_MAH to "Default"
    }

    /** Short badge label suitable for UI chips and metric rows. */
    fun shortLabel(topology: CellTopology): String = when (topology) {
        CellTopology.DUAL_SERIES -> "2S Series"
        CellTopology.DUAL_PARALLEL -> "2P Parallel"
        CellTopology.SINGLE_CELL -> "1S Single"
        CellTopology.UNKNOWN -> "Unknown"
    }

    fun fullLabel(topology: CellTopology): String = when (topology) {
        CellTopology.DUAL_SERIES -> "Dual-Cell Series (2S)"
        CellTopology.DUAL_PARALLEL -> "Dual-Cell Parallel (2P)"
        CellTopology.SINGLE_CELL -> "Single-Cell (1S)"
        CellTopology.UNKNOWN -> "Single-Cell (Unconfirmed)"
    }
}
