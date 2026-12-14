package pl.foxsoftware.batterywatch.domain

/** Krok planu: ustalenie, które da się naprawić, i czy już zostało naprawione. */
data class PlanStep(
    val finding: Finding,
    val done: Boolean,
    /** Zrobione, bo użytkownik tak oznaczył (a nie wykryte ze stanu telefonu): można odznaczyć. */
    val markedByUser: Boolean,
    /**
     * Stan kroku czytamy z telefonu, więc użytkownik go nie oznacza: ręczne „zrobione” mogłoby ukryć krok,
     * choć ustawienie się nie zmieniło.
     */
    val detectable: Boolean,
)

data class RepairPlan(
    /** Najpierw do zrobienia (według ważności, potem zysku), na końcu zrobione. */
    val steps: List<PlanStep>,
    /** Podsumowanie zużycia przy zgaszonym ekranie (ustalenie "screen_off_drain"), pokazywane w nagłówku planu. */
    val summary: Finding?,
    /** Ustalenia bez akcji: tylko do przeczytania. */
    val info: List<Finding>,
    val offRateNow: Double?,
    /** Szacunek %/h przy zgaszonym ekranie po wszystkich krokach; null, gdy żaden krok nie ma oszacowania. */
    val offRateTarget: Double?,
    /** Ustawienia, które można zastosować jednym przyciskiem: odwracalne i niewymagające decyzji o aplikacjach. */
    val safeActions: List<FixAction>,
) {
    val doneCount get() = steps.count { it.done }
}

object RepairPlanner {

    const val SUMMARY_ID = "screen_off_drain"

    /**
     * @param restricted pakiety z odebraną pracą w tle.
     * @param appliedShell polecenia wykonane przez aplikację (z dziennika zmian), dla akcji, których stanu nie da się odczytać.
     * @param markedDone id ustaleń oznaczonych przez użytkownika jako zrobione.
     * @param shizuku czy polecenia powłoki wykonają się bez otwierania ustawień.
     */
    fun build(
        findings: List<Finding>,
        offRateNow: Double?,
        device: DeviceSnapshot,
        restricted: Set<String>,
        appliedShell: Set<String>,
        markedDone: Set<String>,
        shizuku: Boolean,
    ): RepairPlan {
        val summary = findings.firstOrNull { it.id == SUMMARY_ID }
        val rest = findings.filter { it.id != SUMMARY_ID }
        val steps = rest.filter { it.actions.isNotEmpty() }.map { f ->
            val detectable = f.actions.any { key(it) != null }
            val marked = !detectable && f.id in markedDone
            PlanStep(f, done = isDone(f, device, restricted, appliedShell) || marked, markedByUser = marked, detectable = detectable)
        }.sortedWith(
            compareBy<PlanStep> { it.done }
                .thenBy { it.finding.severity.ordinal }
                .thenByDescending { it.finding.gainPctPerHour ?: 0.0 },
        )
        // Kilka ustaleń jednej aplikacji (praca w tle, GPS, dane) opisuje to samo zużycie: liczymy największe.
        val gains = steps.mapNotNull { s -> s.finding.gainPctPerHour?.let { (s.finding.appUid ?: s.finding.id) to it } }
            .groupBy({ it.first }, { it.second }).values.sumOf { it.max() }
        return RepairPlan(
            steps = steps,
            summary = summary,
            info = rest.filter { it.actions.isEmpty() },
            offRateNow = offRateNow,
            offRateTarget = if (offRateNow != null && gains > 0) (offRateNow - gains).coerceAtLeast(0.0) else null,
            safeActions = steps.filterNot { it.done }.flatMap { safeActions(it.finding, device, shizuku) },
        )
    }

    /** Wspólny klucz akcji, które są wariantami jednej zmiany (np. wygaszanie po 30 s albo 1 min). */
    private fun key(a: FixAction): String? = when (a) {
        is FixAction.SetSystem -> "system:${a.key}"
        is FixAction.SetGlobal -> "global:${a.key}"
        is FixAction.ShellCommand -> "shell:${a.command}"
        is FixAction.RestrictApp -> "restrict:${a.packageName}"
        is FixAction.OpenSettings -> null
    }

    /** Czy zmiana jest już w telefonie; null = nie da się sprawdzić (np. otwarcie ekranu ustawień). */
    fun isSatisfied(a: FixAction, device: DeviceSnapshot, restricted: Set<String>, appliedShell: Set<String>): Boolean? = when (a) {
        is FixAction.RestrictApp -> a.packageName in restricted
        is FixAction.SetSystem -> when (a.key) {
            "screen_off_timeout" -> device.screenOffTimeoutMs?.let { it <= a.value }
            "screen_brightness_mode" -> device.autoBrightness?.let { it == (a.value == 1) }
            else -> null
        }
        is FixAction.SetGlobal -> when (a.key) {
            "ble_scan_always_enabled" -> device.bleScanAlways?.let { it == (a.value == 1) }
            else -> null
        }
        is FixAction.ShellCommand -> when {
            a.command.contains("set-scan-always-available disabled") -> device.wifiScanAlways?.let { !it }
            else -> a.command in appliedShell
        }
        is FixAction.OpenSettings -> null
    }

    /**
     * Krok jest zrobiony, gdy każda sprawdzalna zmiana jest już w telefonie (z wariantów jednej zmiany wystarczy jeden).
     * Kroki złożone tylko z otwarcia ustawień oznacza użytkownik.
     */
    private fun isDone(f: Finding, device: DeviceSnapshot, restricted: Set<String>, appliedShell: Set<String>): Boolean {
        val groups = f.actions.filter { key(it) != null }.groupBy(::key).values
        if (groups.isEmpty()) return false
        return groups.all { variants -> variants.any { isSatisfied(it, device, restricted, appliedShell) == true } }
    }

    /**
     * Zmiany ustawień do wykonania hurtem. Bez ograniczania aplikacji (opóźnia powiadomienia: to decyzja przy każdej
     * aplikacji osobno) i bez poleceń powłoki, gdy bez Shizuku otworzyłyby ekran ustawień.
     * Z wariantów jednej zmiany bierzemy ostatni, najłagodniejszy (np. wygaszanie po 1 min, nie po 30 s).
     */
    private fun safeActions(f: Finding, device: DeviceSnapshot, shizuku: Boolean): List<FixAction> =
        f.actions.filter {
            when (it) {
                is FixAction.SetSystem, is FixAction.SetGlobal -> true
                is FixAction.ShellCommand -> shizuku && it.undoCommand != null
                else -> false
            }
        }.filter { isSatisfied(it, device, emptySet(), emptySet()) != true }
            .groupBy(::key).values.map { it.last() }
}
