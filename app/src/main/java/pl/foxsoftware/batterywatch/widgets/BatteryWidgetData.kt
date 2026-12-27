package pl.foxsoftware.batterywatch.widgets

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import pl.foxsoftware.batterywatch.data.BatteryAppPrefs
import pl.foxsoftware.batterywatch.data.DeviceReader
import pl.foxsoftware.batterywatch.data.DozeDb
import pl.foxsoftware.batterywatch.data.DozePrefs
import pl.foxsoftware.batterywatch.data.HealthDb
import pl.foxsoftware.batterywatch.data.HistoryDb
import pl.foxsoftware.batterywatch.domain.BatteryMath
import pl.foxsoftware.batterywatch.domain.BatteryTopologyDetector
import pl.foxsoftware.batterywatch.domain.CellTopology
import pl.foxsoftware.batterywatch.domain.OvernightReportBuilder
import pl.foxsoftware.batterywatch.domain.TopologyInput
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure-Kotlin snapshot of data displayed across all three AritraBatt home-screen widgets.
 * Zero Android dependencies so formatting and state labels are unit-tested on the JVM.
 */
data class WidgetSnapshot(
    val levelPct: Int,
    val charging: Boolean,
    val plugged: String?,
    val dischargeMa: Int,
    val packVoltageMv: Int,
    val packPowerW: Double,
    val temperatureC: Double,
    val topology: CellTopology,
    val designCapacityMah: Int,
    val healthPct: Double?,
    val healthMah: Double?,
    val healthReadingCount: Int,
    val enforceDozeEnabled: Boolean,
    val overnightPctPerHour: Double?,
    val overnightDropPct: Int?,
    val overnightDurationMs: Long?,
    val lastDozeMode: String?,
    val lastDozeDurationMs: Long?,
    val lastDozeDropPct: Int?,
)

/** Pure-Kotlin formatters for compact, crisp Material 3 Expressive widget cards. */
object WidgetFormatter {

    fun topologyBadge(topology: CellTopology): String = when (topology) {
        CellTopology.DUAL_SERIES -> "2S"
        CellTopology.DUAL_PARALLEL -> "2P"
        CellTopology.SINGLE_CELL -> "1S"
        CellTopology.UNKNOWN -> "AUTO"
    }

    fun statusLabel(charging: Boolean, levelPct: Int, plugged: String?): String = when {
        charging && levelPct >= 100 -> "Full"
        charging -> if (!plugged.isNullOrBlank()) "Charging · $plugged" else "Charging"
        plugged != null -> "Plugged"
        else -> "On Battery"
    }

    fun powerText(powerW: Double, charging: Boolean): String {
        val mag = abs(powerW)
        val prefix = if (charging && mag >= 0.05) "+" else ""
        return String.format(Locale.US, "%s%.1f W", prefix, mag)
    }

    fun currentText(dischargeMa: Int): String {
        // dischargeMa > 0 means draining battery; < 0 means charging into battery.
        val signedMa = -dischargeMa
        return when {
            signedMa > 0 -> "+$signedMa mA"
            signedMa < 0 -> "−${abs(signedMa)} mA"
            else -> "0 mA"
        }
    }

    fun voltageText(packVoltageMv: Int): String {
        if (packVoltageMv <= 0) return "– V"
        return String.format(Locale.US, "%.2f V", packVoltageMv / 1000.0)
    }

    fun tempText(tempC: Double, decimals: Boolean = true): String {
        if (tempC <= 0.0) return "– °C"
        return if (decimals) String.format(Locale.US, "%.1f °C", tempC)
        else "${tempC.roundToInt()}°C"
    }

    fun healthHeadline(healthPct: Double?): String =
        if (healthPct != null) String.format(Locale.US, "%.1f%%", healthPct) else "Calibrating"

    fun healthSubLabel(healthMah: Double?, designCapacityMah: Int, readingCount: Int): String {
        if (healthMah != null && readingCount > 0) {
            val suffix = if (readingCount == 1) "1 full" else "$readingCount full"
            return "${healthMah.roundToInt()} / $designCapacityMah mAh · $suffix"
        }
        return "Charge <15% → 100%"
    }

    fun dozeBadge(enabled: Boolean): String = if (enabled) "EnforceDoze ON" else "EnforceDoze OFF"

    fun overnightRateText(pctPerHour: Double?): String =
        if (pctPerHour != null) String.format(Locale.US, "%.2f %%/\u2060h", pctPerHour) else "– %/\u2060h"

    fun overnightSubText(dropPct: Int?, durationMs: Long?): String {
        if (dropPct == null || durationMs == null || durationMs <= 0L) return "Waiting for 3h+ sleep"
        return "−$dropPct% in ${OvernightReportBuilder.formatDuration(durationMs)}"
    }

    fun lastDozeHeadline(mode: String?, durationMs: Long?): String {
        if (mode.isNullOrBlank() || durationMs == null || durationMs <= 0L) return "No session"
        val label = when (mode) {
            "FORCED_DEEP" -> "Forced Deep"
            "DEEP" -> "Deep Doze"
            "LIGHT" -> "Light Doze"
            "AWAKE_BLOCKED" -> "Resisted"
            else -> mode
        }
        return "$label · ${OvernightReportBuilder.formatDuration(durationMs)}"
    }

    fun lastDozeSubText(dropPct: Int?, durationMs: Long?): String {
        if (durationMs == null || durationMs <= 0L) return "Tap to inspect wakeups"
        return if (dropPct != null && dropPct > 0) "−$dropPct% · Tap for wakeups"
        else "0% drop · Tap for wakeups"
    }
}

/**
 * Zero-shell, zero-polling reader for widget updates.
 * Reads only cached Android BatteryManager sticky intent, SQLite tables, and SharedPreferences.
 */
