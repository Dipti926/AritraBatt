package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.domain.DozeParser

class DozeParserTest {

    @Test
    fun parseDeviceIdle_forcedDeepDozeAndMotionDisabledAndWhitelist() {
        val dump = """
            Settings:
              light_after_inactive_to=+5m0s0ms
            Whitelist user apps:
              com.whatsapp
              org.telegram.messenger
            Whitelist (except idle) system apps:
              com.android.providers.downloads
            mState=IDLE mLightState=OVERRIDE
            mForceIdle=true
            mMotionEnabled=false
        """.trimIndent()

        val snap = DozeParser.parseDeviceIdle(dump)
        assertEquals("IDLE", snap.deepState)
        assertEquals("OVERRIDE", snap.lightState)
        assertTrue(snap.isDeepDoze)
        assertTrue(snap.forceIdle)
        assertEquals(false, snap.motionEnabled)
        assertEquals("Forced Deep Doze", snap.modeLabel)
        assertEquals(listOf("com.whatsapp", "org.telegram.messenger"), snap.whitelistUserApps)
    }

    @Test
    fun parseDeviceIdle_lightDozeAndActive() {
        val light = DozeParser.parseDeviceIdle("mState=INACTIVE mLightState=IDLE\nmForceIdle=false\nmMotionEnabled=true")
        assertFalse(light.isDeepDoze)
        assertTrue(light.isLightDoze)
        assertEquals("Light Doze", light.modeLabel)
        assertEquals(true, light.motionEnabled)

        val awake = DozeParser.parseDeviceIdle("mState=ACTIVE mLightState=ACTIVE\nmForceIdle=false")
        assertEquals("Awake (ACTIVE)", awake.modeLabel)
    }

    @Test
    fun parseActiveWakelocks_extractsTagUidPidTypeAndDuration() {
        val power = """
            POWER MANAGER (dumpsys power)
            Wake Locks: size=2
              PARTIAL_WAKE_LOCK              'WakeLockTag' ACQ=-12m34s567ms (uid=10234 pid=4567)
              DOZE_WAKE_LOCK                 'dream:doze' ACQ=-45s10ms (uid=1000 pid=1234)
            Suspend Blockers: size=1
        """.trimIndent()

        val wls = DozeParser.parseActiveWakelocks(power)
        assertEquals(2, wls.size)
        assertEquals("WakeLockTag", wls[0].tag)
        assertEquals(10234, wls[0].uid)
        assertEquals(4567, wls[0].pid)
        assertEquals("PARTIAL_WAKE_LOCK", wls[0].type)
        assertEquals("12m34s567ms", wls[0].durationText)
        assertEquals("dream:doze", wls[1].tag)
        assertEquals(1000, wls[1].uid)
    }

    @Test
    fun parseRecentsPackages_ignoresLauncherAndExtractsRealActivityAndAffinity() {
        val recents = """
            * Recent #0: Task{111 #1 type=standard A=10123:com.instagram.android}
              affinity=10123:com.instagram.android
              realActivity=com.instagram.android/com.instagram.mainactivity.InstagramMainActivity
            * Recent #1: Task{222 #2 type=home A=10050:com.android.launcher3}
              realActivity=com.android.launcher3/.Launcher
            * Recent #2: Task{333 #3 type=standard}
              realActivity=com.google.android.youtube/.HomeActivity
        """.trimIndent()

        val pkgs = DozeParser.parseRecentsPackages(recents)
        assertTrue("com.instagram.android" in pkgs)
        assertTrue("com.google.android.youtube" in pkgs)
        assertFalse("com.android.launcher3" in pkgs)
    }

    @Test
    fun parseResumedPackage_extractsForegroundApp() {
        val activitiesEq = """
            Display #0 (activities from top to bottom):
              topResumedActivity=ActivityRecord{abc u0 com.spotify.music/.MainActivity t42}
        """.trimIndent()
        assertEquals("com.spotify.music", DozeParser.parseResumedPackage(activitiesEq))

        val activitiesColon = """
            mResumedActivity: ActivityRecord{def u0 org.mozilla.firefox/.App t99}
        """.trimIndent()
        assertEquals("org.mozilla.firefox", DozeParser.parseResumedPackage(activitiesColon))
    }

