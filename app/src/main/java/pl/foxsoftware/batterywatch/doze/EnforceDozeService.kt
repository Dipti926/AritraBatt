package pl.foxsoftware.batterywatch.doze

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
import pl.foxsoftware.batterywatch.data.AppNames
import pl.foxsoftware.batterywatch.data.BatteryAppPrefs
import pl.foxsoftware.batterywatch.data.DeviceReader
import pl.foxsoftware.batterywatch.data.DozeDb
import pl.foxsoftware.batterywatch.data.DozePrefs
import pl.foxsoftware.batterywatch.data.DozeSessionRecord
import pl.foxsoftware.batterywatch.data.ShizukuShell
import pl.foxsoftware.batterywatch.domain.AppControlCodec
import pl.foxsoftware.batterywatch.domain.BatteryTopologyDetector
import pl.foxsoftware.batterywatch.domain.DeviceIdleSnapshot
import pl.foxsoftware.batterywatch.domain.DozeController
import pl.foxsoftware.batterywatch.domain.TopologyInput
import kotlin.math.max

/**
 * Foreground automation engine implementing:
 * 1. EnforceDoze-style Forced Deep Doze on screen-off (immediate or after user delay) + motion disable
 * 2. Full forensic recording into DozeDb (duration, mode, mAh used, wakelocks breaking Doze, resisting apps)
 * 3. Optional Shizuku Auto-Close for user-selected apps when left or removed from Recents
 */
