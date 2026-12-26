package pl.foxsoftware.batterywatch.domain

import pl.foxsoftware.batterywatch.data.AppUsage
import pl.foxsoftware.batterywatch.data.BatteryStatsReport
import pl.foxsoftware.batterywatch.data.PowerComponent
import kotlin.math.abs

/**
 * Calibrated wrapper around [BatteryStatsReport] correcting dual-cell (2S) and OEM/OriginOS 7
 * under-reported `mAh` values so every screen agrees with the true battery pack capacity.
 */
data class ScaledBatteryStats(
    val report: BatteryStatsReport,
    val rawDischargeMah: Double,
    val rawEstimatedCapacityMah: Int,
    val scaleFactor: Double,
    val packCapacityMah: Int,
    val calibrationNote: String?,
) {
    val wasScaled: Boolean get() = abs(scaleFactor - 1.0) >= 0.05
}

/**
 * Pure-Kotlin calibrator for `dumpsys batterystats` `mAh` metrics on dual-cell (2S) and OEM phones.
 *
 * Example (real iQOO 13 I2401 / OriginOS 7 reading):
 * - Pack capacity: 6,000 mAh (2S: 2 × 3,000 mAh)
 * - `Amount discharged`: 69–70% (midpoint 69.5% → true drain ≈ 4,170 mAh)
 * - Raw `dumpsys batterystats`: `Discharge: 1637 mAh` (implied full = 2,355 mAh, only 39% of pack!)
 * - Scale factor: 4170 / 1637 ≈ 2.547× (transparently disclosed in UI)
 *
 * Single-cell / well-calibrated phones (implied full within 80–120% of pack) keep `scaleFactor = 1.0`.
 */
object BatteryStatsScaler {

    fun scale(
        raw: BatteryStatsReport,
        topology: BatteryTopologyResult,
        measuredFullMah: Double? = null,
    ): ScaledBatteryStats {
        val packCap = measuredFullMah
            ?.takeIf { it >= topology.designCapacityMah * 0.65 && it <= topology.designCapacityMah * 1.15 }
            ?.toInt()
            ?: topology.designCapacityMah.coerceAtLeast(1000)

        val midPct = when {
            raw.dischargedPctLower > 0 && raw.dischargedPctUpper > 0 ->
                (raw.dischargedPctLower + raw.dischargedPctUpper) / 2.0
            raw.dischargedPctUpper > 0 -> raw.dischargedPctUpper.toDouble()
            raw.dischargedPctScreenOn + raw.dischargedPctScreenOff > 0 ->
                (raw.dischargedPctScreenOn + raw.dischargedPctScreenOff).toDouble()
            else -> 0.0
        }

        val rawImpliedFull = when {
            raw.dischargeMah > 10.0 && midPct >= 10.0 -> raw.dischargeMah / (midPct / 100.0)
            raw.estimatedCapacityMah >= 1000 -> raw.estimatedCapacityMah.toDouble()
            else -> null
        }

        val (factor, note) = when {
            rawImpliedFull == null -> {
                val f = if (topology.isDualCell && topology.capacityMultiplier > 1.0) topology.capacityMultiplier else 1.0
                f to if (f > 1.0) "Scaled ×%.0f for dual-cell (%s)".format(f, BatteryTopologyDetector.shortLabel(topology.topology)) else null
            }
            // Already accurate within ±18% of true pack capacity — preserve raw Coulomb counter untouched!
            rawImpliedFull / packCap in 0.82..1.18 -> 1.0 to null
            // Classic 2S half-pack readout (implied full ≈ 42–58% of 1S-equivalent pack)
            topology.isDualCell && rawImpliedFull / packCap in 0.42..0.58 -> {
                2.0 to "Dual-cell 2S ×2 pack scaling (OS reported %.0f mAh for %.0f%%)".format(raw.dischargeMah, midPct)
            }
            // OEM / OriginOS 7 fuel-gauge or power_profile mismatch (e.g. iQOO 13 reporting 1,637 mAh for 70%)
            midPct >= 10.0 && raw.dischargeMah > 10.0 -> {
                val targetMah = (midPct / 100.0) * packCap
                val f = (targetMah / raw.dischargeMah).coerceIn(0.4, 5.0)
                val why = if (topology.isDualCell) "2S / OEM HAL" else "OEM HAL"
                f to "Calibrated ×%.2f to match %.0f%% of %,d mAh (%s reported %.0f mAh)".format(
                    f, midPct, packCap, why, raw.dischargeMah,
                )
            }
            topology.isDualCell && topology.capacityMultiplier > 1.0 -> {
                topology.capacityMultiplier to "Dual-cell ×%.0f pack scaling".format(topology.capacityMultiplier)
            }
            else -> 1.0 to null
        }

        if (abs(factor - 1.0) < 0.01) {
            return ScaledBatteryStats(
                report = raw,
                rawDischargeMah = raw.dischargeMah,
                rawEstimatedCapacityMah = raw.estimatedCapacityMah,
                scaleFactor = 1.0,
                packCapacityMah = packCap,
                calibrationNote = null,
            )
        }

        fun s(v: Double) = v * factor
        fun scaleMap(m: Map<String, PowerComponent>) =
            m.mapValues { (_, comp) -> comp.copy(mah = s(comp.mah)) }

        val scaledGlobal = raw.globalPower.mapValues { (_, comps) -> scaleMap(comps) }
        val scaledApps = raw.apps.map { app -> scaleApp(app, factor) }

        val scaledReport = raw.copy(
            dischargeMah = s(raw.dischargeMah),
            screenOnDischargeMah = s(raw.screenOnDischargeMah),
            screenOffDischargeMah = s(raw.screenOffDischargeMah),
            deepDozeDischargeMah = s(raw.deepDozeDischargeMah),
            lightDozeDischargeMah = s(raw.lightDozeDischargeMah),
            estimatedCapacityMah = packCap,
            globalPower = scaledGlobal,
            apps = scaledApps,
        )
        return ScaledBatteryStats(
            report = scaledReport,
            rawDischargeMah = raw.dischargeMah,
            rawEstimatedCapacityMah = raw.estimatedCapacityMah,
            scaleFactor = factor,
            packCapacityMah = packCap,
            calibrationNote = note,
        )
    }

    private fun scaleApp(a: AppUsage, factor: Double): AppUsage = a.copy(
        totalMah = a.totalMah * factor,
        onBatteryScreenOnMah = a.onBatteryScreenOnMah * factor,
        onBatteryScreenOffMah = a.onBatteryScreenOffMah * factor,
        chargingMah = a.chargingMah * factor,
        screenOffComponents = a.screenOffComponents.mapValues { (_, c) -> c.copy(mah = c.mah * factor) },
    )
}
