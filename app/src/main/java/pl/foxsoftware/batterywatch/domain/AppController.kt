package pl.foxsoftware.batterywatch.domain

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import pl.foxsoftware.batterywatch.data.ShellRunner
import pl.foxsoftware.batterywatch.data.ShizukuShell
import kotlin.math.roundToInt

enum class QuarantinePreset(val label: String, val summary: String) {
    SOFT("Soft", "Deny background execution, keep wakelocks default, standby bucket Frequent (30)."),
    STRICT("Strict", "Deny background execution + CPU wakelocks, standby bucket Restricted (45)."),
    FREEZE("Freeze", "Strict + remove Doze exemption + force-stop running processes."),
}

data class AppProcessInfo(
    val pid: Int,
    val name: String,
    val pssMb: Double,
)

data class HeldWakelockInfo(
    val tag: String,
    val type: String,
    val durationText: String,
    val pid: Int?,
    val uid: Int?,
)

/** Live OS control state for a single package. */
data class AppControlState(
    val packageName: String,
    val uid: Int,
    val standbyBucket: Int, // 10=active, 20=working, 30=frequent, 40=rare, 45=restricted
    val runAnyInBg: String, // "allow" | "ignore" | "default"
    val runInBg: String,
    val wakeLockOp: String, // "allow" | "ignore" | "default"
    val dozeWhitelisted: Boolean,
    val suspended: Boolean,
    val stopped: Boolean,
    val totalPssMb: Double,
    val processes: List<AppProcessInfo>,
    val heldWakelocks: List<HeldWakelockInfo>,
    val hasBackup: Boolean,
    val isProtectedSystem: Boolean,
    val shizukuAvailable: Boolean,
) {
    val bgAllowed: Boolean get() = runAnyInBg != "ignore" && runAnyInBg != "deny"
    val wakeLockAllowed: Boolean get() = wakeLockOp != "ignore" && wakeLockOp != "deny"
}

/** Pure-Kotlin parsers & command builders (unit-testable on JVM). */
object AppControlCodec {

    private val protectedExact = setOf(
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.android.phone",
        "com.vivo.permissionmanager",
        "com.vivo.daemonService",
        "com.iqoo.powersaving",
        "com.google.android.gms",
        "com.google.android.gsf",
    )

    fun isProtected(pkg: String, ownPackage: String): Boolean =
        pkg == ownPackage || pkg in protectedExact

    fun parseOpMode(output: String, opName: String): String {
        val regex = Regex("""\b${Regex.escape(opName)}:\s*(\w+)""", RegexOption.IGNORE_CASE)
        return regex.find(output)?.groupValues?.get(1)?.lowercase() ?: "default"
    }

    fun parseStandbyBucket(output: String): Int {
        val num = Regex("""\b(\d{1,2})\b""").find(output.trim())?.groupValues?.get(1)?.toIntOrNull()
        if (num != null && num in 5..50) return num
        val low = output.lowercase()
        return when {
            "active" in low -> 10
            "working" in low -> 20
            "frequent" in low -> 30
            "rare" in low -> 40
            "restricted" in low -> 45
            else -> 10
        }
    }

    fun bucketName(bucket: Int): String = when {
        bucket <= 10 -> "Active"
        bucket <= 20 -> "Working"
        bucket <= 30 -> "Frequent"
        bucket <= 40 -> "Rare"
        else -> "Restricted"
    }

    fun bucketArg(bucket: Int): String = when {
        bucket <= 10 -> "active"
        bucket <= 20 -> "working_set"
        bucket <= 30 -> "frequent"
        bucket <= 40 -> "rare"
        else -> "restricted"
    }

    fun parseTotalPssMb(meminfo: String): Double {
        val m = Regex("""TOTAL\s+PSS:\s*([\d,]+)|TOTAL\s+([\d,]+)""", RegexOption.IGNORE_CASE).find(meminfo)
        val kb = m?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
            ?.replace(",", "")?.toLongOrNull() ?: return 0.0
        return kb / 1024.0
    }

    fun parseProcesses(psOut: String, pkg: String): List<AppProcessInfo> = buildList {
        for (line in psOut.lineSequence()) {
            val parts = line.trim().split(Regex("""\s+"""))
            if (parts.size < 4) continue
            val name = parts.last()
            if (name != pkg && !name.startsWith("$pkg:")) continue
            val pid = parts.getOrNull(1)?.toIntOrNull() ?: continue
            val rssKb = parts.getOrNull(4)?.toLongOrNull() ?: 0L
            add(AppProcessInfo(pid = pid, name = name, pssMb = rssKb / 1024.0))
        }
    }

