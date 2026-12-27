package pl.foxsoftware.batterywatch.widgets

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import pl.foxsoftware.batterywatch.data.AppNames
import pl.foxsoftware.batterywatch.data.BatteryAppPrefs
import pl.foxsoftware.batterywatch.data.BatteryStatsParser
import pl.foxsoftware.batterywatch.data.BatteryStatsReport
import pl.foxsoftware.batterywatch.data.DeviceReader
import pl.foxsoftware.batterywatch.data.HealthDb
import pl.foxsoftware.batterywatch.data.HistoryDb
import pl.foxsoftware.batterywatch.data.ShellRunner
import pl.foxsoftware.batterywatch.domain.BatteryMath
import pl.foxsoftware.batterywatch.domain.BatteryStatsScaler
import pl.foxsoftware.batterywatch.domain.BatteryTopologyDetector
import pl.foxsoftware.batterywatch.domain.TopologyInput

/** Cached snapshot of top draining apps from `dumpsys batterystats` (< 2 KB SharedPreferences). */
data class CachedAppDrainSnapshot(
    val analyzedAt: Long,
    val startClockTime: String?,
    val dischargeMah: Double,
    val apps: List<RawAppBurn>,
)

/**
 * Tiny zero-overhead SharedPreferences cache so the Unplugged Summary widget shows exact `mAh`
 * top draining apps without running `dumpsys batterystats` in the background.
 */
object WidgetAppDrainCache {
    private const val PREFS = "widget_app_drain_cache"
    private const val KEY_JSON = "snapshot_json"
    private const val MAX_SAVED_APPS = 10

    fun saveReport(
        context: Context,
        report: BatteryStatsReport,
        names: AppNames,
        analyzedAt: Long = System.currentTimeMillis(),
    ) {
        val top = report.apps
            .filter { it.onBatteryMah >= 0.5 }
            .sortedByDescending { it.onBatteryMah }
            .take(MAX_SAVED_APPS)

        val arr = JSONArray()
        for (app in top) {
            val label = runCatching { names.name(app.uid) }.getOrDefault(app.uidLabel)
            val pkg = runCatching { names.packageOf(app.uid) }.getOrNull()
            arr.put(
                JSONObject().apply {
                    put("label", label)
                    if (pkg != null) put("pkg", pkg)
                    put("mah", app.onBatteryMah)
                },
            )
        }

        val root = JSONObject().apply {
            put("at", analyzedAt)
            if (report.startClockTime != null) put("cycle", report.startClockTime)
            put("discharge_mah", report.dischargeMah)
            put("apps", arr)
        }

        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_JSON, root.toString())
            .apply()
    }

    fun load(context: Context): CachedAppDrainSnapshot? {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_JSON, null) ?: return null
        return runCatching {
            val root = JSONObject(raw)
            val at = root.optLong("at", 0L)
            if (at <= 0L) return null
            val cycle = root.optString("cycle", "").takeIf { it.isNotBlank() }
            val dischargeMah = root.optDouble("discharge_mah", 0.0).takeIf { it > 0.0 } ?: 0.0
            val arr = root.optJSONArray("apps") ?: JSONArray()
            val apps = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val label = o.optString("label", "")
                    val mah = o.optDouble("mah", 0.0)
                    if (label.isNotBlank() && mah >= 0.5) {
                        add(
                            RawAppBurn(
                                label = label,
                                packageName = o.optString("pkg", "").takeIf { it.isNotBlank() },
                                mah = mah,
                            ),
                        )
                    }
                }
            }
            CachedAppDrainSnapshot(
                analyzedAt = at,
                startClockTime = cycle,
                dischargeMah = dischargeMah,
                apps = apps,
            )
        }.getOrNull()
    }
}

/**
 * Zero-shell, zero-polling loader for [UnpluggedSummaryWidgetProvider].
 * Makes at most ONE lightweight `UsageStatsManager.queryEvents()` IPC call per update
 * to compute exact Screen-On Time, Screen-Off Time, and fallback top active apps since unplug.
 */
object UnpluggedSummaryDataLoader {

    private const val LOOKBACK_MS = 72L * 3_600_000L
    private const val CACHE_GRACE_MS = 20L * 60_000L

    fun load(context: Context): UnpluggedSummaryStats {
        val appContext = context.applicationContext
        val now = System.currentTimeMillis()
        val live = runCatching { DeviceReader(appContext).live() }.getOrNull()
        val samples = runCatching { HistoryDb(appContext).since(now - LOOKBACK_MS) }.getOrDefault(emptyList())

        val cycle = UnpluggedSummaryCalculator.findUnplugCycle(samples)
        val unplugTs = cycle.firstOrNull()?.timestamp ?: now
        val currentlyCharging = live?.charging ?: false

        // Single zero-shell UsageStatsManager pass for exact SoT + per-app foreground time since unplug.
        val usagePass = if (now > unplugTs && unplugTs > 0L) {
            queryEventsSince(appContext, unplugTs, now, live?.screenOn ?: false)
        } else null

        val cached = WidgetAppDrainCache.load(appContext)
        val cacheFreshForCycle = cached != null &&
            cached.apps.isNotEmpty() &&
            cached.analyzedAt >= (unplugTs - CACHE_GRACE_MS) &&
            (now - cached.analyzedAt) <= 36L * 3_600_000L

        val batteryApps = if (cacheFreshForCycle) cached!!.apps else emptyList()
        val totalDischargeMah = if (cacheFreshForCycle) cached!!.dischargeMah.takeIf { it > 0.0 } else null
        val fallbackApps = if (batteryApps.isEmpty()) usagePass?.topApps.orEmpty() else emptyList()

        val histRate = UnpluggedSummaryCalculator.fallbackHistoricalRate(samples)

        return UnpluggedSummaryCalculator.compute(
            samples = samples,
            liveLevelPct = live?.levelPct ?: 0,
            nowTs = now,
            currentlyCharging = currentlyCharging,
            measuredScreenOnMs = usagePass?.screenOnMs,
            batteryStatsApps = batteryApps,
            totalDischargeMah = totalDischargeMah,
            usageTimeApps = fallbackApps,
            historicalPctPerHour = histRate,
        )
    }

