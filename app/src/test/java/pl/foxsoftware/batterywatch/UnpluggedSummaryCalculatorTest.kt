package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.data.Sample
import pl.foxsoftware.batterywatch.widgets.AppDrainSource
import pl.foxsoftware.batterywatch.widgets.RawAppBurn
import pl.foxsoftware.batterywatch.widgets.UnpluggedSummaryCalculator
import pl.foxsoftware.batterywatch.widgets.UnpluggedSummaryStats

class UnpluggedSummaryCalculatorTest {

    @Test
    fun computesLossSotScreenOffBackupAndTop3MahAppsSinceUnplug() {
        val base = 1_766_800_000_000L
        val samples = listOf(
            // Charging ending at 100%
            Sample(base, 94, -1800, 32.0, charging = true, screenOnFraction = 0.0),
            Sample(base + 15 * 60_000L, 100, -300, 31.0, charging = true, screenOnFraction = 0.0),
            // 5 hours unplugged: 100 -> 75 (25% drop = 5.0%/h)
            Sample(base + 75 * 60_000L, 95, 290, 30.2, charging = false, screenOnFraction = 0.5),
            Sample(base + 195 * 60_000L, 85, 310, 31.0, charging = false, screenOnFraction = 0.4),
            Sample(base + 315 * 60_000L, 75, 305, 30.8, charging = false, screenOnFraction = 0.3),
        )
        val apps = listOf(
            RawAppBurn("Chrome", "com.android.chrome", mah = 120.0),
            RawAppBurn("YouTube", "com.google.android.youtube", mah = 420.0),
            RawAppBurn("Tiny", "com.example.tiny", mah = 0.2),
            RawAppBurn("Instagram", "com.instagram.android", mah = 260.0),
            RawAppBurn("Spotify", "com.spotify.music", mah = 90.0),
        )

        val stats = UnpluggedSummaryCalculator.compute(
            samples = samples,
            liveLevelPct = 75,
            nowTs = base + 315 * 60_000L,
            currentlyCharging = false,
            measuredScreenOnMs = 2 * 3_600_000L,
            batteryStatsApps = apps,
            totalDischargeMah = 1500.0,
        )

        assertEquals(100, stats.startLevelPct)
        assertEquals(75, stats.currentLevelPct)
        assertEquals(25, stats.dropPct)
        assertEquals("−25%", stats.lossHeadline)
        assertEquals(5 * 3_600_000L, stats.unpluggedMs)
        assertEquals(2 * 3_600_000L, stats.screenOnMs)
        assertEquals(3 * 3_600_000L, stats.screenOffMs)
        assertEquals("2h", stats.sotText)
        assertEquals("3h", stats.screenOffText)
        assertNotNull(stats.pctPerHour)
        assertEquals(5.0, stats.pctPerHour!!, 0.05)
        // 75% at 5%/h => ~15h left
        assertEquals("~15h left", stats.backupPillText)
        assertFalse(stats.backupCaptionText.contains("%%"))

        // Top 3 apps ranked descending by mAh
        assertEquals(AppDrainSource.BATTERY_STATS, stats.appSource)
        assertEquals("mAh", stats.appSourceBadge)
        assertEquals(3, stats.topApps.size)
        assertEquals("YouTube", stats.topApps[0].label)
        assertEquals(1, stats.topApps[0].rank)
        assertEquals("420 mAh · 28%", stats.topApps[0].metricText)
        assertEquals(1.0f, stats.topApps[0].barFraction, 0.001f)
        assertEquals("Instagram", stats.topApps[1].label)
        assertEquals("Chrome", stats.topApps[2].label)
        assertTrue(stats.topApps[2].barFraction < stats.topApps[1].barFraction)
    }

    @Test
    fun fallsBackToUsageTimeAppsAndHistoricalRateRightAfterUnplug() {
        val base = 1_766_800_000_000L
        val samples = listOf(
            Sample(base, 100, -200, 31.0, charging = true, screenOnFraction = 0.0),
            Sample(base + 5 * 60_000L, 100, 120, 31.0, charging = false, screenOnFraction = 0.8),
        )
        val usageApps = listOf(
            RawAppBurn("Maps", "com.google.android.apps.maps", foregroundMs = 45 * 60_000L),
            RawAppBurn("YouTube", "com.google.android.youtube", foregroundMs = 90 * 60_000L),
            RawAppBurn("Quick", "com.example.quick", foregroundMs = 20_000L),
            RawAppBurn("Telegram", "org.telegram.messenger", foregroundMs = 15 * 60_000L),
            RawAppBurn("Reddit", "com.reddit.frontpage", foregroundMs = 10 * 60_000L),
        )

        val stats = UnpluggedSummaryCalculator.compute(
            samples = samples,
            liveLevelPct = 100,
            nowTs = base + 5 * 60_000L,
            currentlyCharging = false,
            measuredScreenOnMs = 4 * 60_000L,
            usageTimeApps = usageApps,
            historicalPctPerHour = 10.0,
        )

        assertEquals(0, stats.dropPct)
        assertEquals("0%", stats.lossHeadline)
        assertTrue(stats.usedFallbackRate)
        assertEquals("~10h left", stats.backupPillText)
        assertEquals(AppDrainSource.USAGE_TIME, stats.appSource)
        assertEquals("active", stats.appSourceBadge)
        assertEquals(3, stats.topApps.size)
        assertEquals("YouTube", stats.topApps[0].label)
        assertEquals("Maps", stats.topApps[1].label)
        assertEquals("Telegram", stats.topApps[2].label)
    }

    @Test
    fun handlesChargingStateAndCompactDurationFormatting() {
        val now = 1_766_810_000_000L
        val stats = UnpluggedSummaryCalculator.compute(
            samples = listOf(Sample(now - 3_600_000L, 60, -2500, 34.0, charging = true, screenOnFraction = 0.2)),
            liveLevelPct = 82,
            nowTs = now,
            currentlyCharging = true,
        )

        assertEquals("Charging", stats.lossHeadline)
        assertEquals("Plugged · 82%", stats.backupPillText)
        assertNull(stats.estBackupLeftMs)
        assertEquals(AppDrainSource.NONE, stats.appSource)
        assertEquals("tap refresh", stats.appSourceBadge)

        assertEquals("45m", UnpluggedSummaryStats.formatHoursCompact(45 * 60_000L))
        assertEquals("4h", UnpluggedSummaryStats.formatHoursCompact(4 * 3_600_000L))
        assertEquals("6h 35m", UnpluggedSummaryStats.formatHoursCompact((6 * 60 + 35) * 60_000L))
        assertEquals("28h", UnpluggedSummaryStats.formatHoursCompact(28 * 3_600_000L))
    }

    @Test
    fun fallbackHistoricalRateIgnoresChargingIntervals() {
        val base = 1_766_800_000_000L
        val samples = listOf(
            Sample(base, 50, -2000, 33.0, charging = true, screenOnFraction = 0.0),
            Sample(base + 3_600_000L, 90, -500, 33.0, charging = true, screenOnFraction = 0.0),
            Sample(base + 2 * 3_600_000L, 90, 200, 31.0, charging = false, screenOnFraction = 0.2),
            Sample(base + 4 * 3_600_000L, 80, 210, 31.0, charging = false, screenOnFraction = 0.2),
        )
        val rate = UnpluggedSummaryCalculator.fallbackHistoricalRate(samples)
        assertNotNull(rate)
        assertEquals(5.0, rate!!, 0.05)
    }
}