    /** Parses currently held wakelocks from `dumpsys power` output for a specific UID/package. */
    fun parseHeldWakelocks(powerDump: String, targetUid: Int, targetPkg: String): List<HeldWakelockInfo> {
        val out = mutableListOf<HeldWakelockInfo>()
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
            val uidMatch = Regex("""uid=(\d+)""").find(line)?.groupValues?.get(1)?.toIntOrNull()
            val matchesTarget = (uidMatch != null && uidMatch == targetUid) || line.contains(targetPkg)
            if (!matchesTarget) continue
            val pidMatch = Regex("""pid=(\d+)""").find(line)?.groupValues?.get(1)?.toIntOrNull()
            val typeMatch = Regex("""^([A-Z_]+_WAKE_LOCK)""").find(line)?.groupValues?.get(1) ?: "WAKE_LOCK"
            val tagMatch = Regex("""'([^']+)'""").find(line)?.groupValues?.get(1) ?: line.take(40)
            val durMatch = Regex("""acq=([^\s)]+)""").find(line)?.groupValues?.get(1) ?: "active"
            out += HeldWakelockInfo(
                tag = tagMatch,
                type = typeMatch.replace('_', ' '),
                durationText = durMatch.removePrefix("-").removePrefix("+"),
                pid = pidMatch,
                uid = uidMatch,
            )
        }
        return out
    }

    fun presetCommands(pkg: String, preset: QuarantinePreset): String {
        val p = quote(pkg)
        return when (preset) {
            QuarantinePreset.SOFT ->
                "cmd appops set $p RUN_ANY_IN_BACKGROUND ignore; " +
                    "am set-standby-bucket $p frequent"
            QuarantinePreset.STRICT ->
                "cmd appops set $p RUN_ANY_IN_BACKGROUND ignore; " +
                    "cmd appops set $p RUN_IN_BACKGROUND ignore; " +
                    "cmd appops set $p WAKE_LOCK ignore; " +
                    "am set-standby-bucket $p restricted"
            QuarantinePreset.FREEZE ->
                "cmd appops set $p RUN_ANY_IN_BACKGROUND ignore; " +
                    "cmd appops set $p RUN_IN_BACKGROUND ignore; " +
                    "cmd appops set $p WAKE_LOCK ignore; " +
                    "am set-standby-bucket $p restricted; " +
                    "dumpsys deviceidle whitelist -$p; " +
                    "am force-stop $p"
        }
    }

    fun restoreCommand(
        pkg: String,
        oldBucket: Int,
        oldRunAny: String,
        oldRunIn: String,
        oldWakeLock: String,
        wasWhitelisted: Boolean,
    ): String {
        val p = quote(pkg)
        val wl = if (wasWhitelisted) "+$pkg" else "-$pkg"
        return "cmd appops set $p RUN_ANY_IN_BACKGROUND ${quote(oldRunAny)}; " +
            "cmd appops set $p RUN_IN_BACKGROUND ${quote(oldRunIn)}; " +
            "cmd appops set $p WAKE_LOCK ${quote(oldWakeLock)}; " +
            "am set-standby-bucket $p ${bucketArg(oldBucket)}; " +
            "dumpsys deviceidle whitelist ${quote(wl)}; " +
            "pm unsuspend $p"
    }

    fun quote(arg: String): String = "'" + arg.replace("'", "'\\''") + "'"
}

/**
 * Elevated per-app control manager backed by Shizuku shell UID.
 * Saves original pre-quarantine defaults before modifying any app so everything is 1-tap reversible.
 */
class AppController(private val context: Context) {

    private val backupPrefs = context.getSharedPreferences("app_quarantine_backups", Context.MODE_PRIVATE)

