package pl.foxsoftware.batterywatch.data

/**
 * Parser `dumpsys appops --op RUN_ANY_IN_BACKGROUND`: pakiety, którym odebrano pracę w tle
 * (Bateria → Ograniczone / „Nie zezwalaj”). Wystarcza uprawnienie DUMP, bez Shizuku.
 *
 * Fragment wyjścia:
 * ```
 *   Uid u0a359:
 *     state=cch
 *     Package com.facebook.katana:
 *       RUN_ANY_IN_BACKGROUND (ignore):
 * ```
 * Bierzemy tylko aplikacje użytkownika [userId] (Uid `u<userId>a…`), bo akcje i tak działają na bieżącego użytkownika.
 */
object RestrictedAppsParser {

    private val uidLine = Regex("""^\s*Uid (\S+):\s*$""")
    private val packageLine = Regex("""^\s*Package (\S+):\s*$""")
    private val opLine = Regex("""^\s*RUN_ANY_IN_BACKGROUND \((\w+)\)""")

    fun parse(text: String, userId: Int = 0): Set<String> {
        val userPrefix = "u${userId}a"
        val result = mutableSetOf<String>()
        var inUser = false
        var pkg: String? = null
        for (line in text.lineSequence()) {
            uidLine.find(line)?.let {
                inUser = it.groupValues[1].startsWith(userPrefix)
                pkg = null
                return@let
            }
            packageLine.find(line)?.let {
                pkg = it.groupValues[1]
                return@let
            }
            val op = opLine.find(line) ?: continue
            val p = pkg ?: continue
            if (inUser && op.groupValues[1] == "ignore") result += p
        }
        return result
    }
}
