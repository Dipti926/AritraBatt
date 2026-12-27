package pl.foxsoftware.batterywatch.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import pl.foxsoftware.batterywatch.MainActivity
import pl.foxsoftware.batterywatch.R
import pl.foxsoftware.batterywatch.data.DeviceReader
import pl.foxsoftware.batterywatch.data.HistoryDb

/**
 * 4×2 Material 3 Expressive Battery Drain Graph & Endurance widget.
 * Renders the discharge curve since last unplugged, Screen-On Time so far, estimated time left,
 * and estimated remaining SoT — respecting per-widget opacity and color customization.
 */
class DrainGraphWidgetProvider : AppWidgetProvider() {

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
            val ids = mgr.getAppWidgetIds(ComponentName(context, DrainGraphWidgetProvider::class.java))
            if (ids.isNotEmpty()) renderAll(context, mgr, ids)
        }
    }

    companion object {
        fun loadStats(context: Context): UnpluggedDrainStats {
            val appContext = context.applicationContext
            val now = System.currentTimeMillis()
            val live = runCatching { DeviceReader(appContext).live() }.getOrNull()
            val samples = runCatching { HistoryDb(appContext).since(now - 48 * 3_600_000L) }.getOrDefault(emptyList())
            return DrainStatsCalculator.compute(
                samples = samples,
                liveLevelPct = live?.levelPct ?: 0,
                nowTs = now,
                currentlyCharging = live?.charging ?: false,
            )
        }

        fun renderAll(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
            val stats = loadStats(context)
            render(context, manager, appWidgetIds, stats)
        }

        fun render(
            context: Context,
            manager: AppWidgetManager,
            appWidgetIds: IntArray,
            stats: UnpluggedDrainStats,
        ) {
            val openUsage = PendingIntent.getActivity(
                context,
                331,
                Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, 2),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val refresh = PendingIntent.getBroadcast(
                context,
                332,
                Intent(context, DrainGraphWidgetProvider::class.java).setAction(WidgetUpdater.ACTION_REFRESH),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

            for (id in appWidgetIds) {
                val style = WidgetStyleStore.load(context, id)
                val bgBmp = WidgetBitmapRenderer.renderCardBackground(style, widthPx = 680, heightPx = 300, cornerPx = 42f)
                val graphBmp = WidgetBitmapRenderer.renderDrainGraph(stats.points, style, widthPx = 640, heightPx = 156)

                val rv = RemoteViews(context.packageName, R.layout.widget_drain_graph).apply {
                    setImageViewBitmap(R.id.widget_bg_image, bgBmp)
                    setImageViewBitmap(R.id.widget_graph_img, graphBmp)

                    setTextColor(R.id.widget_graph_title, style.accentColor)
                    setTextColor(R.id.widget_graph_eta, style.textColor)
                    setTextColor(R.id.widget_graph_pct, style.accentColor)
                    setTextColor(R.id.widget_graph_rate, style.mutedTextColor)
                    setTextColor(R.id.widget_graph_sot_label, style.subtleTextColor)
                    setTextColor(R.id.widget_graph_sot, style.textColor)
                    setTextColor(R.id.widget_graph_sot_left_label, style.subtleTextColor)
                    setTextColor(R.id.widget_graph_sot_left, style.textColor)
                    setTextColor(R.id.widget_graph_unplug_label, style.subtleTextColor)
                    setTextColor(R.id.widget_graph_unplug, style.textColor)

                    setTextViewText(R.id.widget_graph_eta, stats.etaHeadline)
                    setTextViewText(R.id.widget_graph_pct, "${stats.currentLevelPct}%")
                    setTextViewText(R.id.widget_graph_rate, stats.drainRateText)
                    setTextViewText(R.id.widget_graph_sot, stats.sotSoFarText)
                    setTextViewText(R.id.widget_graph_sot_left, stats.sotLeftText)
                    setTextViewText(
                        R.id.widget_graph_unplug,
                        pl.foxsoftware.batterywatch.domain.OvernightReportBuilder.formatDuration(stats.unpluggedMs),
                    )

                    setOnClickPendingIntent(R.id.widget_root, openUsage)
                    setOnClickPendingIntent(R.id.widget_refresh, refresh)
                }
                manager.updateAppWidget(id, rv)
            }
        }
    }
}
