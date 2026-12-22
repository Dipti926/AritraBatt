package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.domain.AppControlCodec
import pl.foxsoftware.batterywatch.domain.QuarantinePreset

class AppControlCodecTest {

    @Test
    fun parsesAppOpsAndStandbyBuckets() {
        assertEquals("ignore", AppControlCodec.parseOpMode("RUN_ANY_IN_BACKGROUND: ignore", "RUN_ANY_IN_BACKGROUND"))
        assertEquals("allow", AppControlCodec.parseOpMode("Uid mode: COARSE_LOCATION: foreground\nWAKE_LOCK: allow; time=+5m", "WAKE_LOCK"))
        assertEquals(45, AppControlCodec.parseStandbyBucket("45"))
        assertEquals(30, AppControlCodec.parseStandbyBucket("frequent"))
        assertEquals("Restricted", AppControlCodec.bucketName(45))
    }

    @Test
    fun parsesCurrentlyHeldWakelocksFromPowerDump() {
        val powerDump = """
            POWER MANAGER (dumpsys power)
            Wake Locks: size=2
              PARTIAL_WAKE_LOCK              'IqooSecure:ReleasableService' ACQ=-1m1s123ms (uid=10123 pid=11221)
              PARTIAL_WAKE_LOCK              'OtherApp:Lock' ACQ=-10s (uid=10999 pid=4567)
            Suspend Blockers: size=1
        """.trimIndent()
        val list = AppControlCodec.parseHeldWakelocks(powerDump, targetUid = 10123, targetPkg = "com.vivo.imanager")
        assertEquals(1, list.size)
        assertEquals("IqooSecure:ReleasableService", list.first().tag)
        assertEquals(11221, list.first().pid)
    }

    @Test
    fun buildsPresetAndRestoreCommandsSafely() {
        val strict = AppControlCodec.presetCommands("com.example.app", QuarantinePreset.STRICT)
        assertTrue(strict.contains("RUN_ANY_IN_BACKGROUND ignore"))
        assertTrue(strict.contains("WAKE_LOCK ignore"))
        assertTrue(strict.contains("restricted"))

        val freeze = AppControlCodec.presetCommands("com.example.app", QuarantinePreset.FREEZE)
        assertTrue(freeze.contains("deviceidle whitelist"))
        assertTrue(freeze.contains("am force-stop"))

        val restore = AppControlCodec.restoreCommand("com.example.app", 10, "allow", "allow", "allow", true)
        assertTrue(restore.contains("active"))
        assertTrue(restore.contains("pm unsuspend"))

        assertTrue(AppControlCodec.isProtected("com.android.systemui", "pl.foxsoftware.batterywatch"))
        assertFalse(AppControlCodec.isProtected("com.example.app", "pl.foxsoftware.batterywatch"))
    }
}
