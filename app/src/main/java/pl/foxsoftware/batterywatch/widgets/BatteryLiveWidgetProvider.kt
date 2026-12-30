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
 * Automatically adapts to the phone's wallpaper palette and supports overrides in [WidgetConfigActivity].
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

            val dyn = WidgetStyleStore.resolveDynamicPalette(context)

            for (id in appWidgetIds) {
                val style = WidgetStyleStore.load(context, id)
                val colors = WidgetStyleStore.resolveEffectiveColors(style, dyn)

                val bgBmp = WidgetBitmapRenderer.renderCardBackground(
                    style = style,
                    widthPx = 440,
                    heightPx = 116,
                    cornerPx = 30f,
                    overrideBaseColor = colors.cardBase,
                    isDarkOverride = colors.isDark,
                    overrideBorderColor = colors.cardBorder,
                )
                val tileBmp = WidgetBitmapRenderer.renderTonalSurface(
                    color = colors.tileBg,
                    opacityPct = style.bgOpacityPct.coerceAtLeast(22),
                    widthPx = 180,
                    heightPx = 72,
                    cornerPx = 20f,
                )
                val statusBgColor = if (snap.charging) {
                    if (colors.isDark) Color.parseColor("#133320") else Color.parseColor("#D4F5E0")
                } else {
                    colors.heroPillBg
                }
                val statusFgColor = if (snap.charging) colors.goodColor else colors.heroPillFg
                val powerAccent = if (snap.charging) colors.goodColor else colors.accent
                val statusBmp = WidgetBitmapRenderer.renderTonalSurface(
                    color = statusBgColor,
                    opacityPct = style.bgOpacityPct.coerceAtLeast(35),
                    widthPx = 140,
                    heightPx = 44,
                    cornerPx = 22f,
                )
                val refreshBmp = WidgetBitmapRenderer.renderRefreshIcon(colors.accent, sizePx = 48)

                val rv = RemoteViews(context.packageName, R.layout.widget_battery_live).apply {
                    setImageViewBitmap(R.id.widget_bg_image, bgBmp)
                    setImageViewBitmap(R.id.widget_live_status_bg, statusBmp)
                    setImageViewBitmap(R.id.widget_live_power_bg, tileBmp)
                    setImageViewBitmap(R.id.widget_live_pack_bg, tileBmp)
                    setImageViewBitmap(R.id.widget_refresh, refreshBmp)

                    setTextViewText(R.id.widget_live_pct, "${snap.levelPct}%")
                    setTextColor(R.id.widget_live_pct, colors.fg)

                    setTextViewText(R.id.widget_live_status, WidgetFormatter.statusLabel(snap.charging, snap.levelPct, snap.plugged))
                    setTextColor(R.id.widget_live_status, statusFgColor)

                    setTextColor(R.id.widget_live_power_label, colors.fgSubtle)
                    setTextViewText(R.id.widget_live_power, WidgetFormatter.powerText(snap.packPowerW, snap.charging))
                    setTextColor(R.id.widget_live_power, powerAccent)
                    setTextViewText(R.id.widget_live_current, WidgetFormatter.currentText(snap.dischargeMa))
                    setTextColor(R.id.widget_live_current, colors.fgMuted)

                    setTextColor(R.id.widget_live_pack_label, colors.fgSubtle)
                    setTextViewText(R.id.widget_live_voltage, WidgetFormatter.voltageText(snap.packVoltageMv))
                    setTextColor(R.id.widget_live_voltage, colors.tertiaryAccent)
                    setTextViewText(R.id.widget_live_temp, WidgetFormatter.tempText(snap.temperatureC))
                    setTextColor(R.id.widget_live_temp, colors.fgMuted)

                    setOnClickPendingIntent(R.id.widget_root, openApp)
                    setOnClickPendingIntent(R.id.widget_refresh, refresh)
                }
                manager.updateAppWidget(id, rv)
            }
        }
    }
}
