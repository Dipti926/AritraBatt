package pl.foxsoftware.batterywatch.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import pl.foxsoftware.batterywatch.MainActivity
import pl.foxsoftware.batterywatch.R

/**
 * 2×2 Material 3 Expressive Battery Health & Dual-Cell Topology widget.
 * Supports per-widget opacity, text color, and accent color via [WidgetConfigActivity].
 */
class BatteryHealthWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        render(context, manager, appWidgetIds, BatteryWidgetDataLoader.load(context))
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { WidgetStyleStore.delete(context, it) }
    }

    companion object {
        private val COLOR_GREEN = Color.parseColor("#30D158")
        private val COLOR_AMBER = Color.parseColor("#FF9F0A")
        private val COLOR_RED = Color.parseColor("#FF453A")

        fun render(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray, snap: WidgetSnapshot) {
            val openHealth = PendingIntent.getActivity(
                context,
                311,
                Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, 0),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

            val levelColor = when {
                snap.levelPct <= 15 -> COLOR_RED
                snap.charging -> COLOR_GREEN
                snap.levelPct <= 30 -> COLOR_AMBER
                else -> COLOR_GREEN
            }

            for (id in appWidgetIds) {
                val style = WidgetStyleStore.load(context, id)
                val bgBmp = WidgetBitmapRenderer.renderCardBackground(style, widthPx = 360, heightPx = 340, cornerPx = 46f)

                val rv = RemoteViews(context.packageName, R.layout.widget_battery_health).apply {
                    setImageViewBitmap(R.id.widget_bg_image, bgBmp)

                    setTextColor(R.id.widget_health_title, style.accentColor)
                    setTextViewText(R.id.widget_health_topo, WidgetFormatter.topologyBadge(snap.topology))
                    setTextViewText(R.id.widget_health_pct, WidgetFormatter.healthHeadline(snap.healthPct))
                    setTextColor(R.id.widget_health_pct, style.textColor)
                    setTextViewText(
                        R.id.widget_health_sub,
                        WidgetFormatter.healthSubLabel(snap.healthMah, snap.designCapacityMah, snap.healthReadingCount),
                    )
                    setTextColor(R.id.widget_health_sub, style.mutedTextColor)

                    setTextColor(R.id.widget_health_level_label, style.subtleTextColor)
                    setTextViewText(R.id.widget_health_level, "${snap.levelPct}%")
                    setTextColor(R.id.widget_health_level, levelColor)

                    setTextColor(R.id.widget_health_temp_label, style.subtleTextColor)
                    setTextViewText(R.id.widget_health_temp, WidgetFormatter.tempText(snap.temperatureC, decimals = false))
                    setTextColor(R.id.widget_health_temp, style.textColor)

                    setOnClickPendingIntent(R.id.widget_root, openHealth)
                }
                manager.updateAppWidget(id, rv)
            }
        }
    }
}
