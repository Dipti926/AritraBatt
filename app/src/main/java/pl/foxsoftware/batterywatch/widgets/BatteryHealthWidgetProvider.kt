package pl.foxsoftware.batterywatch.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import pl.foxsoftware.batterywatch.MainActivity
import pl.foxsoftware.batterywatch.R

/**
 * 2×2 Material 3 Expressive Battery Health & Dual-Cell Topology widget.
 * Automatically adapts to the phone's wallpaper palette and supports overrides in [WidgetConfigActivity].
 */
class BatteryHealthWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        render(context, manager, appWidgetIds, BatteryWidgetDataLoader.load(context))
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { WidgetStyleStore.delete(context, it) }
    }

    companion object {
        fun render(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray, snap: WidgetSnapshot) {
            val openHealth = PendingIntent.getActivity(
                context,
                311,
                Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, 0),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

            val dyn = WidgetStyleStore.resolveDynamicPalette(context)

            for (id in appWidgetIds) {
                val style = WidgetStyleStore.load(context, id)
                val colors = WidgetStyleStore.resolveEffectiveColors(style, dyn)
                val levelColor = when {
                    snap.levelPct <= 15 -> colors.dangerColor
                    snap.charging -> colors.goodColor
                    snap.levelPct <= 30 -> colors.warningColor
                    else -> colors.goodColor
                }

                val bgBmp = WidgetBitmapRenderer.renderCardBackground(
                    style = style,
                    widthPx = 260,
                    heightPx = 240,
                    cornerPx = 36f,
                    overrideBaseColor = colors.cardBase,
                    isDarkOverride = colors.isDark,
                    overrideBorderColor = colors.cardBorder,
                )
                val topoPillBmp = WidgetBitmapRenderer.renderTonalSurface(
                    color = colors.secPillBg,
                    opacityPct = style.bgOpacityPct.coerceAtLeast(35),
                    widthPx = 100,
                    heightPx = 40,
                    cornerPx = 20f,
                )
                val tileBmp = WidgetBitmapRenderer.renderTonalSurface(
                    color = colors.tileBg,
                    opacityPct = style.bgOpacityPct.coerceAtLeast(22),
                    widthPx = 120,
                    heightPx = 64,
                    cornerPx = 18f,
                )

                val rv = RemoteViews(context.packageName, R.layout.widget_battery_health).apply {
                    setImageViewBitmap(R.id.widget_bg_image, bgBmp)
                    setImageViewBitmap(R.id.widget_health_topo_bg, topoPillBmp)
                    setImageViewBitmap(R.id.widget_health_level_bg, tileBmp)
                    setImageViewBitmap(R.id.widget_health_temp_bg, tileBmp)

                    setTextColor(R.id.widget_health_title, colors.accent)
                    setTextViewText(R.id.widget_health_topo, WidgetFormatter.topologyBadge(snap.topology))
                    setTextColor(R.id.widget_health_topo, colors.tertiaryAccent)
                    setTextViewText(R.id.widget_health_pct, WidgetFormatter.healthHeadline(snap.healthPct))
                    setTextColor(R.id.widget_health_pct, colors.fg)
                    setTextViewText(
                        R.id.widget_health_sub,
                        WidgetFormatter.healthSubLabel(snap.healthMah, snap.designCapacityMah, snap.healthReadingCount),
                    )
                    setTextColor(R.id.widget_health_sub, colors.fgMuted)

                    setTextColor(R.id.widget_health_level_label, colors.fgSubtle)
                    setTextViewText(R.id.widget_health_level, "${snap.levelPct}%")
                    setTextColor(R.id.widget_health_level, levelColor)

                    setTextColor(R.id.widget_health_temp_label, colors.fgSubtle)
                    setTextViewText(R.id.widget_health_temp, WidgetFormatter.tempText(snap.temperatureC, decimals = false))
                    setTextColor(R.id.widget_health_temp, colors.fg)

                    setOnClickPendingIntent(R.id.widget_root, openHealth)
                }
                manager.updateAppWidget(id, rv)
            }
        }
    }
}
