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
    fun weightedHealthFavorsLargeDeltaSocOlsReadings() {
        val readings = listOf(
            HealthReading(1, 1000L, 10, 90, 5200.0, 4160.0, 30.0, 0.99, "counter_ols", 2.0), // huge weight (Δ80)
            HealthReading(2, 2000L, 70, 85, 4500.0, 675.0, 42.0, 0.70, "coulomb_integral", 2.0), // tiny weight (Δ15, hot)
        )
        val est = BatteryMath.estimateHealth(readings, designCapacityMah = 6000, systemSohPct = 87)
        assertNotNull(est)
        assertTrue("Expected estimate close to 5200, got ${est!!.measuredFullMah}", est.measuredFullMah > 5150.0)
        assertEquals(Confidence.MEDIUM, est.confidence)
        assertEquals(86.5, est.healthPct, 1.0)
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