    /**
     * One-shot manual refresh triggered ONLY when the user explicitly taps the Refresh button
     * on the widget. Never invoked in background workers or periodic OS updates.
     */
    suspend fun manualRefreshWithBatteryStats(context: Context) {
        val appContext = context.applicationContext
        runCatching {
            val rawReport = BatteryStatsParser.parse(ShellRunner.dumpsys("batterystats"))
            val appPrefs = BatteryAppPrefs(appContext)
            val live = runCatching { DeviceReader(appContext).live() }.getOrNull()
            val topo = BatteryTopologyDetector.detect(
                TopologyInput(
                    manufacturer = Build.MANUFACTURER,
                    model = Build.MODEL,
                    device = Build.DEVICE,
                    product = Build.PRODUCT,
                    buildDisplay = Build.DISPLAY,
                    levelPct = live?.levelPct ?: 50,
                    voltageMv = live?.voltageMv ?: 0,
                    chargeCounterUah = live?.chargeCounterUah,
                    userMode = appPrefs.topologyMode,
                    userDesignCapacityMah = appPrefs.designCapacityOverrideMah.takeIf { it > 0 },
                ),
            )
            val readings = runCatching { HealthDb(appContext).readings(50) }.getOrDefault(emptyList())
            val health = BatteryMath.estimateHealth(readings, topo.designCapacityMah, topo)
            val scaled = BatteryStatsScaler.scale(rawReport, topo, health?.measuredFullMah)
            WidgetAppDrainCache.saveReport(appContext, scaled.report, AppNames(appContext))
        }
    }

    private data class UsagePassResult(
        val screenOnMs: Long?,
        val topApps: List<RawAppBurn>,
    )

    private fun queryEventsSince(
        context: Context,
        fromTs: Long,
        toTs: Long,
        screenOnNow: Boolean,
    ): UsagePassResult? {
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val events = try {
            usm.queryEvents(fromTs, toTs)
        } catch (_: Exception) {
            return null
        } ?: return null

        val pm = context.packageManager
        val excluded = excludedPackages(context, pm)

        val screenChanges = mutableListOf<Pair<Long, Boolean>>()
        val appResumeStart = mutableMapOf<String, Long>()
        val appTotals = mutableMapOf<String, Long>()
        var sawAnyEvent = false

        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            sawAnyEvent = true
            val ts = e.timeStamp.coerceIn(fromTs, toTs)
            when (e.eventType) {
                UsageEvents.Event.SCREEN_INTERACTIVE -> screenChanges += ts to true
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> {
                    screenChanges += ts to false
                    // Close any active foreground app session when the screen turns off.
                    for ((pkg, start) in appResumeStart) {
                        if (ts > start) appTotals[pkg] = (appTotals[pkg] ?: 0L) + (ts - start)
                    }
                    appResumeStart.clear()
                }
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    val pkg = e.packageName
                    if (!pkg.isNullOrBlank() && pkg !in excluded) {
                        appResumeStart[pkg] = ts
                    }
                }
                UsageEvents.Event.ACTIVITY_PAUSED,
                UsageEvents.Event.ACTIVITY_STOPPED,
                -> {
                    val pkg = e.packageName
                    if (!pkg.isNullOrBlank()) {
                        val start = appResumeStart.remove(pkg)
                        if (start != null && ts > start) {
                            appTotals[pkg] = (appTotals[pkg] ?: 0L) + (ts - start)
                        }
                    }
                }
            }
        }

        if (!sawAnyEvent) return null

        // Close any still-resumed app at `toTs` if screen is currently on.
        if (screenOnNow) {
            for ((pkg, start) in appResumeStart) {
                if (toTs > start) appTotals[pkg] = (appTotals[pkg] ?: 0L) + (toTs - start)
            }
        }

        val screenOnMs = if (screenChanges.isEmpty()) {
            if (screenOnNow) (toTs - fromTs).coerceAtLeast(0L) else 0L
        } else {
            var state = !screenChanges.first().second
            var cursor = fromTs
            var acc = 0L
            for ((ts, nextState) in screenChanges) {
                if (state && ts > cursor) acc += (ts - cursor)
                state = nextState
                cursor = ts
            }
            if (state && toTs > cursor) acc += (toTs - cursor)
            acc.coerceIn(0L, toTs - fromTs)
        }

        val candidates = appTotals.entries
            .filter { it.value >= 60_000L }
            .sortedByDescending { it.value }
            .take(6)
            .map { (pkg, ms) ->
                val label = runCatching {
                    pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString()
                }.getOrDefault(pkg.substringAfterLast('.'))
                RawAppBurn(label = label, packageName = pkg, foregroundMs = ms)
            }

        return UsagePassResult(screenOnMs = screenOnMs, topApps = candidates)
    }

    private fun excludedPackages(context: Context, pm: PackageManager): Set<String> {
        val out = mutableSetOf(
            context.packageName,
            "com.android.systemui",
            "com.android.settings",
            "android",
        )
        runCatching {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            pm.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
                .mapNotNullTo(out) { it.activityInfo?.packageName }
        }
        return out
    }
}
