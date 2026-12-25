package pl.foxsoftware.batterywatch.overlay

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import pl.foxsoftware.batterywatch.MainActivity
import pl.foxsoftware.batterywatch.data.BatteryAppPrefs
import pl.foxsoftware.batterywatch.data.DeviceReader
import pl.foxsoftware.batterywatch.domain.BatteryMath
import pl.foxsoftware.batterywatch.domain.BatteryTopologyDetector
import pl.foxsoftware.batterywatch.domain.TopologyInput
import kotlin.math.abs

/** Every individual metric shown in the persistent live status notification (user-toggleable in Settings). */
enum class LiveNotifMetric(val key: String, val label: String, val defaultOn: Boolean) {
    PERCENT("pct", "Battery %", true),
    DRAIN_RATE("rate", "Drain / Charge Rate (%/h)", true),
    CURRENT("ma", "Current (mA)", true),
    VOLTAGE("v", "Voltage (V)", true),
    TEMPERATURE("temp", "Temperature (°C)", true),
    AVG_DRAIN("avg", "Average Drain (%/h & mA)", true),
    ETA("eta", "Estimated Time Remaining", true),
    POWER("w", "Live Power (W)", false),
    ;

    companion object {
        val DEFAULT = entries.filter { it.defaultOn }.toSet()
    }
}

data class LiveNotifSnapshot(
    val levelPct: Int,
    val charging: Boolean,
    val equivCurrentMa: Double, // positive = charging, negative = discharging
    val packVoltageV: Double,
    val tempC: Double,
    val powerW: Double,
    val ratePctPerHour: Double,
    val avgDrainPctPerHour: Double,
    val avgDrainMa: Double,
    val etaMs: Long?,
    val isDualCell: Boolean,
)

/** Pure-Kotlin formatter for the customizable running notification (unit-testable on JVM). */
object LiveNotifFormatter {

    fun formatTitle(s: LiveNotifSnapshot, metrics: Set<LiveNotifMetric>): String {
        val parts = mutableListOf<String>()
        if (LiveNotifMetric.PERCENT in metrics) {
            parts += "${s.levelPct}%"
        }
        if (LiveNotifMetric.CURRENT in metrics) {
            parts += "%+.0f mA".format(s.equivCurrentMa)
        }
        if (LiveNotifMetric.POWER in metrics) {
            parts += "%.1f W".format(abs(s.powerW))
        }
        if (LiveNotifMetric.DRAIN_RATE in metrics) {
            val prefix = if (s.charging) "+" else "−"
            parts += "$prefix" + "%.1f%%/h".format(s.ratePctPerHour)
        }
        return if (parts.isEmpty()) "AritraBatt Live Monitor" else parts.joinToString(" · ")
    }

    fun formatBody(s: LiveNotifSnapshot, metrics: Set<LiveNotifMetric>): String {
        val parts = mutableListOf<String>()
        if (LiveNotifMetric.VOLTAGE in metrics) {
            parts += "%.2fV".format(s.packVoltageV) + if (s.isDualCell) " (2S)" else ""
        }
        if (LiveNotifMetric.TEMPERATURE in metrics) {
            parts += "%.1f°C".format(s.tempC)
        }
        if (LiveNotifMetric.AVG_DRAIN in metrics) {
            parts += "Avg " + "%.1f%%/h".format(s.avgDrainPctPerHour) + " (" + "%.0f mA".format(s.avgDrainMa) + ")"
        }
        if (LiveNotifMetric.ETA in metrics && s.etaMs != null && s.etaMs > 0) {
            val totalMin = s.etaMs / 60_000L
            val h = totalMin / 60
            val m = totalMin % 60
            val t = if (h > 0) "${h}h ${m}m" else "${m}m"
            parts += if (s.charging) "~$t to full" else "~$t left"
        }
        return parts.joinToString(" · ")
    }
}

class LiveNotifPrefs(context: Context) {
    private val sp = context.getSharedPreferences("live_notif", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = sp.getBoolean("enabled", false)
        set(v) = sp.edit().putBoolean("enabled", v).apply()

    var intervalSeconds: Int
        get() = sp.getInt("interval_s", 5).coerceIn(2, 30)
        set(v) = sp.edit().putInt("interval_s", v.coerceIn(2, 30)).apply()

    var showPercentIcon: Boolean
        get() = sp.getBoolean("pct_icon", true)
        set(v) = sp.edit().putBoolean("pct_icon", v).apply()

    var metrics: Set<LiveNotifMetric>
        get() = sp.getStringSet("metrics", null)
            ?.mapNotNull { k -> LiveNotifMetric.entries.firstOrNull { it.key == k } }
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }
            ?: LiveNotifMetric.DEFAULT
        set(v) = sp.edit().putStringSet("metrics", v.map { it.key }.toSet()).apply()
}

