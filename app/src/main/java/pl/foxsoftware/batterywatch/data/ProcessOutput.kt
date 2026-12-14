package pl.foxsoftware.batterywatch.data

import java.io.IOException
import kotlin.concurrent.thread

/** Czysty Kotlin, bez Androida: testowany w ProcessOutputTest. */
object ProcessOutput {

    data class Collected(val exitCode: Int, val stdout: String, val stderr: String)

    /**
     * Czyta stdout i stderr procesu jednocześnie i czeka na jego koniec.
     *
     * Czytanie najpierw całego stdout, a potem stderr zakleszcza się, gdy proces zapisze na stderr więcej,
     * niż mieści bufor potoku (~64 KB): proces czeka, aż ktoś opróżni stderr, a my czekamy na koniec stdout.
     * Dlatego stderr opróżnia osobny wątek. Stdin zamykamy od razu, żeby polecenie czytające wejście
     * dostało EOF zamiast czekać w nieskończoność.
     */
    fun collect(p: Process): Collected {
        runCatching { p.outputStream.close() }
        var stderr = ""
        val drain = thread(name = "process-stderr", isDaemon = true) {
            stderr = try {
                p.errorStream.bufferedReader().use { it.readText() }
            } catch (_: IOException) {
                ""
            }
        }
        val stdout = try {
            p.inputStream.bufferedReader().use { it.readText() }
        } catch (_: IOException) {
            ""
        }
        val code = p.waitFor()
        // join() gwarantuje, że widzimy wartość zapisaną przez wątek
        drain.join()
        return Collected(code, stdout, stderr)
    }
}
