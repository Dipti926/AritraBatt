package pl.foxsoftware.batterywatch.domain

import androidx.annotation.StringRes
import pl.foxsoftware.batterywatch.R
import pl.foxsoftware.batterywatch.data.AppUsage
import pl.foxsoftware.batterywatch.data.BatteryStatsReport
import kotlin.math.roundToInt

enum class Severity(@StringRes val label: Int) {
    HIGH(R.string.severity_high), MEDIUM(R.string.severity_medium), LOW(R.string.severity_low), INFO(R.string.severity_info),
}

/** Akcja proponowana przy ustaleniu. Wykonanie w [ActionExecutor]. */
sealed interface FixAction {
    val label: Txt

    data class SetGlobal(val key: String, val value: Int, override val label: Txt) : FixAction
    data class SetSystem(val key: String, val value: Int, override val label: Txt) : FixAction
    /** Wymaga Shizuku; bez niego [fallback]. */
    data class ShellCommand(val command: String, val undoCommand: String?, override val label: Txt, val fallback: FixAction?) : FixAction
    /** [component]: „pakiet/klasa”, gdy ekran nie ma własnej akcji (np. ekran gestów producenta). */
    data class OpenSettings(
        val intentAction: String,
        override val label: Txt,
        val packageName: String? = null,
        val component: String? = null,
    ) : FixAction
    data class RestrictApp(val packageName: String, override val label: Txt = txt(R.string.action_restrict_background)) : FixAction
}

data class Finding(
    val id: String,
    val severity: Severity,
    val title: Txt,
    val detail: Txt,
    val actions: List<FixAction> = emptyList(),
    /** Szacowany spadek zużycia przy zgaszonym ekranie po wykonaniu planu, w %/h; null = nie da się oszacować. */
    val gainPctPerHour: Double? = null,
    /** Aplikacja, której dotyczy ustalenie: kilka ustaleń jednej aplikacji ma wspólny, niesumowalny zysk. */
    val appUid: Int? = null,
)

/** Bieżące ustawienia i stan telefonu potrzebne regułom. Null = nieznane. */
data class DeviceSnapshot(
    val screenOffTimeoutMs: Long? = null,
    val autoBrightness: Boolean? = null,
    val wifiScanAlways: Boolean? = null,
    val bleScanAlways: Boolean? = null,
    val screenOffGestures: Boolean? = null,
    /** Skrót do ekranu gestów, który na tym telefonie się otwiera ([GestureShortcuts]); null = brak. */
    val gesturesShortcut: FixAction.OpenSettings? = null,
    /** Build.MANUFACTURER, do podpowiedzi, gdzie szukać gestów. */
    val manufacturer: String? = null,
    val levelPct: Int? = null,
    val chargeCounterUah: Long? = null,
    /** Liczba gotowych kart SIM (fizycznych i eSIM); null = nieznana. */
    val activeSims: Int? = null,
    /** Cell capacity multiplier from BatteryTopologyDetector (2.0 for dual-cell HALs reporting 1 cell). */
    val capacityMultiplier: Double = 1.0,
    /** Optional resolved design capacity override from BatteryTopologyDetector. */
    val designCapacityMah: Int? = null,
)

object FindingsEngine {

    /** Słaby sygnał przez tyle % czasu na baterii daje ustalenie (dwa razy tyle: wysoka waga). */
    const val WEAK_SIGNAL_PCT = 20.0
    /** Szukanie sieci przez tyle % czasu na baterii daje ustalenie (trzy razy tyle: wysoka waga). */
    const val SCANNING_PCT = 5.0

