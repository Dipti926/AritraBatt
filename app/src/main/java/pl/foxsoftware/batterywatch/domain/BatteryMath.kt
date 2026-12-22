package pl.foxsoftware.batterywatch.domain

import pl.foxsoftware.batterywatch.data.Sample
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A saved full-charge or charging-session capacity measurement. */
data class HealthReading(
    val id: Long = 0,
    val timestamp: Long,
    val startLevelPct: Int,
    val endLevelPct: Int,
    val measuredFullMah: Double,
    val mahAdded: Double,
    val avgTempC: Double,
    val rSquared: Double?,
    /** "counter_ols", "counter_delta", "coulomb_integral", "system_soh", "discharge_test" */
    val source: String,
    val topologyMultiplier: Double,
) {
    val deltaSoc: Int get() = abs(endLevelPct - startLevelPct)
}

/** Ordinary Least Squares regression fit of Q(SoC) = intercept + slope * SoC. */
data class OlsEstimate(
    val fullCapacityMah: Double,
    val slopeMahPerPct: Double,
    val interceptMah: Double,
    val rSquared: Double,
    val stdErrorMah: Double,
    val sampleCount: Int,
    val deltaSoc: Int,
)

/** Weighted aggregate battery health estimate with full uncertainty metadata. */
data class BatteryHealthEstimate(
    val measuredFullMah: Double,
    val healthPct: Double,
    val designCapacityMah: Int,
    val confidence: Confidence,
    val stdDevMah: Double?,
    val totalDeltaSoc: Int,
    val readingCount: Int,
    val primarySource: String,
    val formulaText: String,
    val systemSohPct: Int?,
    val diffFromSystemPct: Double?,
)

/** One scored item inside the 0–100 Battery Care Score card. */
data class CareFactor(
    val id: String,
    val label: String,
    val detail: String,
    val score: Int,
    val maxScore: Int,
    val rating: String, // "Great", "Good", "Fair", "High"
)

data class BatteryCareScore(
    val totalScore: Int, // 0..100
    val ratingLabel: String,
    val factors: List<CareFactor>,
)

data class OvernightDrainResult(
    val startTs: Long,
    val endTs: Long,
    val durationMs: Long,
    val startLevel: Int,
    val endLevel: Int,
    val dropPct: Int,
    val dropMah: Double,
    val pctPerHour: Double,
    val maAvg: Double,
    val avgTempC: Double,
    val deepSleepEstimatePct: Int,
    val rating: String, // "Excellent", "Good", "Fair", "High"
)

data class ChargeIntegration(
    val mahRaw: Double,
    val mahEquiv: Double,
    val energyWh: Double,
    val avgPackVoltageV: Double,
    val avgPowerW: Double,
    val peakPowerW: Double,
    val counterDeltaRawMah: Double?,
    val counterDeltaEquivMah: Double?,
    val currentToCounterRatio: Double?,
)

/**
 * Mathematically rigorous battery calculations (pure Kotlin, zero Android deps).
 *
 * Implements:
 * - Trapezoidal Coulomb counting (mAh) & energy integration (Wh)
 * - Ordinary Least Squares (OLS) linear regression capacity estimation with R² and SE
 * - Precision-weighted multi-session health aggregation (weight ∝ ΔSoC² × source × temp × R²)
 * - Realistic CC-CV charge taper ETA above 80%
 * - Transparent 0–100 Battery Care Score
 * - Overnight drain detection
 */
object BatteryMath {

    private const val MAX_GAP_MS = 120_000L

