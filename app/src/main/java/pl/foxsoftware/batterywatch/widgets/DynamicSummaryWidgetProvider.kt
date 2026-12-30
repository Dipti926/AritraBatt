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
                val colors = WidgetStyleStore.resolveEffectiveColors(style, dyn)

                val bgBmp = WidgetBitmapRenderer.renderCardBackground(
                    style = style,
                    widthPx = 440,
                    heightPx = 210,
                    cornerPx = 36f,
                    overrideBaseColor = colors.cardBase,
                    isDarkOverride = colors.isDark,
                    overrideBorderColor = colors.cardBorder,
                )
                val etaPillBmp = WidgetBitmapRenderer.renderTonalSurface(
                    color = colors.heroPillBg,
                    opacityPct = style.bgOpacityPct.coerceAtLeast(35),
                    widthPx = 180,
                    heightPx = 48,
                    cornerPx = 24f,
                )
                val statTileBmp = WidgetBitmapRenderer.renderTonalSurface(
                    color = colors.secPillBg,
                    opacityPct = style.bgOpacityPct.coerceAtLeast(25),
                    widthPx = 150,
                    heightPx = 64,
                    cornerPx = 18f,
                )
                val appsBoxBmp = WidgetBitmapRenderer.renderTonalSurface(
                    color = colors.tileBg,
                    opacityPct = style.bgOpacityPct.coerceAtLeast(20),
                    widthPx = 220,
                    heightPx = 140,
                    cornerPx = 24f,
                )
                val refreshBmp = WidgetBitmapRenderer.renderRefreshIcon(colors.accent, sizePx = 48)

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
                    setImageViewBitmap(R.id.widget_refresh, refreshBmp)

                    // Left column: Battery lost + ETA pill + SoT/Off chips
                    setTextColor(R.id.widget_dyn_kicker, colors.accent)
                    setTextViewText(R.id.widget_dyn_lost, lostHeadline)
                    setTextColor(R.id.widget_dyn_lost, colors.fg)
                    setTextViewText(R.id.widget_dyn_range, rangeText)
                    setTextColor(R.id.widget_dyn_range, colors.fgMuted)

                    setTextViewText(R.id.widget_dyn_eta, stats.etaHeadline)
                    setTextColor(R.id.widget_dyn_eta, colors.heroPillFg)

                    setTextColor(R.id.widget_dyn_sot_label, colors.secPillFg)
                    setTextViewText(R.id.widget_dyn_sot_val, stats.sotSoFarText)
                    setTextColor(R.id.widget_dyn_sot_val, colors.secPillFg)

                    setTextColor(R.id.widget_dyn_off_label, colors.secPillFg)
                    setTextViewText(R.id.widget_dyn_off_val, stats.screenOffText)
                    setTextColor(R.id.widget_dyn_off_val, colors.secPillFg)

                    // Right column: Top 3 battery-burning apps
                    setTextViewText(R.id.widget_dyn_apps_title, appSourceNote)
                    setTextColor(R.id.widget_dyn_apps_title, colors.accent)

                    val nameIds = listOf(R.id.widget_dyn_app1_name, R.id.widget_dyn_app2_name, R.id.widget_dyn_app3_name)
                    val valIds = listOf(R.id.widget_dyn_app1_val, R.id.widget_dyn_app2_val, R.id.widget_dyn_app3_val)
                    val rowIds = listOf(R.id.widget_dyn_app1_row, R.id.widget_dyn_app2_row, R.id.widget_dyn_app3_row)

                    if (topApps.isEmpty()) {
                        setViewVisibility(R.id.widget_dyn_empty, View.VISIBLE)
                        setTextColor(R.id.widget_dyn_empty, colors.fgMuted)
                        rowIds.forEach { setViewVisibility(it, View.GONE) }
                    } else {
                        setViewVisibility(R.id.widget_dyn_empty, View.GONE)
                        for (i in 0 until 3) {
                            val app = topApps.getOrNull(i)
                            if (app != null) {
                                setViewVisibility(rowIds[i], View.VISIBLE)
                                setTextViewText(nameIds[i], "${i + 1}. ${app.label}")
                                setTextColor(nameIds[i], colors.fg)
                                setTextViewText(valIds[i], app.metricText)
                                setTextColor(valIds[i], if (i == 0) colors.accent else colors.fgMuted)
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