    @Test
    fun parseDeviceIdle_supportsDeepStateKey() {
        val snap = DozeParser.parseDeviceIdle("mDeepState=IDLE mLightState=OVERRIDE\nmForceIdle=true")
        assertTrue(snap.isDeepDoze)
        assertEquals("IDLE", snap.deepState)
    }

    @Test
    fun buildsBatchForceStopAndEnforceCommandsSafely() {
        val stopCmd = DozeParser.buildBatchForceStopCommand(listOf("com.example.a", "com.example.b", "com.example.a"))
        assertTrue(stopCmd.contains("am force-stop 'com.example.a'"))
        assertTrue(stopCmd.contains("am force-stop 'com.example.b'"))
        assertEquals(1, Regex("com\\.example\\.a").findAll(stopCmd).count())

        val enforceCmd = DozeParser.buildBatchEnforceCommand(listOf("com.example.c"), blockWakeLock = true)
        assertTrue(enforceCmd.contains("am set-standby-bucket 'com.example.c' restricted"))
        assertTrue(enforceCmd.contains("dumpsys deviceidle whitelist -'com.example.c'"))
        assertTrue(enforceCmd.contains("cmd appops set 'com.example.c' WAKE_LOCK ignore"))
        assertTrue(enforceCmd.contains("am force-stop 'com.example.c'"))
    }

    @Test
    fun dozeConstantsProfile_versionAwareCommandsAndDumpVerification() {
        val profile = pl.foxsoftware.batterywatch.domain.DozeConstantsProfile
        val api30 = profile.applyCommands(30)
        assertTrue(api30.single().startsWith("settings put global device_idle_constants"))

        val api33 = profile.applyCommands(33)
        assertTrue(api33.any { it.startsWith("device_config put device_idle inactive_to 0") })

        val api34 = profile.applyCommands(34)
        assertTrue(api34.any { it.startsWith("settings put global device_idle_constants") })
        assertTrue(api34.any { it.startsWith("device_config put device_idle sensing_to 0") })

        val api36 = profile.applyCommands(36)
        assertTrue(api36.any { it.startsWith("settings put global device_idle_constants") })
        assertTrue(api36.any { it.startsWith("device_config put device_idle wait_for_unlock true") })

        assertTrue(profile.EXTREME_ENTRIES["light_after_inactive_to"] != "0")
        assertEquals("true", profile.EXTREME_ENTRIES["wait_for_unlock"])

        val tunedDump = """
            Settings:
              inactive_to=+0ms
              sensing_to=+0ms
              locating_to=+0ms
            mState=IDLE mLightState=OVERRIDE
            mForceIdle=true
            mMotionEnabled=false
            mDeepEnabled=true
        """.trimIndent()
        val snap = DozeParser.parseDeviceIdle(tunedDump)
        assertTrue(snap.tunedConstantsActive)
        assertEquals(true, snap.deepEnabled)
    }

    @Test
    fun dozeConstantsProfile_parseDurationAndAppliedDumpEdgeCases() {
        val profile = pl.foxsoftware.batterywatch.domain.DozeConstantsProfile
        assertEquals(0L, profile.parseDurationMs("0"))
        assertEquals(0L, profile.parseDurationMs("+0"))
        assertEquals(0L, profile.parseDurationMs("0ms"))
        assertEquals(0L, profile.parseDurationMs("+0ms"))
        assertEquals(1_000L, profile.parseDurationMs("+1s0ms"))
        assertEquals(3_600_000L, profile.parseDurationMs("+1h0m0s0ms"))
        assertEquals(21_600_000L, profile.parseDurationMs("+6h0m0s0ms"))
        assertEquals(null, profile.parseDurationMs("invalid"))

        assertTrue(profile.isAppliedInDump("inactive_to=+1s0ms\nsensing_to=+0ms\nlocating_to=+0ms"))
        assertTrue(profile.isAppliedInDump("inactive_to=+30m0s0ms\nidle_to=+1h0m0s0ms\nmax_idle_to=+6h0m0s0ms"))
        assertFalse(profile.isAppliedInDump("inactive_to=+30m0s0ms\nsensing_to=+4m0s0ms\nidle_to=+15m0s0ms\nmax_idle_to=+1h0m0s0ms"))
    }

