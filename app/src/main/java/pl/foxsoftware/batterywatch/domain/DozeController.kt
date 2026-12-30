package pl.foxsoftware.batterywatch.domain

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.foxsoftware.batterywatch.data.ShizukuShell

data class DeviceIdleSnapshot(
    val deepState: String = "UNKNOWN", // ACTIVE, INACTIVE, IDLE_PENDING, SENSING, LOCATING, IDLE, IDLE_MAINTENANCE
    val lightState: String = "UNKNOWN",
    val forceIdle: Boolean = false,
    val motionEnabled: Boolean? = null,
    val deepEnabled: Boolean? = null,
    val tunedConstantsActive: Boolean = false,
    val whitelistUserApps: List<String> = emptyList(),
) {
    val isDeepDoze: Boolean get() = deepState == "IDLE"
    val isLightDoze: Boolean get() = lightState == "IDLE"
    val isMaintenance: Boolean get() = deepState == "IDLE_MAINTENANCE" || lightState == "IDLE_MAINTENANCE"
    val modeLabel: String
        get() = when {
            isDeepDoze && forceIdle -> "Forced Deep Doze"
            isDeepDoze -> "Deep Doze"
            isLightDoze -> "Light Doze"
            isMaintenance -> "Maintenance"
            deepState == "UNKNOWN" -> "Unknown"
            else -> "Awake ($deepState)"
        }
}

data class ActiveWakelockSummary(
    val tag: String,
    val uid: Int?,
    val pid: Int?,
    val type: String,
    val durationText: String,
)

/**
 * Pure-Kotlin Android version-aware Doze parameter builder & verifier (inspired by jkmungara/comatose-plus).
 *
 * - API <= 30: `Settings.Global.device_idle_constants`
 * - API 31–33: `device_config put device_idle` (Settings.Global is ignored)
 * - API 34+ (incl. Android 17 / OriginOS 7): writes `device_idle_constants` AND falls back to `device_config`
 *   if `dumpsys deviceidle` does not reflect the tuned values.
 */
object DozeConstantsProfile {
    val EXTREME_ENTRIES: LinkedHashMap<String, String> = linkedMapOf(
        "inactive_to" to "0",
        "sensing_to" to "0",
        "locating_to" to "0",
        "location_accuracy" to "20",
        "motion_inactive_to" to "0",
        "idle_after_inactive_to" to "0",
        "idle_pending_to" to "60000",
        "max_idle_pending_to" to "120000",
        "idle_pending_factor" to "2.0",
        "idle_to" to "3600000",
        "max_idle_to" to "21600000",
        "idle_factor" to "2.0",
        "min_time_to_alarm" to "1800000",
        "max_temp_app_allowlist_duration_ms" to "20000",
        "mms_temp_app_allowlist_duration_ms" to "20000",
        "sms_temp_app_allowlist_duration_ms" to "20000",
        "light_after_inactive_to" to "300000",
        "light_idle_to" to "300000",
        "light_max_idle_to" to "900000",
        "light_idle_factor" to "2.0",
        "light_idle_maintenance_min_budget" to "30000",
        "light_idle_maintenance_max_budget" to "60000",
        "quick_doze_delay_to" to "0",
        "wait_for_unlock" to "true",
    )

    fun settingsGlobalString(): String =
        EXTREME_ENTRIES.entries.joinToString(",") { "${it.key}=${it.value}" }

    fun applyCommands(sdkInt: Int): List<String> = buildList {
        val globalVal = settingsGlobalString()
        if (sdkInt <= 30) {
            add("settings put global device_idle_constants '$globalVal'")
        } else if (sdkInt in 31..33) {
            EXTREME_ENTRIES.forEach { (k, v) -> add("device_config put device_idle $k $v") }
        } else {
            // API 34+: write both Settings.Global and DeviceConfig in one batched invocation so OEM ROMs apply it reliably.
            add("settings put global device_idle_constants '$globalVal'")
            EXTREME_ENTRIES.forEach { (k, v) -> add("device_config put device_idle $k $v") }
        }
    }