    /**
     * Computes trapezoidal Coulomb integral and energy integral over charging samples.
     * Energy (Wh) is ALWAYS computed from topology-exact pack power P = V_pack × I_series.
     */
    fun integrate(
        samples: List<ChargeSample>,
        topology: BatteryTopologyResult? = null,
    ): ChargeIntegration {
        if (samples.size < 2) {
            return ChargeIntegration(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, null, null, null)
        }
        var rawMah = 0.0
        var wh = 0.0
        var totalMs = 0L
        var vPackMs = 0.0
        var pMs = 0.0
        var peakP = 0.0

        for (s in samples) {
            val p = topology?.packPowerW(s.currentMa, s.voltageMv) ?: s.powerW
            if (p > peakP) peakP = p
        }

        for ((a, b) in samples.zipWithNext()) {
            val dt = b.timestamp - a.timestamp
            if (dt <= 0L || dt > MAX_GAP_MS) continue
            val dtHours = dt / 3_600_000.0
            totalMs += dt
            // Trapezoidal rule: 0.5 * (I_a + I_b) * dt
            rawMah += 0.5 * (a.currentMa + b.currentMa) * dtHours
            val pa = topology?.packPowerW(a.currentMa, a.voltageMv) ?: a.powerW
            val pb = topology?.packPowerW(b.currentMa, b.voltageMv) ?: b.powerW
            wh += 0.5 * (pa + pb) * dtHours
            pMs += 0.5 * (pa + pb) * dt
            val va = (topology?.packVoltageMv(a.voltageMv) ?: a.voltageMv) / 1000.0
            val vb = (topology?.packVoltageMv(b.voltageMv) ?: b.voltageMv) / 1000.0
            vPackMs += 0.5 * (va + vb) * dt
        }

        val firstCounter = samples.firstOrNull { it.chargeCounterUah != null && it.chargeCounterUah > 0 }?.chargeCounterUah
        val lastCounter = samples.lastOrNull { it.chargeCounterUah != null && it.chargeCounterUah > 0 }?.chargeCounterUah
        val counterDeltaRaw = if (firstCounter != null && lastCounter != null && lastCounter > firstCounter) {
            (lastCounter - firstCounter) / 1000.0
        } else null

        val capMult = topology?.capacityMultiplier ?: 1.0
        val iMult = topology?.currentMultiplierForEquiv ?: 1.0

        val ratio = if (counterDeltaRaw != null && counterDeltaRaw >= 50.0 && rawMah >= 50.0) {
            rawMah / counterDeltaRaw
        } else null

        return ChargeIntegration(
            mahRaw = rawMah,
            mahEquiv = rawMah * iMult,
            energyWh = wh,
            avgPackVoltageV = if (totalMs > 0) vPackMs / totalMs else 0.0,
            avgPowerW = if (totalMs > 0) pMs / totalMs else 0.0,
            peakPowerW = peakP,
            counterDeltaRawMah = counterDeltaRaw,
            counterDeltaEquivMah = counterDeltaRaw?.times(capMult),
            currentToCounterRatio = ratio,
        )
    }

    /**
     * Fits Q(SoC) = α + β·SoC using Ordinary Least Squares across all valid charge counter samples.
     * Full capacity is 100·β. Far less sensitive to ±1% integer SoC rounding than endpoint division!
     */
    fun olsCapacity(
        samples: List<ChargeSample>,
        capacityMultiplier: Double = 1.0,
        minDeltaSoc: Int = 10,
    ): OlsEstimate? {
        val pts = samples.mapNotNull { s ->
            val q = s.chargeCounterUah?.takeIf { it > 0 } ?: return@mapNotNull null
            s.levelPct.toDouble() to (q / 1000.0) * capacityMultiplier
        }
        if (pts.size < 4) return null
        val minSoc = pts.minOf { it.first }
        val maxSoc = pts.maxOf { it.first }
        val deltaSoc = (maxSoc - minSoc).roundToInt()
        if (deltaSoc < minDeltaSoc) return null

        val n = pts.size.toDouble()
        val meanX = pts.sumOf { it.first } / n
        val meanY = pts.sumOf { it.second } / n

        var sxx = 0.0
        var sxy = 0.0
        var syy = 0.0
        for ((x, y) in pts) {
            val dx = x - meanX
            val dy = y - meanY
            sxx += dx * dx
            sxy += dx * dy
            syy += dy * dy
        }
        if (sxx <= 1e-6 || sxy <= 0.0) return null

        val slope = sxy / sxx
        val intercept = meanY - slope * meanX

        var sse = 0.0
        for ((x, y) in pts) {
            val err = y - (intercept + slope * x)
            sse += err * err
        }
        val r2 = if (syy > 1e-6) (1.0 - sse / syy).coerceIn(0.0, 1.0) else 0.0
        val seSlope = if (pts.size > 2) sqrt((sse / (pts.size - 2)) / sxx) else 0.0

        val fullMah = slope * 100.0
        if (fullMah !in 500.0..20000.0) return null

        return OlsEstimate(
            fullCapacityMah = fullMah,
            slopeMahPerPct = slope,
            interceptMah = intercept,
            rSquared = r2,
            stdErrorMah = seSlope * 100.0,
            sampleCount = pts.size,
            deltaSoc = deltaSoc,
        )
    }

