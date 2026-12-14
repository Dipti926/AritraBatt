package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.data.ProcessOutput

class ProcessOutputTest {

    private fun sh(script: String): Process = ProcessBuilder("sh", "-c", script).start()

    @Test(timeout = 10_000)
    fun largeStderrBeforeStdoutDoesNotDeadlock() {
        // 1 MB na stderr, zanim cokolwiek trafi na stdout: czytanie po kolei wisiało tu na zawsze
        val r = ProcessOutput.collect(sh("head -c 1048576 /dev/zero | tr '\\0' e >&2; echo done"))
        assertEquals(0, r.exitCode)
        assertEquals("done\n", r.stdout)
        assertEquals(1_048_576, r.stderr.length)
    }

    @Test(timeout = 10_000)
    fun largeStdoutAndStderrInterleaved() {
        val r = ProcessOutput.collect(
            sh("for i in $(seq 1 2000); do echo out\$i; echo err\$i >&2; done"),
        )
        assertEquals(2000, r.stdout.lines().count { it.startsWith("out") })
        assertEquals(2000, r.stderr.lines().count { it.startsWith("err") })
    }

    @Test(timeout = 10_000)
    fun exitCodeAndStderrOfFailingCommand() {
        val r = ProcessOutput.collect(sh("echo oops >&2; exit 3"))
        assertEquals(3, r.exitCode)
        assertEquals("", r.stdout)
        assertTrue(r.stderr.contains("oops"))
    }

    @Test(timeout = 10_000)
    fun commandReadingStdinGetsEof() {
        val r = ProcessOutput.collect(sh("cat; echo end"))
        assertEquals("end\n", r.stdout)
    }
}