    fun restoreCommands(sdkInt: Int): List<String> = buildList {
        if (sdkInt != 31 && sdkInt != 32 && sdkInt != 33) {
            add("settings delete global device_idle_constants")
        }
        EXTREME_ENTRIES.keys.forEach { k -> add("device_config delete device_idle $k") }
    }

    /**
     * Parses Android `TimeUtils.formatDuration` strings (`0`, `+0`, `+0ms`, `+5s0ms`,
     * `+1h0m0s0ms`, `+30m0s0ms`, `+1d2h3m4s5ms`) or plain millisecond integers.
     */
    fun parseDurationMs(raw: String): Long? {
        val s = raw.trim().removePrefix("+")
        if (s.isEmpty()) return null
        s.toLongOrNull()?.let { return it }
        val tokenRegex = Regex("""(\d+)(ms|d|h|m|s)""")
        val matches = tokenRegex.findAll(s).toList()
        if (matches.isEmpty()) return null
        val consumed = matches.joinToString("") { it.value }
        if (consumed != s) return null
        var total = 0L
        for (m in matches) {
            val v = m.groupValues[1].toLongOrNull() ?: return null
            total += when (m.groupValues[2]) {
                "d" -> v * 86_400_000L
                "h" -> v * 3_600_000L
                "m" -> v * 60_000L
                "s" -> v * 1_000L
                "ms" -> v
                else -> return null
            }
        }
        return total
    }

    private fun extractKey(dump: String, key: String): Long? =
        Regex("""\b${Regex.escape(key)}=([^\s,]+)""").find(dump)?.groupValues?.get(1)?.let(::parseDurationMs)

    /** Verifies whether `dumpsys deviceidle` Settings section reflects our tuned profile values. */
    fun isAppliedInDump(deviceIdleDump: String): Boolean {
        val inactiveMs = extractKey(deviceIdleDump, "inactive_to")
        val sensingMs = extractKey(deviceIdleDump, "sensing_to")
        val locatingMs = extractKey(deviceIdleDump, "locating_to")
        val idleToMs = extractKey(deviceIdleDump, "idle_to")
        val maxIdleToMs = extractKey(deviceIdleDump, "max_idle_to")
        val immediateEntry = inactiveMs != null && inactiveMs <= 5_000L && (sensingMs == 0L || locatingMs == 0L)
        val longSleepWindow = idleToMs != null && idleToMs >= 3_600_000L && maxIdleToMs != null && maxIdleToMs >= 21_600_000L
        return immediateEntry || longSleepWindow
    }
}

/**
 * Pure-Kotlin parser for `dumpsys deviceidle`, `dumpsys power` active wakelocks,
 * and `dumpsys activity recents` (modeled after Akylas/EnforceDoze + jkmungara/comatose-plus).
 */
object DozeParser {

