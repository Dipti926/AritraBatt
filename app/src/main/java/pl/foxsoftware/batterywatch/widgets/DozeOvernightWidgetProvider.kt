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
 * 4×2 Material 3 Expressive Doze & Overnight Drain widget.
 * Automatically adapts to the phone's wallpaper palette and supports overrides in [WidgetConfigActivity].
 */
class DozeOvernightWidgetProvider : AppWidgetProvider() {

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
            val ids = mgr.getAppWidgetIds(ComponentName(context, DozeOvernightWidgetProvider::class.java))
            if (ids.isNotEmpty()) render(context, mgr, ids, BatteryWidgetDataLoader.load(context))
        }
    }

    companion object {
        fun render(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray, snap: WidgetSnapshot) {
            val openUsage = PendingIntent.getActivity(
                context,
                321,
                Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, 2),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val refresh = PendingIntent.getBroadcast(
                context,
                322,
                Intent(context, DozeOvernightWidgetProvider::class.java).setAction(WidgetUpdater.ACTION_REFRESH),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

            val dyn = WidgetStyleStore.resolveDynamicPalette(context)

            for (id in appWidgetIds) {
                val style = WidgetStyleStore.load(context, id)
                val colors = WidgetStyleStore.resolveEffectiveColors(style, dyn)

                val badgeBgColor = if (snap.enforceDozeEnabled) {
                    if (colors.isDark) Color.parseColor("#133320") else Color.parseColor("#D4F5E0")
                } else {
                    colors.heroPillBg
                }
                val badgeFgColor = if (snap.enforceDozeEnabled) colors.goodColor else colors.heroPillFg
                val lastDozeColor = if (snap.lastDozeMode?.contains("DEEP", ignoreCase = true) == true) {
                    colors.goodColor
                } else {
                    colors.accent
                }

                val bgBmp = WidgetBitmapRenderer.renderCardBackground(
                    style = style,
                    widthPx = 440,
                    heightPx = 210,
                    cornerPx = 36f,
                    overrideBaseColor = colors.cardBase,
                    isDarkOverride = colors.isDark,
                    overrideBorderColor = colors.cardBorder,
                )
                val badgeBmp = WidgetBitmapRenderer.renderTonalSurface(
                    color = badgeBgColor,
                    opacityPct = style.bgOpacityPct.coerceAtLeast(35),
                    widthPx = 160,
                    heightPx = 40,
                    cornerPx = 20f,
                )
                val tileBmp = WidgetBitmapRenderer.renderTonalSurface(
                    color = colors.tileBg,
                    opacityPct = style.bgOpacityPct.coerceAtLeast(22),
                    widthPx = 190,
                    heightPx = 110,
                    cornerPx = 22f,
                )
                val refreshBmp = WidgetBitmapRenderer.renderRefreshIcon(colors.accent, sizePx = 48)

                val rv = RemoteViews(context.packageName, R.layout.widget_doze_overnight).apply {
                    setImageViewBitmap(R.id.widget_bg_image, bgBmp)
                    setImageViewBitmap(R.id.widget_doze_badge_bg, badgeBmp)
                    setImageViewBitmap(R.id.widget_doze_overnight_bg, tileBmp)
                    setImageViewBitmap(R.id.widget_doze_last_bg, tileBmp)
                    setImageViewBitmap(R.id.widget_refresh, refreshBmp)

                    setTextColor(R.id.widget_doze_title, colors.accent)
                    setTextViewText(R.id.widget_doze_badge, WidgetFormatter.dozeBadge(snap.enforceDozeEnabled))
                    setTextColor(R.id.widget_doze_badge, badgeFgColor)

                    setTextColor(R.id.widget_overnight_label, colors.fgSubtle)
                    setTextViewText(R.id.widget_overnight_rate, WidgetFormatter.overnightRateText(snap.overnightPctPerHour))
                    setTextColor(R.id.widget_overnight_rate, colors.fg)
                    setTextViewText(
                        R.id.widget_overnight_sub,
                        WidgetFormatter.overnightSubText(snap.overnightDropPct, snap.overnightDurationMs),
                    )
                    setTextColor(R.id.widget_overnight_sub, colors.fgMuted)

                    setTextColor(R.id.widget_doze_last_label, colors.fgSubtle)
                    setTextViewText(
                        R.id.widget_doze_last,
                        WidgetFormatter.lastDozeHeadline(snap.lastDozeMode, snap.lastDozeDurationMs),
                    )
                    setTextColor(R.id.widget_doze_last, lastDozeColor)
                    setTextViewText(
                        R.id.widget_doze_sub,
                        WidgetFormatter.lastDozeSubText(snap.lastDozeDropPct, snap.lastDozeDurationMs),
                    )
                    setTextColor(R.id.widget_doze_sub, colors.fgMuted)

                    setOnClickPendingIntent(R.id.widget_root, openUsage)
                    setOnClickPendingIntent(R.id.widget_refresh, refresh)
                }
                manager.updateAppWidget(id, rv)
            }
        }
    }
}
