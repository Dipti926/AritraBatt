package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.ui.DynamicColorSynthesizer

class WallpaperThemeEngineTest {

    @Test
    fun synthesize_purpleSeedInDynamicAmoled_usesPureBlackBgAndPurpleTint() {
        val purpleSeed = 0xFF7C3AED.toInt()
        val p = DynamicColorSynthesizer.synthesize(
            seedArgb = purpleSeed,
            dark = true,
            amoled = true,
        )
        assertEquals(0xFF000000.toInt(), p.background)
        assertEquals(0xFF000000.toInt(), p.surfaceContainerLowest)

        val seedHue = DynamicColorSynthesizer.rgbToHsl(purpleSeed)[0]
        val primaryHue = DynamicColorSynthesizer.rgbToHsl(p.primary)[0]
        val surfaceHsl = DynamicColorSynthesizer.rgbToHsl(p.surfaceContainer)
        assertTrue("Primary hue $primaryHue should stay near purple $seedHue", DynamicColorSynthesizer.hueDistanceDeg(primaryHue, seedHue) < 15f)
        assertTrue("Surface container should carry subtle purple tint (s=${surfaceHsl[1]})", surfaceHsl[1] > 0.08f)
        assertTrue("Surface container hue should match wallpaper hue", DynamicColorSynthesizer.hueDistanceDeg(surfaceHsl[0], seedHue) < 20f)
    }

    @Test
    fun synthesize_purpleSeedInLightMode_usesLightTintedBackgroundAndReadablePrimary() {
        val purpleSeed = 0xFF7C3AED.toInt()
        val p = DynamicColorSynthesizer.synthesize(
            seedArgb = purpleSeed,
            dark = false,
            amoled = false,
        )
        assertTrue(DynamicColorSynthesizer.relativeLuminance(p.background) > 0.85)
        assertTrue(DynamicColorSynthesizer.contrastRatio(p.onPrimary, p.primary) >= 4.5)
        assertTrue(DynamicColorSynthesizer.contrastRatio(p.onPrimaryContainer, p.primaryContainer) >= 4.5)
        assertTrue(DynamicColorSynthesizer.contrastRatio(p.onSurface, p.surface) >= 4.5)
    }

    @Test
    fun synthesize_wcagContrastHoldsAcrossDiverseSeeds() {
        val seeds = listOf(
            0xFF7C3AED.toInt(), // purple
            0xFF16A34A.toInt(), // green
            0xFFEAB308.toInt(), // yellow
            0xFFDC2626.toInt(), // red
            0xFF06B6D4.toInt(), // cyan
            0xFF1F2937.toInt(), // dark slate
        )
        for (seed in seeds) {
            for ((dark, amoled) in listOf(true to true, true to false, false to false)) {
                val p = DynamicColorSynthesizer.synthesize(seed, dark = dark, amoled = amoled)
                assertTrue(
                    "onPrimary/primary contrast failed for ${seed.toString(16)} dark=$dark amoled=$amoled",
                    DynamicColorSynthesizer.contrastRatio(p.onPrimary, p.primary) >= 4.5,
                )
                assertTrue(
                    "onPrimaryContainer/primaryContainer contrast failed for ${seed.toString(16)} dark=$dark amoled=$amoled",
                    DynamicColorSynthesizer.contrastRatio(p.onPrimaryContainer, p.primaryContainer) >= 4.5,
                )
                assertTrue(
                    "onSurface/surface contrast failed for ${seed.toString(16)} dark=$dark amoled=$amoled",
                    DynamicColorSynthesizer.contrastRatio(p.onSurface, p.surface) >= 4.5,
                )
            }
        }
    }

    @Test
    fun shouldUseWallpaperOverride_detectsStaleOemMonetWithoutOverridingMatchingOrNeutral() {
        val blueMonet = 0xFF3B82F6.toInt()
        val purpleWall = 0xFF9333EA.toInt()
        val matchingBlueWall = 0xFF2563EB.toInt()
        val neutralGreyWall = 0xFF808080.toInt()

        assertTrue(DynamicColorSynthesizer.shouldUseWallpaperOverride(blueMonet, purpleWall))
        assertFalse(DynamicColorSynthesizer.shouldUseWallpaperOverride(blueMonet, matchingBlueWall))
        assertFalse(DynamicColorSynthesizer.shouldUseWallpaperOverride(blueMonet, neutralGreyWall))
        assertFalse(DynamicColorSynthesizer.shouldUseWallpaperOverride(blueMonet, null))
    }
}
