package pl.foxsoftware.batterywatch.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import pl.foxsoftware.batterywatch.MainActivity
import pl.foxsoftware.batterywatch.R

/**
 * 4×3 Material 3 Expressive wallpaper-dynamic Unplugged Summary widget.
 *
 * Displays:
 * - Battery lost since last unplugged (+ circular remaining gauge ring)
 * - Estimated hours of backup left
 * - Screen-On Time (SoT) & Screen-Off Time in tonal expressive tiles
 * - Top 3 battery-burning apps with ranked horizontal expressive bars
 *
 * Battery safety:
 * - Zero background polling, zero wakelocks, zero shell calls in background.
 * - Updates piggyback on OS 30-min widget window, existing 15-min `HistoryWorker`,
 *   in-app `analyze()`, and explicit user taps on the Refresh button.
 * - Defaults to Android 12+ wallpaper-derived Material You dynamic colors (`useDynamicColor = true`).
 */
class UnpluggedSummaryWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        renderAll(context, manager, appWidgetIds)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        renderAll(context, manager, intArrayOf(appWidgetId))
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { WidgetStyleStore.delete(context, it) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == WidgetUpdater.ACTION_REFRESH) {
            val mgr = AppWidgetManager.getInstance(context) ?: return
            val ids = mgr.getAppWidgetIds(ComponentName(context, UnpluggedSummaryWidgetProvider::class.java))
            if (ids.isEmpty()) return

            // Manual user tap: perform a one-shot background batterystats refresh so Top 3 Apps
            // show exact mAh without adding any periodic background shell drain.
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    UnpluggedSummaryDataLoader.manualRefreshWithBatteryStats(context)
                    val fresh = UnpluggedSummaryDataLoader.load(context)
                    render(context, mgr, ids, fresh)
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

    companion object {
        private const val REQ_OPEN_USAGE = 341
        private const val REQ_REFRESH = 342

        fun renderAll(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
            if (appWidgetIds.isEmpty()) return
            val stats = UnpluggedSummaryDataLoader.load(context)
            render(context, manager, appWidgetIds, stats)
        }

        fun render(
            context: Context,
            manager: AppWidgetManager,
            appWidgetIds: IntArray,
            stats: UnpluggedSummaryStats,
        ) {
            val openUsage = PendingIntent.getActivity(
                context,
                REQ_OPEN_USAGE,
                Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, 2),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val refresh = PendingIntent.getBroadcast(
                context,
                REQ_REFRESH,
                Intent(context, UnpluggedSummaryWidgetProvider::class.java).setAction(WidgetUpdater.ACTION_REFRESH),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

            for (id in appWidgetIds) {
                // Wallpaper-dynamic Material Expressive colors are ON by default for this widget.
                val style = WidgetStyleStore.load(context, id, defaultDynamic = true)
                val colors = style.resolveDynamic(context)

                val cardBg = WidgetBitmapRenderer.renderTonalRoundedRect(
                    fillColor = colors.surface,
                    strokeColor = colors.outline,
                    opacityPct = colors.bgOpacityPct,
                    widthPx = 760,
                    heightPx = 500,
                    cornerPx = 56f,
                    strokeWidthPx = 2.5f,
                    maxBorderAlpha = if (colors.isDark) 72 else 88,
                )

                // Soft translucent inner tiles so wallpaper glass opacity remains expressive.
                val tileOpacity = if (colors.bgOpacityPct <= 15) {
                    (colors.bgOpacityPct * 2).coerceAtLeast(18)
                } else {
                    (colors.bgOpacityPct * 88 / 100).coerceIn(28, 96)
                }

                val backupPillBg = WidgetBitmapRenderer.renderTonalRoundedRect(
                    fillColor = colors.primaryContainer,
                    strokeColor = colors.primary,
                    opacityPct = if (colors.bgOpacityPct <= 10) 78 else 96,
                    widthPx = 320,
                    heightPx = 74,
                    cornerPx = 37f,
                    strokeWidthPx = 1.6f,
                    maxBorderAlpha = 60,
                )

                val sotTileBg = WidgetBitmapRenderer.renderTonalRoundedRect(
                    fillColor = colors.secondaryContainer,
                    strokeColor = null,
                    opacityPct = tileOpacity,
                    widthPx = 340,
                    heightPx = 112,
                    cornerPx = 34f,
                )

                val offTileBg = WidgetBitmapRenderer.renderTonalRoundedRect(
                    fillColor = colors.tertiaryContainer,
                    strokeColor = null,
                    opacityPct = tileOpacity,
                    widthPx = 340,
                    heightPx = 112,
                    cornerPx = 34f,
                )

                val appsCardBg = WidgetBitmapRenderer.renderTonalRoundedRect(
                    fillColor = colors.surfaceContainer,
                    strokeColor = null,
                    opacityPct = tileOpacity,
                    widthPx = 700,
                    heightPx = 210,
                    cornerPx = 36f,
                )

                val sourcePillBg = WidgetBitmapRenderer.renderTonalRoundedRect(
                    fillColor = colors.primaryContainer,
                    strokeColor = null,
                    opacityPct = if (colors.isDark) 72 else 88,
                    widthPx = 136,
                    heightPx = 40,
                    cornerPx = 20f,
                )

                val ringBmp = WidgetBitmapRenderer.renderLossRing(
                    remainingPct = stats.currentLevelPct,
                    activeColor = colors.primary,
                    trackColor = colors.trackColor,
                    sizePx = 104,
                )

                val refreshBmp = WidgetBitmapRenderer.renderRefreshIcon(
                    tintColor = colors.primary,
                    sizePx = 56,
                )

                val rv = RemoteViews(context.packageName, R.layout.widget_unplugged_summary).apply {
                    setImageViewBitmap(R.id.widget_bg_image, cardBg)
                    setImageViewBitmap(R.id.widget_unplug_ring, ringBmp)
                    setImageViewBitmap(R.id.widget_unplug_eta_bg, backupPillBg)
                    setImageViewBitmap(R.id.widget_unplug_sot_bg, sotTileBg)
                    setImageViewBitmap(R.id.widget_unplug_off_bg, offTileBg)
                    setImageViewBitmap(R.id.widget_unplug_apps_bg, appsCardBg)
                    setImageViewBitmap(R.id.widget_unplug_source_bg, sourcePillBg)
                    setImageViewBitmap(R.id.widget_refresh, refreshBmp)

                    // Header & Hero battery loss
                    setTextColor(R.id.widget_unplug_eyebrow, colors.primary)
                    setTextViewText(R.id.widget_unplug_ring_pct, "${stats.currentLevelPct}%")
                    setTextColor(R.id.widget_unplug_ring_pct, colors.onSurface)

                    setTextViewText(R.id.widget_unplug_loss, stats.lossHeadline)
                    setTextColor(R.id.widget_unplug_loss, colors.onSurface)
                    setTextViewText(R.id.widget_unplug_range, stats.cycleRangeText)
                    setTextColor(R.id.widget_unplug_range, colors.onSurfaceVariant)

                    // Estimated backup left pill
                    setTextViewText(R.id.widget_unplug_eta, stats.backupPillText)
                    setTextColor(R.id.widget_unplug_eta, colors.onPrimaryContainer)
                    setTextViewText(R.id.widget_unplug_eta_sub, stats.backupCaptionText)
                    setTextColor(R.id.widget_unplug_eta_sub, colors.subtleText)

                    // Screen-On & Screen-Off tonal expressive tiles
                    setTextColor(R.id.widget_unplug_sot_label, colors.secondary)
                    setTextViewText(R.id.widget_unplug_sot_value, stats.sotText)
                    setTextColor(R.id.widget_unplug_sot_value, colors.onSecondaryContainer)

                    setTextColor(R.id.widget_unplug_off_label, colors.tertiary)
                    setTextViewText(R.id.widget_unplug_off_value, stats.screenOffText)
                    setTextColor(R.id.widget_unplug_off_value, colors.onTertiaryContainer)

                    // Top 3 Apps section
                    setTextColor(R.id.widget_unplug_apps_title, colors.onSurfaceVariant)
                    setTextViewText(R.id.widget_unplug_source_badge, stats.appSourceBadge)
                    setTextColor(R.id.widget_unplug_source_badge, colors.onPrimaryContainer)

                    bindAppRows(this, stats.topApps, colors)

                    setOnClickPendingIntent(R.id.widget_root, openUsage)
                    setOnClickPendingIntent(R.id.widget_refresh, refresh)
                }
                manager.updateAppWidget(id, rv)
            }
        }

        private fun bindAppRows(
            rv: RemoteViews,
            apps: List<WidgetTopApp>,
            colors: ResolvedWidgetColors,
        ) {
            val rowIds = listOf(
                AppRowIds(
                    container = R.id.widget_app_row_1,
                    rank = R.id.widget_app_rank_1,
                    name = R.id.widget_app_name_1,
                    metric = R.id.widget_app_metric_1,
                    bar = R.id.widget_app_bar_1,
                    barColor = colors.primary,
                ),
                AppRowIds(
                    container = R.id.widget_app_row_2,
                    rank = R.id.widget_app_rank_2,
                    name = R.id.widget_app_name_2,
                    metric = R.id.widget_app_metric_2,
                    bar = R.id.widget_app_bar_2,
                    barColor = colors.secondary,
                ),
                AppRowIds(
                    container = R.id.widget_app_row_3,
                    rank = R.id.widget_app_rank_3,
                    name = R.id.widget_app_name_3,
                    metric = R.id.widget_app_metric_3,
                    bar = R.id.widget_app_bar_3,
                    barColor = colors.tertiary,
                ),
            )

            if (apps.isEmpty()) {
                rv.setViewVisibility(R.id.widget_app_empty, View.VISIBLE)
                rv.setTextColor(R.id.widget_app_empty, colors.subtleText)
                rowIds.forEach { rv.setViewVisibility(it.container, View.GONE) }
                return
            }

            rv.setViewVisibility(R.id.widget_app_empty, View.GONE)
            rowIds.forEachIndexed { idx, ids ->
                val app = apps.getOrNull(idx)
                if (app == null) {
                    rv.setViewVisibility(ids.container, View.GONE)
                } else {
                    rv.setViewVisibility(ids.container, View.VISIBLE)
                    rv.setTextViewText(ids.rank, "${app.rank}")
                    rv.setTextColor(ids.rank, ids.barColor)
                    rv.setTextViewText(ids.name, app.label)
                    rv.setTextColor(ids.name, colors.onSurface)
                    rv.setTextViewText(ids.metric, app.metricText)
                    rv.setTextColor(ids.metric, colors.onSurfaceVariant)

                    val barBmp = WidgetBitmapRenderer.renderProgressBar(
                        fraction = app.barFraction,
                        fillColor = Color.argb(235, Color.red(ids.barColor), Color.green(ids.barColor), Color.blue(ids.barColor)),
                        trackColor = colors.trackColor,
                        widthPx = 560,
                        heightPx = 12,
                    )
                    rv.setImageViewBitmap(ids.bar, barBmp)
                }
            }
        }

        private data class AppRowIds(
            val container: Int,
            val rank: Int,
            val name: Int,
            val metric: Int,
            val bar: Int,
            val barColor: Int,
        )
    }
}
