package pl.foxsoftware.batterywatch.ui

import android.app.Application
import android.net.Uri
import android.os.Build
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
import pl.foxsoftware.batterywatch.data.AppThemeMode
import pl.foxsoftware.batterywatch.data.BatteryAppPrefs
import pl.foxsoftware.batterywatch.data.BatteryStatsParser
import pl.foxsoftware.batterywatch.data.BatteryStatsReport
import pl.foxsoftware.batterywatch.data.ChargeSession
import pl.foxsoftware.batterywatch.data.ChargerInfo
import pl.foxsoftware.batterywatch.data.ChargerTestResult
import pl.foxsoftware.batterywatch.data.ChargingDb
import pl.foxsoftware.batterywatch.data.ChargingPrefs
import pl.foxsoftware.batterywatch.data.CompanionAppsParser
import pl.foxsoftware.batterywatch.data.CpuInfo
import pl.foxsoftware.batterywatch.data.CpuInfoParser
import pl.foxsoftware.batterywatch.data.CsvExport
import pl.foxsoftware.batterywatch.data.DeviceReader
import pl.foxsoftware.batterywatch.data.DischargeTestState
import pl.foxsoftware.batterywatch.data.DozeDb
import pl.foxsoftware.batterywatch.data.DozeEventRecord
import pl.foxsoftware.batterywatch.data.DozePrefs
import pl.foxsoftware.batterywatch.data.DozeSessionRecord
import pl.foxsoftware.batterywatch.data.HealthDb
import pl.foxsoftware.batterywatch.data.HistoryDb
import pl.foxsoftware.batterywatch.data.HistoryStats
import pl.foxsoftware.batterywatch.data.LiveBattery
import pl.foxsoftware.batterywatch.data.PermissionDeniedException
import pl.foxsoftware.batterywatch.data.PermissionSetup
import pl.foxsoftware.batterywatch.data.PermissionStatus
import pl.foxsoftware.batterywatch.data.PlanPrefs
import pl.foxsoftware.batterywatch.data.Plug
import pl.foxsoftware.batterywatch.data.PreviousCycle
import pl.foxsoftware.batterywatch.data.RestrictedAppsParser
import pl.foxsoftware.batterywatch.data.Sample
import pl.foxsoftware.batterywatch.data.ServiceUnavailableException
import pl.foxsoftware.batterywatch.data.ShellRunner
import pl.foxsoftware.batterywatch.data.ShizukuShell
import pl.foxsoftware.batterywatch.data.SysfsReader
import pl.foxsoftware.batterywatch.data.ThermalSnapshot
import pl.foxsoftware.batterywatch.domain.ActionExecutor
import pl.foxsoftware.batterywatch.domain.AppControlState
import pl.foxsoftware.batterywatch.domain.AppController
import pl.foxsoftware.batterywatch.domain.AppliedAction
import pl.foxsoftware.batterywatch.domain.BatteryCareScore
import pl.foxsoftware.batterywatch.domain.BatteryHealthEstimate
import pl.foxsoftware.batterywatch.domain.BatteryMath
import pl.foxsoftware.batterywatch.domain.BatteryTopologyDetector
import pl.foxsoftware.batterywatch.domain.BatteryTopologyResult
import pl.foxsoftware.batterywatch.domain.ChargeNote
import pl.foxsoftware.batterywatch.domain.ChargeSample
import pl.foxsoftware.batterywatch.domain.ChargeSummary
import pl.foxsoftware.batterywatch.domain.ChargingAnalyzer
import pl.foxsoftware.batterywatch.domain.DaySummary
import pl.foxsoftware.batterywatch.domain.DeviceIdleSnapshot
import pl.foxsoftware.batterywatch.domain.DeviceSnapshot
import pl.foxsoftware.batterywatch.domain.DozeController
import pl.foxsoftware.batterywatch.domain.Finding
import pl.foxsoftware.batterywatch.domain.FindingsEngine
import pl.foxsoftware.batterywatch.domain.FixAction
import pl.foxsoftware.batterywatch.domain.ForensicsBaseline
import pl.foxsoftware.batterywatch.domain.ForensicsEngine
import pl.foxsoftware.batterywatch.domain.HealthReading
import pl.foxsoftware.batterywatch.domain.HistoryAnalyzer
import pl.foxsoftware.batterywatch.domain.OvernightDrainResult
import pl.foxsoftware.batterywatch.domain.QuarantinePreset
import pl.foxsoftware.batterywatch.domain.SysfsBatterySnapshot
import pl.foxsoftware.batterywatch.domain.TimePoint
import pl.foxsoftware.batterywatch.domain.TopologyInput
import pl.foxsoftware.batterywatch.domain.TopologyMode
import pl.foxsoftware.batterywatch.domain.BatteryStatsScaler
import pl.foxsoftware.batterywatch.doze.EnforceDozeService
import pl.foxsoftware.batterywatch.overlay.LiveMonitorService
import pl.foxsoftware.batterywatch.overlay.LiveNotifMetric
import pl.foxsoftware.batterywatch.overlay.LiveNotifPrefs
import pl.foxsoftware.batterywatch.overlay.OverlayField
import pl.foxsoftware.batterywatch.overlay.OverlayPrefs
import pl.foxsoftware.batterywatch.overlay.OverlayService

