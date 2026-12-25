package pl.foxsoftware.batterywatch.data

import android.Manifest
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.view.inputmethod.InputMethodManager
import androidx.annotation.StringRes
import pl.foxsoftware.batterywatch.R
import pl.foxsoftware.batterywatch.domain.DeviceSnapshot
import pl.foxsoftware.batterywatch.domain.FixAction
import pl.foxsoftware.batterywatch.domain.GestureShortcuts
import pl.foxsoftware.batterywatch.domain.txt

data class LiveBattery(
    val timestamp: Long,
    val levelPct: Int,
    /** Dodatni = pobór z baterii, ujemny = ładowanie. */
    val dischargeMa: Int,
    val voltageMv: Int,
    val temperatureC: Double,
    val charging: Boolean,
    /** Kod z [Plug] albo null, gdy na baterii. */
    val plugged: String?,
    val chargeCounterUah: Long?,
    val screenOn: Boolean,
    /** Exact unmodified integer from BATTERY_PROPERTY_CURRENT_NOW. */
    val rawCurrentNow: Int = 0,
) {
    val powerMw: Double get() = dischargeMa * voltageMv / 1000.0
}

data class PermissionStatus(
    val dump: Boolean,
    val batteryStats: Boolean,
    val writeSecureSettings: Boolean,
    val writeSettings: Boolean,
    val usageStats: Boolean,
    val usageOpAllowed: Boolean = usageStats,
    val usagePermGranted: Boolean = usageStats,
) {
    val allAdbGranted get() = dump && batteryStats && writeSecureSettings && usageStats

    /** Nazwy brakujących uprawnień nadawanych przez ADB (lub Shizuku), do komunikatu. */
    fun missingAdb(): List<String> = buildList {
        if (!dump) add("DUMP")
        if (!batteryStats) add("BATTERY_STATS")
        if (!writeSecureSettings) add("WRITE_SECURE_SETTINGS")
        if (!usageStats) add("PACKAGE_USAGE_STATS")
    }
}

/** Szczegóły zasilania i stanu baterii (część pól producenci podają, część nie). */
data class ChargerInfo(
    /** BatteryManager.BATTERY_PLUGGED_*; 0 = odłączony. */
    val pluggedRaw: Int,
    /** Kod z [Plug]. */
    val plugged: String?,
    val status: Int,
    /** Moc deklarowana przez ładowarkę (max_charging_current × max_charging_voltage). */
    val maxChargerW: Double?,
    @StringRes val health: Int,
    val cycleCount: Int?,
    /** State of Health w %, jeśli system go udostępnia. */
    val stateOfHealthPct: Int?,
    val technology: String?,
) {
    val connected get() = pluggedRaw != 0
    val wired get() = pluggedRaw == BatteryManager.BATTERY_PLUGGED_AC || pluggedRaw == BatteryManager.BATTERY_PLUGGED_USB
    @get:StringRes
    val statusLabel: Int
        get() = when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> R.string.status_charging
            BatteryManager.BATTERY_STATUS_FULL -> R.string.status_full
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> R.string.status_not_charging
            BatteryManager.BATTERY_STATUS_DISCHARGING -> R.string.status_discharging
            else -> R.string.status_unknown
        }
}

class DeviceReader(private val context: Context) {

    private val bm = context.getSystemService(BatteryManager::class.java)
    private val pm = context.getSystemService(PowerManager::class.java)

    fun live(): LiveBattery {
        val sticky = context.registerReceiver(null, BATTERY_FILTER)
        val status = sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val counter = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER).takeIf { it > 0 }
        val rawCurrent = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        return LiveBattery(
            timestamp = System.currentTimeMillis(),
            levelPct = level,
            dischargeMa = normalizeCurrent(rawCurrent, plugged == 0, charging),
            voltageMv = sticky?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0,
            temperatureC = (sticky?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0,
            charging = charging,
            plugged = pluggedLabel(plugged),
            chargeCounterUah = counter,
            screenOn = pm.isInteractive,
            rawCurrentNow = rawCurrent,
        )
    }