    suspend fun inspect(pkg: String, uid: Int): AppControlState = withContext(Dispatchers.IO) {
        val shizuku = ShizukuShell.hasPermission()
        val protectedSys = AppControlCodec.isProtected(pkg, context.packageName)
        if (!shizuku) {
            return@withContext AppControlState(
                packageName = pkg,
                uid = uid,
                standbyBucket = 10,
                runAnyInBg = "default",
                runInBg = "default",
                wakeLockOp = "default",
                dozeWhitelisted = false,
                suspended = false,
                stopped = false,
                totalPssMb = 0.0,
                processes = emptyList(),
                heldWakelocks = emptyList(),
                hasBackup = backupPrefs.contains(pkg),
                isProtectedSystem = protectedSys,
                shizukuAvailable = false,
            )
        }

        val p = AppControlCodec.quote(pkg)
        val bucketOut = runSafe("am get-standby-bucket $p")
        val opsAny = runSafe("cmd appops get $p RUN_ANY_IN_BACKGROUND")
        val opsAnyUid = runSafe("cmd appops get --uid $uid RUN_ANY_IN_BACKGROUND")
        val opsIn = runSafe("cmd appops get $p RUN_IN_BACKGROUND")
        val opsWl = runSafe("cmd appops get $p WAKE_LOCK")
        val opsWlUid = runSafe("cmd appops get --uid $uid WAKE_LOCK")
        val wlDump = runSafe("dumpsys deviceidle whitelist")
        val memOut = runSafe("dumpsys meminfo $p")
        val psOut = runSafe("ps -A -o USER,PID,PPID,VSZ,RSS,NAME | grep -F $p")
        val powerOut = runSafe("dumpsys power")
        val pkgDump = runSafe("dumpsys package $p")
        val isSuspended = pkgDump.contains("suspended=true")
        val isStopped = pkgDump.contains("stopped=true")

        val pssMb = AppControlCodec.parseTotalPssMb(memOut)
        val procs = AppControlCodec.parseProcesses(psOut, pkg)
        val held = AppControlCodec.parseHeldWakelocks(powerOut, uid, pkg)

        val anyModePkg = AppControlCodec.parseOpMode(opsAny, "RUN_ANY_IN_BACKGROUND")
        val anyModeUid = AppControlCodec.parseOpMode(opsAnyUid, "RUN_ANY_IN_BACKGROUND")
        val resolvedRunAny = if (anyModePkg == "ignore" || anyModePkg == "deny" || anyModeUid == "ignore" || anyModeUid == "deny") {
            "ignore"
        } else if (anyModePkg != "default") anyModePkg else anyModeUid

        val wlModePkg = AppControlCodec.parseOpMode(opsWl, "WAKE_LOCK")
        val wlModeUid = AppControlCodec.parseOpMode(opsWlUid, "WAKE_LOCK")
        val resolvedWl = if (wlModePkg == "ignore" || wlModePkg == "deny" || wlModeUid == "ignore" || wlModeUid == "deny") {
            "ignore"
        } else if (wlModePkg != "default") wlModePkg else wlModeUid

        AppControlState(
            packageName = pkg,
            uid = uid,
            standbyBucket = AppControlCodec.parseStandbyBucket(bucketOut),
            runAnyInBg = resolvedRunAny,
            runInBg = AppControlCodec.parseOpMode(opsIn, "RUN_IN_BACKGROUND"),
            wakeLockOp = resolvedWl,
            dozeWhitelisted = wlDump.lineSequence().any { it.contains(",$pkg,") || it.trim().endsWith(",$pkg") },
            suspended = isSuspended,
            stopped = isStopped,
            totalPssMb = (pssMb * 10.0).roundToInt() / 10.0,
            processes = procs,
            heldWakelocks = held,
            hasBackup = backupPrefs.contains(pkg),
            isProtectedSystem = protectedSys,
            shizukuAvailable = true,
        )
    }

    private suspend fun saveBackupIfMissing(state: AppControlState) {
        if (backupPrefs.contains(state.packageName)) return
        val json = JSONObject()
            .put("bucket", state.standbyBucket)
            .put("runAny", state.runAnyInBg)
            .put("runIn", state.runInBg)
            .put("wl", state.wakeLockOp)
            .put("doze", state.dozeWhitelisted)
        backupPrefs.edit().putString(state.packageName, json.toString()).apply()
    }

