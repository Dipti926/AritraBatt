package pl.foxsoftware.batterywatch.domain

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.foxsoftware.batterywatch.data.ShizukuShell

data class DeviceIdleSnapshot(
    val deepState: String = "UNKNOWN", // ACTIVE, INACTIVE, IDLE_PENDING, SENSING, LOCATING, IDLE, IDLE_MAINTENANCE
    val lightState: String = "UNKNOWN",
    val forceIdle: Boolean = false,
    val motionEnabled: Boolean? = null,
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
 * Pure-Kotlin parser for `dumpsys deviceidle`, `dumpsys power` active wakelocks,
 * and `dumpsys activity recents` (modeled after Akylas/EnforceDoze).
 */
object DozeParser {

    fun parseDeviceIdle(output: String): DeviceIdleSnapshot {
        val deep = Regex("""m(?:Deep)?State=([A-Z_]+)""").find(output)?.groupValues?.get(1) ?: "UNKNOWN"
        val light = Regex("""mLightState=([A-Z_]+)""").find(output)?.groupValues?.get(1) ?: "UNKNOWN"
        val forced = Regex("""mForceIdle=(true|false)""").find(output)?.groupValues?.get(1)?.toBooleanStrictOrNull() ?: false
        val motion = Regex("""mMotionEnabled=(true|false)""").find(output)?.groupValues?.get(1)?.toBooleanStrictOrNull()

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
 * Shizuku-backed EnforceDoze controller (inspired by https://github.com/Akylas/EnforceDoze).
 * Forces Deep Doze immediately after screen-off (or delay) and restores normal state cleanly on wake.
 */
object DozeController {

    suspend fun queryState(): DeviceIdleSnapshot = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext DeviceIdleSnapshot()
        try {
            DozeParser.parseDeviceIdle(ShizukuShell.capture("dumpsys deviceidle").stdout)
        } catch (_: Throwable) {
            DeviceIdleSnapshot()
        }
    }

    suspend fun queryActiveWakelocks(): List<ActiveWakelockSummary> = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext emptyList()
        try {
            DozeParser.parseActiveWakelocks(ShizukuShell.capture("dumpsys power").stdout)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    suspend fun queryRecentsPackages(): Set<String> = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext emptySet()
        try {
            DozeParser.parseRecentsPackages(ShizukuShell.capture("dumpsys activity recents").stdout)
        } catch (_: Throwable) {
            emptySet()
        }
    }

    suspend fun queryForegroundPackage(): String? = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext null
        try {
            DozeParser.parseResumedPackage(ShizukuShell.capture("dumpsys activity activities").stdout)
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun queryManuallyRestrictedPackages(userId: Int = 0): Set<String> = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext emptySet()
        try {
            val out = ShizukuShell.capture("dumpsys appops --op RUN_ANY_IN_BACKGROUND").stdout
            pl.foxsoftware.batterywatch.data.RestrictedAppsParser.parse(out, userId)
        } catch (_: Throwable) {
            emptySet()
        }
    }

    /**
     * Forces the device into Deep Doze mode (`mState=IDLE`) following EnforceDoze's strategy:
     * 1. Ensure Deep Doze is enabled (`dumpsys deviceidle enable deep`)
     * 2. Optionally disable motion sensing (`dumpsys deviceidle disable motion`)
     * 3. Run `dumpsys deviceidle force-idle deep` (fallback to `dumpsys deviceidle force-idle`)
     * 4. If not yet `IDLE`, step/retry once after a short settle delay.
     */
    suspend fun forceDeepDoze(disableMotion: Boolean): DeviceIdleSnapshot = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext DeviceIdleSnapshot()
        val setup = buildString {
            append("dumpsys deviceidle enable deep; ")
            if (disableMotion) append("dumpsys deviceidle disable motion; ")
            append("dumpsys deviceidle force-idle deep")
        }
        val res = runCatching { ShizukuShell.run(setup) }.getOrNull()
        if (res == null || !res.ok || res.output.contains("Unknown", ignoreCase = true)) {
            runCatching { ShizukuShell.run("dumpsys deviceidle force-idle") }
        }
        var snap = queryState()
        if (!snap.isDeepDoze) {
            // Some Android 13-16 / OEM builds (e.g. OriginOS) need a brief settle + step/retry after screen-off
            kotlinx.coroutines.delay(700L)
            runCatching {
                ShizukuShell.run(
                    "dumpsys deviceidle step deep; dumpsys deviceidle step deep; dumpsys deviceidle force-idle deep",
                )
            }
            snap = queryState()
        }
        snap
    }

    /**
     * Cleanly exits Forced Deep Doze on screen wake so notifications and network resume immediately.
     */
    suspend fun exitForcedDoze(reenableMotion: Boolean): DeviceIdleSnapshot = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext DeviceIdleSnapshot()
        val cmd = buildString {
            append("dumpsys deviceidle unforce; ")
            if (reenableMotion) append("dumpsys deviceidle enable motion; ")
            append("dumpsys deviceidle step")
        }
        runCatching { ShizukuShell.run(cmd) }
        queryState()
    }

    suspend fun forceStopPackage(pkg: String): Boolean = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext false
        runCatching { ShizukuShell.run("am force-stop ${AppControlCodec.quote(pkg)}").ok }.getOrDefault(false)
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