    /**
     * Precision-weighted multi-session health estimate.
     *
     * Weight for reading k:
     *   w_k = (ΔSoC_k / 100)² × sourceFactor × tempFactor × linearityFactor
     */
    fun estimateHealth(
        readings: List<HealthReading>,
        designCapacityMah: Int,
        liveRawCounterUah: Long? = null,
        liveLevelPct: Int? = null,
        topology: BatteryTopologyResult? = null,
        systemSohPct: Int? = null,
    ): BatteryHealthEstimate? {
        if (designCapacityMah <= 0) return null
        val capMult = topology?.capacityMultiplier ?: 1.0

        // Filter out physically impossible outliers (e.g., < 20% or > 130% of design)
        val valid = readings.filter {
            val pct = it.measuredFullMah / designCapacityMah * 100.0
            it.deltaSoc >= 10 && pct in 25.0..125.0
        }

        if (valid.isNotEmpty()) {
            var wSum = 0.0
            var wqSum = 0.0
            var totalDelta = 0
            val weights = valid.map { r ->
                val socW = (r.deltaSoc.coerceIn(10, 100) / 100.0).pow(2)
                val srcW = when (r.source) {
                    "counter_ols" -> 1.0
                    "discharge_test" -> 0.95
                    "counter_delta" -> 0.85
                    "coulomb_integral" -> 0.65
                    else -> 0.5
                }
                val tempW = when {
                    r.avgTempC in 18.0..38.0 -> 1.0
                    r.avgTempC in 10.0..43.0 -> 0.75
                    else -> 0.45
                }
                val r2W = r.rSquared?.coerceIn(0.4, 1.0) ?: 0.85
                val w = socW * srcW * tempW * r2W
                totalDelta += r.deltaSoc
                wSum += w
                wqSum += w * r.measuredFullMah
                w
            }
            val meanMah = wqSum / wSum
            val stdDev = if (valid.size >= 2) {
                val variance = valid.indices.sumOf { i ->
                    weights[i] * (valid[i].measuredFullMah - meanMah).pow(2)
                } / wSum
                sqrt(variance)
            } else null

            val healthPct = (meanMah / designCapacityMah * 100.0).coerceIn(0.0, 120.0)
            val confidence = when {
                valid.size >= 3 && totalDelta >= 150 && (stdDev == null || stdDev / meanMah < 0.08) -> Confidence.HIGH
                valid.size >= 1 && totalDelta >= 35 -> Confidence.MEDIUM
                else -> Confidence.LOW
            }
            val topSource = valid.groupBy { it.source }.maxByOrNull { it.value.size }?.key ?: "counter_ols"
            val multNote = if (capMult > 1.0) " (×${capMult.toInt()} dual-cell)" else ""
            val formula = "${meanMah.roundToInt()} ÷ $designCapacityMah × 100 = %.1f%%$multNote".format(healthPct)
            return BatteryHealthEstimate(
                measuredFullMah = meanMah,
                healthPct = healthPct,
                designCapacityMah = designCapacityMah,
                confidence = confidence,
                stdDevMah = stdDev,
                totalDeltaSoc = totalDelta,
                readingCount = valid.size,
                primarySource = topSource,
                formulaText = formula,
                systemSohPct = systemSohPct,
                diffFromSystemPct = systemSohPct?.let { healthPct - it },
            )
        }

        // Fallback: single-point live charge counter scaled with topology multiplier
        if (liveRawCounterUah != null && liveRawCounterUah > 0 && liveLevelPct != null && liveLevelPct >= 15) {
            val scaledCounterMah = (liveRawCounterUah / 1000.0) * capMult
            val impliedFull = scaledCounterMah / (liveLevelPct / 100.0)
            val pct = impliedFull / designCapacityMah * 100.0
            if (pct in 25.0..125.0) {
                val multText = if (capMult > 1.0) " × ${capMult.toInt()}" else ""
                val formula = "(${(liveRawCounterUah / 1000.0).roundToInt()}$multText ÷ %.2f) ÷ $designCapacityMah × 100 = %.1f%%"
                    .format(liveLevelPct / 100.0, pct)
                return BatteryHealthEstimate(
                    measuredFullMah = impliedFull,
                    healthPct = pct,
                    designCapacityMah = designCapacityMah,
                    confidence = Confidence.LOW,
                    stdDevMah = null,
                    totalDeltaSoc = 0,
                    readingCount = 0,
                    primarySource = "live_counter",
                    formulaText = formula,
                    systemSohPct = systemSohPct,
                    diffFromSystemPct = systemSohPct?.let { pct - it },
                )
            }
        }

        // Last resort: system-reported SoH
        if (systemSohPct != null && systemSohPct in 1..100) {
            val fullMah = designCapacityMah * systemSohPct / 100.0
            return BatteryHealthEstimate(
                measuredFullMah = fullMah,
                healthPct = systemSohPct.toDouble(),
                designCapacityMah = designCapacityMah,
                confidence = Confidence.MEDIUM,
                stdDevMah = null,
                totalDeltaSoc = 0,
                readingCount = 0,
                primarySource = "system_soh",
                formulaText = "System SoH = $systemSohPct% (${fullMah.roundToInt()} ÷ $designCapacityMah mAh)",
                systemSohPct = systemSohPct,
                diffFromSystemPct = 0.0,
            )
        }
        return null
    }

