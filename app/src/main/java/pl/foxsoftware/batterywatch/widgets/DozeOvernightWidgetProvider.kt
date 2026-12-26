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
 * Reads cached DozeDb / HistoryDb snapshots only — zero shell calls and zero battery drain.
 */
class DozeOvernightWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        val snap = BatteryWidgetDataLoader.load(context)
        render(context, manager, appWidgetIds, snap)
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
        private val COLOR_GREEN = Color.parseColor("#30D158")
        private val COLOR_AMBER = Color.parseColor("#FF9F0A")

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

            val badgeBg = if (snap.enforceDozeEnabled) R.drawable.widget_pill_green else R.drawable.widget_pill_amber
            val badgeColor = if (snap.enforceDozeEnabled) COLOR_GREEN else COLOR_AMBER

            for (id in appWidgetIds) {
                val rv = RemoteViews(context.packageName, R.layout.widget_doze_overnight).apply {
                    setTextViewText(R.id.widget_doze_badge, WidgetFormatter.dozeBadge(snap.enforceDozeEnabled))
                    setInt(R.id.widget_doze_badge, "setBackgroundResource", badgeBg)
                    setTextColor(R.id.widget_doze_badge, badgeColor)

                    setTextViewText(R.id.widget_overnight_rate, WidgetFormatter.overnightRateText(snap.overnightPctPerHour))
                    setTextViewText(
                        R.id.widget_overnight_sub,
                        WidgetFormatter.overnightSubText(snap.overnightDropPct, snap.overnightDurationMs),
                    )

                    setTextViewText(
                        R.id.widget_doze_last,
                        WidgetFormatter.lastDozeHeadline(snap.lastDozeMode, snap.lastDozeDurationMs),
                    )
                    setTextViewText(
                        R.id.widget_doze_sub,
                        WidgetFormatter.lastDozeSubText(snap.lastDozeDropPct, snap.lastDozeDurationMs),
                    )

                    setOnClickPendingIntent(R.id.widget_root, openUsage)
                    setOnClickPendingIntent(R.id.widget_refresh, refresh)
                }
                manager.updateAppWidget(id, rv)
            }
        }
    }
}