    @Test
    fun shouldEnforceDeepDoze_respectsAlwaysOnChargingCallAndManualPause() {
        assertTrue(
            DozeParser.shouldEnforceDeepDoze(
                enabled = true,
                keepOnScreenOn = true,
                allowWhileCharging = true,
                screenInteractive = true,
                charging = true,
                inActiveCall = false,
                manuallyPaused = false,
            ),
        )
        assertFalse(
            DozeParser.shouldEnforceDeepDoze(
                enabled = true,
                keepOnScreenOn = false,
                allowWhileCharging = true,
                screenInteractive = true,
                charging = false,
                inActiveCall = false,
                manuallyPaused = false,
            ),
        )
        assertFalse(
            DozeParser.shouldEnforceDeepDoze(
                enabled = true,
                keepOnScreenOn = true,
                allowWhileCharging = false,
                screenInteractive = false,
                charging = true,
                inActiveCall = false,
                manuallyPaused = false,
            ),
        )
        assertFalse(
            DozeParser.shouldEnforceDeepDoze(
                enabled = true,
                keepOnScreenOn = true,
                allowWhileCharging = true,
                screenInteractive = false,
                charging = false,
                inActiveCall = true,
                manuallyPaused = false,
            ),
        )
        assertFalse(
            DozeParser.shouldEnforceDeepDoze(
                enabled = true,
                keepOnScreenOn = true,
                allowWhileCharging = true,
                screenInteractive = false,
                charging = false,
                inActiveCall = false,
                manuallyPaused = true,
            ),
        )
        assertFalse(
            DozeParser.shouldEnforceDeepDoze(
                enabled = false,
                keepOnScreenOn = true,
                allowWhileCharging = true,
                screenInteractive = false,
                charging = false,
                inActiveCall = false,
                manuallyPaused = false,
            ),
        )
    }

    @Test
    fun enforceBackoffMs_escalatesAndCapsAt5Minutes() {
        assertEquals(0L, DozeParser.enforceBackoffMs(0))
        assertEquals(0L, DozeParser.enforceBackoffMs(-2))
        assertEquals(5_000L, DozeParser.enforceBackoffMs(1))
        assertEquals(15_000L, DozeParser.enforceBackoffMs(2))
        assertEquals(60_000L, DozeParser.enforceBackoffMs(3))
        assertEquals(300_000L, DozeParser.enforceBackoffMs(4))
        assertEquals(300_000L, DozeParser.enforceBackoffMs(20))
    }

    @Test
    fun nextWatchdogDelayMs_backsOffExponentiallyAndCapsAt30Minutes() {
        assertEquals(180_000L, DozeParser.nextWatchdogDelayMs(0))
        assertEquals(180_000L, DozeParser.nextWatchdogDelayMs(-1))
        assertEquals(600_000L, DozeParser.nextWatchdogDelayMs(1))
        assertEquals(1_200_000L, DozeParser.nextWatchdogDelayMs(2))
        assertEquals(1_800_000L, DozeParser.nextWatchdogDelayMs(3))
        assertEquals(1_800_000L, DozeParser.nextWatchdogDelayMs(10))
    }

    @Test
    fun recoveryDelayMs_backsOffSafelyWithoutTightLoops() {
        assertEquals(2_000L, DozeParser.recoveryDelayMs(0))
        assertEquals(2_000L, DozeParser.recoveryDelayMs(-1))
        assertEquals(10_000L, DozeParser.recoveryDelayMs(1))
        assertEquals(30_000L, DozeParser.recoveryDelayMs(2))
        assertEquals(60_000L, DozeParser.recoveryDelayMs(3))
        assertEquals(60_000L, DozeParser.recoveryDelayMs(20))
        assertEquals("0", pl.foxsoftware.batterywatch.domain.DozeConstantsProfile.EXTREME_ENTRIES["quick_doze_delay_to"])
    }
}
