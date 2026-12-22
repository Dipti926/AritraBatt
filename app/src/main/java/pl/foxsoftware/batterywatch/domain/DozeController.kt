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
        val deep = Regex("""mState=([A-Z_]+)""").find(output)?.groupValues?.get(1) ?: "UNKNOWN"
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

    /**
     * Forces the device into Deep Doze mode (`mState=IDLE`) following EnforceDoze's strategy:
     * 1. Optionally disable motion sensing (`dumpsys deviceidle disable motion`)
     * 2. Run `dumpsys deviceidle force-idle deep` (fallback to `dumpsys deviceidle force-idle`)
     */
    suspend fun forceDeepDoze(disableMotion: Boolean): DeviceIdleSnapshot = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext DeviceIdleSnapshot()
        if (disableMotion) {
            runCatching { ShizukuShell.run("dumpsys deviceidle disable motion") }
        }
        val res = runCatching { ShizukuShell.run("dumpsys deviceidle force-idle deep") }.getOrNull()
        if (res == null || !res.ok || res.output.contains("Unknown", ignoreCase = true)) {
            runCatching { ShizukuShell.run("dumpsys deviceidle force-idle") }
        }
        queryState()
    }

    /**
     * Cleanly exits Forced Deep Doze on screen wake so notifications and network resume immediately.
     */
    suspend fun exitForcedDoze(reenableMotion: Boolean): DeviceIdleSnapshot = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext DeviceIdleSnapshot()
        runCatching { ShizukuShell.run("dumpsys deviceidle unforce") }
        if (reenableMotion) {
            runCatching { ShizukuShell.run("dumpsys deviceidle enable motion") }
        }
        runCatching { ShizukuShell.run("dumpsys deviceidle step") }
        queryState()
    }

    suspend fun forceStopPackage(pkg: String): Boolean = withContext(Dispatchers.IO) {
        if (!ShizukuShell.hasPermission()) return@withContext false
        runCatching { ShizukuShell.run("am force-stop ${AppControlCodec.quote(pkg)}").ok }.getOrDefault(false)
    }
}
