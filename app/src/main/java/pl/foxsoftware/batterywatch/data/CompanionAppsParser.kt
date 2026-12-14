package pl.foxsoftware.batterywatch.data

/**
 * Parser `dumpsys companiondevice`: aplikacje towarzyszące sparowanym urządzeniom (zegarek, opaska,
 * Android Auto). Ograniczenie ich w tle zrywa synchronizację, więc nie proponujemy „Ogranicz” ani „Zatrzymaj”.
 * Wystarcza uprawnienie DUMP, bez Shizuku.
 *
 * Fragment wyjścia:
 * ```
 * Companion Device Associations:
 *   Association{mId=1, mUserId=0, mPackageName='com.huami.watch.hmwatchmanager', mDeviceMacAddress=…, mRevoked=false, …}
 * ```
 * Bierzemy tylko powiązania użytkownika [userId], które nie zostały cofnięte.
 */
object CompanionAppsParser {

    private val association = Regex("""Association\{([^}]*)\}""")
    private val field = Regex("""(\w+)=('[^']*'|[^,]*)""")

    fun parse(text: String, userId: Int = 0): Set<String> =
        association.findAll(text).mapNotNullTo(mutableSetOf()) { m ->
            val fields = field.findAll(m.groupValues[1]).associate { it.groupValues[1] to it.groupValues[2].trim('\'', ' ') }
            val pkg = fields["mPackageName"]?.takeIf { it.isNotEmpty() && it != "null" } ?: return@mapNotNullTo null
            if (fields["mUserId"]?.toIntOrNull() != userId) return@mapNotNullTo null
            if (fields["mRevoked"] == "true") return@mapNotNullTo null
            pkg
        }
}