    const val ACTION_SCANNING_SETTINGS = "android.settings.LOCATION_SCANNING_SETTINGS"
    const val ACTION_OPLUS_GESTURES = "com.oplus.action.ScreenOffGestureList"
    const val ACTION_DISPLAY_SETTINGS = "android.settings.DISPLAY_SETTINGS"
    const val ACTION_APP_DETAILS = "android.settings.APPLICATION_DETAILS_SETTINGS"
    const val ACTION_WIFI_SETTINGS = "android.settings.WIFI_SETTINGS"
    const val ACTION_BLUETOOTH_SETTINGS = "android.settings.BLUETOOTH_SETTINGS"
    /** Na większości telefonów otwiera ekran sieci komórkowej (preferowany typ sieci). */
    const val ACTION_MOBILE_NETWORK = "android.settings.DATA_ROAMING_SETTINGS"
    const val ACTION_AIRPLANE_MODE_SETTINGS = "android.settings.AIRPLANE_MODE_SETTINGS"
    /** Ekran danych w tle dla jednej aplikacji (URI package:). */
    const val ACTION_APP_BACKGROUND_DATA = "android.settings.IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS"

    /** Systemowe UID-y, których nie ma sensu "ograniczać". */
    private fun isSystemUid(uid: Int) = uid % 100_000 < 10_000