    /**
     * Charge ETA to target level (e.g. 80% or 100%) using a CC-CV taper model above 80%.
     * [equivCurrentMa] must be positive charging current in 1S-equivalent mA.
     */
    fun chargeEtaMs(
        currentLevelPct: Int,
        targetLevelPct: Int,
        equivCurrentMa: Double,
        capacityMah: Int,
    ): Long? {
        if (currentLevelPct >= targetLevelPct || equivCurrentMa < 30.0 || capacityMah <= 0) return null
        val ccStart = currentLevelPct.coerceAtMost(80)
        val ccEnd = targetLevelPct.coerceAtMost(80)
        val cvStart = currentLevelPct.coerceAtLeast(80)
        val cvEnd = targetLevelPct.coerceAtLeast(80)

        var hours = 0.0
        if (ccEnd > ccStart) {
            val ccMah = capacityMah * (ccEnd - ccStart) / 100.0
            hours += ccMah / equivCurrentMa
        }
        if (cvEnd > cvStart) {
            // Constant-voltage phase tapers current exponentially; 1.65× accounts for average taper.
            val cvMah = capacityMah * (cvEnd - cvStart) / 100.0
            hours += (cvMah / equivCurrentMa) * 1.65
        }
        return (hours * 3_600_000.0).toLong().takeIf { it > 0 }
    }

    /**
     * Battery Care Score (0–100) computed transparently from recorded charging sessions.
     */
    fun computeCareScore(
        sessionEndLevels: List<Int>,
        sessionStartLevels: List<Int>,
        sessionMaxTempsC: List<Double>,
        sessionMinutesAtFull: List<Double>,
        sessionThrottledMinutes: List<Double>,
    ): BatteryCareScore {
        if (sessionEndLevels.isEmpty()) {
            return BatteryCareScore(
                totalScore = 80,
                ratingLabel = "Collecting data",
                factors = listOf(
                    CareFactor("limit", "Charge Limit (≤85%)", "No completed sessions yet", 20, 25, "Good"),
                    CareFactor("at_full", "Time at 100%", "No completed sessions yet", 16, 20, "Good"),
                    CareFactor("heat", "Charging Temperature", "No completed sessions yet", 20, 25, "Good"),
                    CareFactor("throttle", "Thermal Stress", "No completed sessions yet", 12, 15, "Good"),
                    CareFactor("deep", "Avoiding Deep Discharge", "No completed sessions yet", 12, 15, "Good"),
                ),
            )
        }

        // 1. Charge Limit (25 pts) — avg end level
        val avgEnd = sessionEndLevels.average()
        val limitScore = when {
            avgEnd <= 82 -> 25
            avgEnd <= 87 -> 22
            avgEnd <= 92 -> 17
            avgEnd <= 96 -> 12
            else -> 7
        }
        val limitRating = ratingOf(limitScore, 25)

        // 2. Time sitting at 100% (20 pts)
        val avgFullMin = if (sessionMinutesAtFull.isNotEmpty()) sessionMinutesAtFull.average() else 0.0
        val fullScore = when {
            avgFullMin <= 5 -> 20
            avgFullMin <= 15 -> 16
            avgFullMin <= 30 -> 11
            avgFullMin <= 60 -> 6
            else -> 2
        }

        // 3. Charging heat (25 pts)
        val avgMaxTemp = if (sessionMaxTempsC.isNotEmpty()) sessionMaxTempsC.average() else 33.0
        val heatScore = when {
            avgMaxTemp < 35.0 -> 25
            avgMaxTemp < 38.0 -> 21
            avgMaxTemp < 41.0 -> 15
            avgMaxTemp < 44.0 -> 8
            else -> 3
        }

        // 4. Thermal throttling stress (15 pts)
        val avgThrottled = if (sessionThrottledMinutes.isNotEmpty()) sessionThrottledMinutes.average() else 0.0
        val throttleScore = when {
            avgThrottled <= 0.5 -> 15
            avgThrottled <= 3.0 -> 11
            avgThrottled <= 8.0 -> 7
            else -> 3
        }

        // 5. Deep discharge avoidance (15 pts)
        val deepPct = sessionStartLevels.count { it < 15 }.toDouble() / sessionStartLevels.size.coerceAtLeast(1)
        val deepScore = when {
            deepPct == 0.0 -> 15
            deepPct <= 0.15 -> 12
            deepPct <= 0.35 -> 8
            else -> 4
        }

        val total = (limitScore + fullScore + heatScore + throttleScore + deepScore).coerceIn(0, 100)
        val rating = when {
            total >= 88 -> "Excellent Habits"
            total >= 74 -> "Good Habits"
            total >= 55 -> "Fair Habits"
            else -> "Needs Care"
        }

        return BatteryCareScore(
            totalScore = total,
            ratingLabel = rating,
            factors = listOf(
                CareFactor(
                    "limit", "Charging To 80–85%",
                    "Average charge ended at %.0f%%".format(avgEnd),
                    limitScore, 25, limitRating,
                ),
                CareFactor(
                    "at_full", "Time At 100%",
                    "Average %.0f min sitting plugged in at 100%%".format(avgFullMin),
                    fullScore, 20, ratingOf(fullScore, 20),
                ),
                CareFactor(
                    "heat", "Cool Charging",
                    "Average peak battery temperature %.1f °C".format(avgMaxTemp),
                    heatScore, 25, ratingOf(heatScore, 25),
                ),
                CareFactor(
                    "throttle", "Thermal Throttling",
                    "Average %.1f min slowed by heat".format(avgThrottled),
                    throttleScore, 15, ratingOf(throttleScore, 15),
                ),
                CareFactor(
                    "deep", "Avoiding Deep Discharge",
                    "%.0f%% of charges started below 15%%".format(deepPct * 100),
                    deepScore, 15, ratingOf(deepScore, 15),
                ),
            ),
        )
    }

