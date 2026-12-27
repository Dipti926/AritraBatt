package pl.foxsoftware.batterywatch.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import pl.foxsoftware.batterywatch.MainActivity
import pl.foxsoftware.batterywatch.R

/**
 * 4×1 Material 3 Expressive live battery widget (zero polling, zero wakelocks).
 * Supports per-widget opacity, text color, and accent color via [WidgetConfigActivity].
 */
class BatteryLiveWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        render(context, manager, appWidgetIds, BatteryWidgetDataLoader.load(context))
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { WidgetStyleStore.delete(context, it) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == WidgetUpdater.ACTION_REFRESH) {
            val mgr = AppWidgetManager.getInstance(context) ?: return
            val ids = mgr.getAppWidgetIds(ComponentName(context, BatteryLiveWidgetProvider::class.java))
            if (ids.isNotEmpty()) render(context, mgr, ids, BatteryWidgetDataLoader.load(context))
        }
    }

    companion object {
        private val COLOR_GREEN = Color.parseColor("#30D158")

        fun render(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray, snap: WidgetSnapshot) {
            val openApp = PendingIntent.getActivity(
                context,
                301,
                Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, 0),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val refresh = PendingIntent.getBroadcast(
                context,
                302,
                Intent(context, BatteryLiveWidgetProvider::class.java).setAction(WidgetUpdater.ACTION_REFRESH),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

            for (id in appWidgetIds) {
                val style = WidgetStyleStore.load(context, id)
                val bgBmp = WidgetBitmapRenderer.renderCardBackground(style, widthPx = 680, heightPx = 170, cornerPx = 40f)
                val accent = if (snap.charging) COLOR_GREEN else style.accentColor
                val pillBg = if (snap.charging) R.drawable.widget_pill_green else R.drawable.widget_pill_amber

                val rv = RemoteViews(context.packageName, R.layout.widget_battery_live).apply {
                    setImageViewBitmap(R.id.widget_bg_image, bgBmp)

                    setTextViewText(R.id.widget_live_pct, "${snap.levelPct}%")
                    setTextColor(R.id.widget_live_pct, style.textColor)

                    setTextViewText(R.id.widget_live_status, WidgetFormatter.statusLabel(snap.charging, snap.levelPct, snap.plugged))
                    setInt(R.id.widget_live_status, "setBackgroundResource", pillBg)
                    setTextColor(R.id.widget_live_status, accent)

                    setTextColor(R.id.widget_live_power_label, style.subtleTextColor)
                    setTextViewText(R.id.widget_live_power, WidgetFormatter.powerText(snap.packPowerW, snap.charging))
                    setTextColor(R.id.widget_live_power, accent)
                    setTextViewText(R.id.widget_live_current, WidgetFormatter.currentText(snap.dischargeMa))
                    setTextColor(R.id.widget_live_current, style.mutedTextColor)

                    setTextColor(R.id.widget_live_pack_label, style.subtleTextColor)
                    setTextViewText(R.id.widget_live_voltage, WidgetFormatter.voltageText(snap.packVoltageMv))
                    setTextViewText(R.id.widget_live_temp, WidgetFormatter.tempText(snap.temperatureC))
                    setTextColor(R.id.widget_live_temp, style.mutedTextColor)

                    setOnClickPendingIntent(R.id.widget_root, openApp)
                    setOnClickPendingIntent(R.id.widget_refresh, refresh)
                }
                manager.updateAppWidget(id, rv)
            }
        }
    }
}
