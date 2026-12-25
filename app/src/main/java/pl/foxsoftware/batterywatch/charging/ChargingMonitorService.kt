package pl.foxsoftware.batterywatch.charging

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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import pl.foxsoftware.batterywatch.MainActivity
import pl.foxsoftware.batterywatch.R
import pl.foxsoftware.batterywatch.data.ChargingDb
import pl.foxsoftware.batterywatch.data.ChargingPrefs
import pl.foxsoftware.batterywatch.data.DeviceReader
import pl.foxsoftware.batterywatch.data.Plug
import pl.foxsoftware.batterywatch.domain.ChargeSample
import pl.foxsoftware.batterywatch.domain.ChargingAnalyzer

/**
 * Usługa pierwszoplanowa działająca tylko, gdy telefon jest podłączony do zasilania.
 * Co 10 s zapisuje próbkę (poziom, prąd, napięcie, temperatura, ekran, licznik ładunku, status)
 * i kończy się sama po odłączeniu ładowarki.
 */
class ChargingMonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var db: ChargingDb
    private lateinit var reader: DeviceReader
    private lateinit var prefs: ChargingPrefs
    private lateinit var nm: NotificationManager
    private var wakeLock: PowerManager.WakeLock? = null
    /** Bieżąca sesja; zmieniana tylko pod blokadą usługi (`synchronized(this)` / [finish]). */
    private var sessionId = -1L
    private var loopStarted = false
    /** [finish] już się wykonał: pętla nie może zacząć sesji ani zapisać próbki. */
    private var finished = false
    /** Numer bieżącej pętli; starsza pętla (sprzed ponownego startu) nie może zacząć sesji. */
    private var generation = 0

    private var targetNotified = false
    private var tempNotifiedAt = 0L
    private var lastNotifKey: String? = null

    private val unplugReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            scope.launch { finish(unplugged = true) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        db = ChargingDb(this)
        reader = DeviceReader(this)
        prefs = ChargingPrefs(this)
        nm = getSystemService(NotificationManager::class.java)
        createChannels(this)
        registerReceiver(unplugReceiver, IntentFilter(Intent.ACTION_POWER_DISCONNECTED))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            prefs.suppressedUntilUnplug = true
            scope.launch { finish(unplugged = false) }
            return START_NOT_STICKY
        }
        val n = buildNotification(getString(R.string.notif_starting), null)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
        val startLoop = synchronized(this) {
            // Ponowny start tej samej instancji po finish() (zanim system ją zniszczył): nowa sesja.
            // Poprzednia pętla zobaczy inną sesję i skończy się sama.
            if (finished) {
                finished = false
                loopStarted = false
                targetNotified = false
                lastNotifKey = null
            }
            if (loopStarted) {
                null
            } else {
                loopStarted = true
                ++generation
            }
        }
        if (startLoop != null) {
            prefs.suppressedUntilUnplug = false
            scope.launch { loop(startLoop) }
        }
        return START_STICKY
    }

    private suspend fun loop(gen: Int) {
        val charger = reader.charger()
        if (!charger.connected) {
            synchronized(this) { if (gen == generation) finish(unplugged = true) }
            return
        }
        // Kontynuacja sesji po restarcie procesu, jeśli przerwa była krótka.
        // Pod blokadą: odłączenie ładowarki (finish z odbiornika) mogło już zakończyć usługę.
        val id = synchronized(this) {
            if (finished || gen != generation) return
            val open = db.openSession()
            sessionId = if (open != null && System.currentTimeMillis() - (db.lastSampleTs(open.id) ?: 0) < 5 * 60_000) {
                open.id
            } else {
                open?.let { db.endSession(it.id, db.lastSampleTs(it.id) ?: it.startTs) }
                db.startSession(System.currentTimeMillis(), charger.plugged, charger.maxChargerW)
            }
            _activeSession.value = sessionId
            acquireWakeLock()
            sessionId
        }

        var unpluggedReads = 0
        while (scope.isActive) {
            val c = reader.charger()
            var nextDelayMs = SAMPLE_INTERVAL_MS
            if (!c.connected) {
                if (++unpluggedReads >= 2) break
            } else {
                unpluggedReads = 0
                val live = reader.live()
                val sample = ChargeSample(
                    timestamp = live.timestamp,
                    levelPct = live.levelPct,
                    currentMa = -live.dischargeMa,
                    voltageMv = live.voltageMv,
                    temperatureC = live.temperatureC,
                    screenOn = live.screenOn,
                    chargeCounterUah = live.chargeCounterUah,
                    status = c.status,
                )
                val idleFull = sample.levelPct >= 100 && c.status == ChargingAnalyzer.STATUS_FULL
                // Zapis i powiadomienie pod tą samą blokadą co finish(): po zakończeniu sesji (odłączenie, „Stop”)
                // nie trafi już żadna próbka do bazy (wcześniej lądowała pod session_id = -1) ani nie wróci
                // powiadomienie usunięte przez stopForeground.
                val stored = synchronized(this) {
                    if (sessionId != id) return@synchronized false
                    if (idleFull) {
                        wakeLock?.takeIf { it.isHeld }?.release()
                    } else {
                        acquireWakeLock()
                    }
                    db.insert(id, sample)
                    c.maxChargerW?.let { db.updateMaxChargerW(id, it) }
                    _lastSample.value = sample
                    updateNotification(sample, c.plugged)
                    checkAlerts(sample)
                    true
                }
                // Sesję zakończył już ktoś inny i on posprząta
                if (!stored) return
                if (idleFull) nextDelayMs = FULL_INTERVAL_MS
            }
            delay(nextDelayMs)
        }
        // Tylko gdy to wciąż nasza sesja: nie kończymy sesji pętli uruchomionej po nas
        synchronized(this) { if (sessionId == id) finish(unplugged = true) }
    }

    private fun checkAlerts(s: ChargeSample) {
        val target = prefs.targetLevel
        if (target > 0 && s.levelPct >= target && !targetNotified) {
            targetNotified = true
            nm.notify(
                ALERT_TARGET_ID,
                alert(getString(R.string.notif_target_title, s.levelPct), getString(R.string.notif_target_text, target)),
            )
        }
        val alarm = prefs.tempAlarmC
        val now = System.currentTimeMillis()
        if (alarm > 0 && s.temperatureC >= alarm && now - tempNotifiedAt > 15 * 60_000) {
            tempNotifiedAt = now
            nm.notify(
                ALERT_TEMP_ID,
                alert(
                    getString(R.string.notif_temp_title, s.temperatureC),
                    getString(R.string.notif_temp_text),
                ),
            )
        }
    }

    @Synchronized
    private fun finish(unplugged: Boolean) {
        if (finished) return
        finished = true
        if (sessionId > 0) {
            db.endSession(sessionId, System.currentTimeMillis())
            sessionId = -1
        }
        _activeSession.value = null
        _lastSample.value = null
        if (unplugged) {
            prefs.suppressedUntilUnplug = false
            ChargingTrigger.arm(this)
        } else {
            // Ręczny „Stop”: po zatrzymaniu usługi nikt nie słucha odłączenia, więc auto-start wróciłby
            // dopiero z HistoryWorkerem
            ChargingTrigger.armAfterUnplug(this)
        }
        wakeLock?.takeIf { it.isHeld }?.release()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Bez blokady CPU usypia przy zgaszonym ekranie i próbki byłyby rzadkie. Na zasilaniu koszt jest pomijalny. */
    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BatteryWatch:charging")
            .apply { acquire(12 * 3_600_000L) }
    }

    private fun updateNotification(s: ChargeSample, plug: String?) {
        val text = "%d%% · %d mA · %.1f W · %.1f °C".format(s.levelPct, s.currentMa, s.powerW, s.temperatureC)
        val key = "$text|$plug"
        if (key == lastNotifKey) return
        lastNotifKey = key
        nm.notify(NOTIF_ID, buildNotification(text, plug))
    }

    private fun buildNotification(text: String, plug: String?): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_CHARGING),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ChargingMonitorService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_MONITOR)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle(
                Plug.label(plug)?.let { getString(R.string.notif_monitor_title_plug, getString(it)) }
                    ?: getString(R.string.notif_monitor_title),
            )
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.stop), stop).build())
            .build()
    }

    private fun alert(title: String, text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 2,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_CHARGING),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
    }

    override fun onDestroy() {
        unregisterReceiver(unplugReceiver)
        wakeLock?.takeIf { it.isHeld }?.release()
        scope.cancel()
        _activeSession.value = null
        super.onDestroy()
    }

    companion object {
        const val SAMPLE_INTERVAL_MS = 10_000L
        private const val FULL_INTERVAL_MS = 60_000L
        private const val ACTION_STOP = "pl.foxsoftware.batterywatch.STOP_CHARGING_MONITOR"
        private const val CHANNEL_MONITOR = "charging_monitor"
        const val CHANNEL_ALERTS = "charging_alerts"
        private const val NOTIF_ID = 100
        private const val ALERT_TARGET_ID = 101
        private const val ALERT_TEMP_ID = 102

        private val _activeSession = MutableStateFlow<Long?>(null)
        /** Id bieżącej sesji, gdy usługa działa (w tym samym procesie co UI). */
        val activeSession: StateFlow<Long?> = _activeSession.asStateFlow()

        private val _lastSample = MutableStateFlow<ChargeSample?>(null)
        val lastSample: StateFlow<ChargeSample?> = _lastSample.asStateFlow()

        fun createChannels(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_MONITOR, context.getString(R.string.channel_monitor), NotificationManager.IMPORTANCE_LOW),
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ALERTS, context.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_HIGH),
            )
        }

        /** @return false, gdy system nie pozwolił uruchomić usługi z tła. */
        fun start(context: Context): Boolean = try {
            context.startForegroundService(Intent(context, ChargingMonitorService::class.java))
            true
        } catch (_: ForegroundServiceStartNotAllowedException) {
            false
        } catch (_: IllegalStateException) {
            false
        }

        fun stop(context: Context) {
            if (_activeSession.value == null) return
            context.startService(Intent(context, ChargingMonitorService::class.java).setAction(ACTION_STOP))
        }
    }
}