    /**
     * @param packageOf UID -> nazwa pakietu (null, gdy nieznana).
     * @param restrictablePackage UID -> pakiet, który wolno ograniczać (null dla aplikacji systemowych).
     */
    fun evaluate(
        r: BatteryStatsReport,
        device: DeviceSnapshot,
        appName: (Int) -> String = { "UID $it" },
        packageOf: (Int) -> String? = { null },
        restrictablePackage: (Int) -> String? = { null },
    ): List<Finding> {
        val out = mutableListOf<Finding>()
        val offH = r.screenOffTimeMs / 3_600_000.0
        // mAh przy zgaszonym ekranie -> %/h, proporcjonalnie do zmierzonego spadku
        val pctPerMah = if (r.screenOffDischargeMah > 0) r.screenOffPctPerHour / r.screenOffDischargeMah else 0.0
        fun gain(mah: Double) = (mah * pctPerMah).takeIf { it >= 0.05 }
        val onH = r.screenOnTimeMs / 3_600_000.0

        // 1. Zużycie przy zgaszonym ekranie
        if (offH >= 1.0) {
            val rate = r.screenOffPctPerHour
            val sev = when {
                rate > 1.5 -> Severity.HIGH
                rate > 0.8 -> Severity.MEDIUM
                else -> null
            }
            if (sev != null) {
                val causes = screenOffCauses(r, appName, restrictablePackage)
                val after = (rate - causes.sumOf { it.pctPerHour }).coerceAtLeast(0.0)
                out += Finding(
                    "screen_off_drain", sev,
                    txt(R.string.finding_screen_off_drain_title, rate),
                    joinTxt(
                        txt(
                            R.string.finding_screen_off_drain_detail,
                            fmt(r.screenOffTimeMs), r.dischargedPctScreenOff, r.screenOffDischargeMah.roundToInt(),
                        ),
                        if (causes.isEmpty()) txt(R.string.finding_screen_off_no_app_causes) else joinTxt(
                            txt(
                                R.string.finding_screen_off_causes,
                                Txt.Join(
                                    causes.map { txt(R.string.screen_off_cause_item, it.name, it.pctPerHour, it.mah.roundToInt()) },
                                    ", ",
                                ),
                            ),
                            txt(R.string.finding_screen_off_after, after),
                            // Aplikacje tłumaczą tylko część: reszta to modem, Wi-Fi, wybudzenia (osobne wnioski)
                            if (after > 1.0) txt(R.string.finding_screen_off_rest) else null,
                        ),
                    ),
                    causes.mapNotNull { c ->
                        when {
                            c.packageName != null -> FixAction.RestrictApp(c.packageName, txt(R.string.action_restrict_app, c.name))
                            c.isFlashlight -> device.gesturesShortcut
                            else -> null
                        }
                    },
                )
            }
        }

        // 2. Ekran włączony
        if (onH >= 0.5) {
            val bright = r.brightnessPct["bright"] ?: 0.0
            val share = if (r.dischargeMah > 0) r.screenOnDischargeMah / r.dischargeMah * 100 else 0.0
            if (share > 60 && (bright > 35 || device.autoBrightness == false)) out += Finding(
                "screen_on", Severity.MEDIUM,
                txt(R.string.finding_screen_on_title, share.roundToInt()),
                joinTxt(
                    txt(R.string.finding_screen_on_detail, r.screenOnPctPerHour, bright),
                    if (device.autoBrightness == false) txt(R.string.finding_auto_brightness_off) else null,
                ),
                listOfNotNull(
                    if (device.autoBrightness == false) {
                        FixAction.SetSystem("screen_brightness_mode", 1, txt(R.string.action_enable_auto_brightness))
                    } else null,
                    FixAction.OpenSettings(ACTION_DISPLAY_SETTINGS, txt(R.string.action_display_settings)),
                ),
            )
        }
        device.screenOffTimeoutMs?.let { t ->
            if (t > 120_000) out += Finding(
                "timeout", if (t >= 600_000) Severity.MEDIUM else Severity.LOW,
                txt(R.string.finding_timeout_title, fmt(t)),
                txt(R.string.finding_timeout_detail),
                listOf(30_000, 60_000).map {
                    FixAction.SetSystem("screen_off_timeout", it, txt(R.string.action_timeout_after, fmt(it.toLong())))
                },
            )
        }

        // 3. Latarka przy zgaszonym ekranie
        r.globalOnBatteryScreenOff("flashlight")?.let { f ->
            val ms = f.durationMs ?: 0
            if (ms > 5 * 60_000) {
                val culprit = r.apps.filter { (it.screenOffComponents["flashlight"]?.mah ?: 0.0) > 1 }
                    .maxByOrNull { it.screenOffComponents["flashlight"]!!.mah }
                val who = culprit?.let { appName(it.uid) }
                val gesture = culprit?.let { packageOf(it.uid) }?.contains("gesture") == true
                out += Finding(
                    "flashlight_screen_off", if (ms > 20 * 60_000) Severity.HIGH else Severity.MEDIUM,
                    txt(R.string.finding_flashlight_title, fmt(ms)),
                    joinTxt(
                        who?.let { txt(R.string.finding_flashlight_by, f.mah.roundToInt(), it) }
                            ?: txt(R.string.finding_flashlight_mah, f.mah.roundToInt()),
                        if (gesture || device.screenOffGestures == true) txt(R.string.finding_flashlight_gesture) else null,
                        // Bez przycisku: gdzie szukać gestów u tego producenta
                        if (device.gesturesShortcut == null) txt(GestureShortcuts.hint(device.manufacturer)) else null,
                    ),
                    // Tylko skrót, który na tym telefonie się otwiera; inaczej otworzyłyby się ogólne Ustawienia
                    listOfNotNull(device.gesturesShortcut),
                    gainPctPerHour = gain(f.mah),
                )
            }
        }

        // 4. Łączność
        val onBattH = r.timeOnBatteryMs / 3_600_000.0
        if (onBattH > 1 && r.connectivityChanges / onBattH > 30) out += Finding(
            "connectivity", if (r.connectivityChanges / onBattH > 100) Severity.HIGH else Severity.MEDIUM,
            txt(R.string.finding_connectivity_title, r.connectivityChanges),
            txt(R.string.finding_connectivity_detail, fmt(r.wifiDisconnectedMs), r.cellPoorSignalPct),
            listOf(FixAction.OpenSettings(ACTION_WIFI_SETTINGS, txt(R.string.action_wifi_settings))),
        )
        // 4b. Słaby zasięg: modem nadaje mocniej i dłużej, a bez zasięgu telefon szuka sieci
        val scanningPct = if (r.timeOnBatteryMs > 0) r.signalScanningMs * 100.0 / r.timeOnBatteryMs else 0.0
        if (onBattH > 1 && (r.cellPoorSignalPct >= WEAK_SIGNAL_PCT || scanningPct >= SCANNING_PCT)) out += Finding(
            "weak_signal",
            if (r.cellPoorSignalPct >= 2 * WEAK_SIGNAL_PCT || scanningPct >= 3 * SCANNING_PCT) Severity.HIGH else Severity.MEDIUM,
            txt(R.string.finding_weak_signal_title),
            joinTxt(
                if (r.cellPoorSignalPct >= WEAK_SIGNAL_PCT) txt(R.string.finding_weak_signal_detail, r.cellPoorSignalPct) else null,
                if (scanningPct >= SCANNING_PCT) txt(R.string.finding_weak_signal_scanning, fmt(r.signalScanningMs)) else null,
                // Każda karta osobno trzyma połączenie z siecią, więc przy słabym zasięgu koszt rośnie
                if ((device.activeSims ?: 0) >= 2) txt(R.string.finding_weak_signal_dual_sim) else null,
                txt(R.string.finding_weak_signal_wifi_calling),
            ),
            listOf(
                FixAction.OpenSettings(ACTION_MOBILE_NETWORK, txt(R.string.action_mobile_network)),
                FixAction.OpenSettings(ACTION_AIRPLANE_MODE_SETTINGS, txt(R.string.action_airplane_settings)),
            ),
        )
        if (r.wifiMulticastWakelockMs > 30 * 60_000) out += Finding(
            "multicast", Severity.LOW,
            txt(R.string.finding_multicast_title, fmt(r.wifiMulticastWakelockMs)),
            txt(R.string.finding_multicast_detail),
        )

        // 5. Doze
        if (offH >= 2) {
            val deepShare = r.deepIdleMs.toDouble() / r.screenOffTimeMs * 100
            if (deepShare < 40) out += Finding(
                "doze", Severity.MEDIUM,
                txt(R.string.finding_doze_title, deepShare),
                txt(R.string.finding_doze_detail),
            )
        }

        // 6. Skanowanie
        if (device.bleScanAlways == true || device.wifiScanAlways == true) out += Finding(
            "scanning", Severity.LOW,
            txt(R.string.finding_scanning_title),
            txt(R.string.finding_scanning_detail, fmt(r.bluetoothScanMs)),
            listOfNotNull(
                if (device.bleScanAlways == true) {
                    FixAction.SetGlobal("ble_scan_always_enabled", 0, txt(R.string.action_disable_bt_scan))
                } else null,
                if (device.wifiScanAlways == true) FixAction.ShellCommand(
                    "cmd wifi set-scan-always-available disabled",
                    "cmd wifi set-scan-always-available enabled",
                    txt(R.string.action_disable_wifi_scan),
                    FixAction.OpenSettings(ACTION_SCANNING_SETTINGS, txt(R.string.action_disable_wifi_scan)),
                ) else null,
            ),
        )

        // 7. Aplikacje
        for (app in r.apps) {
            if (isSystemUid(app.uid)) continue
            val name = appName(app.uid)
            val restrict = listOfNotNull(restrictablePackage(app.uid)?.let { FixAction.RestrictApp(it) })
            // Latarka ma osobne ustalenie, więc nie liczymy jej jako "pracy w tle".
            val offMah = app.onBatteryScreenOffMah - (app.screenOffComponents["flashlight"]?.mah ?: 0.0)
            if (offMah > 10) {
                out += Finding(
                    "bg_${app.uid}", if (offMah > 40) Severity.HIGH else Severity.MEDIUM,
                    txt(R.string.finding_bg_title, name, offMah.roundToInt()),
                    txt(
                        R.string.finding_bg_detail,
                        fmt(app.backgroundMs), fmt(app.fgServiceMs), fmt(app.cpuUserMs + app.cpuSystemMs), app.wakeupAlarms,
                    ),
                    restrict,
                    gainPctPerHour = gain(offMah), appUid = app.uid,
                )
            } else if (app.wakeupAlarms > 50) {
                out += Finding(
                    "alarms_${app.uid}", Severity.LOW,
                    txt(R.string.finding_alarms_title, name, app.wakeupAlarms),
                    txt(R.string.finding_alarms_detail),
                    restrict,
                    appUid = app.uid,
                )
            }
            // GPS przy zgaszonym ekranie (Android nazywa składową "gnss", starsze wersje "gps")
            (app.screenOffComponents["gnss"] ?: app.screenOffComponents["gps"])?.let { g ->
                val ms = g.durationMs ?: 0
                if (g.mah >= 5 || ms >= 10 * 60_000) out += Finding(
                    "gps_${app.uid}", if (g.mah >= 20 || ms >= 30 * 60_000) Severity.MEDIUM else Severity.LOW,
                    txt(R.string.finding_gps_title, name, fmt(ms)),
                    txt(R.string.finding_gps_detail, g.mah.roundToInt()),
                    listOfNotNull(
                        packageOf(app.uid)?.let { FixAction.OpenSettings(ACTION_APP_DETAILS, txt(R.string.action_app_permissions, name), it) },
                    ),
                    gainPctPerHour = gain(g.mah), appUid = app.uid,
                )
            }
            // Transmisja komórkowa przy zgaszonym ekranie
            app.screenOffComponents["mobile_radio"]?.takeIf { it.mah >= 5 }?.let { m ->
                out += Finding(
                    "mobile_data_${app.uid}", if (m.mah >= 20) Severity.MEDIUM else Severity.LOW,
                    txt(R.string.finding_mobile_data_title, name, m.mah.roundToInt()),
                    txt(R.string.finding_mobile_data_detail, app.mobileRxBytes / (1024.0 * 1024)),
                    listOfNotNull(
                        packageOf(app.uid)?.let { FixAction.OpenSettings(ACTION_APP_BACKGROUND_DATA, txt(R.string.action_app_background_data, name), it) },
                    ) + restrict,
                    gainPctPerHour = gain(m.mah), appUid = app.uid,
                )
            }
            if (app.chargingMah > 500) out += Finding(
                "charging_heavy_${app.uid}", Severity.INFO,
                txt(R.string.finding_charging_heavy_title, name, app.chargingMah.roundToInt()),
                txt(R.string.finding_charging_heavy_detail),
            )
        }
        r.partialWakelocks.filter { it.durationMs > 10 * 60_000 }.forEach { w ->
            val uid = w.owner?.let(pl.foxsoftware.batterywatch.data.BatteryStatsParser::parseUid)
            out += Finding(
                "wl_${w.owner}_${w.name}", Severity.LOW,
                txt(R.string.finding_wakelock_title, fmt(w.durationMs), uid?.let(appName) ?: w.owner),
                // Audio-wakelocki (AudioMix, AudioOffload, AudioIn…) to zwykle odtwarzanie – tylko wtedy to mówimy.
                txt(
                    if (w.name.startsWith("Audio")) R.string.finding_wakelock_detail_audio else R.string.finding_wakelock_detail,
                    w.name, w.count,
                ),
            )
        }

        // 7b. Sprzętowe źródła wybudzeń (wakelocki jądra i powody wybudzeń), każde z planem
        if (onBattH > 1) for (s in WakeupSources.group(r.kernelWakelocks, r.wakeupReasons)) {
            val perHour = s.wakeups / onBattH
            if (perHour < 20 && s.longestMs < 20 * 60_000) continue
            val alarmApps = if (s.source == WakeSource.ALARMS) {
                r.apps.filter { !isSystemUid(it.uid) && it.wakeupAlarms >= 20 }.sortedByDescending { it.wakeupAlarms }.take(2)
            } else emptyList()
            out += Finding(
                "wake_${s.source.name.lowercase()}",
                if (perHour >= 60 || s.longestMs >= 60 * 60_000) Severity.MEDIUM else Severity.LOW,
                txt(R.string.finding_wake_title, txt(s.source.label), s.wakeups, perHour),
                joinTxt(
                    txt(R.string.finding_wake_top, s.top.joinToString(", "), fmt(s.longestMs)),
                    txt(s.source.plan),
                    if (alarmApps.isNotEmpty()) txt(
                        R.string.finding_wake_alarm_apps,
                        alarmApps.joinToString(", ") { "${appName(it.uid)} (${it.wakeupAlarms}×)" },
                    ) else null,
                ),
                wakeActions(s.source, device, alarmApps.mapNotNull { a ->
                    restrictablePackage(a.uid)?.let { FixAction.RestrictApp(it, txt(R.string.action_restrict_app, appName(a.uid))) }
                }),
            )
        }

        // 8. Kondycja baterii (przybliżenie z licznika ładunku z korektą dual-cell)
        val level = device.levelPct
        val counter = device.chargeCounterUah
        val designCap = device.designCapacityMah?.takeIf { it > 0 } ?: r.estimatedCapacityMah
        if (level != null && counter != null && level >= 20 && designCap > 0) {
            val scaledMah = (counter / 1000.0) * device.capacityMultiplier
            val fullMah = scaledMah / (level / 100.0)
            val health = fullMah / designCap * 100
            if (health < 85 && health >= 25) out += Finding(
                "battery_health", if (health < 75) Severity.MEDIUM else Severity.LOW,
                txt(R.string.finding_health_title, health),
                txt(R.string.finding_health_detail, scaledMah.roundToInt(), level, fullMah.roundToInt(), designCap),
            )
        }

        return out.sortedBy { it.severity.ordinal }
    }

