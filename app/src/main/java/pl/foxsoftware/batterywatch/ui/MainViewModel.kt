package pl.foxsoftware.batterywatch.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.foxsoftware.batterywatch.R
import pl.foxsoftware.batterywatch.charging.ChargingMonitorService
import pl.foxsoftware.batterywatch.charging.ChargingTrigger
import pl.foxsoftware.batterywatch.data.AppNames
import pl.foxsoftware.batterywatch.data.ChargeSession
import pl.foxsoftware.batterywatch.data.ChargerInfo
import pl.foxsoftware.batterywatch.data.ChargingDb
import pl.foxsoftware.batterywatch.data.ChargingPrefs
import pl.foxsoftware.batterywatch.data.CompanionAppsParser
import pl.foxsoftware.batterywatch.data.BatteryStatsParser
import pl.foxsoftware.batterywatch.data.BatteryStatsReport
import pl.foxsoftware.batterywatch.data.CpuInfo
import pl.foxsoftware.batterywatch.data.CpuInfoParser
import pl.foxsoftware.batterywatch.data.CsvExport
import pl.foxsoftware.batterywatch.data.DeviceReader
import pl.foxsoftware.batterywatch.data.HistoryDb
import pl.foxsoftware.batterywatch.data.HistoryStats
import pl.foxsoftware.batterywatch.domain.DaySummary
import pl.foxsoftware.batterywatch.domain.HistoryAnalyzer
import pl.foxsoftware.batterywatch.domain.TimePoint
import pl.foxsoftware.batterywatch.data.LiveBattery
import pl.foxsoftware.batterywatch.data.PermissionDeniedException
import pl.foxsoftware.batterywatch.data.PermissionSetup
import pl.foxsoftware.batterywatch.data.PermissionStatus
import pl.foxsoftware.batterywatch.data.PlanPrefs
import pl.foxsoftware.batterywatch.data.PreviousCycle
import pl.foxsoftware.batterywatch.data.Plug
import pl.foxsoftware.batterywatch.data.Sample
import pl.foxsoftware.batterywatch.data.RestrictedAppsParser
import pl.foxsoftware.batterywatch.data.ShellRunner
import pl.foxsoftware.batterywatch.data.ServiceUnavailableException
import pl.foxsoftware.batterywatch.data.ShizukuShell
import pl.foxsoftware.batterywatch.domain.ActionExecutor
import pl.foxsoftware.batterywatch.domain.AppliedAction
import pl.foxsoftware.batterywatch.domain.ChargeNote
import pl.foxsoftware.batterywatch.domain.ChargeSample
import pl.foxsoftware.batterywatch.domain.ChargeSummary
import pl.foxsoftware.batterywatch.domain.ChargingAnalyzer
import pl.foxsoftware.batterywatch.domain.DeviceSnapshot
import pl.foxsoftware.batterywatch.domain.Finding
import pl.foxsoftware.batterywatch.domain.FindingsEngine
import pl.foxsoftware.batterywatch.domain.FixAction
import pl.foxsoftware.batterywatch.overlay.OverlayField
import pl.foxsoftware.batterywatch.overlay.OverlayPrefs
import pl.foxsoftware.batterywatch.overlay.OverlayService

data class DiagnosisState(
    val loading: Boolean = false,
    val error: String? = null,
    val report: BatteryStatsReport? = null,
    val findings: List<Finding> = emptyList(),
    val analyzedAt: Long? = null,
    /** UID -> pakiet, który wolno ograniczać; liczone raz na analizę (launcher i klawiatury czytane raz). */
    val restrictable: Map<Int, String> = emptyMap(),
    /** Wynik z poprzedniego cyklu ładowania, do porównania „przed i po”. */
    val previousCycle: PreviousCycle? = null,
)

data class ChargingDetail(
    val session: ChargeSession,
    val samples: List<ChargeSample>,
    val summary: ChargeSummary?,
    val notes: List<ChargeNote>,
)

data class ChargingSettings(val autoMonitor: Boolean, val targetLevel: Int, val tempAlarmC: Int, val autoStartFailedAt: Long)

data class ChargingState(
    val charger: ChargerInfo? = null,
    val sessions: List<ChargeSession> = emptyList(),
    val detail: ChargingDetail? = null,
    /** Średnia szacowanej pojemności z ostatnich sesji (min. 15% doładowania każda). */
    val avgCapacityMah: Int? = null,
    val capacitySessions: Int = 0,
)