/**
 * Persistent customizable running notification showing live battery %, drain rate, current,
 * voltage (2S pack-corrected on iQOO 13 / dual-cell phones), temperature, average drain, and ETA.
 * Renders the exact live battery percentage as the status bar icon (toggleable in Settings).
 * Automatically pauses high-frequency polling when screen is off to avoid wasting battery.
 */
class LiveMonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var prefs: LiveNotifPrefs
    private lateinit var appPrefs: BatteryAppPrefs
    private lateinit var reader: DeviceReader
    private lateinit var nm: NotificationManager
    private var loopJob: Job? = null
    private val recentEquivMa = ArrayDeque<Double>()
    private var cachedIconKey: String? = null
    private var cachedIcon: android.graphics.drawable.Icon? = null
    private var cachedTopo: pl.foxsoftware.batterywatch.domain.BatteryTopologyResult? = null
    private var cachedTopoAtMs: Long = 0L
    private var lastNotifKey: String? = null
    private val iconTextPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textAlign = android.graphics.Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
    }
    private val iconBarPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
    }
    private val iconTextBounds = android.graphics.Rect()

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> stopLoop()
                Intent.ACTION_SCREEN_ON -> startLoop()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = LiveNotifPrefs(this)
        appPrefs = BatteryAppPrefs(this)
        reader = DeviceReader(this)
        nm = getSystemService(NotificationManager::class.java)
        createChannel(this)
        registerReceiver(
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            },
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            prefs.enabled = false
            _running.value = false
            stopLoop()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val liveNow = runCatching { reader.live() }.getOrNull()
        val initial = buildNotification(
            "AritraBatt Live Monitor",
            "Starting live battery telemetry…",
            levelPct = liveNow?.levelPct ?: 0,
            charging = liveNow?.charging ?: false,
        )
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, initial, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, initial)
        }
        _running.value = true
        pl.foxsoftware.batterywatch.doze.EnforceDozeService.onLiveMonitorActive()
        if (intent?.action == ACTION_REFRESH) {
            cachedTopo = null
            lastNotifKey = null
            scope.launch { updateOnce() }
        }
        val pm = getSystemService(PowerManager::class.java)
        if (pm?.isInteractive != false) startLoop()
        return START_STICKY
    }

    private fun startLoop() {
        if (loopJob?.isActive == true) return
        loopJob = scope.launch {
            while (isActive) {
                updateOnce()
                delay(prefs.intervalSeconds * 1000L)
            }
        }
    }

    private fun stopLoop() {
        loopJob?.cancel()
        loopJob = null
    }

    private fun updateOnce() {
        val live = reader.live()
        val now = System.currentTimeMillis()
        val topo = cachedTopo?.takeIf { now - cachedTopoAtMs < 5 * 60_000L } ?: BatteryTopologyDetector.detect(
            TopologyInput(
                manufacturer = Build.MANUFACTURER,
                model = Build.MODEL,
                device = Build.DEVICE,
                product = Build.PRODUCT,
                buildDisplay = Build.DISPLAY,
                levelPct = live.levelPct,
                voltageMv = live.voltageMv,
                chargeCounterUah = live.chargeCounterUah,
                userMode = appPrefs.topologyMode,
                userDesignCapacityMah = appPrefs.designCapacityOverrideMah.takeIf { it > 0 },
            ),
        ).also {
            cachedTopo = it
            cachedTopoAtMs = now
        }
        val equivSignedMa = -topo.equivalentCurrentMa(live.dischargeMa)
        val absEquivMa = abs(equivSignedMa)
        recentEquivMa.addLast(absEquivMa)
        while (recentEquivMa.size > 30) recentEquivMa.removeFirst()

        val avgMa = if (recentEquivMa.isNotEmpty()) recentEquivMa.average() else absEquivMa
        val capMah = topo.designCapacityMah.coerceAtLeast(1000)
        val ratePctH = absEquivMa / capMah * 100.0
        val avgPctH = avgMa / capMah * 100.0
        val packPowerW = abs(topo.packPowerW(-live.dischargeMa, live.voltageMv))
        val isCharging = live.charging && equivSignedMa >= -10.0

        val etaMs = when {
            avgPctH < 0.05 -> null
            isCharging && live.levelPct < 100 -> BatteryMath.chargeEtaMs(live.levelPct, 100, avgMa, capMah)
            !isCharging -> ((live.levelPct / avgPctH) * 3_600_000.0).toLong()
            else -> null
        }

        val snap = LiveNotifSnapshot(
            levelPct = live.levelPct,
            charging = isCharging,
            equivCurrentMa = equivSignedMa,
            packVoltageV = topo.packVoltageMv(live.voltageMv) / 1000.0,
            tempC = live.temperatureC,
            powerW = packPowerW,
            ratePctPerHour = ratePctH,
            avgDrainPctPerHour = avgPctH,
            avgDrainMa = avgMa,
            etaMs = etaMs,
            isDualCell = topo.isDualCell,
        )
        val metrics = prefs.metrics
        val title = LiveNotifFormatter.formatTitle(snap, metrics)
        val body = LiveNotifFormatter.formatBody(snap, metrics)
        val notifKey = "$title|$body|${live.levelPct}|$isCharging|${prefs.showPercentIcon}"
        if (notifKey == lastNotifKey) return
        lastNotifKey = notifKey
        nm.notify(
            NOTIF_ID,
            buildNotification(title, body, live.levelPct, isCharging),
        )
    }

    /** Generates a crisp white-on-transparent monochrome bitmap showing the live battery % in the status bar. */
    @Synchronized
    private fun getPercentStatusIcon(levelPct: Int, charging: Boolean): android.graphics.drawable.Icon {
        val clamped = levelPct.coerceIn(0, 100)
        val key = "$clamped:$charging"
        if (key == cachedIconKey && cachedIcon != null) return cachedIcon!!

        val size = 96
        val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        iconTextPaint.textSize = if (clamped >= 100) 58f else 74f
        val text = clamped.toString()
        iconTextPaint.getTextBounds(text, 0, text.length, iconTextBounds)
        val cy = (size / 2f) - iconTextBounds.exactCenterY() - if (charging) 5f else 0f
        canvas.drawText(text, size / 2f, cy, iconTextPaint)
        if (charging) {
            // Subtle bottom bar indicating active charging inside the status bar number icon
            canvas.drawRoundRect(16f, size - 14f, size - 16f, size - 5f, 4f, 4f, iconBarPaint)
        }
        val icon = android.graphics.drawable.Icon.createWithBitmap(bmp)
        cachedIconKey = key
        cachedIcon = icon
        return icon
    }

    private fun buildNotification(title: String, body: String, levelPct: Int, charging: Boolean): Notification {
        val open = PendingIntent.getActivity(
            this, 10,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, 0),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 11,
            Intent(this, LiveMonitorService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(body.ifBlank { null })
            .setStyle(Notification.BigTextStyle().bigText(body.ifBlank { title }))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setGroup(GROUP_LIVE)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
        if (prefs.showPercentIcon && levelPct in 0..100) {
            builder.setSmallIcon(getPercentStatusIcon(levelPct, charging))
        } else {
            builder.setSmallIcon(android.R.drawable.ic_lock_idle_charging)
        }
        return builder.build()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenReceiver) }
        stopLoop()
        scope.cancel()
        _running.value = false
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "live_battery_monitor"
        internal const val GROUP_LIVE = "aritrabatt_live"
        internal const val NOTIF_ID = 205
        private const val ACTION_STOP = "pl.foxsoftware.batterywatch.STOP_LIVE_NOTIF"
        private const val ACTION_REFRESH = "pl.foxsoftware.batterywatch.REFRESH_LIVE_NOTIF"

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()

        internal fun buildInitialNotification(context: Context): Notification {
            createChannel(context)
            val open = PendingIntent.getActivity(
                context, 10,
                Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, 0),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
                .setContentTitle("AritraBatt Live Monitor")
                .setContentText("Starting live battery telemetry…")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setGroup(GROUP_LIVE)
                .setContentIntent(open)
                .build()
        }

        fun createChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Live Battery Notification",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Ongoing customizable battery telemetry notification"
                    setShowBadge(false)
                },
            )
        }

        fun enable(context: Context): Boolean {
            LiveNotifPrefs(context).enabled = true
            return try {
                context.startForegroundService(Intent(context, LiveMonitorService::class.java))
                true
            } catch (_: ForegroundServiceStartNotAllowedException) {
                false
            } catch (_: IllegalStateException) {
                false
            }
        }

        fun disable(context: Context) {
            LiveNotifPrefs(context).enabled = false
            runCatching {
                context.startService(Intent(context, LiveMonitorService::class.java).setAction(ACTION_STOP))
            }
            _running.value = false
            pl.foxsoftware.batterywatch.doze.EnforceDozeService.sync(context)
        }

        fun refreshNow(context: Context) {
            if (!_running.value) return
            runCatching {
                context.startService(Intent(context, LiveMonitorService::class.java).setAction(ACTION_REFRESH))
            }
        }

        fun sync(context: Context) {
            if (LiveNotifPrefs(context).enabled && !_running.value) enable(context)
        }
    }
}
