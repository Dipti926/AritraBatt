package pl.foxsoftware.batterywatch.data

import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

/** [permission]: nazwa brakującego uprawnienia (np. DUMP); komunikat dla użytkownika buduje UI. */
class PermissionDeniedException(val permission: String) : Exception("Permission denied: $permission")

/**
 * Usługa niedostępna dla procesu aplikacji. SELinux pozwala zwykłym aplikacjom znaleźć tylko usługi
 * typu app_api_service (np. batterystats); cpuinfo jest system_api_service, więc DUMP tu nie pomaga.
 */
class ServiceUnavailableException(val service: String) : Exception("Service unavailable: $service")

/** Uruchamia polecenia jako proces aplikacji (dumpsys działa dzięki nadanemu przez adb uprawnieniu DUMP). */
object ShellRunner {

    suspend fun dumpsys(vararg args: String): String = withContext(Dispatchers.IO) {
        val out = exec(listOf("dumpsys", *args))
        // Komunikat odmowy bywa poprzedzony pustą linią lub nagłówkiem dumpsys, więc sprawdzamy kilka pierwszych linii.
        if (out.lineSequence().take(5).any { it.trimStart().startsWith("Permission Denial") }) {
            val missing = Regex("""android\.permission\.(\w+)""").find(out)?.groupValues?.get(1) ?: "?"
            throw PermissionDeniedException(missing)
        }
        if (out.lineSequence().take(5).any { it.trimStart().startsWith("Can't find service") }) {
            throw ServiceUnavailableException(args.firstOrNull() ?: "?")
        }
        out
    }

    private fun exec(cmd: List<String>): String {
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().use { it.readText() }
        p.waitFor()
        return out
    }
}

/**
 * Polecenia z uprawnieniami powłoki (uid shell) przez Shizuku.
 * Shizuku jest opcjonalne; bez niego akcje mają ścieżkę zastępczą (otwarcie ustawień).
 */
object ShizukuShell {

    const val REQUEST_CODE = 4242

    fun isRunning(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Throwable) {
        false
    }

    fun hasPermission(): Boolean = isRunning() && try {
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    fun requestPermission() {
        if (isRunning()) Shizuku.requestPermission(REQUEST_CODE)
    }

    data class Result(val exitCode: Int, val output: String) {
        val ok get() = exitCode == 0
    }

    /** Shizuku API 13 ukrywa newProcess; to jest najprostsza droga bez pisania UserService. */
    suspend fun run(command: String): Result = withContext(Dispatchers.IO) {
        check(hasPermission()) { "Shizuku is not running or has no permission" }
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java,
        )
        m.isAccessible = true
        val p = m.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
        // stdout i stderr naraz: czytane po kolei zakleszczały się przy dużym stderr
        val r = ProcessOutput.collect(p)
        Result(r.exitCode, (r.stdout + r.stderr).trim())
    }
}