data class ShizukuState(val running: Boolean, val granted: Boolean)

/** Historia dla wybranego zakresu [from]..[to]: serie do wykresów z osią czasu i podsumowanie dzienne. */
data class HistoryState(
    val samples: List<Sample>,
    val stats: HistoryStats,
    val levelSeries: List<List<TimePoint>>,
    val tempSeries: List<List<TimePoint>>,
    val days: List<DaySummary>,
    val from: Long,
    val to: Long,
)

/**
 * Stan sekcji "Top procesy": [info] z ostatniego odczytu albo [error] do pokazania zamiast listy.
 * [unavailable]: system nie udostępnia cpuinfo aplikacji (bez Shizuku), UI pokazuje wtedy dane z batterystats.
 */
data class CpuState(val info: CpuInfo? = null, val error: String? = null, val unavailable: Boolean = false)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val reader = DeviceReader(app)
    val names = AppNames(app)
    private val executor = ActionExecutor(app)
    private val historyDb = HistoryDb(app)

    private val _live = MutableStateFlow<List<LiveBattery>>(emptyList())
    val live: StateFlow<List<LiveBattery>> = _live.asStateFlow()

    /** null = jeszcze nie odczytano. */
    private val _cpu = MutableStateFlow<CpuState?>(null)
    val cpu: StateFlow<CpuState?> = _cpu.asStateFlow()

    private val _diagnosis = MutableStateFlow(DiagnosisState())
    val diagnosis: StateFlow<DiagnosisState> = _diagnosis.asStateFlow()

    private val _permissions = MutableStateFlow(reader.permissions())
    val permissions: StateFlow<PermissionStatus> = _permissions.asStateFlow()

    private val _snapshot = MutableStateFlow(DeviceSnapshot())
    val snapshot: StateFlow<DeviceSnapshot> = _snapshot.asStateFlow()

    private val _shizuku = MutableStateFlow(ShizukuState(false, false))
    val shizuku: StateFlow<ShizukuState> = _shizuku.asStateFlow()

    private val _applied = MutableStateFlow<List<AppliedAction>>(emptyList())
    val applied: StateFlow<List<AppliedAction>> = _applied.asStateFlow()

    private val _history = MutableStateFlow<HistoryState?>(null)
    val history = _history.asStateFlow()

    /** Pakiety z odebraną pracą w tle (Bateria → Ograniczone); pusto, gdy odczyt się nie uda. */
    private val _restricted = MutableStateFlow<Set<String>>(emptySet())
    val restricted: StateFlow<Set<String>> = _restricted.asStateFlow()

    /** Pakiety z raportu, które są teraz zatrzymane; znikają z listy w Akcjach, wracają po ponownym uruchomieniu. */
    private val _stopped = MutableStateFlow<Set<String>>(emptySet())
    val stopped: StateFlow<Set<String>> = _stopped.asStateFlow()

    private val chargingDb = ChargingDb(app)
    private val planPrefs = PlanPrefs(app)

    /** Id ustaleń oznaczonych w planie naprawy jako zrobione (kroki, których stanu nie da się odczytać). */
    private val _markedDone = MutableStateFlow(planPrefs.markedDone)
    val markedDone: StateFlow<Set<String>> = _markedDone.asStateFlow()
    private val chargingPrefs = ChargingPrefs(app)

    /** Id sesji ładowania, gdy usługa monitorująca działa. */
    val chargingActive: StateFlow<Long?> = ChargingMonitorService.activeSession

    private val _charging = MutableStateFlow(ChargingState())
    val charging: StateFlow<ChargingState> = _charging.asStateFlow()

    private val _chargingSettings = MutableStateFlow(readChargingSettings())
    val chargingSettings: StateFlow<ChargingSettings> = _chargingSettings.asStateFlow()

    /** Wybrana sesja w historii; null = bieżąca albo ostatnia. */
    private var selectedSessionId: Long? = null

    /** Żądanie przełączenia zakładki (np. z powiadomienia). */
    private val _tabRequest = MutableStateFlow<Int?>(null)
    val tabRequest: StateFlow<Int?> = _tabRequest.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private fun str(id: Int, vararg args: Any): String = getApplication<Application>().getString(id, *args)

    fun refreshStatus() {
        OverlayService.sync(getApplication())
        _permissions.value = reader.permissions()
        _snapshot.value = reader.snapshot()
        _shizuku.value = ShizukuState(ShizukuShell.isRunning(), ShizukuShell.hasPermission())
        _applied.value = executor.history()
        refreshRestricted()
        refreshStopped()
    }

    private fun refreshStopped() {
        val report = _diagnosis.value.report ?: return
        _stopped.value = report.apps.mapNotNull { names.packageOf(it.uid) }.filter(names::isStopped).toSet()
    }

    // Wołane też po powrocie z ustawień (ON_RESUME), więc zmiana zrobiona ręcznie od razu widać na liście.
    private fun refreshRestricted() = viewModelScope.launch {
        _restricted.value = try {
            RestrictedAppsParser.parse(
                ShellRunner.dumpsys("appops", "--op", "RUN_ANY_IN_BACKGROUND"),
                userId = android.os.Process.myUid() / 100_000,
            )
        } catch (_: Exception) {
            emptySet()
        }
    }

    fun sampleLive() {
        val s = reader.live()
        _live.update { (it + s).takeLast(300) }
    }

    fun refreshCpu() = viewModelScope.launch {
        val direct = try {
            CpuState(info = CpuInfoParser.parse(ShellRunner.dumpsys("cpuinfo")))
        } catch (_: ServiceUnavailableException) {
            CpuState(unavailable = true)
        } catch (e: PermissionDeniedException) {
            CpuState(error = str(R.string.err_permission_denied, e.permission))
        } catch (e: Exception) {
            CpuState(error = e.message ?: e.javaClass.simpleName)
        }
        // Część producentów (np. Samsung) zwraca procesowi aplikacji puste lub obcięte cpuinfo;
        // przez Shizuku polecenie idzie jako uid shell, który zawsze ma DUMP.
        _cpu.value = if (direct.info?.processes.isNullOrEmpty() && ShizukuShell.hasPermission()) {
            try {
                val r = ShizukuShell.run("dumpsys cpuinfo")
                val info = CpuInfoParser.parse(r.output)
                if (info.processes.isNotEmpty()) CpuState(info = info) else direct
            } catch (_: Exception) {
                direct
            }
        } else {
            direct
        }
    }

    fun analyze() = viewModelScope.launch {
        _diagnosis.update { it.copy(loading = true, error = null) }
        try {
            val result = withContext(Dispatchers.Default) {
                val report = BatteryStatsParser.parse(ShellRunner.dumpsys("batterystats"))
                val snap = reader.snapshot()
                _snapshot.value = snap
                val companions = try {
                    CompanionAppsParser.parse(
                        ShellRunner.dumpsys("companiondevice"),
                        userId = android.os.Process.myUid() / 100_000,
                    )
                } catch (_: Exception) {
                    emptySet()
                }
                val restrictable = names.restrictablePackages(report.apps.map { it.uid }, companions)
                Triple(report, FindingsEngine.evaluate(report, snap, names::name, names::packageOf, restrictable::get), restrictable)
            }
            val report = result.first
            val now = System.currentTimeMillis()
            val previous = planPrefs.record(
                report.startClockTime, now,
                report.screenOffPctPerHour.takeIf { report.screenOffTimeMs >= MIN_SCREEN_OFF_FOR_RATE_MS },
            )
            _markedDone.value = planPrefs.markedDone
            _diagnosis.value = DiagnosisState(
                report = report, findings = result.second, analyzedAt = now,
                restrictable = result.third, previousCycle = previous,
            )
            refreshStopped()
        } catch (e: PermissionDeniedException) {
            _diagnosis.update { it.copy(loading = false, error = str(R.string.err_permission_denied, e.permission)) }
        } catch (e: Exception) {
            _diagnosis.update { it.copy(loading = false, error = str(R.string.err_analysis, e.message ?: e.toString())) }
        }
    }

    fun loadHistory(hours: Int) = viewModelScope.launch {
        val to = System.currentTimeMillis()
        val from = to - hours * 3_600_000L
        val samples = withContext(Dispatchers.IO) { historyDb.since(from) }
        _history.value = withContext(Dispatchers.Default) {
            HistoryState(
                samples = samples,
                stats = HistoryDb.stats(samples),
                levelSeries = HistoryAnalyzer.series(samples) { it.levelPct.toFloat() },
                tempSeries = HistoryAnalyzer.series(samples) { it.temperatureC.toFloat() },
                days = HistoryAnalyzer.daily(samples),
                // Oś czasu od pierwszej próbki, gdy danych jest mniej niż wybrany zakres (np. świeża instalacja)
                from = maxOf(from, samples.firstOrNull()?.timestamp ?: from),
                to = to,
            )
        }
    }

    /** Próbki z zakresu wybranego w Historii. */
    fun exportHistory(uri: Uri) = exportCsv(uri) { CsvExport.history(_history.value?.samples.orEmpty()) }

    fun exportCharging(uri: Uri) = exportCsv(uri) { CsvExport.charging(chargingDb.export()) }

    fun exportApps(uri: Uri) = exportCsv(uri) {
        val apps = _diagnosis.value.report?.apps.orEmpty()
        CsvExport.apps(apps, names::name, names::packageOf)
    }

    private fun exportCsv(uri: Uri, build: () -> String) = viewModelScope.launch {
        _message.value = try {
            withContext(Dispatchers.IO) {
                val text = build()
                getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.use {
                    it.write(text.toByteArray())
                }
            }
            str(R.string.msg_exported)
        } catch (e: Exception) {
            str(R.string.msg_error, e.message ?: e.javaClass.simpleName)
        }
    }

    fun run(action: FixAction) = viewModelScope.launch {
        _message.value = try {
            executor.execute(action)
        } catch (e: Exception) {
            str(R.string.msg_error, e.message.orEmpty())
        }
        refreshStatus()
    }

    /** Kilka zmian ustawień z planu naprawy po kolei; jeden komunikat na koniec. */
    fun runAll(actions: List<FixAction>) = viewModelScope.launch {
        val messages = actions.map { a ->
            try {
                executor.execute(a)
            } catch (e: Exception) {
                str(R.string.msg_error, e.message.orEmpty())
            }
        }
        _message.value = messages.distinct().joinToString("\n")
        refreshStatus()
    }

    fun setMarkedDone(findingId: String, done: Boolean) {
        planPrefs.setMarked(findingId, done)
        _markedDone.value = planPrefs.markedDone
    }

    fun forceStop(pkg: String) = viewModelScope.launch {
        _message.value = executor.forceStop(pkg)
        refreshStopped()
    }

    fun undo(a: AppliedAction) = viewModelScope.launch {
        _message.value = executor.undo(a)
        refreshStatus()
    }

    fun requestShizuku() {
        ShizukuShell.requestPermission()
    }

    /** Po zgodzie Shizuku Diagnoza, która wcześniej padła na braku DUMP, czyta już dane przez Shizuku. */
    fun onShizukuResult() {
        refreshStatus()
        if (_shizuku.value.granted && _diagnosis.value.report == null && !_diagnosis.value.loading) analyze()
    }

    /** setup_permissions.sh bez komputera: te same polecenia przez Shizuku. */
    fun grantPermissionsViaShizuku() = viewModelScope.launch {
        val app = getApplication<Application>()
        PermissionSetup.grantViaShizuku(app.packageName)
        refreshStatus()
        // O wyniku decyduje faktyczny stan uprawnień, nie kody wyjścia poleceń (pm grant bywa niekonsekwentny)
        val missing = _permissions.value.missingAdb()
        _message.value = if (missing.isEmpty()) {
            str(R.string.perm_shizuku_done)
        } else {
            str(R.string.perm_shizuku_failed, missing.joinToString(", "))
        }
        if (missing.isEmpty()) analyze()
    }

    private fun designCapacityMah(): Int = _diagnosis.value.report?.estimatedCapacityMah?.takeIf { it > 0 } ?: 5500

    private fun readChargingSettings() = ChargingSettings(
        chargingPrefs.autoMonitor, chargingPrefs.targetLevel, chargingPrefs.tempAlarmC, chargingPrefs.lastAutoStartFailedAt,
    )

    /** [full] przelicza też średnią pojemność ze wszystkich sesji (cięższe, tylko przy wejściu na ekran). */
    fun refreshCharging(full: Boolean = false) = viewModelScope.launch {
        val design = designCapacityMah()
        val state = withContext(Dispatchers.IO) {
            val sessions = chargingDb.sessions()
            val chosen = selectedSessionId?.let { id -> sessions.firstOrNull { it.id == id } }
                ?: sessions.firstOrNull { it.id == chargingActive.value }
                ?: sessions.firstOrNull()
            val charger = reader.charger()
            val detail = chosen?.let { session ->
                val samples = chargingDb.samples(session.id)
                val summary = ChargingAnalyzer.summarize(samples, design)
                val notes = summary?.let {
                    ChargingAnalyzer.notes(it, session.maxChargerW, design, wired = Plug.isWired(session.plug))
                }.orEmpty()
                ChargingDetail(session, samples, summary, notes)
            }
            var avg = _charging.value.avgCapacityMah
            var avgN = _charging.value.capacitySessions
            if (full) {
                val caps = sessions.filter { !it.active }.take(10).mapNotNull {
                    ChargingAnalyzer.summarize(chargingDb.samples(it.id), design)?.estimatedCapacityMah
                }
                avg = caps.takeIf { it.isNotEmpty() }?.average()?.toInt()
                avgN = caps.size
            }
            ChargingState(charger, sessions, detail, avg, avgN)
        }
        _charging.value = state
        _chargingSettings.value = readChargingSettings()
    }

    fun selectChargingSession(id: Long?) {
        selectedSessionId = id
        refreshCharging()
    }

    fun deleteChargingSession(id: Long) = viewModelScope.launch {
        withContext(Dispatchers.IO) { chargingDb.deleteSession(id) }
        if (selectedSessionId == id) selectedSessionId = null
        refreshCharging(full = true)
    }

    fun startChargingMonitor() {
        val app = getApplication<Application>()
        if (!reader.charger().connected) {
            _message.value = str(R.string.msg_plug_in)
            return
        }
        chargingPrefs.suppressedUntilUnplug = false
        chargingPrefs.lastAutoStartFailedAt = 0
        selectedSessionId = null
        if (!ChargingMonitorService.start(app)) _message.value = str(R.string.msg_monitor_blocked)
        refreshCharging()
    }

    fun stopChargingMonitor() {
        ChargingMonitorService.stop(getApplication())
        _message.value = str(R.string.msg_monitor_stopped)
    }

    fun setAutoMonitor(on: Boolean) {
        chargingPrefs.autoMonitor = on
        val app = getApplication<Application>()
        if (on) ChargingTrigger.arm(app) else ChargingTrigger.disarm(app)
        _chargingSettings.value = readChargingSettings()
    }

    fun setTargetLevel(pct: Int) {
        chargingPrefs.targetLevel = pct
        _chargingSettings.value = readChargingSettings()
    }

    fun setTempAlarm(c: Int) {
        chargingPrefs.tempAlarmC = c
        _chargingSettings.value = readChargingSettings()
    }

    /** Czy pływająca nakładka jest na ekranie. */
    val overlayRunning: StateFlow<Boolean> = OverlayService.running

    private val _overlayFields = MutableStateFlow(OverlayPrefs(app).fields)
    /** Pola wybrane do pokazania w dymku. */
    val overlayFields: StateFlow<Set<OverlayField>> = _overlayFields.asStateFlow()

    fun setOverlayField(field: OverlayField, on: Boolean) {
        val next = if (on) _overlayFields.value + field else _overlayFields.value - field
        if (next.isEmpty()) return
        OverlayService.setFields(getApplication(), next)
        _overlayFields.value = next
    }

    /** Włącza/wyłącza nakładkę. Gdy brak uprawnienia, UI otwiera ustawienia systemowe. */
    fun setOverlay(on: Boolean) {
        val app = getApplication<Application>()
        if (!on) {
            OverlayService.disable(app)
        } else if (!OverlayService.enable(app) && android.provider.Settings.canDrawOverlays(app)) {
            _message.value = str(R.string.msg_overlay_blocked)
        }
    }

    /** Użytkownik chce nakładkę, ale najpierw musi nadać uprawnienie; po powrocie [refreshStatus] ją uruchomi. */
    fun wantOverlayAfterPermission() {
        OverlayPrefs(getApplication()).enabled = true
    }

    fun requestTab(index: Int) {
        _tabRequest.value = index
    }

    fun consumeTabRequest() {
        _tabRequest.value = null
    }

    fun consumeMessage() {
        _message.value = null
    }

    private companion object {
        /** Krócej ekran zgaszony = %/h zbyt przypadkowy, żeby porównywać cykle. */
        const val MIN_SCREEN_OFF_FOR_RATE_MS = 3_600_000L
    }
}