    /** Aplikacja (albo latarka) jako przyczyna zużycia przy zgaszonym ekranie. */
    data class OffCause(
        val name: Txt, val mah: Double, val pctPerHour: Double, val packageName: String?, val isFlashlight: Boolean = false,
    )

    /**
     * Do 3 największych przyczyn zużycia przy zgaszonym ekranie, z udziałem w %/h.
     * Estymaty mAh przeliczamy proporcjonalnie do zmierzonego spadku, żeby suma nie przekroczyła rzeczywistego %/h.
     */
    fun screenOffCauses(
        r: BatteryStatsReport,
        appName: (Int) -> String,
        restrictablePackage: (Int) -> String?,
    ): List<OffCause> {
        if (r.screenOffDischargeMah <= 0) return emptyList()
        val pctPerMah = r.screenOffPctPerHour / r.screenOffDischargeMah
        val flashlight = r.globalOnBatteryScreenOff("flashlight")?.mah ?: 0.0
        val apps = r.apps.filter { !isSystemUid(it.uid) }.map { a ->
            // Latarka to osobna przyczyna z osobnym planem (gest), więc nie liczymy jej aplikacji.
            val mah = a.onBatteryScreenOffMah - (a.screenOffComponents["flashlight"]?.mah ?: 0.0)
            OffCause(Txt.Raw(appName(a.uid)), mah, mah * pctPerMah, restrictablePackage(a.uid))
        }
        val all = apps + OffCause(txt(R.string.cause_flashlight), flashlight, flashlight * pctPerMah, null, isFlashlight = true)
        // Ten sam próg co ustalenie "praca w tle": każda wymieniona przyczyna ma w planie swój krok.
        return all.filter { it.mah > 10 && it.pctPerHour >= 0.05 }.sortedByDescending { it.mah }.take(3)
    }