    fun charger(): ChargerInfo {
        val sticky = context.registerReceiver(null, BATTERY_FILTER)
        val plugged = sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        // Ukryte, ale publicznie dostępne extra: µA i µV
        val maxUa = sticky?.getIntExtra("max_charging_current", 0) ?: 0
        val maxUv = sticky?.getIntExtra("max_charging_voltage", 0) ?: 0
        val maxW = if (maxUa > 0 && maxUv > 0) maxUa.toDouble() * maxUv / 1e12 else null
        val cycles = if (Build.VERSION.SDK_INT >= 34) {
            sticky?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1)?.takeIf { it >= 0 }
        } else null
        // BATTERY_PROPERTY_STATE_OF_HEALTH (=10) to @SystemApi, ale z BATTERY_STATS bywa dostępne
        val soh = try {
            bm.getIntProperty(10).takeIf { it in 1..100 }
        } catch (_: Exception) {
            null
        }
        return ChargerInfo(
            pluggedRaw = plugged,
            plugged = pluggedLabel(plugged),
            status = sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1,
            maxChargerW = maxW?.takeIf { it in 0.5..300.0 },
            health = when (sticky?.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)) {
                BatteryManager.BATTERY_HEALTH_GOOD -> R.string.health_good
                BatteryManager.BATTERY_HEALTH_OVERHEAT -> R.string.health_overheat
                BatteryManager.BATTERY_HEALTH_DEAD -> R.string.health_dead
                BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> R.string.health_over_voltage
                BatteryManager.BATTERY_HEALTH_COLD -> R.string.health_cold
                BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> R.string.health_failure
                else -> R.string.health_unknown
            },
            cycleCount = cycles,
            stateOfHealthPct = soh,
            technology = sticky?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY),
        )
    }

    private fun pluggedLabel(plugged: Int): String? = when (plugged) {
        BatteryManager.BATTERY_PLUGGED_AC -> Plug.AC
        BatteryManager.BATTERY_PLUGGED_USB -> Plug.USB
        BatteryManager.BATTERY_PLUGGED_WIRELESS -> Plug.WIRELESS
        0 -> null
        else -> Plug.OTHER
    }

    /**
     * Producenci raportują CURRENT_NOW różnie: w µA albo mA, z różnym znakiem. Konwencję urządzenia
     * poznajemy z kolejnych odczytów ([CurrentNormalizer]) i zapamiętujemy między uruchomieniami.
     * Wynik: mA, dodatni przy rozładowaniu.
     */
    private fun normalizeCurrent(raw: Int, onBattery: Boolean, charging: Boolean): Int {
        val convention = learnCurrentConvention(context, raw, onBattery)
        return CurrentNormalizer.dischargeMa(raw, convention, onBattery, charging)
    }

    fun snapshot(): DeviceSnapshot {
        val cr = context.contentResolver
        val live = live()
        return DeviceSnapshot(
            screenOffTimeoutMs = Settings.System.getLong(cr, Settings.System.SCREEN_OFF_TIMEOUT, -1).takeIf { it > 0 },
            autoBrightness = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, -1)
                .takeIf { it >= 0 }?.let { it == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC },
            wifiScanAlways = wifiScanAlways(),
            bleScanAlways = Settings.Global.getInt(cr, "ble_scan_always_enabled", -1).takeIf { it >= 0 }?.let { it == 1 },
            screenOffGestures = Settings.System.getInt(cr, "oplus_screen_off_gesture_state", -1).takeIf { it >= 0 }?.let { it == 1 },
            gesturesShortcut = gesturesShortcut(),
            manufacturer = Build.MANUFACTURER,
            levelPct = live.levelPct,
            chargeCounterUah = live.chargeCounterUah,
            activeSims = activeSims(),
        )
    }

    /**
     * Od Androida 11 to ustawienie trzyma moduł Wi-Fi, a `Settings.Global` bywa nieaktualne
     * (np. po `cmd wifi set-scan-always-available`). Global zostaje tylko jako zapas.
     */
    @Suppress("DEPRECATION")
    private fun wifiScanAlways(): Boolean? = try {
        context.getSystemService(WifiManager::class.java)?.isScanAlwaysAvailable
    } catch (_: Exception) {
        null
    } ?: Settings.Global.getInt(context.contentResolver, "wifi_scan_always_enabled", -1).takeIf { it >= 0 }?.let { it == 1 }

    /**
     * Gotowe karty SIM (fizyczne i eSIM). getSimState(slot) nie wymaga READ_PHONE_STATE,
     * w przeciwieństwie do SubscriptionManager. Null, gdy telefon nie ma modemu albo odczyt się nie uda.
     */
    private fun activeSims(): Int? = try {
        val tm = context.getSystemService(TelephonyManager::class.java)
        tm?.let { t -> (0 until t.activeModemCount).count { t.getSimState(it) == TelephonyManager.SIM_STATE_READY } }
    } catch (_: Exception) {
        null
    }

    /** Czy jakaś aktywność obsługuje [action] (ekrany producenta, np. gesty OnePlus/OPPO). */
    fun canOpen(action: String): Boolean =
        context.packageManager.resolveActivity(Intent(action), PackageManager.MATCH_DEFAULT_ONLY) != null

    /** Pierwszy kandydat z [GestureShortcuts], który na tym telefonie da się otworzyć. */
    fun gesturesShortcut(): FixAction.OpenSettings? {
        val pm = context.packageManager
        for (c in GestureShortcuts.candidates) {
            val label = txt(c.label)
            val shortcut = when (c) {
                is GestureShortcuts.Candidate.Action ->
                    if (canOpen(c.action)) FixAction.OpenSettings(c.action, label) else null
                is GestureShortcuts.Candidate.Component -> {
                    val cn = ComponentName.unflattenFromString(c.component) ?: continue
                    // Jawny komponent rozwiąże się nawet nieeksportowany, a wtedy start skończy się SecurityException
                    val info = try {
                        pm.getActivityInfo(cn, 0)
                    } catch (_: PackageManager.NameNotFoundException) {
                        null
                    }
                    if (info?.exported == true && info.isEnabled) FixAction.OpenSettings(Intent.ACTION_MAIN, label, component = c.component) else null
                }
                is GestureShortcuts.Candidate.LaunchPackage ->
                    pm.getLaunchIntentForPackage(c.packageName)?.component?.let {
                        FixAction.OpenSettings(Intent.ACTION_MAIN, label, component = it.flattenToString())
                    }
            }
            if (shortcut != null) return shortcut
        }
        return null
    }

    fun permissions(): PermissionStatus {
        fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        val appOps = context.getSystemService(AppOpsManager::class.java)
        val opMode = try {
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT >= 36) {
                appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            } else {
                appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            }
        } catch (_: Exception) {
            AppOpsManager.MODE_IGNORED
        }
        val permGranted = granted(Manifest.permission.PACKAGE_USAGE_STATS)
        // OriginOS 7 / vivo / iQOO may return MODE_DEFAULT or deny pm grant while still allowing queryEvents via AppOp.
        val opAllowed = opMode == AppOpsManager.MODE_ALLOWED || (opMode == AppOpsManager.MODE_DEFAULT && permGranted)
        val probeWorks = if (opAllowed || permGranted) {
            try {
                val usm = context.getSystemService(android.app.usage.UsageStatsManager::class.java)
                val now = System.currentTimeMillis()
                usm?.queryEvents(now - 60_000L, now) != null
            } catch (_: Exception) {
                false
            }
        } else false
        val usageWorking = opAllowed || permGranted || probeWorks
        return PermissionStatus(
            dump = granted(Manifest.permission.DUMP),
            batteryStats = granted(Manifest.permission.BATTERY_STATS),
            writeSecureSettings = granted(Manifest.permission.WRITE_SECURE_SETTINGS),
            writeSettings = Settings.System.canWrite(context),
            usageStats = usageWorking,
            usageOpAllowed = opAllowed || probeWorks,
            usagePermGranted = permGranted,
        )
    }

    fun isIgnoringBatteryOptimizations(): Boolean = try {
        pm.isIgnoringBatteryOptimizations(context.packageName)
    } catch (_: Exception) {
        false
    }

    fun currentConventionSummary(): String {
        val c = CurrentConventionStore.cached
        val unit = when (c?.microAmps) {
            true -> "µA"
            false -> "mA"
            null -> "auto"
        }
        val sign = when {
            c?.signed == true && c.dischargeSign == -1 -> "signed (−discharge)"
            c?.signed == true && c.dischargeSign == 1 -> "signed (+discharge)"
            c?.dischargeSign == -1 -> "−discharge"
            c?.dischargeSign == 1 -> "+discharge"
            else -> "learning"
        }
        return "$unit · $sign"
    }

    fun resetCurrentConvention() {
        CurrentConventionStore.cached = null
        context.getSharedPreferences("current_convention", Context.MODE_PRIVATE).edit().clear().apply()
    }

    companion object {
        private val BATTERY_FILTER = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
    }
}

