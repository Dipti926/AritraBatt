package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.foxsoftware.batterywatch.data.RestrictedAppsParser

class RestrictedAppsParserTest {

    // Skrócone wyjście z Motoroli edge 50 ultra (Android 17)
    private val dump = """
        AppOps Service state:
          Settings:
            top_state_settle_time=+5s0ms

          Uid u0a282:
            state=cch
            capability=---------
            appWidgetVisible=false
            Package com.motorola.enterprise.adapter.service:
              RUN_ANY_IN_BACKGROUND (allow):
          Uid u0a359:
            state=cch
            capability=---------
            appWidgetVisible=false
            Package com.facebook.katana:
              RUN_ANY_IN_BACKGROUND (ignore):
          Uid u0a395:
            state=cch
            Package com.microsoft.office.excel:
              RUN_ANY_IN_BACKGROUND (ignore):
            Package com.microsoft.office.word:
              RUN_ANY_IN_BACKGROUND (allow):
          Uid u10a359:
            state=cch
            Package com.facebook.orca:
              RUN_ANY_IN_BACKGROUND (ignore):

        History:  mode=HISTORICAL_MODE_ENABLED_ACTIVE
    """.trimIndent()

    @Test
    fun onlyIgnoredPackagesOfCurrentUser() {
        assertEquals(
            setOf("com.facebook.katana", "com.microsoft.office.excel"),
            RestrictedAppsParser.parse(dump),
        )
    }

    @Test
    fun otherUser() {
        assertEquals(setOf("com.facebook.orca"), RestrictedAppsParser.parse(dump, userId = 10))
    }

    @Test
    fun emptyOrUnexpectedOutput() {
        assertEquals(emptySet<String>(), RestrictedAppsParser.parse(""))
        assertEquals(emptySet<String>(), RestrictedAppsParser.parse("Permission Denial: can't dump AppOps"))
    }
}