    suspend fun applyPreset(state: AppControlState, preset: QuarantinePreset): String {
        if (!ShizukuShell.hasPermission()) return "Shizuku permission required"
        if (state.isProtectedSystem && preset != QuarantinePreset.SOFT) {
            return "${state.packageName} is a protected system app"
        }
        saveBackupIfMissing(state)
        val p = AppControlCodec.quote(state.packageName)
        val uidCmd = if (state.uid >= 10_000) "--uid ${state.uid}" else ""
        val extraCmd = buildString {
            append("cmd appops set --user 0 $p RUN_ANY_IN_BACKGROUND ignore; ")
            if (uidCmd.isNotEmpty()) append("cmd appops set $uidCmd RUN_ANY_IN_BACKGROUND ignore; ")
            if (preset == QuarantinePreset.STRICT || preset == QuarantinePreset.FREEZE) {
                append("cmd appops set --user 0 $p WAKE_LOCK ignore; ")
                if (uidCmd.isNotEmpty()) append("cmd appops set $uidCmd WAKE_LOCK ignore; ")
                append("appops set $p WAKE_LOCK ignore; ")
                append("dumpsys deviceidle whitelist -${AppControlCodec.quote(state.packageName)}; ")
                append("am force-stop $p")
            }
        }
        val r = ShizukuShell.run(AppControlCodec.presetCommands(state.packageName, preset) + "; " + extraCmd)
        pl.foxsoftware.batterywatch.data.DozePrefs(context).setEnforcedRestrictedPackage(state.packageName, true)
        pl.foxsoftware.batterywatch.doze.EnforceDozeService.sync(context)
        return if (r.ok || r.output.isBlank()) "Applied ${preset.label} preset to ${state.packageName}" else "Failed: ${r.output.take(120)}"
    }

    suspend fun setStandbyBucket(state: AppControlState, bucket: Int): String {
        if (!ShizukuShell.hasPermission()) return "Shizuku permission required"
        saveBackupIfMissing(state)
        val p = AppControlCodec.quote(state.packageName)
        val r = ShizukuShell.run("am set-standby-bucket $p ${AppControlCodec.bucketArg(bucket)}")
        if (bucket >= 40) {
            pl.foxsoftware.batterywatch.data.DozePrefs(context).setEnforcedRestrictedPackage(state.packageName, true)
            pl.foxsoftware.batterywatch.doze.EnforceDozeService.sync(context)
        } else if (bucket <= 20 && state.bgAllowed && state.wakeLockAllowed) {
            pl.foxsoftware.batterywatch.data.DozePrefs(context).setEnforcedRestrictedPackage(state.packageName, false)
        }
        return if (r.ok) "Standby bucket → ${AppControlCodec.bucketName(bucket)}" else "Failed: ${r.output.take(120)}"
    }

    suspend fun setBackgroundAllowed(state: AppControlState, allow: Boolean): String {
        if (!ShizukuShell.hasPermission()) return "Shizuku permission required"
        saveBackupIfMissing(state)
        val mode = if (allow) "allow" else "ignore"
        val p = AppControlCodec.quote(state.packageName)
        // Enforce at package, user-0, and UID scopes for Android 14–17 / OriginOS 7.
        val cmd = buildString {
            append("cmd appops set $p RUN_ANY_IN_BACKGROUND $mode; ")
            append("cmd appops set --user 0 $p RUN_ANY_IN_BACKGROUND $mode; ")
            if (state.uid >= 10_000) append("cmd appops set --uid ${state.uid} RUN_ANY_IN_BACKGROUND $mode; ")
            append("cmd appops set $p RUN_IN_BACKGROUND $mode; ")
            append("appops set $p RUN_ANY_IN_BACKGROUND $mode")
            if (!allow) {
                append("; am set-standby-bucket $p restricted")
                append("; dumpsys deviceidle whitelist -${AppControlCodec.quote(state.packageName)}")
            }
        }
        val r = ShizukuShell.run(cmd)
        val dozePrefs = pl.foxsoftware.batterywatch.data.DozePrefs(context)
        if (!allow) {
            dozePrefs.setEnforcedRestrictedPackage(state.packageName, true)
            pl.foxsoftware.batterywatch.doze.EnforceDozeService.sync(context)
        } else if (state.wakeLockAllowed) {
            dozePrefs.setEnforcedRestrictedPackage(state.packageName, false)
        }
        return if (r.ok || r.output.isBlank()) {
            "Background execution ${if (allow) "allowed" else "restricted"} ($mode)"
        } else {
            "Updated ($mode): ${r.output.take(100)}"
        }
    }

