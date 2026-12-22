package pl.foxsoftware.batterywatch.data

import kotlinx.coroutines.CancellationException

/**
 * To samo co setup_permissions.sh, ale z telefonu: polecenia idą przez Shizuku jako uid shell,
 * czyli z tymi samymi prawami co `adb shell`. Nadane uprawnienia zostają po wyłączeniu Shizuku
 * i po restarcie, tak jak po skrypcie.
 */
object PermissionSetup {

    /** [required]: bez niego Diagnoza albo akcje na ustawieniach nie działają (jak ✗ w skrypcie, a nie •). */
    data class Step(val label: String, val command: String, val required: Boolean)

    fun steps(pkg: String): List<Step> {
        fun grant(perm: String, required: Boolean) =
            Step(perm, ShellRunner.shellCommand("pm", "grant", pkg, "android.permission.$perm"), required)
        fun allow(op: String, required: Boolean) =
            Step(op, ShellRunner.shellCommand("appops", "set", pkg, op, "allow"), required)
        // OriginOS 7 / vivo / iQOO (Android 16–17) may ignore `pm grant PACKAGE_USAGE_STATS`
        // for sideloaded apps while still honoring `appops set GET_USAGE_STATS allow`.
        return listOf(
            grant("DUMP", true),
            grant("BATTERY_STATS", true),
            grant("WRITE_SECURE_SETTINGS", true),
            grant("PACKAGE_USAGE_STATS", true),
            allow("GET_USAGE_STATS", true),
            Step(
                "GET_USAGE_STATS (user 0)",
                ShellRunner.shellCommand("cmd", "appops", "set", "--user", "0", pkg, "GET_USAGE_STATS", "allow"),
                false,
            ),
            allow("WRITE_SETTINGS", true),
            grant("POST_NOTIFICATIONS", false),
            Step("deviceidle whitelist", ShellRunner.shellCommand("dumpsys", "deviceidle", "whitelist", "+$pkg"), false),
            grant("INTERACT_ACROSS_USERS", false),
            allow("SYSTEM_ALERT_WINDOW", false),
        )
    }

    /**
     * Wymaga działającego Shizuku z naszą zgodą ([ShizukuShell.hasPermission]).
     * Zwraca kroki, których polecenie się nie powiodło; o wyniku i tak decyduje ponowny odczyt uprawnień.
     */
    suspend fun grantViaShizuku(pkg: String): List<Step> = steps(pkg).filterNot { step ->
        try {
            ShizukuShell.run(step.command).ok
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    /** Verifies whether `GET_USAGE_STATS` is actually allowed via shell appops output. */
    suspend fun isUsageOpAllowedViaShizuku(pkg: String): Boolean = try {
        if (!ShizukuShell.hasPermission()) false
        else {
            val r = ShizukuShell.run(ShellRunner.shellCommand("appops", "get", pkg, "GET_USAGE_STATS"))
            r.output.contains("allow", ignoreCase = true)
        }
    } catch (_: Throwable) {
        false
    }
}
