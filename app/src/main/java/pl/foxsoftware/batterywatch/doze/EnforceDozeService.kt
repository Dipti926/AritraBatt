package pl.foxsoftware.batterywatch.doze

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
import pl.foxsoftware.batterywatch.domain.DozeParser
import pl.foxsoftware.batterywatch.domain.TopologyInput
import pl.foxsoftware.batterywatch.widgets.WidgetUpdater
import kotlin.math.max

/**
 * Background automation engine implementing:
 * 1. Event-driven Always-On Forced Deep Doze (screen off AND screen on when enabled),
 *    Light Doze preemption block, zero-shell fast path via `PowerManager.isDeviceIdleMode`,
 *    and adaptive circuit-breaker backoff for maximum battery savings.
 * 2. Full forensic recording into DozeDb (duration, mode, mAh used, wakelocks breaking Doze, resisting apps)
 * 3. Optional Shizuku Auto-Close for user-selected apps when left or removed from Recents
 * 4. Zero-polling wallpaper color listener updating all widgets whenever the phone wallpaper changes
 */
class EnforceDozeService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val enforceMutex = Mutex()
    private lateinit var prefs: DozePrefs
    private lateinit var appPrefs: BatteryAppPrefs
    private lateinit var db: DozeDb
    private lateinit var reader: DeviceReader
    private lateinit var names: AppNames

    private var screenOffJob: Job? = null
    private var enforceJob: Job? = null
    private var watchdogJob: Job? = null
    private var autoCloseJob: Job? = null

    private var sessionStartTs: Long = 0L
    private var sessionStartLevel: Int = 0
    private var sessionStartCounterUah: Long? = null
    private var sessionMode: String = "DEEP"
    private var sessionResistingApps = mutableSetOf<String>()
    private var sessionBreakerWakelocks = mutableSetOf<String>()
    @Volatile private var forcedActive = false
    @Volatile private var manuallyPausedUntilScreenOff = false
    private var userStopped = false
    private var holdingForeground = false
    private var holdingSharedLive = false
    @Volatile private var consecutiveEnforceFailures = 0
    @Volatile private var lastEnforceAttemptMs = 0L

    private val lastForegroundSeen = mutableMapOf<String, Long>()
    private var previousRecents: Set<String> = emptySet()

    private val wallpaperListener = WallpaperManager.OnColorsChangedListener { _, which ->
        if ((which and WallpaperManager.FLAG_SYSTEM) != 0) {
            scope.launch {
                runCatching { WidgetUpdater.updateAll(applicationContext) }
            }
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> onScreenOff()
                Intent.ACTION_SCREEN_ON -> onScreenOn()
                Intent.ACTION_USER_PRESENT -> onUserPresent()
                PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED,
                ACTION_LIGHT_DEVICE_IDLE_MODE_CHANGED,
                -> onIdleModeChanged()
                Intent.ACTION_POWER_DISCONNECTED,
                Intent.ACTION_POWER_CONNECTED,
                -> onPowerStateChanged()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        activeRef = java.lang.ref.WeakReference(this)
        prefs = DozePrefs(this)
        appPrefs = BatteryAppPrefs(this)
        db = DozeDb(this)
        reader = DeviceReader(this)
        names = AppNames(this)
        createChannel(this)
        DozeNotifier.createChannels(this)
        EnforceDozeKeepAlive.cancel(this)
        prefs.lastServiceStartTs = System.currentTimeMillis()
        // Clear any leftover "EnforceDoze active" notification from older versions immediately.
        getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
                addAction(ACTION_LIGHT_DEVICE_IDLE_MODE_CHANGED)
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            },
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        runCatching {
            WallpaperManager.getInstance(this)
                .addOnColorsChangedListener(wallpaperListener, Handler(Looper.getMainLooper()))
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val explicitAction = action in setOf(ACTION_FORCE_NOW, ACTION_EXIT_NOW, ACTION_SYNC_CONFIG, ACTION_ENSURE_DEEP)
        when (action) {
            ACTION_STOP -> {
                userStopped = true
                manuallyPausedUntilScreenOff = false
                screenOffJob?.cancel()
                enforceJob?.cancel()
                watchdogJob?.cancel()
                autoCloseJob?.cancel()
                EnforceDozeKeepAlive.cancel(this)
                prefs.rapidKillCount = 0
                DozeNotifier.clearDozeTurnedOffAlert(this)
                scope.launch {
                    enforceMutex.withLock {
                        val wasForced = prefs.forcedActive || forcedActive
                        val hadConstants = prefs.constantsApplied
                        if (wasForced || hadConstants) {
                            DozeController.exitForcedDoze(
                                reenableMotion = true,
                                restoreConstants = hadConstants,
                            )
                            forcedActive = false
                            prefs.forcedActive = false
                            prefs.constantsApplied = false
                        }
                    }
                }
                _running.value = false
                releaseForegroundSafely(removeIfOwn = true)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RESTORE -> {
                prefs.enabled = true
                manuallyPausedUntilScreenOff = false
                prefs.rapidKillCount = 0
                DozeNotifier.clearDozeTurnedOffAlert(this)
            }
            ACTION_FORCE_NOW -> {
                manuallyPausedUntilScreenOff = false
                consecutiveEnforceFailures = 0
                scope.launch {
                    enforceMutex.withLock {
                        DozeController.selfExempt(packageName)
                        val snap = DozeController.forceDeepDoze(
                            disableMotion = prefs.disableMotion,
                            tuneConstants = prefs.tuneDozeConstants,
                        )
                        forcedActive = snap.isDeepDoze || snap.forceIdle
                        prefs.forcedActive = forcedActive
                        if (snap.tunedConstantsActive) prefs.constantsApplied = true
                        _currentState.value = snap
                        db.logEvent(
                            "FORCED_DEEP",
                            snap.deepState,
                            "Manual Deep Doze (mState=${snap.deepState}, mLight=${snap.lightState}, tuned=${snap.tunedConstantsActive})",
                        )
                    }
                    if (prefs.enabled && !manuallyPausedUntilScreenOff) startDozeWatchdog()
                }
            }
            ACTION_EXIT_NOW -> {
                manuallyPausedUntilScreenOff = true
                enforceJob?.cancel()
                watchdogJob?.cancel()
                scope.launch {
                    enforceMutex.withLock {
                        val snap = DozeController.exitForcedDoze(
                            reenableMotion = prefs.disableMotion,
                            restoreConstants = false,
                        )
                        forcedActive = false
                        prefs.forcedActive = false
                        _currentState.value = snap
                        db.logEvent("UNFORCE", snap.deepState, "Manual exit until next screen-off (Light Doze & motion restored)")
                    }
                }
            }
            ACTION_SYNC_CONFIG,
            ACTION_ENSURE_DEEP,
            -> {
                manuallyPausedUntilScreenOff = false
                consecutiveEnforceFailures = 0
                scope.launch {
                    if (prefs.enabled && ShizukuShell.hasPermission()) {
                        DozeController.selfExempt(packageName)
                        if (prefs.tuneDozeConstants) {
                            val ok = DozeController.applyDozeConstants()
                            if (ok) prefs.constantsApplied = true
                        } else if (prefs.constantsApplied) {
                            DozeController.restoreDozeConstants()
                            prefs.constantsApplied = false
                        }
                        DozeNotifier.clearDozeTurnedOffAlert(this@EnforceDozeService)
                        val pm = getSystemService(PowerManager::class.java)
                        val live = reader.live()
                        val shouldEnforce = DozeParser.shouldEnforceDeepDoze(
                            enabled = prefs.enabled,
                            keepOnScreenOn = prefs.keepForcedOnUnlock,
                            allowWhileCharging = prefs.allowWhileCharging,
                            screenInteractive = pm?.isInteractive == true,
                            charging = live.charging,
                            inActiveCall = isInActiveCall(),
                            manuallyPaused = manuallyPausedUntilScreenOff,
                        )
                        if (shouldEnforce) {
                            scheduleEnforceDeepDoze(
                                reason = if (action == ACTION_ENSURE_DEEP) "ensure_deep" else "config_sync",
                                delayMs = 0L,
                                forceShellCheck = true,
                            )
                            startDozeWatchdog()
                        } else {
                            watchdogJob?.cancel()
                            _currentState.value = DozeController.queryState()
                        }
                    }
                }
            }
        }
        userStopped = false
        forcedActive = prefs.forcedActive

        val nm = getSystemService(NotificationManager::class.java)
        val sharedLiveFgs = intent?.getBooleanExtra(EXTRA_SHARED_LIVE_FGS, false) == true
        val detachSilently = intent?.getBooleanExtra(EXTRA_DETACH_SILENTLY, false) == true
        val liveEnabled = pl.foxsoftware.batterywatch.overlay.LiveNotifPrefs(this).enabled
        val liveRunning = pl.foxsoftware.batterywatch.overlay.LiveMonitorService.running.value

        when {
            liveEnabled && liveRunning -> {
                // LiveMonitorService already holds foreground in this process — never show a 2nd notification.
                releaseForegroundSafely(removeIfOwn = true)
                nm?.cancel(NOTIF_ID)
            }
            liveEnabled && sharedLiveFgs -> {
                // Cold-boot fallback: reuse LiveMonitorService's exact notification ID (205) so no
                // "EnforceDoze active" notification ever appears; LiveMonitorService detaches us right after.
                val liveInit = pl.foxsoftware.batterywatch.overlay.LiveMonitorService.buildInitialNotification(this)
                startCompatForeground(pl.foxsoftware.batterywatch.overlay.LiveMonitorService.NOTIF_ID, liveInit)
                holdingForeground = true
                holdingSharedLive = true
                nm?.cancel(NOTIF_ID)
                pl.foxsoftware.batterywatch.overlay.LiveMonitorService.enable(this)
            }
            detachSilently -> {
                // Satisfy Android's startForegroundService() contract when OS blocked plain startService(),
                // then immediately detach & remove the notification so the shade stays clean.
                val temp = buildNotification("AritraBatt Doze", "Restoring background automation…")
                startCompatForeground(NOTIF_ID, temp)
                holdingForeground = true
                holdingSharedLive = false
                releaseForegroundSafely(removeIfOwn = true)
                nm?.cancel(NOTIF_ID)
            }
            else -> {
                releaseForegroundSafely(removeIfOwn = true)
                nm?.cancel(NOTIF_ID)
                if (liveEnabled && !liveRunning) {
                    pl.foxsoftware.batterywatch.overlay.LiveMonitorService.enable(this)
                }
            }
        }
        _running.value = true

        val pm = getSystemService(PowerManager::class.java)
        val screenInteractive = pm?.isInteractive == true

        if (screenInteractive) {
            startAutoCloseLoop()
        }

        if (!explicitAction) {
            // Self-exempt on startup (burakgon/stop pattern), keep tuned constants applied,
            // and recover motion sensors if a previous kill left them disabled while unlocked.
            scope.launch {
                if (ShizukuShell.hasPermission()) {
                    DozeController.selfExempt(packageName)
                    if (prefs.enabled && prefs.tuneDozeConstants && !prefs.constantsApplied) {
                        val ok = DozeController.applyDozeConstants()
                        if (ok) prefs.constantsApplied = true
                    }
                    val snap = DozeController.queryState()
                    _currentState.value = snap
                    if (screenInteractive && !prefs.keepForcedOnUnlock && !forcedActive && snap.motionEnabled == false) {
                        DozeController.reenableMotionSensors()
                    }
                    DozeNotifier.clearDozeTurnedOffAlert(this@EnforceDozeService)
                }
            }

            if (!screenInteractive && pm != null) {
                if (prefs.enabled && screenOffJob?.isActive != true) onScreenOff()
            } else if (prefs.enabled && prefs.keepForcedOnUnlock && !manuallyPausedUntilScreenOff) {
                scheduleEnforceDeepDoze("startup_screen_on", delayMs = 400L)
                startDozeWatchdog()
            }
        }
        return START_STICKY
    }

    private fun startCompatForeground(id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(id, notification)
        }
    }

    private fun releaseForegroundSafely(removeIfOwn: Boolean) {
        if (!holdingForeground) return
        val mode = when {
            holdingSharedLive -> STOP_FOREGROUND_DETACH
            removeIfOwn -> STOP_FOREGROUND_REMOVE
            else -> STOP_FOREGROUND_DETACH
        }
        runCatching { stopForeground(mode) }
        holdingForeground = false
        holdingSharedLive = false
    }

    private fun isInActiveCall(): Boolean {
        val am = getSystemService(android.media.AudioManager::class.java) ?: return false
        return am.mode == android.media.AudioManager.MODE_IN_CALL ||
            am.mode == android.media.AudioManager.MODE_IN_COMMUNICATION
    }

    /**
     * Event-driven, mutex-serialized Deep Doze enforcer with a zero-shell fast path
     * (`PowerManager.isDeviceIdleMode`) and exponential circuit-breaker backoff.
     */
    private fun scheduleEnforceDeepDoze(
        reason: String,
        delayMs: Long = 0L,
        forceShellCheck: Boolean = false,
    ) {
        if (!prefs.enabled || manuallyPausedUntilScreenOff) return
        enforceJob?.cancel()
        enforceJob = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            if (!isActive) return@launch
            executeEnforceDeepDoze(reason, forceShellCheck)
        }
    }

    private suspend fun executeEnforceDeepDoze(reason: String, forceShellCheck: Boolean) {
        val pm = getSystemService(PowerManager::class.java)
        val live = reader.live()
        val shouldEnforce = DozeParser.shouldEnforceDeepDoze(
            enabled = prefs.enabled,
            keepOnScreenOn = prefs.keepForcedOnUnlock,
            allowWhileCharging = prefs.allowWhileCharging,
            screenInteractive = pm?.isInteractive == true,
            charging = live.charging,
            inActiveCall = isInActiveCall(),
            manuallyPaused = manuallyPausedUntilScreenOff,
        )
        if (!shouldEnforce) return

        // Zero-shell fast path: if kernel/system already confirms Deep Doze and constants are applied, spend 0 mW!
        if (!forceShellCheck && pm?.isDeviceIdleMode == true && (!prefs.tuneDozeConstants || prefs.constantsApplied)) {
            consecutiveEnforceFailures = 0
            if (!_currentState.value.isDeepDoze) {
                _currentState.value = _currentState.value.copy(deepState = "IDLE", lightState = "OVERRIDE", forceIdle = true)
            }
            return
        }

        if (!ShizukuShell.hasPermission()) return

        val backoffMs = DozeParser.enforceBackoffMs(consecutiveEnforceFailures)
        val elapsedSinceLast = System.currentTimeMillis() - lastEnforceAttemptMs
        if (!forceShellCheck && backoffMs > 0L && elapsedSinceLast < backoffMs) {
            return
        }

        enforceMutex.withLock {
            val pmNow = getSystemService(PowerManager::class.java)
            val liveNow = reader.live()
            if (!DozeParser.shouldEnforceDeepDoze(
                    enabled = prefs.enabled,
                    keepOnScreenOn = prefs.keepForcedOnUnlock,
                    allowWhileCharging = prefs.allowWhileCharging,
                    screenInteractive = pmNow?.isInteractive == true,
                    charging = liveNow.charging,
                    inActiveCall = isInActiveCall(),
                    manuallyPaused = manuallyPausedUntilScreenOff,
                )
            ) {
                return
            }
            if (!forceShellCheck && pmNow?.isDeviceIdleMode == true && (!prefs.tuneDozeConstants || prefs.constantsApplied)) {
                consecutiveEnforceFailures = 0
                return
            }
            lastEnforceAttemptMs = System.currentTimeMillis()
            val needTune = prefs.tuneDozeConstants && (!prefs.constantsApplied || !_currentState.value.tunedConstantsActive)
            val after = DozeController.forceDeepDoze(
                disableMotion = prefs.disableMotion,
                tuneConstants = needTune,
            )
            forcedActive = after.isDeepDoze || after.forceIdle
            prefs.forcedActive = forcedActive
            if (after.tunedConstantsActive) prefs.constantsApplied = true
            _currentState.value = after

            if (after.isDeepDoze) {
                consecutiveEnforceFailures = 0
                if (sessionStartTs > 0L && pmNow?.isInteractive != true) {
                    sessionMode = "FORCED_DEEP"
                }
                val evType = if (reason == "screen_off" || reason == "startup_screen_on") "FORCED_DEEP" else "RE_ENFORCE"
                db.logEvent(
                    evType,
                    after.deepState,
                    "$reason: mState=${after.deepState}, mLight=${after.lightState}, motion=${after.motionEnabled ?: false}, tuned=${after.tunedConstantsActive}",
                )
            } else {
                consecutiveEnforceFailures = (consecutiveEnforceFailures + 1).coerceAtMost(10)
                db.logEvent(
                    "RE_ENFORCE",
                    after.deepState,
                    "$reason: attempted Deep Doze → mState=${after.deepState}, mLight=${after.lightState} (retry #${consecutiveEnforceFailures})",
                )
            }
        }
    }

    private fun onIdleModeChanged() {
        if (!prefs.enabled || manuallyPausedUntilScreenOff) return
        val pm = getSystemService(PowerManager::class.java)
        if (pm?.isDeviceIdleMode == true) {
            consecutiveEnforceFailures = 0
            if (!_currentState.value.isDeepDoze) {
                _currentState.value = _currentState.value.copy(deepState = "IDLE", lightState = "OVERRIDE", forceIdle = true)
            }
            return
        }
        // Dropped out of Deep Doze (or Light Doze activated) — snap right back into Deep Doze!
        scheduleEnforceDeepDoze("idle_drop_guard", delayMs = 800L)
    }

    private fun onUserPresent() {
        if (!prefs.enabled || !prefs.keepForcedOnUnlock || manuallyPausedUntilScreenOff) return
        val pm = getSystemService(PowerManager::class.java)
        if (pm?.isDeviceIdleMode != true) {
            scheduleEnforceDeepDoze("unlock_guard", delayMs = 700L)
        }
    }

    private fun onPowerStateChanged() {
        if (!prefs.enabled || manuallyPausedUntilScreenOff) return
        val pm = getSystemService(PowerManager::class.java)
        val live = reader.live()
        if (DozeParser.shouldEnforceDeepDoze(
                enabled = prefs.enabled,
                keepOnScreenOn = prefs.keepForcedOnUnlock,
                allowWhileCharging = prefs.allowWhileCharging,
                screenInteractive = pm?.isInteractive == true,
                charging = live.charging,
                inActiveCall = isInActiveCall(),
                manuallyPaused = manuallyPausedUntilScreenOff,
            ) && pm?.isDeviceIdleMode != true
        ) {
            scheduleEnforceDeepDoze("power_change_guard", delayMs = 800L)
        }
    }

    /**
     * Ultra-low-power adaptive safety watchdog (runs while Force Deep Doze is enabled,
     * both screen-off and screen-on when `keepForcedOnUnlock` is ON).
     * Always checks `PowerManager.isDeviceIdleMode` in-process first -> ZERO Shizuku calls when Deep Doze holds!
     */
    private fun startDozeWatchdog() {
        if (!prefs.enabled || manuallyPausedUntilScreenOff || watchdogJob?.isActive == true) return
        watchdogJob = scope.launch {
            var stableChecks = if (getSystemService(PowerManager::class.java)?.isDeviceIdleMode == true) 1 else 0
            while (isActive && prefs.enabled && !manuallyPausedUntilScreenOff) {
                delay(DozeParser.nextWatchdogDelayMs(stableChecks))
                if (!isActive || !prefs.enabled || manuallyPausedUntilScreenOff) break
                val pm = getSystemService(PowerManager::class.java)
                val live = reader.live()
                if (!DozeParser.shouldEnforceDeepDoze(
                        enabled = prefs.enabled,
                        keepOnScreenOn = prefs.keepForcedOnUnlock,
                        allowWhileCharging = prefs.allowWhileCharging,
                        screenInteractive = pm?.isInteractive == true,
                        charging = live.charging,
                        inActiveCall = isInActiveCall(),
                        manuallyPaused = manuallyPausedUntilScreenOff,
                    )
                ) {
                    continue
                }
                // Zero-shell fast check when Deep Doze is still holding!
                if (pm?.isDeviceIdleMode == true && (!prefs.tuneDozeConstants || prefs.constantsApplied)) {
                    stableChecks++
                    continue
                }
                if (!ShizukuShell.hasPermission()) continue
                stableChecks = 0
                if (pm?.isInteractive != true && sessionStartTs > 0L) {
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
                }
                executeEnforceDeepDoze("watchdog", forceShellCheck = false)
                if (pm?.isDeviceIdleMode == true || _currentState.value.isDeepDoze) {
                    stableChecks = 1
                }
            }
        }
    }

    private fun onScreenOff() {
        manuallyPausedUntilScreenOff = false
        consecutiveEnforceFailures = 0
        autoCloseJob?.cancel()
        autoCloseJob = null
        screenOffJob?.cancel()
        if (System.currentTimeMillis() - prefs.lastServiceStartTs >= 2 * 60_000L && prefs.rapidKillCount > 0) {
            prefs.rapidKillCount = 0
        }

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
            // Never force-stop apps or kill motion/Doze while a phone or VoIP call is active (Drsexo/Frosty pattern).
            if (isInActiveCall()) {
                db.logEvent("SKIP_CALL", "IN_CALL", "Skipped Deep Doze & Auto-Close during active call")
                return@launch
            }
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

            // Fast path if Deep Doze was already kept ON across screen-on!
            if (pm?.isDeviceIdleMode == true && (!prefs.tuneDozeConstants || prefs.constantsApplied)) {
                sessionMode = "FORCED_DEEP"
                if (!_currentState.value.isDeepDoze) {
                    _currentState.value = _currentState.value.copy(deepState = "IDLE", lightState = "OVERRIDE", forceIdle = true)
                }
                startDozeWatchdog()
                return@launch
            }

            // Brief settle when immediate (0s) so DeviceIdleController finishes processing SCREEN_OFF
            val delayMs = if (prefs.delaySeconds > 0) prefs.delaySeconds * 1000L else 600L
            delay(delayMs)
            if (!isActive || pm?.isInteractive == true || isInActiveCall()) return@launch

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
            if (prefs.tuneDozeConstants && preSnap.tunedConstantsActive) {
                prefs.constantsApplied = true
            }

            executeEnforceDeepDoze("screen_off", forceShellCheck = true)
            startDozeWatchdog()
        }
    }

    private fun onScreenOn() {
        screenOffJob?.cancel()
        screenOffJob = null
        scope.launch {
            val endTs = System.currentTimeMillis()
            val live = reader.live()
            var observedEndState: DeviceIdleSnapshot? = null
            if (sessionStartTs > 0L && (endTs - sessionStartTs) >= 15_000L) {
                val endState = DozeController.queryState().also { observedEndState = it }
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
                checkPassiveHealthAndReport(endState)
            } else {
                checkPassiveHealthAndReport(null)
            }
            sessionStartTs = 0L

            if (!prefs.keepForcedOnUnlock) {
                watchdogJob?.cancel()
                watchdogJob = null
                val shouldUnforce = forcedActive || prefs.forcedActive ||
                    (prefs.enabled && ShizukuShell.hasPermission() &&
                        (observedEndState ?: DozeController.queryState().also { observedEndState = it }).forceIdle)
                if (shouldUnforce) {
                    val restored = DozeController.exitForcedDoze(
                        reenableMotion = prefs.disableMotion,
                        restoreConstants = false,
                    )
                    forcedActive = false
                    prefs.forcedActive = false
                    _currentState.value = restored
                    db.logEvent("UNFORCE", restored.deepState, "Screen on: paused idle lock (EnforceDoze stays armed)")
                }
            } else if (prefs.enabled && !manuallyPausedUntilScreenOff) {
                // Non-negotiable Always-On Deep Doze: never exit on screen-on; re-enforce immediately if ROM dropped it.
                _currentState.value = observedEndState ?: _currentState.value
                val pm = getSystemService(PowerManager::class.java)
                if (pm?.isDeviceIdleMode != true) {
                    scheduleEnforceDeepDoze("screen_on_hold", delayMs = 750L)
                }
                startDozeWatchdog()
            }
            startAutoCloseLoop()
        }
    }

    /** Zero-extra-wakeup health check & morning report delivery (piggybacks directly on screen-on). */
    private fun checkPassiveHealthAndReport(endState: DeviceIdleSnapshot?) {
        if (prefs.enabled) {
            when {
                !ShizukuShell.hasPermission() -> DozeNotifier.notifyDozeTurnedOff(
                    this,
                    "EnforceDoze paused — Shizuku stopped",
                    "Shizuku permission was lost on this phone. Re-grant access in Settings to resume Deep Doze.",
                )
                endState?.deepEnabled == false -> DozeNotifier.notifyDozeTurnedOff(
                    this,
                    "EnforceDoze turned off by system",
                    "Android/OriginOS disabled Deep Doze. Tap Restore to re-enable immediately.",
                )
                else -> DozeNotifier.clearDozeTurnedOffAlert(this)
            }
        }
        runCatching { DozeNotifier.maybeSendMorningReport(this) }
    }

    /**
     * Battery-friendly Auto-Close loop (screen-on only):
     * - Prefers zero-shell UsageStatsManager events for foreground app tracking when granted.
     * - Only checks filtered `dumpsys activity recents` every 15s (instead of full dumps every 5s).
     * - Falls back to a single combined grep-filtered Shizuku call every 10s if UsageStats is unavailable.
     */
    private fun startAutoCloseLoop() {
        if (!prefs.autoCloseEnabled || prefs.autoClosePackages.isEmpty() || autoCloseJob?.isActive == true) return
        autoCloseJob = scope.launch {
            var lastRecentsCheckMs = 0L
            var lastFg: String? = null
            var lastEventQueryMs = System.currentTimeMillis() - 10_000L
            var cachedUsageOp = false
            var cachedUsageOpAtMs = 0L
            val usm = getSystemService(android.app.usage.UsageStatsManager::class.java)
            val pm = getSystemService(PowerManager::class.java)

            while (isActive && prefs.autoCloseEnabled) {
                if (pm?.isInteractive == false) break
                val targets = prefs.autoClosePackages
                if (targets.isEmpty()) break
                if (ShizukuShell.hasPermission()) {
                    val now = System.currentTimeMillis()
                    val graceMs = prefs.autoCloseDelaySeconds * 1000L
                    if (graceMs > 0L && usm != null && (cachedUsageOpAtMs == 0L || now - cachedUsageOpAtMs >= 60_000L)) {
                        cachedUsageOp = reader.permissions().usageOpAllowed
                        cachedUsageOpAtMs = now
                    }
                    val useUsageEvents = graceMs > 0L && usm != null && cachedUsageOp
                    var fg: String? = lastFg
                    var recentsChecked = false
                    var recents: Set<String> = previousRecents

                    if (graceMs == 0L) {
                        // Screen-Off / Recents-only mode: skip foreground queries completely.
                        recents = DozeController.queryRecentsPackages()
                        lastRecentsCheckMs = now
                        recentsChecked = true
                    } else if (useUsageEvents) {
                        val events = runCatching { usm.queryEvents(lastEventQueryMs, now) }.getOrNull()
                        if (events != null) {
                            val ev = android.app.usage.UsageEvents.Event()
                            while (events.hasNextEvent()) {
                                events.getNextEvent(ev)
                                if (ev.eventType == android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED) {
                                    fg = ev.packageName
                                }
                            }
                            lastEventQueryMs = now - 500L
                        }
                        if (now - lastRecentsCheckMs >= 15_000L) {
                            recents = DozeController.queryRecentsPackages()
                            lastRecentsCheckMs = now
                            recentsChecked = true
                        }
                    } else {
                        val snap = DozeController.queryAutoCloseSnapshot()
                        fg = snap.first ?: lastFg
                        recents = snap.second
                        lastRecentsCheckMs = now
                        recentsChecked = true
                    }

                    lastFg = fg
                    if (fg != null && fg in targets) {
                        lastForegroundSeen[fg] = now
                    }

                    // 1. Removed from Recents menu
                    if (recentsChecked) {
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
                    }

                    // 2. Left foreground past grace delay (when delay > 0)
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
                    delay(
                        when {
                            graceMs == 0L -> 15_000L
                            useUsageEvents -> 8_000L
                            else -> 12_000L
                        },
                    )
                } else {
                    delay(15_000L)
                }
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

    override fun onTaskRemoved(rootIntent: Intent?) {
        if ((prefs.enabled || prefs.autoCloseEnabled) && !userStopped) {
            // Schedule zero-polling one-shot recovery so clearing from Recents never turns EnforceDoze off.
            // Alert is only shown if automatic recovery fails or Shizuku permission is lost.
            EnforceDozeKeepAlive.schedule(this, "task_removed")
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if ((prefs.enabled || prefs.autoCloseEnabled) && !userStopped) {
            EnforceDozeKeepAlive.schedule(this, "service_destroyed")
        }
        runCatching { unregisterReceiver(screenReceiver) }
        runCatching { WallpaperManager.getInstance(this).removeOnColorsChangedListener(wallpaperListener) }
        screenOffJob?.cancel()
        enforceJob?.cancel()
        watchdogJob?.cancel()
        autoCloseJob?.cancel()
        scope.cancel()
        _running.value = false
        if (activeRef?.get() === this) activeRef = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "enforce_doze_engine"
        private const val NOTIF_ID = 212
        private const val ACTION_STOP = "pl.foxsoftware.batterywatch.STOP_ENFORCE_DOZE"
        internal const val ACTION_RESTORE = "pl.foxsoftware.batterywatch.RESTORE_ENFORCE_DOZE"
        private const val ACTION_FORCE_NOW = "pl.foxsoftware.batterywatch.FORCE_DOZE_NOW"
        private const val ACTION_EXIT_NOW = "pl.foxsoftware.batterywatch.EXIT_DOZE_NOW"
        private const val ACTION_SYNC_CONFIG = "pl.foxsoftware.batterywatch.SYNC_ENFORCE_DOZE_CONFIG"
        private const val ACTION_ENSURE_DEEP = "pl.foxsoftware.batterywatch.ENSURE_DEEP_DOZE"
        private const val ACTION_LIGHT_DEVICE_IDLE_MODE_CHANGED = "android.os.action.LIGHT_DEVICE_IDLE_MODE_CHANGED"
        private const val EXTRA_SHARED_LIVE_FGS = "shared_live_fgs"
        private const val EXTRA_DETACH_SILENTLY = "detach_silently"

        @Volatile
        private var activeRef: java.lang.ref.WeakReference<EnforceDozeService>? = null

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()

        private val _currentState = MutableStateFlow(DeviceIdleSnapshot())
        val currentState: StateFlow<DeviceIdleSnapshot> = _currentState.asStateFlow()

        /** Called by LiveMonitorService once it owns foreground notification 205. */
        internal fun onLiveMonitorActive() {
            val svc = activeRef?.get() ?: return
            if (svc.holdingSharedLive) {
                svc.releaseForegroundSafely(removeIfOwn = false)
            } else if (svc.holdingForeground) {
                svc.releaseForegroundSafely(removeIfOwn = true)
            }
            svc.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
        }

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

        fun syncConfig(context: Context) {
            if (_running.value) {
                runCatching { context.startService(Intent(context, EnforceDozeService::class.java).setAction(ACTION_SYNC_CONFIG)) }
            } else {
                sync(context)
            }
        }

        fun ensureDeepDoze(context: Context) {
            if (_running.value) {
                runCatching { context.startService(Intent(context, EnforceDozeService::class.java).setAction(ACTION_ENSURE_DEEP)) }
            } else {
                sync(context)
            }
        }

        /**
         * Starts EnforceDozeService silently without posting an "EnforceDoze active" shade notification:
         * - When LiveMonitorService is enabled, runs inside the same foreground process (zero 2nd notification).
         * - Otherwise uses plain startService(), falling back to instant-detach FGS only if OS blocks it.
         */
        fun start(context: Context): Boolean {
            val liveEnabled = pl.foxsoftware.batterywatch.overlay.LiveNotifPrefs(context).enabled
            val liveRunning = pl.foxsoftware.batterywatch.overlay.LiveMonitorService.running.value
            val intent = Intent(context, EnforceDozeService::class.java)
            if (liveEnabled && liveRunning) {
                return try {
                    context.startService(intent)
                    true
                } catch (_: IllegalStateException) {
                    false
                }
            }
            return try {
                context.startService(intent)
                true
            } catch (_: IllegalStateException) {
                try {
                    val fgsIntent = Intent(context, EnforceDozeService::class.java).apply {
                        if (liveEnabled) {
                            putExtra(EXTRA_SHARED_LIVE_FGS, true)
                        } else {
                            putExtra(EXTRA_DETACH_SILENTLY, true)
                        }
                    }
                    context.startForegroundService(fgsIntent)
                    true
                } catch (_: ForegroundServiceStartNotAllowedException) {
                    false
                } catch (_: IllegalStateException) {
                    false
                }
            }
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
