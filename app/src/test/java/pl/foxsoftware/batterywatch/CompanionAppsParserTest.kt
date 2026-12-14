package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.foxsoftware.batterywatch.data.CompanionAppsParser

class CompanionAppsParserTest {

    // Skrócone wyjście z OnePlus CPH2609 (Android 16), plus cofnięte powiązanie i drugi użytkownik
    private val dump = """
        Companion Device Associations:
          Association{mId=1, mUserId=0, mPackageName='com.huami.watch.hmwatchmanager', mDeviceMacAddress=d0:99:ba:00:00:00, mDisplayName='Amazfit GTR', mDeviceProfile='null', mSelfManaged=false, mAssociatedDevice=null, mNotifyOnDeviceNearby=false, mRevoked=false, mPending=false, mTimeApprovedMs=Sun Feb 16 15:43:31 GMT+01:00 2025, mLastTimeConnectedMs=None, mSystemDataSyncFlags=0, mDeviceId='null}
          Association{mId=2, mUserId=0, mPackageName='com.google.android.projection.gearhead', mDeviceMacAddress=null, mDisplayName='Android Auto', mDeviceProfile='android.app.role.SYSTEM_AUTOMOTIVE_PROJECTION', mSelfManaged=true, mRevoked=false, mPending=false}
          Association{mId=3, mUserId=0, mPackageName='com.xiaomi.wearable', mDisplayName='Mi Band', mRevoked=true, mPending=false}
          Association{mId=4, mUserId=999, mPackageName='com.huami.watch.hmwatchmanager', mRevoked=false}
        Last Removed Association:
    """.trimIndent()

    @Test
    fun activeAssociationsOfUser() {
        assertEquals(
            setOf("com.huami.watch.hmwatchmanager", "com.google.android.projection.gearhead"),
            CompanionAppsParser.parse(dump, userId = 0),
        )
    }

    @Test
    fun otherUser() {
        assertEquals(setOf("com.huami.watch.hmwatchmanager"), CompanionAppsParser.parse(dump, userId = 999))
    }

    @Test
    fun noAssociations() {
        assertEquals(emptySet<String>(), CompanionAppsParser.parse("Companion Device Associations: <empty>\n"))
    }
}