    fun parseDeviceIdle(output: String): DeviceIdleSnapshot {
        val deep = Regex("""m(?:Deep)?State=([A-Z_]+)""").find(output)?.groupValues?.get(1) ?: "UNKNOWN"
        val light = Regex("""mLightState=([A-Z_]+)""").find(output)?.groupValues?.get(1) ?: "UNKNOWN"
        val forced = Regex("""mForceIdle=(true|false)""").find(output)?.groupValues?.get(1)?.toBooleanStrictOrNull() ?: false
        val motion = Regex("""mMotionEnabled=(true|false)""").find(output)?.groupValues?.get(1)?.toBooleanStrictOrNull()
        val deepEnabled = Regex("""mDeepEnabled=(true|false)""").find(output)?.groupValues?.get(1)?.toBooleanStrictOrNull()

        val wlApps = mutableListOf<String>()
        var inUserList = false
        for (raw in output.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("Whitelist user apps:")) {
                inUserList = true
                continue
            }
            if (inUserList) {
                if (line.isEmpty() || line.startsWith("Whitelist") || line.contains('=')) {
                    if (line.contains('=') || line.startsWith("Whitelist")) inUserList = false
                    continue
                }
                val pkg = line.substringAfterLast(',').trim()
                if (pkg.contains('.')) wlApps += pkg
            }
        }
        return DeviceIdleSnapshot(
            deepState = deep,
            lightState = light,
            forceIdle = forced,
            motionEnabled = motion,
            deepEnabled = deepEnabled,
            tunedConstantsActive = DozeConstantsProfile.isAppliedInDump(output),
            whitelistUserApps = wlApps.distinct(),
        )
    }

    /** Extracts all currently held partial/full wakelocks that resist or break Doze. */
    fun parseActiveWakelocks(powerDump: String): List<ActiveWakelockSummary> {
        val out = mutableListOf<ActiveWakelockSummary>()
        var inSection = false
        for (raw in powerDump.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("Wake Locks: size=")) {
                inSection = true
                continue
            }
            if (inSection && (line.isEmpty() || line.startsWith("Suspend Blockers") || line.startsWith("Display Power"))) {
                break
            }
            if (!inSection) continue
            val type = Regex("""^([A-Z_]+_WAKE_LOCK)""").find(line)?.groupValues?.get(1) ?: continue
            val tag = Regex("""'([^']+)'""").find(line)?.groupValues?.get(1) ?: line.take(40)
            val uid = Regex("""uid=(\d+)""").find(line)?.groupValues?.get(1)?.toIntOrNull()
            val pid = Regex("""pid=(\d+)""").find(line)?.groupValues?.get(1)?.toIntOrNull()
            val acq = Regex("""[Aa][Cc][Qq]=([^\s)]+)""").find(line)?.groupValues?.get(1) ?: "active"
            out += ActiveWakelockSummary(
                tag = tag,
                uid = uid,
                pid = pid,
                type = type,
                durationText = acq.removePrefix("-").removePrefix("+"),
            )
        }
        return out
    }

    /** Parses packages currently present in Android's Recents list from `dumpsys activity recents`. */
    fun parseRecentsPackages(recentsDump: String): Set<String> {
        val pkgs = mutableSetOf<String>()
        val r = Regex("""realActivity=([a-zA-Z0-9._]+)/|affinity=(?:\d+:)?([a-zA-Z0-9._]+)""")
        for (m in r.findAll(recentsDump)) {
            val pkg = m.groupValues[1].ifEmpty { m.groupValues[2] }
            if (pkg.contains('.') && !pkg.startsWith("com.android.launcher")) {
                pkgs += pkg
            }
        }
        return pkgs
    }

    /** Extracts current foreground resumed package from `dumpsys activity activities`. */
    fun parseResumedPackage(activitiesDump: String): String? {
        val r = Regex("""(?:topResumedActivity|mResumedActivity|ResumedActivity)[:=].*?\s([a-zA-Z0-9._]+)/""")
        return r.find(activitiesDump)?.groupValues?.get(1)
    }

    /**
     * Adaptive backoff for the screen-off Doze watchdog (3m -> 10m -> 20m -> 30m).
     * Cuts overnight Shizuku wakeups by ~10x while still catching immediate drops quickly.
     */
    fun nextWatchdogDelayMs(consecutiveStableDeepChecks: Int): Long = when {
        consecutiveStableDeepChecks <= 0 -> 3 * 60_000L
        consecutiveStableDeepChecks == 1 -> 10 * 60_000L
        consecutiveStableDeepChecks == 2 -> 20 * 60_000L
        else -> 30 * 60_000L
    }

    /**
     * Pure-Kotlin policy deciding whether Deep Doze should be actively enforced right now.
     */
    fun shouldEnforceDeepDoze(
        enabled: Boolean,
        keepOnScreenOn: Boolean,
        allowWhileCharging: Boolean,
        screenInteractive: Boolean,
        charging: Boolean,
        inActiveCall: Boolean,
        manuallyPaused: Boolean,
    ): Boolean {
        if (!enabled || inActiveCall || manuallyPaused) return false
        if (charging && !allowWhileCharging) return false
        if (screenInteractive && !keepOnScreenOn) return false
        return true
    }

    /**
     * Circuit-breaker backoff after repeated failed enforcement attempts so hostile ROMs
     * never trigger a battery-draining retry loop.
     */
    fun enforceBackoffMs(consecutiveFailures: Int): Long = when {
        consecutiveFailures <= 0 -> 0L
        consecutiveFailures == 1 -> 5_000L
        consecutiveFailures == 2 -> 15_000L
        consecutiveFailures == 3 -> 60_000L
        else -> 300_000L
    }

    /**
     * Exponential backoff for one-shot service recovery after Recents swipes / OEM kills.
     * Prevents a hostile ROM from ever causing a battery-draining restart loop.
     */
    fun recoveryDelayMs(rapidKillCount: Int): Long = when {
        rapidKillCount <= 0 -> 2_000L
        rapidKillCount == 1 -> 10_000L
        rapidKillCount == 2 -> 30_000L
        else -> 60_000L
    }

    /** Builds a batched shell command to force-stop multiple packages in one shell invocation. */
    fun buildBatchForceStopCommand(packages: Collection<String>): String =
        packages.distinct().joinToString("; ") { "am force-stop ${AppControlCodec.quote(it)}" }

    /**
     * Builds a batched shell command to strictly enforce restrictions on packages:
     * restricted standby bucket, remove Doze whitelist exemption, block WAKE_LOCK, and force-stop.
     */
    fun buildBatchEnforceCommand(packages: Collection<String>, blockWakeLock: Boolean = true): String =
        packages.distinct().joinToString("; ") { pkg ->
            val p = AppControlCodec.quote(pkg)
            buildString {
                append("am set-standby-bucket $p restricted; ")
                append("dumpsys deviceidle whitelist -${AppControlCodec.quote(pkg)}; ")
                if (blockWakeLock) {
                    append("cmd appops set $p WAKE_LOCK ignore; ")
                    append("cmd appops set --user 0 $p WAKE_LOCK ignore; ")
                }
                append("am force-stop $p")
            }
        }
}

