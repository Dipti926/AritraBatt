package pl.foxsoftware.batterywatch.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import pl.foxsoftware.batterywatch.MainActivity
import pl.foxsoftware.batterywatch.R
import pl.foxsoftware.batterywatch.data.DeviceReader
import pl.foxsoftware.batterywatch.data.HistoryDb

/**
 * 4×2 Material 3 Expressive Dynamic Color summary widget.
 *
 * Automatically adopts the phone's wallpaper palette via Android 12+ Material You dynamic color
 * tokens (`system_accent1_*`, `system_accent2_*`, `system_neutral*`) — while also supporting
 * opacity and custom color overrides in [WidgetConfigActivity].
 *
 * Displays:
 * - Battery lost since unplugged (`−22%` / `100% → 78%`)
 * - Estimated hours of backup left (`~14h 20m left`)
 * - Screen-On Time (SoT) & Screen-Off Time since unplugged
 * - Top 3 battery-burning apps (cached from `batterystats` with zero-shell `UsageStats` fallback)
 *
 * Zero background polling, zero wakelocks, zero shell invocations.
 */
class DynamicSummaryWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        renderAll(context, manager, appWidgetIds)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { WidgetStyleStore.delete(context, it) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == WidgetUpdater.ACTION_REFRESH) {
            val mgr = AppWidgetManager.getInstance(context) ?: return
            val ids = mgr.getAppWidgetIds(ComponentName(context, DynamicSummaryWidgetProvider::class.java))
            if (ids.isNotEmpty()) renderAll(context, mgr, ids)
        }
    }

    companion object {
        fun renderAll(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
            val appContext = context.applicationContext
            val now = System.currentTimeMillis()
            val live = runCatching { DeviceReader(appContext).live() }.getOrNull()
            val samples = runCatching { HistoryDb(appContext).since(now - 48 * 3_600_000L) }.getOrDefault(emptyList())
            val stats = DrainStatsCalculator.compute(
                samples = samples,
                liveLevelPct = live?.levelPct ?: 0,
                nowTs = now,
                currentlyCharging = live?.charging ?: false,
            )
            val topApps = WidgetSummaryCache.loadTopApps(appContext, stats.unplugTs, now)
            render(context, manager, appWidgetIds, stats, topApps)
        }

        fun render(
            context: Context,
            manager: AppWidgetManager,
            appWidgetIds: IntArray,
            stats: UnpluggedDrainStats,
            topApps: List<CachedTopApp>,
        ) {
            val openUsage = PendingIntent.getActivity(
                context,
                341,
                Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, 2),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val refresh = PendingIntent.getBroadcast(
                context,
                342,
                Intent(context, DynamicSummaryWidgetProvider::class.java).setAction(WidgetUpdater.ACTION_REFRESH),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

            val dyn = WidgetStyleStore.resolveDynamicPalette(context)

            for (id in appWidgetIds) {
                val style = WidgetStyleStore.load(context, id, defaultDynamic = true)
                val useDyn = style.useDynamicColors

                val cardBase = if (useDyn) dyn.cardBg else null
                val isDark = if (useDyn) dyn.isDark else style.darkCardBase
                val fg = if (useDyn) dyn.onSurface else style.textColor
                val fgMuted = if (useDyn) dyn.onSurfaceMuted else style.mutedTextColor
                val accent = if (useDyn) dyn.primaryAccent else style.accentColor
                val heroPillBg = if (useDyn) dyn.primaryContainer else style.accentPillBg
                val heroPillFg = if (useDyn) dyn.onPrimaryContainer else style.accentColor
                val tileBgColor = if (useDyn) dyn.surfaceContainer else if (isDark) 0xFF1A1A22.toInt() else 0xFFE6E6EE.toInt()
                val secPillBg = if (useDyn) dyn.secondaryContainer else tileBgColor
                val secPillFg = if (useDyn) dyn.onSecondaryContainer else fg

                val bgBmp = WidgetBitmapRenderer.renderCardBackground(
                    style = style,
                    widthPx = 700,
                    heightPx = 330,
                    cornerPx = 54f,
                    overrideBaseColor = cardBase,
                    isDarkOverride = isDark,
                )
                val etaPillBmp = WidgetBitmapRenderer.renderTonalSurface(
                    color = heroPillBg,
                    opacityPct = style.bgOpacityPct.coerceAtLeast(35),
                    widthPx = 280,
                    heightPx = 74,
                    cornerPx = 37f,
                )
                val statTileBmp = WidgetBitmapRenderer.renderTonalSurface(
                    color = secPillBg,
                    opacityPct = style.bgOpacityPct.coerceAtLeast(25),
                    widthPx = 300,
                    heightPx = 88,
                    cornerPx = 28f,
                )
                val appsBoxBmp = WidgetBitmapRenderer.renderTonalSurface(
                    color = tileBgColor,
                    opacityPct = style.bgOpacityPct.coerceAtLeast(20),
                    widthPx = 360,
                    heightPx = 210,
                    cornerPx = 34f,
                )

                val lostHeadline = if (stats.dropPct > 0) "−${stats.dropPct}%" else "0%"
                val rangeText = "${stats.startLevelPct}% → ${stats.currentLevelPct}%"
                val appSourceNote = when {
                    topApps.isEmpty() -> "TOP APPS"
                    topApps.first().exactBatteryStats -> "TOP 3 DRAINERS"
                    else -> "TOP 3 ACTIVE"
                }

                val rv = RemoteViews(context.packageName, R.layout.widget_dynamic_summary).apply {
                    setImageViewBitmap(R.id.widget_bg_image, bgBmp)
                    setImageViewBitmap(R.id.widget_dyn_eta_bg, etaPillBmp)
                    setImageViewBitmap(R.id.widget_dyn_sot_bg, statTileBmp)
                    setImageViewBitmap(R.id.widget_dyn_off_bg, statTileBmp)
                    setImageViewBitmap(R.id.widget_dyn_apps_bg, appsBoxBmp)

                    // Left column: Battery lost + ETA pill + SoT/Off chips
                    setTextColor(R.id.widget_dyn_kicker, accent)
                    setTextViewText(R.id.widget_dyn_lost, lostHeadline)
                    setTextColor(R.id.widget_dyn_lost, fg)
                    setTextViewText(R.id.widget_dyn_range, rangeText)
                    setTextColor(R.id.widget_dyn_range, fgMuted)

                    setTextViewText(R.id.widget_dyn_eta, stats.etaHeadline)
                    setTextColor(R.id.widget_dyn_eta, heroPillFg)

                    setTextColor(R.id.widget_dyn_sot_label, secPillFg)
                    setTextViewText(R.id.widget_dyn_sot_val, stats.sotSoFarText)
                    setTextColor(R.id.widget_dyn_sot_val, secPillFg)

                    setTextColor(R.id.widget_dyn_off_label, secPillFg)
                    setTextViewText(R.id.widget_dyn_off_val, stats.screenOffText)
                    setTextColor(R.id.widget_dyn_off_val, secPillFg)

                    // Right column: Top 3 battery-burning apps
                    setTextViewText(R.id.widget_dyn_apps_title, appSourceNote)
                    setTextColor(R.id.widget_dyn_apps_title, accent)

                    val nameIds = listOf(R.id.widget_dyn_app1_name, R.id.widget_dyn_app2_name, R.id.widget_dyn_app3_name)
                    val valIds = listOf(R.id.widget_dyn_app1_val, R.id.widget_dyn_app2_val, R.id.widget_dyn_app3_val)
                    val rowIds = listOf(R.id.widget_dyn_app1_row, R.id.widget_dyn_app2_row, R.id.widget_dyn_app3_row)

                    if (topApps.isEmpty()) {
                        setViewVisibility(R.id.widget_dyn_empty, View.VISIBLE)
                        setTextColor(R.id.widget_dyn_empty, fgMuted)
                        rowIds.forEach { setViewVisibility(it, View.GONE) }
                    } else {
                        setViewVisibility(R.id.widget_dyn_empty, View.GONE)
                        for (i in 0 until 3) {
                            val app = topApps.getOrNull(i)
                            if (app != null) {
                                setViewVisibility(rowIds[i], View.VISIBLE)
                                setTextViewText(nameIds[i], "${i + 1}. ${app.label}")
                                setTextColor(nameIds[i], fg)
                                setTextViewText(valIds[i], app.metricText)
                                setTextColor(valIds[i], if (i == 0) accent else fgMuted)
                            } else {
                                setViewVisibility(rowIds[i], View.GONE)
                            }
                        }
                    }

                    setOnClickPendingIntent(R.id.widget_root, openUsage)
                    setOnClickPendingIntent(R.id.widget_refresh, refresh)
                }
                manager.updateAppWidget(id, rv)
            }
        }
    }
}