/** Konwencja prądu wspólna dla wszystkich [DeviceReader] w procesie; zapisywana tylko przy zmianie. */
private object CurrentConventionStore {
    @Volatile var cached: CurrentConvention? = null
}

@Synchronized
private fun learnCurrentConvention(context: Context, raw: Int, onBattery: Boolean): CurrentConvention {
    val sp = context.getSharedPreferences("current_convention", Context.MODE_PRIVATE)
    val current = CurrentConventionStore.cached ?: CurrentConvention(
        microAmps = if (sp.contains("micro_amps")) sp.getBoolean("micro_amps", false) else null,
        dischargeSign = sp.getInt("discharge_sign", 0).takeIf { it != 0 },
        signed = sp.getBoolean("signed", false),
    )
    val next = CurrentNormalizer.learn(current, raw, onBattery)
    if (next != current) {
        sp.edit().apply {
            next.microAmps?.let { putBoolean("micro_amps", it) } ?: remove("micro_amps")
            putInt("discharge_sign", next.dischargeSign ?: 0)
            putBoolean("signed", next.signed)
        }.apply()
    }
    CurrentConventionStore.cached = next
    return next
}

/** UID -> czytelna nazwa i pakiet. */
/** Użytkownik aplikacji-klonów (OnePlus/OPPO/Xiaomi „Dual apps”). */
private const val CLONE_USER_ID = 999

