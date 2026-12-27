package pl.foxsoftware.batterywatch.widgets

import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import pl.foxsoftware.batterywatch.data.AppUsage
import pl.foxsoftware.batterywatch.domain.OvernightReportBuilder
import kotlin.math.roundToInt

/** One top battery-draining app cached for zero-shell widget display. */
data class CachedTopApp(
    val label: String,
    /** Share of total drain (0..100), or active-time share when estimated from UsageStats fallback. */
    val sharePct: Int,
    /** Topology-scaled mAh when captured from batterystats; 0 when from UsageStats time fallback. */
    val mah: Int,
    /** Foreground duration in ms when from UsageStats fallback; 0 when from batterystats. */
    val fgMs: Long = 0L,
    /** True when sourced directly from parsed `dumpsys batterystats` (exact mAh). */
    val exactBatteryStats: Boolean = true,
) {
    val metricText: String
        get() = when {
            exactBatteryStats && mah > 0 -> "$sharePct% · $mah mAh"
            exactBatteryStats -> "$sharePct%"
            fgMs >= 60_000L -> OvernightReportBuilder.formatDuration(fgMs)
            else -> "$sharePct%"
        }
}

/** Pure-Kotlin serializer & top-3 selector for zero-battery-cost widget caching. */
object TopAppsFormatter {
    private const val ROW_SEP = "\u001E"
    private const val FIELD_SEP = "\u001F"

    fun pickTop3(
        apps: List<AppUsage>,
        nameOf: (Int) -> String,
        totalDischargeMah: Double,
    ): List<CachedTopApp> {
        val ranked = apps
            .map { it to it.onBatteryMah.coerceAtLeast(0.0) }
            .filter { it.second >= 0.5 }
            .sortedByDescending { it.second }
            .take(3)

        val denom = totalDischargeMah.takeIf { it > 1.0 }
            ?: apps.sumOf { it.onBatteryMah.coerceAtLeast(0.0) }.takeIf { it > 1.0 }
            ?: 1.0

        return ranked.map { (app, mah) ->
            val rawName = nameOf(app.uid).trim().ifEmpty { app.uidLabel }
            CachedTopApp(
                label = sanitize(rawName),
                sharePct = ((mah / denom) * 100.0).roundToInt().coerceIn(1, 100),
                mah = mah.roundToInt(),
                exactBatteryStats = true,
            )
        }
    }

    fun encode(items: List<CachedTopApp>): String =
        items.take(3).joinToString(ROW_SEP) { item ->
            listOf(
                sanitize(item.label),
                item.sharePct.toString(),
                item.mah.toString(),
                item.fgMs.toString(),
                if (item.exactBatteryStats) "1" else "0",
            ).joinToString(FIELD_SEP)
        }

    fun decode(raw: String?): List<CachedTopApp> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(ROW_SEP).mapNotNull { row ->
            val parts = row.split(FIELD_SEP)
            if (parts.size < 5) return@mapNotNull null
            val label = parts[0].ifBlank { return@mapNotNull null }
            CachedTopApp(
                label = label,
                sharePct = parts[1].toIntOrNull()?.coerceIn(0, 100) ?: 0,
                mah = parts[2].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                fgMs = parts[3].toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                exactBatteryStats = parts[4] == "1",
            )
        }.take(3)
    }

    private fun sanitize(input: String): String =
        input.replace(ROW_SEP, " ").replace(FIELD_SEP, " ").take(24)
}

/**
 * Passive zero-shell SharedPreferences cache updated whenever the user analyzes `batterystats`
 * inside the app. If empty/stale, falls back smoothly to zero-shell `UsageStatsManager` so the
 * Dynamic Summary widget NEVER invokes Shizuku or `dumpsys` in the background.
 */
object WidgetSummaryCache {
    private const val PREFS = "widget_summary_cache"
    private const val KEY_TOP_APPS = "top_apps"
    private const val KEY_UPDATED_AT = "updated_at"
    private const val KEY_DISCHARGED_PCT = "discharged_pct"
    private const val KEY_SOT_MS = "sot_ms"
    private const val KEY_OFF_MS = "off_ms"
    private const val MAX_CACHE_AGE_MS = 18 * 3_600_000L

    fun saveFromAnalysis(
        context: Context,
        topApps: List<CachedTopApp>,
        dischargedPct: Int,
        screenOnMs: Long,
        screenOffMs: Long,
        timestamp: Long = System.currentTimeMillis(),
    ) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_TOP_APPS, TopAppsFormatter.encode(topApps))
            .putLong(KEY_UPDATED_AT, timestamp)
            .putInt(KEY_DISCHARGED_PCT, dischargedPct.coerceIn(0, 100))
            .putLong(KEY_SOT_MS, screenOnMs.coerceAtLeast(0L))
            .putLong(KEY_OFF_MS, screenOffMs.coerceAtLeast(0L))
            .apply()
    }

    /** Returns cached exact batterystats top-3 apps if recent, else zero-shell UsageStats fallback. */
    fun loadTopApps(context: Context, unplugTs: Long, nowTs: Long): List<CachedTopApp> {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val updatedAt = sp.getLong(KEY_UPDATED_AT, 0L)
        val cached = TopAppsFormatter.decode(sp.getString(KEY_TOP_APPS, null))
        // Prefer exact batterystats apps if captured within the current cycle or last 18h.
        if (cached.isNotEmpty() && updatedAt >= unplugTs - 30 * 60_000L && nowTs - updatedAt <= MAX_CACHE_AGE_MS) {
            return cached
        }
        // Fallback: zero-shell UsageStatsManager foreground usage since unplugged.
        val fallback = loadFromUsageStats(context, unplugTs, nowTs)
        return fallback.ifEmpty { cached }
    }

    private fun loadFromUsageStats(context: Context, fromTs: Long, toTs: Long): List<CachedTopApp> {
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return emptyList()
        val pm = context.packageManager
        val stats = runCatching {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, fromTs, toTs)
        }.getOrDefault(emptyList())
        if (stats.isEmpty()) return emptyList()

        val aggregated = stats
            .filter { it.totalTimeInForeground >= 60_000L && it.packageName != context.packageName }
            .groupBy { it.packageName }
            .mapValues { (_, rows) -> rows.maxOf { it.totalTimeInForeground } }
            .entries
            .sortedByDescending { it.value }
            .take(3)

        val totalFg = aggregated.sumOf { it.value }.coerceAtLeast(1L)
        return aggregated.map { (pkg, fgMs) ->
            val label = runCatching {
                val ai = pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
                pm.getApplicationLabel(ai).toString()
            }.getOrElse {
                pkg.substringAfterLast('.').replaceFirstChar { c -> c.uppercase() }
            }
            CachedTopApp(
                label = label.take(24),
                sharePct = ((fgMs * 100.0) / totalFg).roundToInt().coerceIn(1, 100),
                mah = 0,
                fgMs = fgMs,
                exactBatteryStats = false,
            )
        }
    }
}
