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
        // Kolejność jak w setup_permissions.sh. PACKAGE_USAGE_STATS: Android 16 wymaga i uprawnienia,
        // i appopsa GET_USAGE_STATS, żeby wolno było zrzucić batterystats.
        return listOf(
            grant("DUMP", true),
            grant("BATTERY_STATS", true),
            grant("WRITE_SECURE_SETTINGS", true),
            grant("PACKAGE_USAGE_STATS", true),
            allow("GET_USAGE_STATS", true),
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
}