class AppNames(private val context: Context) {

    private val pm = context.packageManager
    private val cache = mutableMapOf<Int, Pair<String, String?>>()

    private val systemUidNames = mapOf(
        0 to R.string.uid_kernel,
        1000 to R.string.uid_android,
        1001 to R.string.uid_radio,
        1017 to R.string.uid_keystore,
        1019 to R.string.uid_drm,
        1040 to R.string.uid_mediaex,
        1041 to R.string.uid_audioserver,
        1046 to R.string.uid_mediacodec,
        1047 to R.string.uid_cameraserver,
        1073 to R.string.uid_network_stack,
        1082 to R.string.uid_art,
        2000 to R.string.uid_shell,
    )

    /** Nazwy własne, których się nie tłumaczy. */
    private val systemUidLiterals = mapOf(1002 to "Bluetooth", 1010 to "Wi-Fi", 1013 to "Media", 1021 to "GPS", 1027 to "NFC")

    /** Etykieta -> UID-y, które ją dostały; do rozróżniania aplikacji o tej samej nazwie (np. dwie "Zdjęcia"). */
    private val labelOwners = mutableMapOf<String, MutableSet<Int>>()

    @Synchronized
    private fun resolve(uid: Int): Pair<String, String?> = cache.getOrPut(uid) {
        systemUidNames[uid]?.let { return@getOrPut context.getString(it) to null }
        systemUidLiterals[uid]?.let { return@getOrPut it to null }
        val pkg = packagesForUid(uid)
            ?: return@getOrPut systemUserName(uid) to null
        val label = try {
            // MATCH_UNINSTALLED_PACKAGES: aplikacja może być zainstalowana tylko w innym profilu (np. Private Space).
            pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES).loadLabel(pm).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            pkg
        }
        val owners = labelOwners.getOrPut(label) { mutableSetOf() }
        owners += uid
        if (owners.size > 1) {
            // Druga aplikacja o tej samej nazwie: dopisz rozróżnienie obu (pierwsza jest już w cache).
            owners.filter { it != uid }.forEach { other ->
                cache[other]?.second?.let { otherPkg -> cache[other] = disambiguate(label, otherPkg, other) to otherPkg }
            }
            return@getOrPut disambiguate(label, pkg, uid) to pkg
        }
        withClone(label, uid) to pkg
    }

    /**
     * Pakiet dla UID-u. UID z innego użytkownika (Private Space, profil służbowy, klon) wymaga od Androida 15
     * INTERACT_ACROSS_USERS – bez niego getPackagesForUid rzuca SecurityException (issue #13). Wtedy szukamy
     * tej samej aplikacji (appId) u bieżącego użytkownika; jeśli jej tam nie ma, zostaje numer UID.
     * Uprawnienie nadaje opcjonalnie setup_permissions.sh.
     */
    private fun packagesForUid(uid: Int): String? {
        try {
            pm.getPackagesForUid(uid)?.firstOrNull()?.let { return it }
        } catch (_: SecurityException) {
        }
        val appId = uid % 100_000
        if (appId == uid) return null
        return try {
            pm.getPackagesForUid(appId)?.firstOrNull()
        } catch (_: SecurityException) {
            null
        }
    }

    private fun isOtherUser(uid: Int) = uid / 100_000 != Process.myUid() / 100_000

    private fun withClone(label: String, uid: Int) = when (uid / 100_000) {
        Process.myUid() / 100_000 -> label
        CLONE_USER_ID -> context.getString(R.string.app_clone, label)
        else -> context.getString(R.string.app_other_profile, label)
    }

    /** "com.oneplus.gallery" -> "Zdjęcia (oneplus)"; gdy to nie pomaga, pełna nazwa pakietu. */
    private fun disambiguate(label: String, pkg: String, uid: Int): String {
        val parts = pkg.split('.')
        val hint = parts.getOrNull(1)?.takeIf { parts.size > 2 && it !in genericSegments } ?: pkg
        return withClone("$label ($hint)", uid)
    }

    private val genericSegments = setOf("android", "app", "apps")

    /**
     * Nazwy kont systemowych (AID z android_filesystem_config.h; zweryfikowane `id -nu` na Androidzie 16),
     * dla UID-ów bez pakietu i bez przetłumaczonej nazwy. Os.getpwuid nie jest publicznym API.
     */
    private val systemAidNames = mapOf(
        1003 to "graphics", 1012 to "install", 1016 to "vpn", 1018 to "usb", 1020 to "mdnsr", 1023 to "media_rw",
        1036 to "logd", 1043 to "metricsd", 1044 to "webserv", 1045 to "debuggerd", 1048 to "firewall", 1049 to "trunks",
        1052 to "dns_tether", 1053 to "webview_zygote", 1055 to "media_audio", 1058 to "tombstoned",
        1062 to "automotive_evs", 1066 to "statsd", 1067 to "incidentd", 1068 to "secure_element", 1069 to "lmkd",
        1070 to "llkd", 1071 to "iorapd", 1072 to "gpu_service", 1074 to "gsid", 1075 to "fsverity_cert",
        1076 to "credstore", 1077 to "external_storage", 1078 to "ext_data_rw", 1079 to "ext_obb_rw",
        1080 to "context_hub", 1081 to "virtualizationservice", 1083 to "uwb", 1084 to "thread_network", 1085 to "diced",
        1086 to "dmesgd", 1087 to "jc_weaver", 1088 to "jc_strongbox", 1089 to "jc_identitycred", 1090 to "sdk_sandbox",
        1091 to "security_log_writer", 1092 to "prng_seeder", 1093 to "uprobestats", 1094 to "cros_ec", 1095 to "mmd",
        9999 to "nobody",
    )

    /** UID systemowy bez pakietu: nazwa konta systemowego (np. 1066 -> "System: statsd"), inaczej numer. */
    private fun systemUserName(uid: Int): String =
        systemAidNames[uid]?.let { context.getString(R.string.uid_system_named, it) } ?: "UID $uid"

    fun name(uid: Int): String = resolve(uid).first
    fun packageOf(uid: Int): String? = resolve(uid).second

    /**
     * Pakiet, który można bezpiecznie ograniczyć w tle. Wykluczamy rdzeń systemu i usługi Google/OnePlus,
     * ale nie wszystkie aplikacje z flagą systemową (np. preinstalowany YouTube można ograniczyć).
     * Liczone dla wielu UID-ów naraz (raz na analizę): aplikacje pełniące funkcję w systemie (launcher,
     * klawiatury, SMS, telefon, ułatwienia dostępu) czytane raz, a nie dla każdej aplikacji.
     * [companions]: aplikacje towarzyszące urządzeniom (zegarek, Android Auto) z [CompanionAppsParser].
     * Wynik: UID -> pakiet, tylko dla tych, które wolno ograniczać.
     */
    fun restrictablePackages(uids: Iterable<Int>, companions: Set<String> = emptySet()): Map<Int, String> {
        // Ekran główny (np. com.motorola.launcher3): ograniczenie albo zatrzymanie psuje pulpit.
        // Włączone klawiatury (np. Gboard): po zatrzymaniu nie da się nic wpisać.
        // Domyślne SMS i telefon: po ograniczeniu wiadomości i połączenia mogą nie dochodzić.
        // Ułatwienia dostępu (np. nagrywanie rozmów): ograniczona usługa przestaje działać.
        // Aplikacje towarzyszące: ograniczenie zrywa połączenie z zegarkiem albo samochodem.
        val inUse = buildSet {
            homePackage()?.let(::add)
            addAll(keyboardPackages())
            smsPackage()?.let(::add)
            dialerPackage()?.let(::add)
            addAll(accessibilityPackages())
            addAll(companions)
        }
        return uids.mapNotNull { uid -> restrictablePackage(uid, inUse)?.let { uid to it } }.toMap()
    }

    private fun restrictablePackage(uid: Int, inUse: Set<String>): String? {
        // Polecenia ograniczania działają na bieżącego użytkownika – nie ruszamy aplikacji z innego profilu.
        if (isOtherUser(uid)) return null
        val pkg = packageOf(uid) ?: return null
        if (pkg == context.packageName || pkg in inUse) return null
        return try {
            val info = pm.getApplicationInfo(pkg, 0)
            val system = info.flags and ApplicationInfo.FLAG_SYSTEM != 0
            val persistent = info.flags and ApplicationInfo.FLAG_PERSISTENT != 0
            // Prefiks chroni tylko aplikacje systemowe: com.oneplus.note czy com.coloros.translate zainstalowane
            // ze sklepu to zwykłe aplikacje, choć ich pakiety pasują do prefiksów producenta.
            val protectedSystem = system && pkg !in restrictableExceptions &&
                protectedPrefixes.any { pkg == it || pkg.startsWith("$it.") }
            if (persistent || protectedSystem) null else pkg
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    /** Aplikacja w stanie „zatrzymana” (po Wymuś zatrzymanie, do następnego uruchomienia). */
    fun isStopped(pkg: String): Boolean = try {
        pm.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_STOPPED != 0
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /** Domyślny launcher; czytany przy każdej analizie, bo użytkownik może go zmienić. */
    private fun homePackage(): String? =
        pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName

    private fun keyboardPackages(): Set<String> =
        context.getSystemService(InputMethodManager::class.java)
            ?.enabledInputMethodList?.mapTo(mutableSetOf()) { it.packageName }.orEmpty()

    private fun smsPackage(): String? = try {
        Telephony.Sms.getDefaultSmsPackage(context)
    } catch (_: Exception) {
        null
    }

    private fun dialerPackage(): String? = try {
        context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
    } catch (_: Exception) {
        null
    }

    /** Pakiety włączonych usług ułatwień dostępu ("pkg/.Service:pkg2/.Other"). */
    private fun accessibilityPackages(): Set<String> =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')?.mapNotNullTo(mutableSetOf()) { it.substringBefore('/').trim().ifEmpty { null } }
            .orEmpty()

    /** Zwykłe aplikacje, które tylko przypadkiem pasują do prefiksu w [protectedPrefixes] – wolno je ograniczać. */
    private val restrictableExceptions = setOf(
        // Chrome ma pakiet com.android.chrome, ale to zwykła przeglądarka, a nie część systemu.
        "com.android.chrome",
    )

    private val protectedPrefixes = listOf(
        "android", "com.android", "com.google.android.gms", "com.google.android.gsf",
        "com.google.android.ext", "com.oplus", "com.oneplus", "com.coloros", "com.heytap",
        "com.qualcomm", "com.qti", "vendor", "org.codeaurora",
        // Motorola „Konserwacja baterii” (Battery care): ochrona baterii przy ładowaniu, część systemu.
        "com.motorola.batterycare",
        // OnePlus/OPPO: usługa AON (com.aiunit.aon), certyfikaty WAPI, powiadomienia operatora (COTA), FIDO.
        // Tylko te – com.oppo i com.nearme to też zwykłe aplikacje, które wolno ograniczać.
        "com.aiunit", "com.wapi", "com.cota", "com.fido",
    )
}