    private fun ratingOf(score: Int, max: Int): String {
        val ratio = score.toDouble() / max.coerceAtLeast(1)
        return when {
            ratio >= 0.85 -> "Great"
            ratio >= 0.65 -> "Good"
            ratio >= 0.40 -> "Fair"
            else -> "High"
        }
    }

    /**
     * Finds the most recent long screen-off discharge window (≥ 3h, screenOnFraction < 0.06).
     */
    fun detectOvernightDrain(
        samples: List<Sample>,
        capacityMah: Int,
        minDurationHours: Double = 3.0,
    ): OvernightDrainResult? {
        if (samples.size < 2) return null
        val minMs = (minDurationHours * 3_600_000L).toLong()

        var bestStart: Sample? = null
        var bestEnd: Sample? = null
        var curStart: Sample? = null
        var curTemps = mutableListOf<Double>()
        var bestTemps = listOf<Double>()

        for ((a, b) in samples.zipWithNext()) {
            val dt = b.timestamp - a.timestamp
            val validStep = !a.charging && !b.charging && dt > 0 && dt <= 4 * 3_600_000L && b.screenOnFraction < 0.06
            if (validStep) {
                if (curStart == null) {
                    curStart = a
                    curTemps = mutableListOf(a.temperatureC)
                }
                curTemps.add(b.temperatureC)
                val dur = b.timestamp - curStart.timestamp
                if (dur >= minMs) {
                    bestStart = curStart
                    bestEnd = b
                    bestTemps = curTemps.toList()
                }
            } else {
                curStart = null
                curTemps = mutableListOf()
            }
        }

        val start = bestStart ?: return null
        val end = bestEnd ?: return null
        val durMs = end.timestamp - start.timestamp
        if (durMs < minMs) return null

        val dropPct = (start.levelPct - end.levelPct).coerceAtLeast(0)
        val hours = durMs / 3_600_000.0
        val pctPerHour = dropPct / hours
        val dropMah = capacityMah * dropPct / 100.0
        val avgMa = dropMah / hours
        val avgTemp = if (bestTemps.isNotEmpty()) bestTemps.average() else end.temperatureC
        val deepSleepEst = when {
            pctPerHour <= 0.35 -> 95
            pctPerHour <= 0.7 -> 88
            pctPerHour <= 1.2 -> 75
            else -> 58
        }
        val rating = when {
            pctPerHour <= 0.4 -> "Excellent"
            pctPerHour <= 0.8 -> "Good"
            pctPerHour <= 1.5 -> "Fair"
            else -> "High"
        }

        return OvernightDrainResult(
            startTs = start.timestamp,
            endTs = end.timestamp,
            durationMs = durMs,
            startLevel = start.levelPct,
            endLevel = end.levelPct,
            dropPct = dropPct,
            dropMah = dropMah,
            pctPerHour = pctPerHour,
            maAvg = avgMa,
            avgTempC = avgTemp,
            deepSleepEstimatePct = deepSleepEst,
            rating = rating,
        )
    }
}