/**
 * Shizuku-backed EnforceDoze + Comatose+ controller.
 * - Enables Deep Doze and disables Light Doze preemption while Force Deep Doze is active
 * - Applies version-aware Doze constants (Settings.Global + DeviceConfig on API 34+) and verifies them
 * - Disables motion sensing, runs `force-idle deep`, falls back to `force-inactive; force-idle deep` & `step deep`
 * - Self-exempts our own package (burakgon/stop pattern) so aggressive OEM ROMs don't kill the watcher
 */
object DozeController {

    private const val AUTO_CLOSE_DELIM = "__ARITRABATT_RECENTS__"
    private const val RESTRICTED_CACHE_TTL_MS = 10 * 60_000L
    private const val AWK_FILTER_POWER =
        "dumpsys power | awk '/^Wake Locks: size=/{f=1;print;next} f && (/^\$/ || /^Suspend Blockers/ || /^Display Power/){exit} f{print}'"
    private const val AWK_FILTER_IDLE =
        "dumpsys deviceidle | awk '/^[[:space:]]*(Settings:|Whitelist user apps:)/{f=1;print;next} /^[[:space:]]*(inactive_to|sensing_to|locating_to|idle_after_inactive_to|motion_inactive_to|idle_to|max_idle_to|light_after_inactive_to|quick_doze_delay_to|wait_for_unlock)=/{print;next} /m(Deep|Light)?State=|mForceIdle=|mMotionEnabled=|mDeepEnabled=|mLightEnabled=/{f=0;print;next} f && (/^\$/ || /^[[:space:]]*Whitelist/ || /=/){f=0;next} f{print}'"

    @Volatile private var cachedRestricted: Set<String> = emptySet()
    @Volatile private var cachedRestrictedAtMs: Long = 0L

    fun invalidateRestrictedCache() {
        cachedRestrictedAtMs = 0L
    }

