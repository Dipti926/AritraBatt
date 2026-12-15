package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.data.PermissionDeniedException
import pl.foxsoftware.batterywatch.data.PermissionSetup
import pl.foxsoftware.batterywatch.data.ProcessOutput
import pl.foxsoftware.batterywatch.data.ServiceUnavailableException
import pl.foxsoftware.batterywatch.data.ShellRunner
import java.io.File

class ShellRunnerTest {

    @Test
    fun permissionDenialAfterBlankLineIsDetected() {
        val out = "\nPermission Denial: can't dump BatteryStats from from pid=123, uid=10234 " +
            "due to missing android.permission.DUMP permission\n"
        val e = runCatching { ShellRunner.checked(out, "batterystats") }.exceptionOrNull()
        assertTrue(e is PermissionDeniedException)
        assertEquals("DUMP", (e as PermissionDeniedException).permission)
    }

    @Test
    fun missingServiceIsDetected() {
        val e = runCatching { ShellRunner.checked("Can't find service: cpuinfo\n", "cpuinfo") }.exceptionOrNull()
        assertTrue(e is ServiceUnavailableException)
        assertEquals("cpuinfo", (e as ServiceUnavailableException).service)
    }

    @Test
    fun denialDeepInTheDumpIsNotAnError() {
        // Batterystats potrafi zawierać takie słowa dalej w treści; liczą się tylko pierwsze linie
        val out = (1..10).joinToString("\n") { "Line $it" } + "\nPermission Denial: something logged\n"
        assertEquals(out, ShellRunner.checked(out, "batterystats"))
    }

    @Test(timeout = 10_000)
    fun shellCommandSurvivesShQuoting() {
        // Polecenie dla Shizuku idzie przez sh -c: każdy argument ma dotrzeć bez zmian
        val args = arrayOf("a'b", "c d", "\$HOME", "--op", "x;y")
        val cmd = ShellRunner.shellCommand("printf", "%s\\n", *args)
        val r = ProcessOutput.collect(ProcessBuilder("sh", "-c", cmd).start())
        assertEquals(0, r.exitCode)
        assertEquals(args.toList(), r.stdout.lines().dropLast(1))
    }

    @Test
    fun shizukuSetupGrantsWhatTheScriptGrants() {
        val pkg = "pl.foxsoftware.batterywatch"
        val steps = PermissionSetup.steps(pkg)
        val required = steps.filter { it.required }.map { it.label }
        assertEquals(
            listOf("DUMP", "BATTERY_STATS", "WRITE_SECURE_SETTINGS", "PACKAGE_USAGE_STATS", "GET_USAGE_STATS", "WRITE_SETTINGS"),
            required,
        )
        // Każde uprawnienie i appop ze skryptu jest też na liście Shizuku
        val script = listOf(File("../setup_permissions.sh"), File("setup_permissions.sh")).first { it.exists() }.readText()
        val fromScript = Regex("""android\.permission\.(\w+)""").findAll(script).map { it.groupValues[1] }.toSet() +
            Regex("""for op in ([A-Z_ ]+);""").find(script)!!.groupValues[1].split(" ") +
            Regex("""appops set "\${'$'}PKG" (\w+) allow""").findAll(script).map { it.groupValues[1] }
        val labels = steps.map { it.label }.toSet()
        assertTrue("brak w Shizuku: ${fromScript - labels}", labels.containsAll(fromScript))
        assertTrue(steps.first().command == "'pm' 'grant' '$pkg' 'android.permission.DUMP'")
    }
}