class EnforceDozeService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var prefs: DozePrefs
    private lateinit var appPrefs: BatteryAppPrefs
    private lateinit var db: DozeDb
    private lateinit var reader: DeviceReader
    private lateinit var names: AppNames

    private var screenOffJob: Job? = null
    private var autoCloseJob: Job? = null

    private var sessionStartTs: Long = 0L
    private var sessionStartLevel: Int = 0
    private var sessionStartCounterUah: Long? = null
    private var sessionMode: String = "DEEP"
    private var sessionResistingApps = mutableSetOf<String>()
    private var sessionBreakerWakelocks = mutableSetOf<String>()
    private var forcedActive = false

    private val lastForegroundSeen = mutableMapOf<String, Long>()
    private var previousRecents: Set<String> = emptySet()

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> onScreenOff()
                Intent.ACTION_SCREEN_ON -> onScreenOn()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = DozePrefs(this)
        appPrefs = BatteryAppPrefs(this)
        db = DozeDb(this)
        reader = DeviceReader(this)
        names = AppNames(this)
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
        when (intent?.action) {
            ACTION_STOP -> {
                screenOffJob?.cancel()
                autoCloseJob?.cancel()
                scope.launch {
                    if (forcedActive) {
                        DozeController.exitForcedDoze(prefs.disableMotion)
                        forcedActive = false
                    }
                }
                _running.value = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_FORCE_NOW -> scope.launch {
                val snap = DozeController.forceDeepDoze(prefs.disableMotion)
                forcedActive = true
                _currentState.value = snap
                db.logEvent("FORCED_DEEP", snap.deepState, "Manual Deep Doze triggered")
            }
            ACTION_EXIT_NOW -> scope.launch {
                val snap = DozeController.exitForcedDoze(prefs.disableMotion)
                forcedActive = false
                _currentState.value = snap
                db.logEvent("UNFORCE", snap.deepState, "Manual exit from Deep Doze")
            }
        }
        val n = buildNotification(
            if (prefs.enabled) "EnforceDoze active" else "Auto-Close active",
            buildStatusText(),
        )
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
        _running.value = true
        val pm = getSystemService(PowerManager::class.java)
        if (pm?.isInteractive != false) startAutoCloseLoop()
        return START_STICKY
    }

    private fun buildStatusText(): String = buildList {
        if (prefs.enabled) add("Deep Doze (${if (prefs.delaySeconds == 0) "immediate" else "${prefs.delaySeconds}s delay"})")
        if (prefs.autoCloseEnabled) add("Auto-Close (${prefs.autoClosePackages.size} apps)")
    }.joinToString(" · ").ifEmpty { "Monitoring idle & background state" }

    private fun onScreenOff() {
        autoCloseJob?.cancel()
        autoCloseJob = null
        screenOffJob?.cancel()

        val live = reader.live()
        sessionStartTs = System.currentTimeMillis()
        sessionStartLevel = live.levelPct
        sessionStartCounterUah = live.chargeCounterUah
        sessionResistingApps.clear()
        sessionBreakerWakelocks.clear()
        sessionMode = "LIGHT"

        db.logEvent("SCREEN_OFF", "PENDING", "Screen off at ${live.levelPct}%")

        screenOffJob = scope.launch {
            val pm = getSystemService(PowerManager::class.java)
            if (ShizukuShell.hasPermission()) {
                val userId = android.os.Process.myUid() / 100_000
                val restrictedTargets = if (prefs.enforceRestrictedOnScreenOff) {
                    (prefs.enforcedRestrictedPackages + DozeController.queryManuallyRestrictedPackages(userId))
                        .filterNot { AppControlCodec.isProtected(it, packageName) }
                } else {
                    emptyList()
                }
                val autoCloseTargets = if (prefs.autoCloseEnabled) {
                    prefs.autoClosePackages
                        .filterNot { AppControlCodec.isProtected(it, packageName) }
                        .filterNot { it in restrictedTargets }
                } else {
                    emptyList()
                }

                if (restrictedTargets.isNotEmpty()) {
                    val enforced = DozeController.enforceRestrictedPackagesBatch(restrictedTargets, blockWakeLock = true)
                    if (enforced > 0) {
                        db.logEvent(
                            "AUTO_CLOSE",
                            "RESTRICTED",
                            "Blocked & stopped $enforced restricted app(s) on screen off",
                        )
                    }
                }
                if (autoCloseTargets.isNotEmpty()) {
                    val stopped = DozeController.forceStopPackagesBatch(autoCloseTargets)
                    if (stopped > 0) {
                        db.logEvent(
                            "AUTO_CLOSE",
                            "SCREEN_OFF",
                            "Force-stopped $stopped Auto-Close app(s) on screen off",
                        )
                    }
                }
            }

            if (!prefs.enabled || !ShizukuShell.hasPermission()) return@launch
            if (live.charging && !prefs.allowWhileCharging) {
                db.logEvent("SKIP_CHARGING", "CHARGING", "Skipped forcing Doze while charging")
                return@launch
            }

            // Brief settle when immediate (0s) so DeviceIdleController finishes processing SCREEN_OFF
            val delayMs = if (prefs.delaySeconds > 0) prefs.delaySeconds * 1000L else 600L
            delay(delayMs)
            if (!isActive || pm?.isInteractive == true) return@launch

            // Snapshot any apps/wakelocks currently refusing to sleep before forcing Deep Doze
            val preLocks = DozeController.queryActiveWakelocks()
            preLocks.filter { it.type.contains("PARTIAL") || it.type.contains("FULL") }.forEach { wl ->
                sessionBreakerWakelocks += "${wl.tag} (${wl.durationText})"
                wl.uid?.let { uid ->
                    val pkg = names.packageOf(uid) ?: "UID $uid"
                    sessionResistingApps += pkg
                }
            }

            val preSnap = DozeController.queryState()
            preSnap.whitelistUserApps.forEach { sessionResistingApps += "$it (exempt)" }

            val after = DozeController.forceDeepDoze(prefs.disableMotion)
            forcedActive = true
            _currentState.value = after
            sessionMode = when {
                after.isDeepDoze -> "FORCED_DEEP"
                after.isLightDoze -> "LIGHT"
                else -> "DEEP"
            }
            db.logEvent(
                "FORCED_DEEP",
                after.deepState,
                "mState=${after.deepState}, mLight=${after.lightState}, motion=${after.motionEnabled ?: false}",
            )

            // Guard loop: deferred by Doze with zero wakelock; if a maintenance window or wakelock
            // breaks Deep Doze while screen is still off, re-stop restricted apps & re-force Deep Doze.
            while (isActive && sessionStartTs > 0L && !pm.isInteractive) {
                delay(5 * 60_000L)
                if (!isActive || sessionStartTs <= 0L || pm.isInteractive) break
                val mid = DozeController.queryState()
                _currentState.value = mid
                if (mid.isDeepDoze) {
                    db.logEvent("ENTER_DEEP", mid.deepState, "Confirmed Deep Doze")
                } else {
                    val locks = DozeController.queryActiveWakelocks()
                    locks.take(5).forEach { wl ->
                        sessionBreakerWakelocks += "${wl.tag} (${wl.durationText})"
                        wl.uid?.let { uid -> sessionResistingApps += names.packageOf(uid) ?: "UID $uid" }
                    }
                    val reStop = buildSet {
                        if (prefs.autoCloseEnabled) addAll(prefs.autoClosePackages)
                        if (prefs.enforceRestrictedOnScreenOff) addAll(prefs.enforcedRestrictedPackages)
                    }.filterNot { AppControlCodec.isProtected(it, packageName) }
                    if (reStop.isNotEmpty()) {
                        DozeController.forceStopPackagesBatch(reStop)
                    }
                    val reForced = DozeController.forceDeepDoze(prefs.disableMotion)
                    _currentState.value = reForced
                    db.logEvent(
                        "MAINTENANCE",
                        reForced.deepState,
                        "Re-enforced Deep Doze (was ${mid.deepState}, now ${reForced.deepState})",
                    )
                }
            }
        }
    }

    private fun onScreenOn() {
        screenOffJob?.cancel()
        screenOffJob = null
        scope.launch {
            val endTs = System.currentTimeMillis()
            val live = reader.live()
            if (sessionStartTs > 0L && (endTs - sessionStartTs) >= 15_000L) {
                val endState = DozeController.queryState()
                val endLocks = DozeController.queryActiveWakelocks()
                endLocks.take(6).forEach { wl ->
                    sessionBreakerWakelocks += "${wl.tag} (${wl.durationText})"
                    wl.uid?.let { uid -> sessionResistingApps += names.packageOf(uid) ?: "UID $uid" }
                }
                val topo = BatteryTopologyDetector.detect(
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
                )
                val mahUsed = if (sessionStartCounterUah != null && live.chargeCounterUah != null &&
                    sessionStartCounterUah!! > live.chargeCounterUah
                ) {
                    topo.correctedChargeMah(sessionStartCounterUah!! - live.chargeCounterUah)
                } else {
                    max(0, sessionStartLevel - live.levelPct) / 100.0 * topo.designCapacityMah
                }

                val recordedMode = when {
                    sessionMode == "FORCED_DEEP" -> "FORCED_DEEP"
                    endState.isDeepDoze -> "DEEP"
                    endState.isLightDoze -> "LIGHT"
                    else -> sessionMode
                }
                val breakerReason = when {
                    sessionBreakerWakelocks.isNotEmpty() -> "Screen On · ${sessionBreakerWakelocks.size} wakelock(s) active"
                    else -> "Screen On"
                }

                db.saveSession(
                    DozeSessionRecord(
                        startTs = sessionStartTs,
                        endTs = endTs,
                        mode = recordedMode,
                        startLevel = sessionStartLevel,
                        endLevel = live.levelPct,
                        mahUsed = mahUsed,
                        breakerReason = breakerReason,
                        breakerWakelocks = sessionBreakerWakelocks.take(8).joinToString(", "),
                        resistingApps = sessionResistingApps.take(8).joinToString(", "),
                    ),
                )
                db.logEvent(
                    "EXIT_DOZE",
                    endState.deepState,
                    "Exited $recordedMode (${(endTs - sessionStartTs) / 60_000L}m, −${max(0, sessionStartLevel - live.levelPct)}%)",
                )
            }
            sessionStartTs = 0L

            val shouldUnforce = forcedActive ||
                (prefs.enabled && ShizukuShell.hasPermission() && DozeController.queryState().forceIdle)
            if (shouldUnforce) {
                val restored = DozeController.exitForcedDoze(prefs.disableMotion)
                forcedActive = false
                _currentState.value = restored
                db.logEvent("UNFORCE", restored.deepState, "Restored motion & active state on wake")
            }
            startAutoCloseLoop()
        }
    }

    /** Monitors foreground transitions & recents removals to auto-close selected apps via Shizuku. */
    private fun startAutoCloseLoop() {
        if (!prefs.autoCloseEnabled || prefs.autoClosePackages.isEmpty() || autoCloseJob?.isActive == true) return
        autoCloseJob = scope.launch {
            while (isActive && prefs.autoCloseEnabled) {
                val pm = getSystemService(PowerManager::class.java)
                if (pm?.isInteractive == false) break
                val targets = prefs.autoClosePackages
                if (targets.isEmpty()) break
                if (ShizukuShell.hasPermission()) {
                    val now = System.currentTimeMillis()
                    val fg = DozeController.queryForegroundPackage()
                    val recents = DozeController.queryRecentsPackages()

                    if (fg != null && fg in targets) {
                        lastForegroundSeen[fg] = now
                    }

                    // 1. Removed from Recents menu
                    val removedFromRecents = previousRecents.intersect(targets) - recents
                    val toStopFromRecents = removedFromRecents.filter { pkg ->
                        pkg != fg && !AppControlCodec.isProtected(pkg, packageName)
                    }
                    if (toStopFromRecents.isNotEmpty()) {
                        DozeController.forceStopPackagesBatch(toStopFromRecents)
                        toStopFromRecents.forEach { pkg ->
                            db.logEvent("AUTO_CLOSE", "RECENTS", "Force-stopped $pkg (removed from Recents)")
                            lastForegroundSeen.remove(pkg)
                        }
                    }
                    previousRecents = recents

                    // 2. Left foreground past grace delay (when delay > 0)
                    val graceMs = prefs.autoCloseDelaySeconds * 1000L
                    if (graceMs > 0 && fg != null) {
                        val expired = targets.filter { pkg ->
                            pkg != fg && !AppControlCodec.isProtected(pkg, packageName) &&
                                (lastForegroundSeen[pkg]?.let { now - it >= graceMs } == true)
                        }
                        if (expired.isNotEmpty()) {
                            DozeController.forceStopPackagesBatch(expired)
                            expired.forEach { pkg ->
                                db.logEvent("AUTO_CLOSE", "LEFT_APP", "Force-stopped $pkg (${prefs.autoCloseDelaySeconds}s after leaving)")
                                lastForegroundSeen.remove(pkg)
                            }
                        }
                    }
                }
                delay(5_000L)
            }
        }
    }

    private fun buildNotification(title: String, body: String): Notification {
        val open = PendingIntent.getActivity(
            this, 20,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, 4),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenReceiver) }
        screenOffJob?.cancel()
        autoCloseJob?.cancel()
        scope.cancel()
        _running.value = false
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "enforce_doze_engine"
        private const val NOTIF_ID = 212
        private const val ACTION_STOP = "pl.foxsoftware.batterywatch.STOP_ENFORCE_DOZE"
        private const val ACTION_FORCE_NOW = "pl.foxsoftware.batterywatch.FORCE_DOZE_NOW"
        private const val ACTION_EXIT_NOW = "pl.foxsoftware.batterywatch.EXIT_DOZE_NOW"

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()

        private val _currentState = MutableStateFlow(DeviceIdleSnapshot())
        val currentState: StateFlow<DeviceIdleSnapshot> = _currentState.asStateFlow()

        fun createChannel(context: Context) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Deep Doze & Auto-Close", NotificationManager.IMPORTANCE_MIN)
                    .apply { setShowBadge(false) },
            )
        }

        fun sync(context: Context) {
            val p = DozePrefs(context)
            val needed = p.enabled ||
                p.autoCloseEnabled ||
                (p.enforceRestrictedOnScreenOff && p.enforcedRestrictedPackages.isNotEmpty())
            if (needed) {
                start(context)
            } else if (_running.value) {
                stop(context)
            }
        }

        fun start(context: Context): Boolean = try {
            context.startForegroundService(Intent(context, EnforceDozeService::class.java))
            true
        } catch (_: ForegroundServiceStartNotAllowedException) {
            false
        } catch (_: IllegalStateException) {
            false
        }

        fun stop(context: Context) {
            runCatching { context.startService(Intent(context, EnforceDozeService::class.java).setAction(ACTION_STOP)) }
        }

        fun forceNow(context: Context) {
            runCatching { context.startService(Intent(context, EnforceDozeService::class.java).setAction(ACTION_FORCE_NOW)) }
        }

        fun exitNow(context: Context) {
            runCatching { context.startService(Intent(context, EnforceDozeService::class.java).setAction(ACTION_EXIT_NOW)) }
        }
    }
}
