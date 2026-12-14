package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.data.CurrentConvention
import pl.foxsoftware.batterywatch.data.CurrentNormalizer

class CurrentNormalizerTest {

    private fun learnAll(vararg readings: Pair<Int, Boolean>): CurrentConvention =
        readings.fold(CurrentConvention()) { c, (raw, onBattery) -> CurrentNormalizer.learn(c, raw, onBattery) }

    @Test
    fun smallMicroAmpValueAfterLearningIsNotReadAsMilliAmps() {
        // Ekran włączony: 350 mA w µA, potem pełna bateria i 8 mA (8000 µA)
        val c = learnAll(-350_000 to true)
        assertEquals(true, c.microAmps)
        assertEquals(8, CurrentNormalizer.dischargeMa(-8_000, c, onBattery = true, charging = false))
    }

    @Test
    fun milliAmpDeviceStaysInMilliAmps() {
        val c = learnAll(450 to true, -1200 to false)
        assertNull(c.microAmps)
        assertEquals(450, CurrentNormalizer.dischargeMa(450, c, onBattery = true, charging = false))
        assertEquals(8, CurrentNormalizer.dischargeMa(8, c, onBattery = true, charging = false))
    }

    @Test
    fun unknownUnitFallsBackToThreshold() {
        val c = CurrentConvention()
        assertEquals(350, CurrentNormalizer.dischargeMa(-350_000, c, onBattery = true, charging = false))
        assertEquals(500, CurrentNormalizer.dischargeMa(500, c, onBattery = true, charging = false))
    }

    @Test
    fun confirmedSignShowsPhoneDrawingMoreThanCharger() {
        // Android: ujemny = rozładowanie, dodatni = ładowanie
        val c = learnAll(-400_000 to true, 2_000_000 to false)
        assertEquals(-1, c.dischargeSign)
        assertTrue(c.signed)
        // Ładowanie 2 A
        assertEquals(-2000, CurrentNormalizer.dischargeMa(2_000_000, c, onBattery = false, charging = true))
        // Status FULL/CHARGING, ale gra bierze więcej niż daje ładowarka: dodatni pobór
        assertEquals(300, CurrentNormalizer.dischargeMa(-300_000, c, onBattery = false, charging = true))
    }

    @Test
    fun invertedSignConventionIsLearned() {
        // Część producentów: dodatni = rozładowanie
        val c = learnAll(500_000 to true, -1_500_000 to false)
        assertEquals(1, c.dischargeSign)
        assertTrue(c.signed)
        assertEquals(-1500, CurrentNormalizer.dischargeMa(-1_500_000, c, onBattery = false, charging = true))
        assertEquals(200, CurrentNormalizer.dischargeMa(200_000, c, onBattery = false, charging = true))
    }

    @Test
    fun absoluteValueDeviceUsesStatus() {
        // Zawsze dodatnie: znak nigdy się nie potwierdza, kierunek ze statusu jak dotąd
        val c = learnAll(500_000 to true, 1_500_000 to false)
        assertFalse(c.signed)
        assertEquals(-1500, CurrentNormalizer.dischargeMa(1_500_000, c, onBattery = false, charging = true))
        assertEquals(400, CurrentNormalizer.dischargeMa(400_000, c, onBattery = false, charging = false))
    }

    @Test
    fun onBatteryIsAlwaysDischarge() {
        val c = learnAll(-400_000 to true, 2_000_000 to false)
        assertEquals(15, CurrentNormalizer.dischargeMa(15_000, c, onBattery = true, charging = false))
    }

    @Test
    fun signFlipOnBatteryResetsConfirmation() {
        val c = learnAll(-400_000 to true, 2_000_000 to false, 400_000 to true)
        assertEquals(1, c.dischargeSign)
        assertFalse(c.signed)
    }

    @Test
    fun noiseAndInvalidReadingsTeachNothing() {
        val c = learnAll(Int.MIN_VALUE to true, 0 to true, 3 to true)
        assertEquals(CurrentConvention(), c)
        assertEquals(0, CurrentNormalizer.dischargeMa(Int.MIN_VALUE, c, onBattery = true, charging = false))
    }
}