object BatteryWidgetDataLoader {

    fun load(context: Context): WidgetSnapshot {
        val appContext = context.applicationContext
        val live = runCatching { DeviceReader(appContext).live() }.getOrNull()
        val appPrefs = BatteryAppPrefs(appContext)
        val dozePrefs = DozePrefs(appContext)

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
        val health = BatteryMath.estimateHealth(
            readings = readings,
            designCapacityMah = topo.designCapacityMah,
            topology = topo,
        )

        val now = System.currentTimeMillis()
        val samples = runCatching { HistoryDb(appContext).since(now - 36 * 3_600_000L) }.getOrDefault(emptyList())
        val overnight = BatteryMath.detectOvernightDrain(
            samples = samples,
            capacityMah = topo.designCapacityMah,
            minDurationHours = 3.0,
            preferNightWindow = true,
        )

        val lastSession = runCatching { DozeDb(appContext).sessions(1).firstOrNull() }.getOrNull()

        val rawVoltageMv = live?.voltageMv ?: 0
        val rawMa = live?.dischargeMa ?: 0
        val packVoltageMv = if (rawVoltageMv > 0) topo.packVoltageMv(rawVoltageMv) else 0
        val packPowerW = if (rawVoltageMv > 0) topo.packPowerW(rawMa, rawVoltageMv) else 0.0

        return WidgetSnapshot(
            levelPct = (live?.levelPct ?: 0).coerceIn(0, 100),
            charging = live?.charging ?: false,
            plugged = live?.plugged,
            dischargeMa = rawMa,
            packVoltageMv = packVoltageMv,
            packPowerW = packPowerW,
            temperatureC = live?.temperatureC ?: 0.0,
            topology = topo.topology,
            designCapacityMah = topo.designCapacityMah,
            healthPct = health?.healthPct,
            healthMah = health?.measuredFullMah,
            healthReadingCount = health?.readingCount ?: 0,
            enforceDozeEnabled = dozePrefs.enabled,
            overnightPctPerHour = overnight?.pctPerHour,
            overnightDropPct = overnight?.dropPct,
            overnightDurationMs = overnight?.durationMs,
            lastDozeMode = lastSession?.mode,
            lastDozeDurationMs = lastSession?.durationMs,
            lastDozeDropPct = lastSession?.levelDrop,
        )
    }
}

/** Updates only widget providers that actually have placed instances on the launcher. */
object WidgetUpdater {
    const val ACTION_REFRESH = "pl.foxsoftware.batterywatch.widgets.ACTION_REFRESH"

    fun updateAll(context: Context) {
        val mgr = AppWidgetManager.getInstance(context) ?: return
        val liveIds = mgr.getAppWidgetIds(ComponentName(context, BatteryLiveWidgetProvider::class.java))
        val healthIds = mgr.getAppWidgetIds(ComponentName(context, BatteryHealthWidgetProvider::class.java))
        val dozeIds = mgr.getAppWidgetIds(ComponentName(context, DozeOvernightWidgetProvider::class.java))
        val graphIds = mgr.getAppWidgetIds(ComponentName(context, DrainGraphWidgetProvider::class.java))
        val unpluggedIds = mgr.getAppWidgetIds(ComponentName(context, UnpluggedSummaryWidgetProvider::class.java))
        if (liveIds.isEmpty() && healthIds.isEmpty() && dozeIds.isEmpty() && graphIds.isEmpty() && unpluggedIds.isEmpty()) return

        if (liveIds.isNotEmpty() || healthIds.isNotEmpty() || dozeIds.isNotEmpty()) {
            val snap = BatteryWidgetDataLoader.load(context)
            if (liveIds.isNotEmpty()) BatteryLiveWidgetProvider.render(context, mgr, liveIds, snap)
            if (healthIds.isNotEmpty()) BatteryHealthWidgetProvider.render(context, mgr, healthIds, snap)
            if (dozeIds.isNotEmpty()) DozeOvernightWidgetProvider.render(context, mgr, dozeIds, snap)
        }
        if (graphIds.isNotEmpty()) {
            DrainGraphWidgetProvider.renderAll(context, mgr, graphIds)
        }
        if (unpluggedIds.isNotEmpty()) {
            UnpluggedSummaryWidgetProvider.renderAll(context, mgr, unpluggedIds)
        }
    }

    fun updateUnpluggedIfPlaced(context: Context) {
        val mgr = AppWidgetManager.getInstance(context) ?: return
        val ids = mgr.getAppWidgetIds(ComponentName(context, UnpluggedSummaryWidgetProvider::class.java))
        if (ids.isNotEmpty()) {
            UnpluggedSummaryWidgetProvider.renderAll(context, mgr, ids)
        }
    }

    fun updateSingle(context: Context, appWidgetId: Int) {
        val mgr = AppWidgetManager.getInstance(context) ?: return
        val cls = mgr.getAppWidgetInfo(appWidgetId)?.provider?.className.orEmpty()
        val ids = intArrayOf(appWidgetId)
        when {
            cls.contains("UnpluggedSummary") -> UnpluggedSummaryWidgetProvider.renderAll(context, mgr, ids)
            cls.contains("DrainGraph") -> DrainGraphWidgetProvider.renderAll(context, mgr, ids)
            cls.contains("DozeOvernight") -> DozeOvernightWidgetProvider.render(context, mgr, ids, BatteryWidgetDataLoader.load(context))
            cls.contains("BatteryHealth") -> BatteryHealthWidgetProvider.render(context, mgr, ids, BatteryWidgetDataLoader.load(context))
            else -> BatteryLiveWidgetProvider.render(context, mgr, ids, BatteryWidgetDataLoader.load(context))
        }
    }
}