    private fun wakeActions(source: WakeSource, device: DeviceSnapshot, restrictApps: List<FixAction>): List<FixAction> = when (source) {
        WakeSource.MODEM -> listOf(FixAction.OpenSettings(ACTION_MOBILE_NETWORK, txt(R.string.action_mobile_network)))
        WakeSource.WIFI -> listOf(FixAction.OpenSettings(ACTION_WIFI_SETTINGS, txt(R.string.action_wifi_settings)))
        WakeSource.BLUETOOTH -> listOfNotNull(
            if (device.bleScanAlways == true) {
                FixAction.SetGlobal("ble_scan_always_enabled", 0, txt(R.string.action_disable_bt_scan))
            } else null,
            FixAction.OpenSettings(ACTION_BLUETOOTH_SETTINGS, txt(R.string.action_bluetooth_settings)),
        )
        WakeSource.SENSORS -> listOfNotNull(
            device.gesturesShortcut,
            FixAction.OpenSettings(ACTION_DISPLAY_SETTINGS, txt(R.string.action_display_aod)),
        )
        WakeSource.ALARMS -> restrictApps
    }

    fun fmt(ms: Long): String {
        val totalMin = ms / 60_000
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h > 0 -> "${h}h ${m}min"
            totalMin > 0 -> "${m} min"
            else -> "${ms / 1000} s"
        }
    }
}

/** Pomocniczo dla UI: krótka nazwa składowej zużycia. */
fun AppUsage.topScreenOffComponent(): String? =
    screenOffComponents.maxByOrNull { it.value.mah }?.takeIf { it.value.mah > 1 }?.key
