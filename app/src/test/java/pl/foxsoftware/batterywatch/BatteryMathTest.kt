package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.data.Sample
import pl.foxsoftware.batterywatch.domain.BatteryMath
import pl.foxsoftware.batterywatch.domain.BatteryTopologyDetector
import pl.foxsoftware.batterywatch.domain.ChargeSample
import pl.foxsoftware.batterywatch.domain.ChargingAnalyzer
import pl.foxsoftware.batterywatch.domain.Confidence
import pl.foxsoftware.batterywatch.domain.HealthReading
import pl.foxsoftware.batterywatch.domain.TopologyInput

class BatteryMathTest {

    @Test
    fun olsRegressionRecoversExactCapacityFromDualCellSamples() {
        // True pack full capacity = 5,400 mAh (90% of 6,000 mAh), but 2S HAL reports half (2,700 mAh).
        val samples = (20..80 step 5).mapIndexed { i, soc ->
            ChargeSample(
                timestamp = i * 60_000L,
                levelPct = soc,
                currentMa = 2000,
                voltageMv = 4000,
                temperatureC = 32.0,
                screenOn = false,
                chargeCounterUah = (soc * 27_000L), // 27 mAh/% raw = 54 mAh/% scaled ×2
                status = ChargingAnalyzer.STATUS_CHARGING,
            )
        }
        val ols = BatteryMath.olsCapacity(samples, capacityMultiplier = 2.0, minDeltaSoc = 15)
        assertNotNull(ols)
        assertEquals(5400.0, ols!!.fullCapacityMah, 1.0)
        assertEquals(1.0, ols.rSquared, 1e-4)
        assertEquals(60, ols.deltaSoc)
    }

    @Test
    fun trapezoidalIntegrationComputesExactPackEnergyOn2S() {
        val topo = BatteryTopologyDetector.detect(
            TopologyInput(
                model = "I2401",
                levelPct = 50,
                voltageMv = 4000,
                chargeCounterUah = 1_250_000L,
            ),
        )
        // 1 hour charging at constant 2,000 mA series current and 4.0 V/cell (8.0 V pack) -> 16.0 Wh!
        val samples = listOf(
            ChargeSample(0L, 40, 2000, 4000, 32.0, false, 1_000_000L, 2),
            ChargeSample(60_000L, 41, 2000, 4000, 32.0, false, 1_033_333L, 2),
            ChargeSample(120_000L, 42, 2000, 4000, 32.0, false, 1_066_666L, 2),
        )
        val res = BatteryMath.integrate(samples, topo)
        // 2 minutes at 16 W = 16 * (2/60) = 0.5333 Wh
        assertEquals(16.0, res.avgPowerW, 0.01)
        assertEquals(16.0 * (2.0 / 60.0), res.energyWh, 0.005)
    }

