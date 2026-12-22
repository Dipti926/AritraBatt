package pl.foxsoftware.batterywatch.data

import android.content.pm.PackageManager
import kotlinx.coroutines.CancellationException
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

/**
 * Uruchamia polecenia jako proces aplikacji (dumpsys działa dzięki nadanemu przez adb uprawnieniu DUMP).
 * Bez DUMP, gdy działa Shizuku z naszą zgodą, ten sam dumpsys idzie przez Shizuku jako uid shell,
 * który ma DUMP zawsze. Dzięki temu Diagnoza działa bez komputera (Shizuku przez Debugowanie bezprzewodowe).
 */
object ShellRunner {

    suspend fun dumpsys(vararg args: String): String = withContext(Dispatchers.IO) {
        val service = args.firstOrNull() ?: "?"
        try {
            val out = checked(exec(listOf("dumpsys", *args)), service)
            if (out.isBlank() || out.trimStart().startsWith("Error ")) {
                viaShizuku(args, service) ?: out
            } else {
                out
            }
        } catch (e: PermissionDeniedException) {
            viaShizuku(args, service) ?: throw e
        } catch (e: ServiceUnavailableException) {
            viaShizuku(args, service) ?: throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            viaShizuku(args, service) ?: throw e
        }
    }

    /** null, gdy Shizuku niedostępne albo i tak odmówiło: wtedy zgłaszamy pierwotny błąd. */
    private suspend fun viaShizuku(args: Array<out String>, service: String): String? {
        if (!ShizukuShell.hasPermission()) return null
        return try {
            val r = ShizukuShell.capture(shellCommand("dumpsys", *args))
            checked(r.stdout, service).takeIf { it.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Rzuca, gdy wyjście to odmowa dostępu albo brak usługi. Komunikat bywa poprzedzony pustą linią
     * lub nagłówkiem dumpsys, więc sprawdzamy kilka pierwszych linii.
     */
    fun checked(out: String, service: String): String {
        val head = out.lineSequence().take(5).map { it.trimStart() }.toList()
        if (head.any { it.startsWith("Permission Denial") }) {
            val missing = Regex("""android\.permission\.(\w+)""").find(out)?.groupValues?.get(1) ?: "?"
            throw PermissionDeniedException(missing)
        }
        if (head.any { it.startsWith("Can't find service") }) throw ServiceUnavailableException(service)
        return out
    }

    /** Argumenty w pojedynczych cudzysłowach, żeby powłoka (sh -c w Shizuku) niczego nie interpretowała. */
    fun shellCommand(vararg parts: String): String =
        parts.joinToString(" ") { "'" + it.replace("'", "'\\''") + "'" }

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

    suspend fun run(command: String): Result {
        val r = capture(command)
        return Result(r.exitCode, (r.stdout + r.stderr).trim())
    }

    /**
     * Jak [run], ale stdout osobno i bez przycinania: do parsowania dużych wyjść (dumpsys batterystats).
     * Shizuku API 13 ukrywa newProcess; to jest najprostsza droga bez pisania UserService.
     */
    suspend fun capture(command: String): ProcessOutput.Collected = withContext(Dispatchers.IO) {
        check(hasPermission()) { "Shizuku is not running or has no permission" }
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java,
        )
        m.isAccessible = true
        val p = m.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
        // stdout i stderr naraz: czytane po kolei zakleszczały się przy dużym stderr
        ProcessOutput.collect(p)
    }
}