    suspend fun setWakeLockAllowed(state: AppControlState, allow: Boolean): String {
        if (!ShizukuShell.hasPermission()) return "Shizuku permission required"
        saveBackupIfMissing(state)
        val mode = if (allow) "allow" else "ignore"
        val p = AppControlCodec.quote(state.packageName)
        // Set WAKE_LOCK at package, user-0, UID, and legacy appops levels.
        // OriginOS 7 / Android 14-17 often checks UID mode and ignores package-only changes.
        val cmd = buildString {
            append("cmd appops set $p WAKE_LOCK $mode; ")
            append("cmd appops set --user 0 $p WAKE_LOCK $mode; ")
            if (state.uid >= 10_000) append("cmd appops set --uid ${state.uid} WAKE_LOCK $mode; ")
            append("appops set $p WAKE_LOCK $mode")
        }
        val r = ShizukuShell.run(cmd)
        val dozePrefs = pl.foxsoftware.batterywatch.data.DozePrefs(context)
        if (!allow) {
            dozePrefs.setEnforcedRestrictedPackage(state.packageName, true)
            pl.foxsoftware.batterywatch.doze.EnforceDozeService.sync(context)
        } else if (state.bgAllowed) {
            dozePrefs.setEnforcedRestrictedPackage(state.packageName, false)
        }
        return if (r.ok || r.output.isBlank()) {
            "CPU wakelocks ${if (allow) "allowed" else "blocked"} (WAKE_LOCK=$mode)"
        } else {
            "Result (WAKE_LOCK=$mode): ${r.output.take(120)}"
        }
    }

    suspend fun setDozeWhitelisted(state: AppControlState, whitelisted: Boolean): String {
        if (!ShizukuShell.hasPermission()) return "Shizuku permission required"
        saveBackupIfMissing(state)
        val flag = if (whitelisted) "+${state.packageName}" else "-${state.packageName}"
        val r = ShizukuShell.run(ShellRunner.shellCommand("dumpsys", "deviceidle", "whitelist", flag))
        return if (r.ok) "Doze exemption ${if (whitelisted) "enabled" else "removed"}" else "Failed: ${r.output.take(120)}"
    }

    suspend fun setSuspended(state: AppControlState, suspend: Boolean): String {
        if (!ShizukuShell.hasPermission()) return "Shizuku permission required"
        if (state.isProtectedSystem && suspend) return "${state.packageName} is a protected system app"
        saveBackupIfMissing(state)
        val cmd = if (suspend) "suspend" else "unsuspend"
        val r = ShizukuShell.run("pm $cmd ${AppControlCodec.quote(state.packageName)}")
        return if (r.ok) "${if (suspend) "Suspended" else "Unsuspended"} ${state.packageName}" else "Failed: ${r.output.take(120)}"
    }

    suspend fun forceStop(pkg: String): String {
        if (!ShizukuShell.hasPermission()) return "Shizuku permission required"
        val r = ShizukuShell.run("am force-stop ${AppControlCodec.quote(pkg)}")
        return if (r.ok) "Force stopped $pkg" else "Failed: ${r.output.take(120)}"
    }

    suspend fun restoreDefaults(pkg: String, uid: Int = 0): String {
        if (!ShizukuShell.hasPermission()) return "Shizuku permission required"
        val raw = backupPrefs.getString(pkg, null) ?: return "No saved backup for $pkg"
        val j = JSONObject(raw)
        val oldWl = j.optString("wl", "allow")
        val oldAny = j.optString("runAny", "allow")
        val p = AppControlCodec.quote(pkg)
        val cmd = AppControlCodec.restoreCommand(
            pkg = pkg,
            oldBucket = j.optInt("bucket", 10),
            oldRunAny = oldAny,
            oldRunIn = j.optString("runIn", "allow"),
            oldWakeLock = oldWl,
            wasWhitelisted = j.optBoolean("doze", false),
        ) + "; cmd appops set --user 0 $p WAKE_LOCK ${AppControlCodec.quote(oldWl)}; " +
            "cmd appops set --user 0 $p RUN_ANY_IN_BACKGROUND ${AppControlCodec.quote(oldAny)}" +
            if (uid >= 10_000) "; cmd appops set --uid $uid WAKE_LOCK ${AppControlCodec.quote(oldWl)}; cmd appops set --uid $uid RUN_ANY_IN_BACKGROUND ${AppControlCodec.quote(oldAny)}" else ""
        val r = ShizukuShell.run(cmd)
        if (r.ok || r.output.isBlank()) {
            backupPrefs.edit().remove(pkg).apply()
            pl.foxsoftware.batterywatch.data.DozePrefs(context).setEnforcedRestrictedPackage(pkg, false)
            return "Restored pre-quarantine defaults for $pkg"
        }
        return "Restore failed: ${r.output.take(120)}"
    }

    private suspend fun runSafe(cmd: String): String = try {
        ShizukuShell.capture(cmd).stdout
    } catch (_: Throwable) {
        ""
    }
}