data class DiagnosisState(
    val loading: Boolean = false,
    val error: String? = null,
    val report: BatteryStatsReport? = null,
    val rawReport: BatteryStatsReport? = null,
    val mahScaleFactor: Double = 1.0,
    val mahCalibrationNote: String? = null,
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

data class ChargingSettings(
    val autoMonitor: Boolean,
    val targetLevel: Int,
    val tempAlarmC: Int,
    val autoStartFailedAt: Long,
)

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

/** Active interactive charger & cable benchmark test. */
data class ActiveChargerTest(
    val startTs: Long,
    val startLevel: Int,
    val plugType: String?,
    val powerSamplesW: List<Double>,
    val currentSamplesMa: List<Int>,
    val maxTempC: Double,
) {
    val peakW: Double get() = powerSamplesW.maxOrNull() ?: 0.0
    val avgW: Double get() = if (powerSamplesW.isNotEmpty()) powerSamplesW.average() else 0.0
    val avgMa: Int get() = if (currentSamplesMa.isNotEmpty()) currentSamplesMa.average().toInt() else 0
}

/** Consolidated battery health & system telemetry state. */
data class TelemetryState(
    val sysfs: SysfsBatterySnapshot = SysfsBatterySnapshot(),
    val thermal: ThermalSnapshot? = null,
    val topology: BatteryTopologyResult = BatteryTopologyDetector.detect(TopologyInput()),
    val healthEstimate: BatteryHealthEstimate? = null,
    val careScore: BatteryCareScore = BatteryMath.computeCareScore(emptyList(), emptyList(), emptyList(), emptyList(), emptyList()),
    val readings: List<HealthReading> = emptyList(),
    val chargerTests: List<ChargerTestResult> = emptyList(),
    val overnightDrain: OvernightDrainResult? = null,
    val batteryOptimizedIgnored: Boolean = false,
    val currentConvention: String = "auto · learning",
    val probing: Boolean = false,
    val appCountedCycles: Double = 0.0,
    val appCountSinceTs: Long = 0L,
    val systemSohPct: Int? = null,
    val lastFullChargeCalibrationTs: Long = 0L,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val reader = DeviceReader(app)
    val names = AppNames(app)
    private val executor = ActionExecutor(app)
    private val historyDb = HistoryDb(app)
    private val healthDb = HealthDb(app)
    private val appPrefs = BatteryAppPrefs(app)
    private val chargingDb = ChargingDb(app)
    private val planPrefs = PlanPrefs(app)
    private val chargingPrefs = ChargingPrefs(app)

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

    private val _restricted = MutableStateFlow<Set<String>>(emptySet())
    val restricted: StateFlow<Set<String>> = _restricted.asStateFlow()

    private val _stopped = MutableStateFlow<Set<String>>(emptySet())
    val stopped: StateFlow<Set<String>> = _stopped.asStateFlow()

    private val _markedDone = MutableStateFlow(planPrefs.markedDone)
    val markedDone: StateFlow<Set<String>> = _markedDone.asStateFlow()

    val chargingActive: StateFlow<Long?> = ChargingMonitorService.activeSession

    private val _charging = MutableStateFlow(ChargingState())
    val charging: StateFlow<ChargingState> = _charging.asStateFlow()

    private val _chargingSettings = MutableStateFlow(readChargingSettings())
    val chargingSettings: StateFlow<ChargingSettings> = _chargingSettings.asStateFlow()

    private val _themeMode = MutableStateFlow(appPrefs.themeMode)
    val themeMode: StateFlow<AppThemeMode> = _themeMode.asStateFlow()

    private val _topologyMode = MutableStateFlow(appPrefs.topologyMode)
    val topologyMode: StateFlow<TopologyMode> = _topologyMode.asStateFlow()

    private val _designCapOverride = MutableStateFlow(appPrefs.designCapacityOverrideMah)
    val designCapOverride: StateFlow<Int> = _designCapOverride.asStateFlow()

    private val _overnightEnabled = MutableStateFlow(appPrefs.overnightDetectEnabled)
    val overnightEnabled: StateFlow<Boolean> = _overnightEnabled.asStateFlow()

    private val _dischargeTest = MutableStateFlow(appPrefs.dischargeTest)
    val dischargeTest: StateFlow<DischargeTestState?> = _dischargeTest.asStateFlow()

    private val _activeChargerTest = MutableStateFlow<ActiveChargerTest?>(null)
    val activeChargerTest: StateFlow<ActiveChargerTest?> = _activeChargerTest.asStateFlow()

    private val _telemetry = MutableStateFlow(
        TelemetryState(
            appCountSinceTs = appPrefs.appCountSinceTs,
            batteryOptimizedIgnored = reader.isIgnoringBatteryOptimizations(),
            currentConvention = reader.currentConventionSummary(),
        ),
    )
    val telemetry: StateFlow<TelemetryState> = _telemetry.asStateFlow()

    private var selectedSessionId: Long? = null
    private var lastCurrentToCounterRatio: Double? = null

    private val _tabRequest = MutableStateFlow<Int?>(null)
    val tabRequest: StateFlow<Int?> = _tabRequest.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private fun str(id: Int, vararg args: Any): String = getApplication<Application>().getString(id, *args)

    fun refreshStatus() {
        OverlayService.sync(getApplication())
        LiveMonitorService.sync(getApplication())
        EnforceDozeService.sync(getApplication())
        _permissions.value = reader.permissions()
        _snapshot.value = reader.snapshot()
        _shizuku.value = ShizukuState(ShizukuShell.isRunning(), ShizukuShell.hasPermission())
        _applied.value = executor.history()
        _telemetry.update {
            it.copy(
                batteryOptimizedIgnored = reader.isIgnoringBatteryOptimizations(),
                currentConvention = reader.currentConventionSummary(),
            )
        }
        refreshRestricted()
        refreshStopped()
    }

    private fun refreshStopped() {
        val report = _diagnosis.value.report ?: return
        _stopped.value = report.apps.mapNotNull { names.packageOf(it.uid) }.filter(names::isStopped).toSet()
    }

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
        // Feed active charger & cable benchmark test if running while plugged in
        val test = _activeChargerTest.value
        if (test != null && s.charging) {
            val topo = _telemetry.value.topology
            val p = topo.packPowerW(-s.dischargeMa, s.voltageMv).coerceAtLeast(0.0)
            val eqMa = kotlin.math.abs(topo.equivalentCurrentMa(-s.dischargeMa)).toInt()
            _activeChargerTest.value = test.copy(
                powerSamplesW = (test.powerSamplesW + p).takeLast(300),
                currentSamplesMa = (test.currentSamplesMa + eqMa).takeLast(300),
                maxTempC = maxOf(test.maxTempC, s.temperatureC),
            )
        }
        // Recompute topology lazily if we haven't had a live reading before
        if (_live.value.size == 1) {
            refreshTelemetry(probeSysfs = false)
        }
    }

    /** Probes dumpsys battery, kernel sysfs nodes, thermal zones, and recomputes all health math. */
    fun refreshTelemetry(probeSysfs: Boolean = true) = viewModelScope.launch {
        if (probeSysfs) _telemetry.update { it.copy(probing = true) }
        val app = getApplication<Application>()
        val result = withContext(Dispatchers.IO) {
            val live = reader.live()
            val charger = reader.charger()
            val sysfs = if (probeSysfs) SysfsReader.probe() else _telemetry.value.sysfs
            val thermal = SysfsReader.readThermal(app, live.temperatureC)
            val reportCap = _diagnosis.value.report?.estimatedCapacityMah?.takeIf { it > 0 }
            val userOverride = appPrefs.designCapacityOverrideMah.takeIf { it > 0 }

            val topology = BatteryTopologyDetector.detect(
                TopologyInput(
                    manufacturer = Build.MANUFACTURER,
                    model = Build.MODEL,
                    device = Build.DEVICE,
                    product = Build.PRODUCT,
                    buildDisplay = Build.DISPLAY,
                    levelPct = live.levelPct,
                    voltageMv = live.voltageMv,
                    chargeCounterUah = live.chargeCounterUah,
                    batteryStatsCapacityMah = reportCap,
                    systemStateOfHealthPct = charger.stateOfHealthPct ?: sysfs.stateOfHealthPct,
                    cycleCount = charger.cycleCount ?: sysfs.cycleCount,
                    sysfs = sysfs,
                    userMode = appPrefs.topologyMode,
                    userDesignCapacityMah = userOverride,
                    currentToCounterRatio = lastCurrentToCounterRatio,
                ),
            )

            // Sync readings from completed charging sessions (idempotent — only save sessions not yet recorded)
            val sessions = chargingDb.sessions(limit = 40)
            val existingReadings = healthDb.readings(limit = 60)
            val existingTs = existingReadings.map { it.timestamp }.toSet()

            val endLevels = mutableListOf<Int>()
            val startLevels = mutableListOf<Int>()
            val maxTemps = mutableListOf<Double>()
            val minAtFull = mutableListOf<Double>()
            val throttledMins = mutableListOf<Double>()
            var totalChargedMah = 0.0

            for (session in sessions) {
                val samples = chargingDb.samples(session.id)
                val summary = ChargingAnalyzer.summarize(samples, topology.designCapacityMah, topology) ?: continue
                if (summary.currentToCounterRatio != null && lastCurrentToCounterRatio == null) {
                    lastCurrentToCounterRatio = summary.currentToCounterRatio
                }
                if (summary.mahAdded > 0) totalChargedMah += summary.mahAdded
                if (!session.active) {
                    endLevels += summary.endLevel
                    startLevels += summary.startLevel
                    maxTemps += summary.maxTempC
                    minAtFull += summary.minutesAtFull
                    throttledMins += summary.throttledMinutes

                    val endTs = session.endTs ?: session.startTs
                    val estCap = summary.estimatedCapacityMah
                    val qualifiesFull = BatteryMath.isQualifyingFullChargeSession(summary.startLevel, summary.endLevel)
                    if (qualifiesFull && estCap != null && endTs !in existingTs) {
                        val ols = BatteryMath.olsCapacity(samples, topology.capacityMultiplier, minDeltaSoc = BatteryMath.FULL_CHARGE_MIN_DELTA_SOC)
                        healthDb.saveReading(
                            HealthReading(
                                timestamp = endTs,
                                startLevelPct = summary.startLevel,
                                endLevelPct = summary.endLevel,
                                measuredFullMah = estCap.toDouble(),
                                mahAdded = summary.mahAdded,
                                avgTempC = summary.avgTempC,
                                rSquared = ols?.rSquared ?: summary.rSquared,
                                source = when {
                                    ols != null && ols.rSquared >= 0.7 -> "counter_ols"
                                    summary.mahFromCounter -> "counter_delta"
                                    else -> "coulomb_integral"
                                },
                                topologyMultiplier = topology.capacityMultiplier,
                            ),
                        )
                        if (endTs > appPrefs.lastFullChargeCalibrationTs) {
                            appPrefs.lastFullChargeCalibrationTs = endTs
                        }
                    }
                }
            }

            val allReadings = healthDb.readings(limit = 60)
            val tests = healthDb.chargerTests(limit = 30)
            val systemSoh = charger.stateOfHealthPct ?: sysfs.stateOfHealthPct

            // Sync last calibration timestamp from any valid qualifying reading already stored
            val latestQualTs = allReadings
                .filter { BatteryMath.isQualifyingFullCharge(it) }
                .maxOfOrNull { it.timestamp } ?: 0L
            if (latestQualTs > appPrefs.lastFullChargeCalibrationTs) {
                appPrefs.lastFullChargeCalibrationTs = latestQualTs
            }

            val healthEstimate = BatteryMath.estimateHealth(
                readings = allReadings,
                designCapacityMah = topology.designCapacityMah,
                liveRawCounterUah = live.chargeCounterUah ?: sysfs.rawChargeCounterUah,
                liveLevelPct = live.levelPct,
                topology = topology,
                systemSohPct = systemSoh,
            )

            val careScore = BatteryMath.computeCareScore(
                sessionEndLevels = endLevels,
                sessionStartLevels = startLevels,
                sessionMaxTempsC = maxTemps,
                sessionMinutesAtFull = minAtFull,
                sessionThrottledMinutes = throttledMins,
            )

            val historySamples = historyDb.since(System.currentTimeMillis() - 72 * 3_600_000L)
            val overnight = if (appPrefs.overnightDetectEnabled) {
                BatteryMath.detectOvernightDrain(
                    samples = historySamples,
                    capacityMah = healthEstimate?.measuredFullMah?.toInt() ?: topology.designCapacityMah,
                    preferNightWindow = true,
                )
            } else null

            val appCycles = if (topology.designCapacityMah > 0) totalChargedMah / topology.designCapacityMah else 0.0

            TelemetryState(
                sysfs = sysfs,
                thermal = thermal,
                topology = topology,
                healthEstimate = healthEstimate,
                careScore = careScore,
                readings = allReadings,
                chargerTests = tests,
                overnightDrain = overnight,
                batteryOptimizedIgnored = reader.isIgnoringBatteryOptimizations(),
                currentConvention = reader.currentConventionSummary(),
                probing = false,
                appCountedCycles = appCycles,
                appCountSinceTs = appPrefs.appCountSinceTs,
                systemSohPct = systemSoh,
                lastFullChargeCalibrationTs = appPrefs.lastFullChargeCalibrationTs,
            )
        }
        _telemetry.value = result
        // Also update DeviceSnapshot so FindingsEngine uses exact topology scaling
        _snapshot.update {
            it.copy(
                capacityMultiplier = result.topology.capacityMultiplier,
                designCapacityMah = result.topology.designCapacityMah,
            )
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        appPrefs.themeMode = mode
        _themeMode.value = mode
    }

    fun setTopologyMode(mode: TopologyMode) {
        appPrefs.topologyMode = mode
        _topologyMode.value = mode
        refreshTelemetry(probeSysfs = false)
    }

    fun setDesignCapacityOverride(mah: Int) {
        appPrefs.designCapacityOverrideMah = mah
        _designCapOverride.value = mah
        refreshTelemetry(probeSysfs = false)
    }

    fun setOvernightDetect(enabled: Boolean) {
        appPrefs.overnightDetectEnabled = enabled
        _overnightEnabled.value = enabled
        refreshTelemetry(probeSysfs = false)
    }

    fun resetCurrentConvention() {
        reader.resetCurrentConvention()
        _telemetry.update { it.copy(currentConvention = reader.currentConventionSummary()) }
        _message.value = "Current unit & sign calibration reset"
    }

    fun clearHealthReadings() = viewModelScope.launch {
        withContext(Dispatchers.IO) { healthDb.clearReadings() }
        refreshTelemetry(probeSysfs = false)
    }

    private val _calibrationReminderEnabled = MutableStateFlow(appPrefs.calibrationReminderEnabled)
    val calibrationReminderEnabled: StateFlow<Boolean> = _calibrationReminderEnabled.asStateFlow()

    fun setCalibrationReminderEnabled(enabled: Boolean) {
        appPrefs.calibrationReminderEnabled = enabled
        _calibrationReminderEnabled.value = enabled
        _message.value = if (enabled) "Weekly health calibration reminder enabled" else "Weekly health calibration reminder disabled"
    }

    fun captureLiveCalibrationReading() {
        _message.value = "Charge continuously for at least 65% of capacity to record a valid health reading. Shorter top-ups are ignored."
    }

    // --- Interactive Charger & Cable Benchmark ---
    fun startChargerTest() {
        val live = reader.live()
        if (!live.charging) {
            _message.value = str(R.string.msg_plug_in)
            return
        }
        val topo = _telemetry.value.topology
        val p = topo.packPowerW(-live.dischargeMa, live.voltageMv).coerceAtLeast(0.0)
        val eqMa = kotlin.math.abs(topo.equivalentCurrentMa(-live.dischargeMa)).toInt()
        _activeChargerTest.value = ActiveChargerTest(
            startTs = System.currentTimeMillis(),
            startLevel = live.levelPct,
            plugType = live.plugged,
            powerSamplesW = listOf(p),
            currentSamplesMa = listOf(eqMa),
            maxTempC = live.temperatureC,
        )
    }

    fun stopAndSaveChargerTest(name: String) = viewModelScope.launch {
        val test = _activeChargerTest.value ?: return@launch
        _activeChargerTest.value = null
        val live = reader.live()
        val label = name.trim().ifEmpty { "Test ${_telemetry.value.chargerTests.size + 1}" }
        withContext(Dispatchers.IO) {
            healthDb.saveChargerTest(
                ChargerTestResult(
                    name = label,
                    timestamp = System.currentTimeMillis(),
                    peakW = test.peakW,
                    avgW = test.avgW,
                    avgCurrentMa = test.avgMa,
                    startLevel = test.startLevel,
                    endLevel = live.levelPct,
                    maxTempC = test.maxTempC,
                    plugType = test.plugType,
                ),
            )
        }
        _message.value = "Saved \"$label\" (Peak " + "%.1f W".format(test.peakW) + ")"
        refreshTelemetry(probeSysfs = false)
    }

    fun cancelChargerTest() {
        _activeChargerTest.value = null
    }

    fun deleteChargerTest(id: Long) = viewModelScope.launch {
        withContext(Dispatchers.IO) { healthDb.deleteChargerTest(id) }
        refreshTelemetry(probeSysfs = false)
    }

    // --- Full Discharge Capacity Test ---
    fun startDischargeTest() {
        val live = reader.live()
        val state = DischargeTestState(live.timestamp, live.levelPct, live.chargeCounterUah)
        appPrefs.dischargeTest = state
        _dischargeTest.value = state
        _message.value = "Discharge test started at ${live.levelPct}%"
    }

    fun finishDischargeTest() = viewModelScope.launch {
        val state = _dischargeTest.value ?: return@launch
        val live = reader.live()
        val dropped = state.startLevel - live.levelPct
        appPrefs.dischargeTest = null
        _dischargeTest.value = null
        if (dropped < 10) {
            _message.value = "Need at least 10% discharge (currently $dropped%)"
            return@launch
        }
        val topo = _telemetry.value.topology
        val startC = state.startCounterUah
        val endC = live.chargeCounterUah
        if (startC != null && endC != null && startC > endC) {
            val mahUsed = topo.correctedChargeMah(startC - endC)
            val fullMah = mahUsed / (dropped / 100.0)
            withContext(Dispatchers.IO) {
                healthDb.saveReading(
                    HealthReading(
                        timestamp = System.currentTimeMillis(),
                        startLevelPct = state.startLevel,
                        endLevelPct = live.levelPct,
                        measuredFullMah = fullMah,
                        mahAdded = mahUsed,
                        avgTempC = live.temperatureC,
                        rSquared = null,
                        source = "discharge_test",
                        topologyMultiplier = topo.capacityMultiplier,
                    ),
                )
            }
            _message.value = "Discharge test saved: %,d mAh (%.1f%%)".format(
                fullMah.toInt(), fullMah / topo.designCapacityMah * 100.0,
            )
            refreshTelemetry(probeSysfs = false)
        } else {
            _message.value = "Charge counter delta unavailable for this test"
        }
    }

    fun refreshCpu() = viewModelScope.launch {
        val direct = try {
            CpuState(info = CpuInfoParser.parse(ShellRunner.dumpsys("cpuinfo")))
        } catch (_: ServiceUnavailableException) {
            CpuState(unavailable = true)
        } catch (e: PermissionDeniedException) {
            CpuState(error = str(R.string.err_permission_denied, e.permission))
        } catch (e: Throwable) {
            CpuState(error = e.message ?: e.javaClass.simpleName)
        }
        _cpu.value = if (direct.info?.processes.isNullOrEmpty() && ShizukuShell.hasPermission()) {
            try {
                val r = ShizukuShell.capture("dumpsys cpuinfo")
                val info = CpuInfoParser.parse(r.stdout.ifBlank { r.stderr })
                if (info.processes.isNotEmpty()) CpuState(info = info) else direct
            } catch (_: Throwable) {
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
                val rawReport = BatteryStatsParser.parse(ShellRunner.dumpsys("batterystats"))
                val topo = _telemetry.value.topology
                val measuredFull = _telemetry.value.healthEstimate?.measuredFullMah
                val scaled = BatteryStatsScaler.scale(rawReport, topo, measuredFull)
                val report = scaled.report
                val snap = reader.snapshot().copy(
                    capacityMultiplier = topo.capacityMultiplier,
                    designCapacityMah = topo.designCapacityMah,
                )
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
                Triple(scaled, FindingsEngine.evaluate(report, snap, names::name, names::packageOf, restrictable::get), restrictable)
            }
            val scaled = result.first
            val report = scaled.report
            val now = System.currentTimeMillis()
            val previous = planPrefs.record(
                report.startClockTime, now,
                report.screenOffPctPerHour.takeIf { report.screenOffTimeMs >= MIN_SCREEN_OFF_FOR_RATE_MS },
            )
            _markedDone.value = planPrefs.markedDone
            _diagnosis.value = DiagnosisState(
                report = report,
                rawReport = scaled.report.copy(
                    dischargeMah = scaled.rawDischargeMah,
                    estimatedCapacityMah = scaled.rawEstimatedCapacityMah,
                ),
                mahScaleFactor = scaled.scaleFactor,
                mahCalibrationNote = scaled.calibrationNote,
                findings = result.second,
                analyzedAt = now,
                restrictable = result.third,
                previousCycle = previous,
            )
            runCatching {
                val top3 = pl.foxsoftware.batterywatch.widgets.TopAppsFormatter.pickTop3(
                    apps = report.apps,
                    nameOf = names::name,
                    totalDischargeMah = report.dischargeMah,
                )
                pl.foxsoftware.batterywatch.widgets.WidgetSummaryCache.saveFromAnalysis(
                    context = getApplication(),
                    topApps = top3,
                    dischargedPct = report.dischargedPctUpper,
                    screenOnMs = report.screenOnTimeMs,
                    screenOffMs = report.screenOffTimeMs,
                    timestamp = now,
                )
                pl.foxsoftware.batterywatch.widgets.WidgetUpdater.updateAll(getApplication())
            }
            refreshStopped()
            refreshTelemetry(probeSysfs = false)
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
                from = maxOf(from, samples.firstOrNull()?.timestamp ?: from),
                to = to,
            )
        }
    }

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

    fun onShizukuResult() {
        refreshStatus()
        if (_shizuku.value.granted) {
            refreshTelemetry(probeSysfs = true)
            if (_diagnosis.value.report == null && !_diagnosis.value.loading) analyze()
        }
    }

    fun grantPermissionsViaShizuku() = viewModelScope.launch {
        val app = getApplication<Application>()
        PermissionSetup.grantViaShizuku(app.packageName)
        refreshStatus()
        var p = _permissions.value
        if (!p.usageOpAllowed && ShizukuShell.hasPermission()) {
            val opViaShell = PermissionSetup.isUsageOpAllowedViaShizuku(app.packageName)
            if (opViaShell) {
                p = p.copy(usageStats = true, usageOpAllowed = true)
                _permissions.value = p
            }
        }
        val missing = p.missingAdb()
        _message.value = when {
            missing.isEmpty() -> str(R.string.perm_shizuku_done)
            missing == listOf("PACKAGE_USAGE_STATS") && ShizukuShell.hasPermission() ->
                "Core permissions granted! OriginOS/vivo restricts pm grant PACKAGE_USAGE_STATS, so live stats use Shizuku. You can also enable Usage Access manually in Settings."
            else -> str(R.string.perm_shizuku_failed, missing.joinToString(", "))
        }
        refreshTelemetry(probeSysfs = true)
        analyze()
    }

    private fun designCapacityMah(): Int = _telemetry.value.topology.designCapacityMah.takeIf { it > 0 }
        ?: _diagnosis.value.report?.estimatedCapacityMah?.takeIf { it > 0 }
        ?: 5000

    private fun readChargingSettings() = ChargingSettings(
        chargingPrefs.autoMonitor, chargingPrefs.targetLevel, chargingPrefs.tempAlarmC, chargingPrefs.lastAutoStartFailedAt,
    )

    fun refreshCharging(full: Boolean = false) = viewModelScope.launch {
        val design = designCapacityMah()
        val topo = _telemetry.value.topology
        val state = withContext(Dispatchers.IO) {
            val sessions = chargingDb.sessions()
            val chosen = selectedSessionId?.let { id -> sessions.firstOrNull { it.id == id } }
                ?: sessions.firstOrNull { it.id == chargingActive.value }
                ?: sessions.firstOrNull()
            val charger = reader.charger()
            val detail = chosen?.let { session ->
                val samples = chargingDb.samples(session.id)
                val summary = ChargingAnalyzer.summarize(samples, design, topo)
                val notes = summary?.let {
                    ChargingAnalyzer.notes(it, session.maxChargerW, design, wired = Plug.isWired(session.plug))
                }.orEmpty()
                ChargingDetail(session, samples, summary, notes)
            }
            var avg = _charging.value.avgCapacityMah
            var avgN = _charging.value.capacitySessions
            if (full) {
                val caps = sessions.filter { !it.active }.take(10).mapNotNull {
                    ChargingAnalyzer.summarize(chargingDb.samples(it.id), design, topo)?.estimatedCapacityMah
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

    val overlayRunning: StateFlow<Boolean> = OverlayService.running

    private val _overlayFields = MutableStateFlow(OverlayPrefs(app).fields)
    val overlayFields: StateFlow<Set<OverlayField>> = _overlayFields.asStateFlow()

    fun setOverlayField(field: OverlayField, on: Boolean) {
        val next = if (on) _overlayFields.value + field else _overlayFields.value - field
        if (next.isEmpty()) return
        OverlayService.setFields(getApplication(), next)
        _overlayFields.value = next
    }

    fun setOverlay(on: Boolean) {
        val app = getApplication<Application>()
        if (!on) {
            OverlayService.disable(app)
        } else if (!OverlayService.enable(app) && android.provider.Settings.canDrawOverlays(app)) {
            _message.value = str(R.string.msg_overlay_blocked)
        }
    }

    fun wantOverlayAfterPermission() {
        OverlayPrefs(getApplication()).enabled = true
    }

    // --- Live Running Notification (every metric toggleable in Settings) ---
    private val liveNotifPrefs = LiveNotifPrefs(app)
    val liveNotifRunning: StateFlow<Boolean> = LiveMonitorService.running

    private val _liveNotifMetrics = MutableStateFlow(liveNotifPrefs.metrics)
    val liveNotifMetrics: StateFlow<Set<LiveNotifMetric>> = _liveNotifMetrics.asStateFlow()

    private val _liveNotifInterval = MutableStateFlow(liveNotifPrefs.intervalSeconds)
    val liveNotifInterval: StateFlow<Int> = _liveNotifInterval.asStateFlow()

    private val _liveNotifShowPctIcon = MutableStateFlow(liveNotifPrefs.showPercentIcon)
    val liveNotifShowPctIcon: StateFlow<Boolean> = _liveNotifShowPctIcon.asStateFlow()

    fun setLiveNotifEnabled(on: Boolean) {
        val app = getApplication<Application>()
        if (on) {
            if (!LiveMonitorService.enable(app)) {
                _message.value = "System blocked starting live notification. Allow notifications and retry."
            }
        } else {
            LiveMonitorService.disable(app)
        }
    }

    fun setLiveNotifMetric(metric: LiveNotifMetric, on: Boolean) {
        val next = if (on) _liveNotifMetrics.value + metric else _liveNotifMetrics.value - metric
        if (next.isEmpty()) return
        liveNotifPrefs.metrics = next
        _liveNotifMetrics.value = next
        LiveMonitorService.refreshNow(getApplication())
    }

    fun setLiveNotifInterval(seconds: Int) {
        val clamped = seconds.coerceIn(2, 30)
        liveNotifPrefs.intervalSeconds = clamped
        _liveNotifInterval.value = clamped
        LiveMonitorService.refreshNow(getApplication())
    }

    fun setLiveNotifShowPctIcon(on: Boolean) {
        liveNotifPrefs.showPercentIcon = on
        _liveNotifShowPctIcon.value = on
        LiveMonitorService.refreshNow(getApplication())
    }

    // --- Forensics Sleep Session & Baseline Deltas ---
    private val forensicsPrefs = app.getSharedPreferences("forensics", android.content.Context.MODE_PRIVATE)

    private val _forensicsBaseline = MutableStateFlow(
        forensicsPrefs.getString("baseline", null)?.let(ForensicsEngine::fromJson),
    )
    val forensicsBaseline: StateFlow<ForensicsBaseline?> = _forensicsBaseline.asStateFlow()

    private val _autoSleepTracker = MutableStateFlow(forensicsPrefs.getBoolean("auto_sleep", true))
    val autoSleepTracker: StateFlow<Boolean> = _autoSleepTracker.asStateFlow()

    fun setAutoSleepTracker(on: Boolean) {
        forensicsPrefs.edit().putBoolean("auto_sleep", on).apply()
        _autoSleepTracker.value = on
    }

    fun markForensicsBaseline() {
        val report = _diagnosis.value.report
        if (report == null) {
            _message.value = "Analyze battery stats first to mark a baseline"
            return
        }
        val level = _live.value.lastOrNull()?.levelPct ?: reader.live().levelPct
        val base = ForensicsEngine.captureBaseline(report, level, "Checkpoint")
        forensicsPrefs.edit().putString("baseline", ForensicsEngine.toJson(base)).apply()
        _forensicsBaseline.value = base
        _message.value = "Sleep baseline saved at $level%"
    }

    // --- Per-App Control, Quarantine & Wakelock Blocker ---
    private val appController = AppController(app)

    private val _appControlState = MutableStateFlow<AppControlState?>(null)
    val appControlState: StateFlow<AppControlState?> = _appControlState.asStateFlow()

    private val _appControlBusy = MutableStateFlow(false)
    val appControlBusy: StateFlow<Boolean> = _appControlBusy.asStateFlow()

    /** Feedback shown directly inside AppControlSheet (never hidden behind ModalBottomSheet). */
    private val _appControlMessage = MutableStateFlow<String?>(null)
    val appControlMessage: StateFlow<String?> = _appControlMessage.asStateFlow()

    fun clearAppControlMessage() {
        _appControlMessage.value = null
    }

    fun inspectApp(pkg: String, uid: Int) = viewModelScope.launch {
        _appControlBusy.value = true
        _appControlState.value = appController.inspect(pkg, uid)
        _appControlBusy.value = false
    }

    fun applyAppPreset(state: AppControlState, preset: QuarantinePreset) = viewModelScope.launch {
        _appControlBusy.value = true
        val msg = appController.applyPreset(state, preset)
        DozeController.invalidateRestrictedCache()
        _appControlMessage.value = msg
        _message.value = msg
        _appControlState.value = appController.inspect(state.packageName, state.uid)
        _appControlBusy.value = false
        refreshRestricted()
        refreshStopped()
    }

    fun setAppStandbyBucket(state: AppControlState, bucket: Int) = viewModelScope.launch {
        _appControlBusy.value = true
        _appControlState.value = state.copy(standbyBucket = bucket)
        val msg = appController.setStandbyBucket(state, bucket)
        _appControlMessage.value = msg
        _message.value = msg
        _appControlState.value = appController.inspect(state.packageName, state.uid)
        _appControlBusy.value = false
    }

    fun setAppBgAllowed(state: AppControlState, allow: Boolean) = viewModelScope.launch {
        _appControlBusy.value = true
        _appControlState.value = state.copy(runAnyInBg = if (allow) "allow" else "ignore")
        val msg = appController.setBackgroundAllowed(state, allow)
        DozeController.invalidateRestrictedCache()
        _appControlMessage.value = msg
        _message.value = msg
        _appControlState.value = appController.inspect(state.packageName, state.uid)
        _appControlBusy.value = false
        refreshRestricted()
    }

    fun setAppWakeLockAllowed(state: AppControlState, allow: Boolean) = viewModelScope.launch {
        _appControlBusy.value = true
        _appControlState.value = state.copy(wakeLockOp = if (allow) "allow" else "ignore")
        val msg = appController.setWakeLockAllowed(state, allow)
        val refreshed = appController.inspect(state.packageName, state.uid)
        _appControlState.value = refreshed
        _appControlMessage.value = if (refreshed.wakeLockAllowed != allow && refreshed.shizukuAvailable) {
            "$msg · OriginOS reported WAKE_LOCK=${refreshed.wakeLockOp}"
        } else {
            msg
        }
        _message.value = _appControlMessage.value
        _appControlBusy.value = false
    }

    fun setAppDozeExempt(state: AppControlState, whitelisted: Boolean) = viewModelScope.launch {
        _appControlBusy.value = true
        _appControlState.value = state.copy(dozeWhitelisted = whitelisted)
        val msg = appController.setDozeWhitelisted(state, whitelisted)
        _appControlMessage.value = msg
        _message.value = msg
        _appControlState.value = appController.inspect(state.packageName, state.uid)
        _appControlBusy.value = false
    }

    fun setAppSuspended(state: AppControlState, suspend: Boolean) = viewModelScope.launch {
        _appControlBusy.value = true
        _appControlState.value = state.copy(suspended = suspend)
        val msg = appController.setSuspended(state, suspend)
        _appControlMessage.value = msg
        _message.value = msg
        _appControlState.value = appController.inspect(state.packageName, state.uid)
        _appControlBusy.value = false
    }

    fun forceStopAndRefresh(state: AppControlState) = viewModelScope.launch {
        _appControlBusy.value = true
        val msg = appController.forceStop(state.packageName)
        _appControlMessage.value = msg
        _message.value = msg
        _appControlState.value = appController.inspect(state.packageName, state.uid)
        _appControlBusy.value = false
        refreshStopped()
    }

    fun restoreAppDefaults(pkg: String) = viewModelScope.launch {
        val current = _appControlState.value ?: return@launch
        _appControlBusy.value = true
        val msg = appController.restoreDefaults(pkg, current.uid)
        DozeController.invalidateRestrictedCache()
        _appControlMessage.value = msg
        _message.value = msg
        _appControlState.value = appController.inspect(pkg, current.uid)
        _appControlBusy.value = false
        refreshRestricted()
        refreshStopped()
    }

    // --- EnforceDoze Automation, Doze Session Log & Auto-Close Apps ---
    private val dozePrefs = DozePrefs(app)
    private val dozeDb = DozeDb(app)

    private val _dozeEnabled = MutableStateFlow(dozePrefs.enabled)
    val dozeEnabled: StateFlow<Boolean> = _dozeEnabled.asStateFlow()

    private val _dozeDelaySeconds = MutableStateFlow(dozePrefs.delaySeconds)
    val dozeDelaySeconds: StateFlow<Int> = _dozeDelaySeconds.asStateFlow()

    private val _dozeDisableMotion = MutableStateFlow(dozePrefs.disableMotion)
    val dozeDisableMotion: StateFlow<Boolean> = _dozeDisableMotion.asStateFlow()

    private val _dozeAllowCharging = MutableStateFlow(dozePrefs.allowWhileCharging)
    val dozeAllowCharging: StateFlow<Boolean> = _dozeAllowCharging.asStateFlow()

    private val _dozeTuneConstants = MutableStateFlow(dozePrefs.tuneDozeConstants)
    val dozeTuneConstants: StateFlow<Boolean> = _dozeTuneConstants.asStateFlow()

    private val _dozeKeepForcedOnUnlock = MutableStateFlow(dozePrefs.keepForcedOnUnlock)
    val dozeKeepForcedOnUnlock: StateFlow<Boolean> = _dozeKeepForcedOnUnlock.asStateFlow()

    private val _autoCloseEnabled = MutableStateFlow(dozePrefs.autoCloseEnabled)
    val autoCloseEnabled: StateFlow<Boolean> = _autoCloseEnabled.asStateFlow()

    private val _autoCloseDelaySeconds = MutableStateFlow(dozePrefs.autoCloseDelaySeconds)
    val autoCloseDelaySeconds: StateFlow<Int> = _autoCloseDelaySeconds.asStateFlow()

    private val _autoClosePackages = MutableStateFlow(dozePrefs.autoClosePackages)
    val autoClosePackages: StateFlow<Set<String>> = _autoClosePackages.asStateFlow()

    private val _enforceRestrictedOnScreenOff = MutableStateFlow(dozePrefs.enforceRestrictedOnScreenOff)
    val enforceRestrictedOnScreenOff: StateFlow<Boolean> = _enforceRestrictedOnScreenOff.asStateFlow()

    private val _morningReportEnabled = MutableStateFlow(dozePrefs.morningReportEnabled)
    val morningReportEnabled: StateFlow<Boolean> = _morningReportEnabled.asStateFlow()

    fun setMorningReportEnabled(enabled: Boolean) {
        dozePrefs.morningReportEnabled = enabled
        _morningReportEnabled.value = enabled
        _message.value = if (enabled) "Morning overnight report enabled" else "Morning overnight report disabled"
    }

    fun sendMorningReportPreview() = viewModelScope.launch(Dispatchers.IO) {
        val posted = pl.foxsoftware.batterywatch.doze.DozeNotifier.maybeSendMorningReport(
            getApplication(),
            forcePreview = true,
        )
        _message.value = if (posted) {
            "Sent morning overnight report preview"
        } else {
            "No sleep/Doze data recorded yet — try again after a screen-off session"
        }
    }

    private val _dozeSessions = MutableStateFlow<List<DozeSessionRecord>>(emptyList())
    val dozeSessions: StateFlow<List<DozeSessionRecord>> = _dozeSessions.asStateFlow()

    private val _dozeEvents = MutableStateFlow<List<DozeEventRecord>>(emptyList())
    val dozeEvents: StateFlow<List<DozeEventRecord>> = _dozeEvents.asStateFlow()

    val dozeRunning: StateFlow<Boolean> = EnforceDozeService.running
    val dozeCurrentState: StateFlow<DeviceIdleSnapshot> = EnforceDozeService.currentState

    fun refreshDozeData() = viewModelScope.launch(Dispatchers.IO) {
        _dozeSessions.value = runCatching { dozeDb.sessions(40) }.getOrDefault(emptyList())
        _dozeEvents.value = runCatching { dozeDb.events(80) }.getOrDefault(emptyList())
        if (ShizukuShell.hasPermission()) {
            val liveSnap = DozeController.queryState()
            if (liveSnap.deepState != "UNKNOWN") {
                _dozeLiveSnapshot.value = liveSnap
            }
        }
    }

    private val _dozeLiveSnapshot = MutableStateFlow(DeviceIdleSnapshot())
    val dozeLiveSnapshot: StateFlow<DeviceIdleSnapshot> = _dozeLiveSnapshot.asStateFlow()

    fun clearDozeLogs() = viewModelScope.launch(Dispatchers.IO) {
        dozeDb.clearAll()
        _dozeSessions.value = emptyList()
        _dozeEvents.value = emptyList()
        _message.value = "Doze session history cleared"
    }

    fun setDozeEnabled(on: Boolean) {
        dozePrefs.enabled = on
        _dozeEnabled.value = on
        if (on) {
            EnforceDozeService.syncConfig(getApplication())
        } else {
            EnforceDozeService.sync(getApplication())
            if (!EnforceDozeService.running.value &&
                (dozePrefs.forcedActive || dozePrefs.constantsApplied) &&
                ShizukuShell.hasPermission()
            ) {
                viewModelScope.launch {
                    DozeController.exitForcedDoze(
                        reenableMotion = true,
                        restoreConstants = dozePrefs.constantsApplied,
                    )
                    dozePrefs.forcedActive = false
                    dozePrefs.constantsApplied = false
                    refreshDozeData()
                }
            }
        }
        _message.value = if (on) {
            if (ShizukuShell.hasPermission()) "Force Deep Doze enabled & active" else "Force Deep Doze enabled — grant Shizuku permission"
        } else {
            "Force Deep Doze disabled & OEM defaults restored"
        }
    }

    fun setDozeDelay(seconds: Int) {
        val clamped = seconds.coerceIn(0, 1800)
        dozePrefs.delaySeconds = clamped
        _dozeDelaySeconds.value = clamped
    }

    fun setDozeDisableMotion(on: Boolean) {
        dozePrefs.disableMotion = on
        _dozeDisableMotion.value = on
        if (dozePrefs.enabled) EnforceDozeService.syncConfig(getApplication())
    }

    fun setDozeAllowCharging(on: Boolean) {
        dozePrefs.allowWhileCharging = on
        _dozeAllowCharging.value = on
        if (dozePrefs.enabled) EnforceDozeService.syncConfig(getApplication())
    }

    fun setDozeTuneConstants(on: Boolean) {
        dozePrefs.tuneDozeConstants = on
        _dozeTuneConstants.value = on
        EnforceDozeService.syncConfig(getApplication())
        _message.value = if (on) "Comatose+ Doze tuning enabled" else "Comatose+ Doze tuning disabled (restoring defaults)"
    }

    fun setDozeKeepForcedOnUnlock(on: Boolean) {
        dozePrefs.keepForcedOnUnlock = on
        _dozeKeepForcedOnUnlock.value = on
        if (dozePrefs.enabled) EnforceDozeService.syncConfig(getApplication())
        _message.value = if (on) "Always-On Deep Doze active (screen on & off)" else "Doze lock pauses on unlock (re-arms on screen off)"
    }

    fun forceDozeNow() = viewModelScope.launch {
        if (!ShizukuShell.hasPermission()) {
            _message.value = "Shizuku permission required for Force Deep Doze"
            return@launch
        }
        val app = getApplication<Application>()
        if (EnforceDozeService.running.value) {
            EnforceDozeService.forceNow(app)
        } else {
            DozeController.selfExempt(app.packageName)
            val snap = DozeController.forceDeepDoze(
                disableMotion = dozePrefs.disableMotion,
                tuneConstants = dozePrefs.tuneDozeConstants,
            )
            dozePrefs.forcedActive = true
            if (dozePrefs.tuneDozeConstants) dozePrefs.constantsApplied = true
            _dozeLiveSnapshot.value = snap
            withContext(Dispatchers.IO) {
                dozeDb.logEvent("FORCED_DEEP", snap.deepState, "Manual Deep Doze (tuned=${snap.tunedConstantsActive})")
            }
        }
        _message.value = "Deep Doze triggered via Shizuku"
        refreshDozeData()
    }

    fun exitDozeNow() = viewModelScope.launch {
        if (!ShizukuShell.hasPermission()) {
            _message.value = "Shizuku permission required to exit Force Deep Doze"
            return@launch
        }
        val app = getApplication<Application>()
        if (EnforceDozeService.running.value) {
            EnforceDozeService.exitNow(app)
        } else {
            val snap = DozeController.exitForcedDoze(
                reenableMotion = dozePrefs.disableMotion,
                restoreConstants = dozePrefs.constantsApplied,
            )
            dozePrefs.forcedActive = false
            dozePrefs.constantsApplied = false
            _dozeLiveSnapshot.value = snap
            withContext(Dispatchers.IO) {
                dozeDb.logEvent("UNFORCE", snap.deepState, "Manual exit & restored OEM Doze defaults")
            }
        }
        _message.value = "Exited Forced Deep Doze"
        refreshDozeData()
    }

    fun setAutoCloseEnabled(on: Boolean) {
        dozePrefs.autoCloseEnabled = on
        _autoCloseEnabled.value = on
        EnforceDozeService.sync(getApplication())
        _message.value = if (on) "Auto-Close engine enabled" else "Auto-Close engine disabled"
    }

    fun setAutoCloseDelay(seconds: Int) {
        dozePrefs.autoCloseDelaySeconds = seconds
        _autoCloseDelaySeconds.value = seconds
    }

    fun setAutoClosePackage(pkg: String, on: Boolean) {
        val next = dozePrefs.setAutoClosePackage(pkg, on)
        _autoClosePackages.value = next
        if (on && !_autoCloseEnabled.value) {
            dozePrefs.autoCloseEnabled = true
            _autoCloseEnabled.value = true
        }
        EnforceDozeService.sync(getApplication())
        val msg = if (on) "Added $pkg to Auto-Close" else "Removed $pkg from Auto-Close"
        _appControlMessage.value = msg
        _message.value = msg
    }

    fun setEnforceRestrictedOnScreenOff(on: Boolean) {
        dozePrefs.enforceRestrictedOnScreenOff = on
        _enforceRestrictedOnScreenOff.value = on
        EnforceDozeService.sync(getApplication())
        _message.value = if (on) {
            "Manually restricted apps will be blocked & stopped on screen off"
        } else {
            "Screen-off blocking of restricted apps disabled"
        }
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
        const val MIN_SCREEN_OFF_FOR_RATE_MS = 3_600_000L
    }
}