    @Test
    fun estimateHealth_onlyUsesQualifyingFullChargesAndRejectsPartialOrMismatched() {
        val topo2S = BatteryTopologyDetector.detect(
            TopologyInput(model = "I2401", levelPct = 50, voltageMv = 4000, chargeCounterUah = 1_400_000L),
        )
        val readings = listOf(
            // Valid continuous charge: 10% -> 100% (Δ90%), matching 2S multiplier
            HealthReading(1, 1000L, 10, 100, 5820.0, 5238.0, 31.0, 0.99, "counter_ols", 2.0),
            // Partial quick top-up: 70% -> 90% (Δ20%) — MUST be ignored!
            HealthReading(2, 2000L, 70, 90, 2636.0, 527.0, 35.0, 0.80, "counter_ols", 2.0),
            // Legacy wrong multiplier (1.0 on a 2S pack) — MUST be ignored!
            HealthReading(3, 3000L, 8, 100, 2900.0, 2668.0, 30.0, 0.98, "counter_ols", 1.0),
            // Partial discharge test — MUST be ignored!
            HealthReading(4, 4000L, 90, 10, 5100.0, 4080.0, 29.0, null, "discharge_test", 2.0),
            // Just below threshold: 20% -> 84% (Δ64%) — MUST be ignored!
            HealthReading(5, 5000L, 20, 84, 5400.0, 3456.0, 30.0, 0.95, "counter_ols", 2.0),
        )
        assertTrue(BatteryMath.isQualifyingFullChargeSession(20, 85))
        assertTrue(BatteryMath.isQualifyingFullChargeSession(35, 100))
        org.junit.Assert.assertFalse(BatteryMath.isQualifyingFullChargeSession(20, 84))

        val est = BatteryMath.estimateHealth(
            readings = readings,
            designCapacityMah = 6000,
            topology = topo2S,
            systemSohPct = 100,
        )
        assertNotNull(est)
        assertEquals(1, est!!.readingCount)
        assertEquals(5820.0, est.measuredFullMah, 1.0)
        assertEquals(97.0, est.healthPct, 0.1)
        assertEquals(Confidence.MEDIUM, est.confidence)

        // A 65% continuous charge (e.g. 20% -> 85%) MUST now qualify and update battery health
        val charge65 = HealthReading(6, 6000L, 20, 85, 5760.0, 3744.0, 30.0, 0.96, "counter_ols", 2.0)
        val est65 = BatteryMath.estimateHealth(
            readings = listOf(charge65),
            designCapacityMah = 6000,
            topology = topo2S,
            systemSohPct = 100,
        )
        assertNotNull(est65)
        assertEquals(1, est65!!.readingCount)
        assertEquals(96.0, est65.healthPct, 0.1)

        // When only partial top-ups exist, health MUST return null (never fall back to live counter/fake reading)
        val partialOnly = listOf(readings[1], readings[2], readings[3])
        val none = BatteryMath.estimateHealth(
            readings = partialOnly,
            designCapacityMah = 6000,
            liveRawCounterUah = 1_300_000L,
            liveLevelPct = 50,
            topology = topo2S,
            systemSohPct = 100,
        )
        org.junit.Assert.assertNull(none)

        // Weekly calibration reminder checks
        val weekMs = BatteryMath.WEEKLY_CALIBRATION_INTERVAL_MS
        assertTrue(BatteryMath.isWeeklyCalibrationReminderDue(nowTs = weekMs + 1000L, lastCalibrationTs = 0L, lastReminderTs = 0L))
        org.junit.Assert.assertFalse(BatteryMath.isWeeklyCalibrationReminderDue(nowTs = weekMs + 1000L, lastCalibrationTs = 2000L, lastReminderTs = 0L))
        org.junit.Assert.assertFalse(BatteryMath.isWeeklyCalibrationReminderDue(nowTs = weekMs + 1000L, lastCalibrationTs = 0L, lastReminderTs = 2000L))
        assertTrue(BatteryMath.isWeeklyCalibrationReminderDue(nowTs = 2 * weekMs, lastCalibrationTs = 1000L, lastReminderTs = 2000L))
    }

    @Test
    fun chargeEtaAppliesCvTaperAbove80() {
        // 20% remaining in CC (60 -> 80) at 2000 mA in 5000 mAh = 0.5 h
        // 20% remaining in CV (80 -> 100) at 2000 mA * 1.65 taper = 0.825 h
        val etaCc = BatteryMath.chargeEtaMs(60, 80, 2000.0, 5000)!!
        val etaCv = BatteryMath.chargeEtaMs(80, 100, 2000.0, 5000)!!
        assertEquals(30 * 60_000L, etaCc)
        assertEquals((49.5 * 60_000L).toLong(), etaCv)
        assertTrue(etaCv > etaCc)
    }

    @Test
    fun careScoreRewardsGoodHabits() {
        val good = BatteryMath.computeCareScore(
            sessionEndLevels = listOf(80, 82, 80),
            sessionStartLevels = listOf(30, 35, 25),
            sessionMaxTempsC = listOf(32.0, 33.0, 31.5),
            sessionMinutesAtFull = listOf(0.0, 0.0, 0.0),
            sessionThrottledMinutes = listOf(0.0, 0.0, 0.0),
        )
        val bad = BatteryMath.computeCareScore(
            sessionEndLevels = listOf(100, 100, 100),
            sessionStartLevels = listOf(5, 8, 10),
            sessionMaxTempsC = listOf(45.0, 44.5, 46.0),
            sessionMinutesAtFull = listOf(120.0, 90.0, 100.0),
            sessionThrottledMinutes = listOf(12.0, 10.0, 15.0),
        )
        assertEquals(100, good.totalScore)
        assertTrue(bad.totalScore < 40)
    }

    @Test
    fun overnightDrainDetectsLongScreenOffWindow() {
        val start = 0L
        val samples = (0..24).map { i ->
            Sample(
                timestamp = start + i * 15 * 60_000L, // 6 hours total
                levelPct = 80 - (i / 12), // drops 2% in 6h = 0.33%/h
                dischargeMa = 20,
                temperatureC = 25.0,
                charging = false,
                screenOnFraction = 0.0,
            )
        }
        val res = BatteryMath.detectOvernightDrain(samples, capacityMah = 6000)
        assertNotNull(res)
        assertEquals(2, res!!.dropPct)
        assertEquals(0.333, res.pctPerHour, 0.02)
        assertEquals("Excellent", res.rating)
    }
}