    suspend fun queryState(): DeviceIdleSnapshot = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext DeviceIdleSnapshot()
        try {
            val filtered = ShizukuShell.capture(AWK_FILTER_IDLE).stdout
            if (filtered.contains("State=")) {
                DozeParser.parseDeviceIdle(filtered)
            } else {
                DozeParser.parseDeviceIdle(ShizukuShell.capture("dumpsys deviceidle").stdout)
            }
        } catch (_: Throwable) {
            DeviceIdleSnapshot()
        }
    }

    suspend fun queryActiveWakelocks(): List<ActiveWakelockSummary> = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext emptyList()
        try {
            val out = ShizukuShell.capture(AWK_FILTER_POWER).stdout
            DozeParser.parseActiveWakelocks(out)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    suspend fun queryRecentsPackages(): Set<String> = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext emptySet()
        try {
            val out = ShizukuShell.capture("dumpsys activity recents | grep -E 'realActivity=|affinity='").stdout
            DozeParser.parseRecentsPackages(out)
        } catch (_: Throwable) {
            emptySet()
        }
    }

    /** Queries both foreground package and Recents list in a single filtered Shizuku IPC call. */
    suspend fun queryAutoCloseSnapshot(): Pair<String?, Set<String>> = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext null to emptySet()
        try {
            val cmd = "dumpsys activity activities | grep -m 3 -E 'topResumedActivity|mResumedActivity|ResumedActivity'; " +
                "echo '$AUTO_CLOSE_DELIM'; " +
                "dumpsys activity recents | grep -E 'realActivity=|affinity='"
            val out = ShizukuShell.capture(cmd).stdout
            val parts = out.split(AUTO_CLOSE_DELIM, limit = 2)
            val fg = DozeParser.parseResumedPackage(parts.getOrElse(0) { "" })
            val recents = DozeParser.parseRecentsPackages(parts.getOrElse(1) { "" })
            fg to recents
        } catch (_: Throwable) {
            null to emptySet()
        }
    }

    suspend fun queryManuallyRestrictedPackages(userId: Int = 0): Set<String> = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext emptySet()
        val now = System.currentTimeMillis()
        if (cachedRestrictedAtMs > 0L && now - cachedRestrictedAtMs < RESTRICTED_CACHE_TTL_MS) {
            return@withContext cachedRestricted
        }
        try {
            val out = ShizukuShell.capture("dumpsys appops --op RUN_ANY_IN_BACKGROUND").stdout
            pl.foxsoftware.batterywatch.data.RestrictedAppsParser.parse(out, userId).also {
                cachedRestricted = it
                cachedRestrictedAtMs = now
            }
        } catch (_: Throwable) {
            cachedRestricted
        }
    }

    /** Exempts AritraBatt from Doze & background restrictions via Shizuku (burakgon/stop pattern). */
    suspend fun selfExempt(ownPackage: String) = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext
        val p = AppControlCodec.quote(ownPackage)
        runCatching {
            ShizukuShell.run(
                "dumpsys deviceidle whitelist +$p; " +
                    "cmd appops set $p RUN_IN_BACKGROUND allow; " +
                    "cmd appops set $p RUN_ANY_IN_BACKGROUND allow; " +
                    "cmd appops set $p START_FOREGROUND allow; " +
                    "cmd appops set $p WAKE_LOCK allow; " +
                    "am set-standby-bucket $p active",
            )
        }
    }

    /** Re-enables motion sensors if a previous process kill left mMotionEnabled=false while unlocked. */
    suspend fun reenableMotionSensors() = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext
        runCatching { ShizukuShell.run("dumpsys deviceidle enable motion") }
    }

    /** Applies version-aware Doze constants (Comatose+ strategy) in a single batched call and verifies via `dumpsys deviceidle`. */
    suspend fun applyDozeConstants(sdkInt: Int = android.os.Build.VERSION.SDK_INT): Boolean = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext false
        val batched = DozeConstantsProfile.applyCommands(sdkInt).joinToString("; ")
        runCatching { ShizukuShell.run(batched) }
        kotlinx.coroutines.delay(200L)
        queryState().tunedConstantsActive
    }

    /** Removes our Doze constant overrides so the phone returns to stock OEM timings. */
    suspend fun restoreDozeConstants(sdkInt: Int = android.os.Build.VERSION.SDK_INT) = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext
        val cmd = DozeConstantsProfile.restoreCommands(sdkInt).joinToString("; ")
        runCatching { ShizukuShell.run(cmd) }
    }

    /**
     * Forces the device into Deep Doze mode (`mState=IDLE`) and blocks Light Doze preemption:
     * 1. Optionally apply Comatose+ tuned Doze constants (Settings.Global + DeviceConfig on API 34+)
     * 2. Batched command: `enable deep`, `disable light`, optional `disable motion`, `force-idle deep`
     * 3. Fallback `force-inactive; force-idle deep` (and `force-idle` if unsupported)
     * 4. If still not in `IDLE`, settle briefly and run `step deep` up to 4 times
     */
    suspend fun forceDeepDoze(
        disableMotion: Boolean,
        tuneConstants: Boolean = false,
        sdkInt: Int = android.os.Build.VERSION.SDK_INT,
    ): DeviceIdleSnapshot = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext DeviceIdleSnapshot()
        if (tuneConstants) {
            applyDozeConstants(sdkInt)
        }
        val primary = buildString {
            append("dumpsys deviceidle enable deep; ")
            append("dumpsys deviceidle disable light; ")
            if (disableMotion) append("dumpsys deviceidle disable motion; ")
            append("dumpsys deviceidle force-idle deep")
        }
        val res = runCatching { ShizukuShell.run(primary) }.getOrNull()
        if (res == null || !res.ok || res.output.contains("Unknown", ignoreCase = true)) {
            runCatching { ShizukuShell.run("dumpsys deviceidle force-idle") }
        }
        var snap = queryState()
        if (!snap.isDeepDoze) {
            val fbRes = runCatching {
                ShizukuShell.run("dumpsys deviceidle force-inactive; dumpsys deviceidle force-idle deep")
            }.getOrNull()
            if (fbRes == null || fbRes.output.contains("Unknown", ignoreCase = true)) {
                runCatching { ShizukuShell.run("dumpsys deviceidle force-idle") }
            }
            snap = queryState()
        }
        var steps = 0
        while (!snap.isDeepDoze && steps < 4) {
            if (steps == 0) kotlinx.coroutines.delay(350L)
            runCatching { ShizukuShell.run("dumpsys deviceidle step deep") }
            snap = queryState()
            steps++
        }
        snap
    }

    /**
     * Cleanly exits Forced Deep Doze and restores Light Doze + motion sensors so normal operation resumes.
     */
    suspend fun exitForcedDoze(
        reenableMotion: Boolean,
        restoreConstants: Boolean = false,
        sdkInt: Int = android.os.Build.VERSION.SDK_INT,
    ): DeviceIdleSnapshot = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext DeviceIdleSnapshot()
        val cmd = buildString {
            append("dumpsys deviceidle unforce; ")
            append("dumpsys deviceidle enable deep; ")
            append("dumpsys deviceidle enable light; ")
            if (reenableMotion) append("dumpsys deviceidle enable motion; ")
            append("dumpsys deviceidle step")
        }
        runCatching { ShizukuShell.run(cmd) }
        if (restoreConstants) {
            restoreDozeConstants(sdkInt)
        }
        queryState()
    }

    suspend fun forceStopPackagesBatch(packages: Collection<String>): Int = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission() || packages.isEmpty()) return@withContext 0
        var count = 0
        for (chunk in packages.distinct().chunked(25)) {
            val cmd = DozeParser.buildBatchForceStopCommand(chunk)
            if (runCatching { ShizukuShell.run(cmd).ok }.getOrDefault(false)) {
                count += chunk.size
            }
        }
        count
    }

    suspend fun enforceRestrictedPackagesBatch(
        packages: Collection<String>,
        blockWakeLock: Boolean = true,
    ): Int = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission() || packages.isEmpty()) return@withContext 0
        var count = 0
        for (chunk in packages.distinct().chunked(12)) {
            val cmd = DozeParser.buildBatchEnforceCommand(chunk, blockWakeLock)
            if (runCatching { ShizukuShell.run(cmd).ok }.getOrDefault(false)) {
                count += chunk.size
            }
        }
        count
    }
}
