package pl.foxsoftware.batterywatch.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import pl.foxsoftware.batterywatch.data.AppThemeMode
import pl.foxsoftware.batterywatch.domain.FixAction
import pl.foxsoftware.batterywatch.domain.TopologyMode
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(vm: MainViewModel, onAction: (FixAction) -> Unit) {
    val perms by vm.permissions.collectAsState()
    val shizuku by vm.shizuku.collectAsState()
    val telemetry by vm.telemetry.collectAsState()
    val chargingSettings by vm.chargingSettings.collectAsState()
    val themeMode by vm.themeMode.collectAsState()
    val topologyMode by vm.topologyMode.collectAsState()
    val overnightEnabled by vm.overnightEnabled.collectAsState()
    val ctx = LocalContext.current
    val tokens = LocalBatteryTokens.current

    var showActions by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.refreshStatus() }

    val pkg = ctx.packageName
    val adbCommands = buildList {
        add("adb shell pm grant $pkg android.permission.DUMP")
        add("adb shell pm grant $pkg android.permission.BATTERY_STATS")
        add("adb shell pm grant $pkg android.permission.WRITE_SECURE_SETTINGS")
        add("adb shell pm grant $pkg android.permission.PACKAGE_USAGE_STATS")
        add("adb shell appops set $pkg GET_USAGE_STATS allow")
        add("adb shell appops set $pkg WRITE_SETTINGS allow")
        add("adb shell dumpsys deviceidle whitelist +$pkg")
    }.joinToString("\n")

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(top = 4.dp))

        // --- ADVANCED MODE / ELEVATED ACCESS (matches Screenshot 5) ---
        ExpressiveCard(hero = true) {
            Text("Advanced Mode (ADB / Shizuku)", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Reads accurate dumpsys batterystats, kernel dual-cell nodes, thermal zones, and per-app drain. Everything stays strictly on your phone — zero internet permission.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            val statusText = when {
                shizuku.granted && perms.allAdbGranted -> "On (Live) · Shizuku + ADB granted"
                shizuku.granted -> "On (Live) · Reading via Shizuku"
                perms.allAdbGranted -> "On (Live) · ADB permissions granted"
                else -> "Limited · Grant permissions below"
            }
            val (sColor, sBg) = if (shizuku.granted || perms.allAdbGranted) {
                tokens.good to tokens.goodContainer
            } else {
                tokens.warning to tokens.warningContainer
            }
            StatusPill(statusText, sColor, sBg)
            Spacer(Modifier.height(10.dp))
            MetricRow("DUMP", if (perms.dump) "Granted" else "Missing", valueColor = if (perms.dump) tokens.good else tokens.warning)
            MetricRow("BATTERY_STATS", if (perms.batteryStats) "Granted" else "Missing", valueColor = if (perms.batteryStats) tokens.good else tokens.warning)
            val usageLabel = when {
                perms.usagePermGranted && perms.usageOpAllowed -> "Granted"
                perms.usageOpAllowed -> "Granted (AppOp)"
                shizuku.granted -> "Via Shizuku"
                else -> "Missing"
            }
            val usageOk = perms.usageOpAllowed || perms.usagePermGranted || shizuku.granted
            MetricRow(
                "PACKAGE_USAGE_STATS",
                usageLabel,
                sub = if (!perms.usageOpAllowed && shizuku.granted) {
                    "OriginOS/vivo may block pm grant; live stats still run via Shizuku. Toggle Usage Access below for background sampling."
                } else null,
                valueColor = if (usageOk) tokens.good else tokens.warning,
            )
            MetricRow("WRITE_SECURE_SETTINGS", if (perms.writeSecureSettings) "Granted" else "Missing", valueColor = if (perms.writeSecureSettings) tokens.good else tokens.warning)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    shizuku.granted -> Button(
                        onClick = vm::grantPermissionsViaShizuku,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = tokens.amber,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier.weight(1f),
                    ) { Text("Grant via Shizuku") }
                    shizuku.running -> Button(
                        onClick = vm::requestShizuku,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = tokens.amber,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier.weight(1f),
                    ) { Text("Allow Shizuku") }
                }
                OutlinedButton(
                    onClick = {
                        ctx.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("adb", adbCommands))
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                ) { Text("Copy ADB Cmds") }
            }
            if (!perms.usageOpAllowed) {
                TextButton(
                    onClick = {
                        runCatching { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                    },
                    modifier = Modifier.padding(top = 4.dp),
                ) { Text("Open Usage Access Settings (OriginOS/vivo)", color = tokens.amber) }
            }
        }

        // --- BATTERY TOPOLOGY & CALIBRATION ---
        ExpressiveCard {
            Text("Battery Cell Topology", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Auto-Detect checks live voltage, sysfs nodes, system SoH, and our dual-cell database (including iQOO 13 2S series). Override only if your phone uses a rare HAL.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    TopologyMode.AUTO to "Auto-Detect",
                    TopologyMode.FORCE_1S to "1S Single",
                    TopologyMode.FORCE_2S to "2S Series",
                    TopologyMode.FORCE_2P to "2P Parallel",
                ).forEach { (mode, label) ->
                    FilterChip(
                        selected = topologyMode == mode,
                        onClick = { vm.setTopologyMode(mode) },
                        label = { Text(label) },
                        shape = RoundedCornerShape(14.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            MetricRow("Current Unit Calibration", telemetry.currentConvention)
            TextButton(onClick = vm::resetCurrentConvention) {
                Text("Reset Current Calibration", color = tokens.amber)
            }
        }

        // --- BATTERY MONITOR (matches Screenshot 5) ---
        ExpressiveCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Battery Monitor", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Logs every charge session automatically and triggers alerts even with the app closed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = chargingSettings.autoMonitor, onCheckedChange = vm::setAutoMonitor)
            }
            Spacer(Modifier.height(8.dp))
            StatusPill(
                text = if (telemetry.batteryOptimizedIgnored) "Battery Use: Unrestricted" else "Battery Use: Restricted",
                color = if (telemetry.batteryOptimizedIgnored) tokens.good else tokens.warning,
                containerColor = if (telemetry.batteryOptimizedIgnored) tokens.goodContainer else tokens.warningContainer,
            )
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = {
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
            }) { Text("Open App Info", color = tokens.amber) }
        }

        // --- LIVE RUNNING NOTIFICATION (every metric individually controlled!) ---
        val liveNotifOn by vm.liveNotifRunning.collectAsState()
        val liveNotifMetrics by vm.liveNotifMetrics.collectAsState()
        val liveNotifInterval by vm.liveNotifInterval.collectAsState()
        val liveNotifShowPctIcon by vm.liveNotifShowPctIcon.collectAsState()
        ExpressiveCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Live Running Notification", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Ongoing silent status bar notification showing live battery %, drain rate, current, voltage, temperature, avg drain & ETA.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = liveNotifOn,
                    onCheckedChange = { vm.setLiveNotifEnabled(it) },
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Battery % as Status Bar Icon", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        "Shows the live battery percentage number in the status bar instead of the app icon.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = liveNotifShowPctIcon,
                    onCheckedChange = vm::setLiveNotifShowPctIcon,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text("Refresh Interval", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(2, 5, 10).forEach { sec ->
                    FilterChip(
                        selected = liveNotifInterval == sec,
                        onClick = { vm.setLiveNotifInterval(sec) },
                        label = { Text("${sec}s") },
                        shape = RoundedCornerShape(12.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            HorizontalDivider(color = tokens.cardBorder)
            Spacer(Modifier.height(4.dp))
            Text("METRICS SHOWN IN NOTIFICATION", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            pl.foxsoftware.batterywatch.overlay.LiveNotifMetric.entries.forEach { metric ->
                val checked = metric in liveNotifMetrics
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(metric.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(
                        checked = checked,
                        enabled = !(checked && liveNotifMetrics.size == 1),
                        onCheckedChange = { vm.setLiveNotifMetric(metric, it) },
                    )
                }
            }
        }

        // --- FORCE DEEP DOZE (EnforceDoze + Comatose+ via Shizuku) ---
        val dozeOn by vm.dozeEnabled.collectAsState()
        val dozeDelay by vm.dozeDelaySeconds.collectAsState()
        val dozeDisableMotion by vm.dozeDisableMotion.collectAsState()
        val dozeAllowCharging by vm.dozeAllowCharging.collectAsState()
        val enforceRestrictedOff by vm.enforceRestrictedOnScreenOff.collectAsState()
        val dozeTuneConstants by vm.dozeTuneConstants.collectAsState()
        val dozeKeepForced by vm.dozeKeepForcedOnUnlock.collectAsState()
        val dozeServiceState by vm.dozeCurrentState.collectAsState()
        val dozeFallbackSnap by vm.dozeLiveSnapshot.collectAsState()
        val activeDozeSnap = if (dozeServiceState.deepState != "UNKNOWN") dozeServiceState else dozeFallbackSnap
        LaunchedEffect(shizuku.granted) { if (shizuku.granted) vm.refreshDozeData() }
        ExpressiveCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Force Deep Doze (EnforceDoze)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Forces & locks Deep Doze continuously via Shizuku (even when screen is on) and survives clearing from Recents. Blocks Light Doze and wake drops automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Tip for OriginOS/Vivo: lock AritraBatt in Recents or keep Live Running Notification ON for maximum persistence.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = dozeOn, onCheckedChange = vm::setDozeEnabled)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusPill(
                    text = when {
                        !shizuku.granted -> "Shizuku needed to force Deep Doze"
                        activeDozeSnap.isDeepDoze && activeDozeSnap.forceIdle -> "State: Forced Deep Doze ✓"
                        activeDozeSnap.isDeepDoze -> "State: Deep Doze"
                        activeDozeSnap.isLightDoze -> "State: Light Doze"
                        activeDozeSnap.deepState != "UNKNOWN" -> "State: ${activeDozeSnap.modeLabel}"
                        else -> "Ready · Waiting for enforcement"
                    },
                    color = when {
                        !shizuku.granted -> tokens.warning
                        activeDozeSnap.isDeepDoze -> tokens.good
                        activeDozeSnap.isLightDoze -> tokens.infoBlue
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    containerColor = when {
                        !shizuku.granted -> tokens.warningContainer
                        activeDozeSnap.isDeepDoze -> tokens.goodContainer
                        else -> tokens.nestedSurface
                    },
                )
                if (shizuku.granted && dozeTuneConstants) {
                    StatusPill(
                        text = if (activeDozeSnap.tunedConstantsActive) "Profile: Tuned ✓" else "Profile: Pending",
                        color = if (activeDozeSnap.tunedConstantsActive) tokens.good else tokens.warning,
                        containerColor = if (activeDozeSnap.tunedConstantsActive) tokens.goodContainer else tokens.warningContainer,
                        showDot = false,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Delay After Screen Off", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    0 to "Immediate",
                    30 to "30s",
                    60 to "1m",
                    120 to "2m",
                    300 to "5m",
                    600 to "10m",
                    900 to "15m",
                ).forEach { (sec, lbl) ->
                    FilterChip(
                        selected = dozeDelay == sec,
                        onClick = { vm.setDozeDelay(sec) },
                        label = { Text(lbl) },
                        shape = RoundedCornerShape(12.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Tune Doze Profile (Comatose+)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text("Applies Android 14–17 device_idle_constants / DeviceConfig overrides so Deep Doze sticks and isn't reset by OEM sleep policies.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = dozeTuneConstants, onCheckedChange = vm::setDozeTuneConstants)
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Disable Motion Sensors", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text("Prevents walking or pocket movement from breaking Deep Doze.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = dozeDisableMotion, onCheckedChange = vm::setDozeDisableMotion)
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Always-On Deep Doze (Screen On Too)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text("Keeps Deep Doze locked ON even while the screen is on and immediately blocks Light Doze or wake drops (non-negotiable max battery mode).", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = dozeKeepForced, onCheckedChange = vm::setDozeKeepForcedOnUnlock)
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Allow While Charging", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text("Also keep Deep Doze active while plugged into a charger.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = dozeAllowCharging, onCheckedChange = vm::setDozeAllowCharging)
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Block Restricted Apps on Screen Off", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text("Force-stops manually restricted apps, blocks their wakelocks, and removes Doze exemption on screen off.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = enforceRestrictedOff, onCheckedChange = vm::setEnforceRestrictedOnScreenOff)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = vm::forceDozeNow,
                    enabled = shizuku.granted,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.amber,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.weight(1f),
                ) { Text("Force Now", maxLines = 1) }
                OutlinedButton(
                    onClick = vm::exitDozeNow,
                    enabled = shizuku.granted,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                ) { Text("Exit Doze", maxLines = 1) }
            }
        }

        // --- AUTO-CLOSE APPS (LEAVE / RECENTS via Shizuku) ---
        val autoCloseOn by vm.autoCloseEnabled.collectAsState()
        val autoCloseDelay by vm.autoCloseDelaySeconds.collectAsState()
        val autoClosePkgs by vm.autoClosePackages.collectAsState()
        ExpressiveCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Auto-Close Apps (Leave / Recents)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Uses Shizuku am force-stop to stop selected apps after you leave them or swipe them from Recents.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = autoCloseOn, onCheckedChange = vm::setAutoCloseEnabled)
            }
            Spacer(Modifier.height(8.dp))
            Text("Grace Delay After Leaving App", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(3 to "3s", 10 to "10s", 30 to "30s", 0 to "Screen Off").forEach { (sec, lbl) ->
                    FilterChip(
                        selected = autoCloseDelay == sec,
                        onClick = { vm.setAutoCloseDelay(sec) },
                        label = { Text(lbl) },
                        shape = RoundedCornerShape(12.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = tokens.cardBorder)
            Spacer(Modifier.height(6.dp))
            if (autoClosePkgs.isEmpty()) {
                Text(
                    "No apps selected yet. Open Usage → Apps, tap any app, and enable \"Auto-Close When Left / Recents\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text("SELECTED APPS (${autoClosePkgs.size})", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                autoClosePkgs.sorted().forEach { pName ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(pName, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        }
                        TextButton(onClick = { vm.setAutoClosePackage(pName, false) }) {
                            Text("Remove", color = tokens.danger)
                        }
                    }
                }
            }
        }

        // --- CHARGE & TEMPERATURE ALERTS (expressive sliders matching Screenshot 5!) ---
        ExpressiveCard {
            val targetOn = chargingSettings.targetLevel > 0
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Charge Alert", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (targetOn) "Notifies when battery reaches ${chargingSettings.targetLevel}% while charging."
                        else "Disabled",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = targetOn,
                    onCheckedChange = { on -> vm.setTargetLevel(if (on) 80 else 0) },
                )
            }
            if (targetOn) {
                ExpressiveSlider(
                    value = chargingSettings.targetLevel.toFloat().coerceIn(50f, 100f),
                    valueRange = 50f..100f,
                    steps = 9, // 50,55,60,...,100
                    onValueChange = { vm.setTargetLevel(((it / 5f).roundToInt() * 5).coerceIn(50, 100)) },
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = tokens.cardBorder)

            val tempOn = chargingSettings.tempAlarmC > 0
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Temperature Alert", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (tempOn) "Notifies when battery reaches ${chargingSettings.tempAlarmC} °C."
                        else "Disabled",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = tempOn,
                    onCheckedChange = { on -> vm.setTempAlarm(if (on) 42 else 0) },
                )
            }
            if (tempOn) {
                ExpressiveSlider(
                    value = chargingSettings.tempAlarmC.toFloat().coerceIn(35f, 50f),
                    valueRange = 35f..50f,
                    steps = 14,
                    onValueChange = { vm.setTempAlarm(it.roundToInt().coerceIn(35, 50)) },
                )
            }
        }

        // --- USAGE ACCESS & OVERNIGHT DRAIN (matches Screenshot 5) ---
        ExpressiveCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Usage Access", style = MaterialTheme.typography.titleMedium)
                    Text("Exact screen-on time from Android's usage history.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = {
                    runCatching { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                }) { Text(if (perms.usageStats) "Granted" else "Open", color = if (perms.usageStats) tokens.good else tokens.amber) }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = tokens.cardBorder)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Detect Overnight Drain", style = MaterialTheme.typography.titleMedium)
                    Text("Records drain automatically when screen stays off 3+ hours.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = overnightEnabled, onCheckedChange = vm::setOvernightDetect)
            }
            val morningReportOn by vm.morningReportEnabled.collectAsState()
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = tokens.cardBorder)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Morning Overnight Report", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Delivers a detailed morning summary (drain %, mAh, Deep Doze ON/OFF time, wakelocks & background apps) using zero extra wakeups.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = morningReportOn, onCheckedChange = vm::setMorningReportEnabled)
            }
            TextButton(onClick = vm::sendMorningReportPreview) {
                Text("Preview Report Now", color = tokens.amber)
            }
            val calReminderOn by vm.calibrationReminderEnabled.collectAsState()
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = tokens.cardBorder)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Weekly Health Calibration Reminder", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Reminds once a week to charge continuously for at least 65% so Real Battery Health stays accurate. Zero extra wakeups.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = calReminderOn, onCheckedChange = vm::setCalibrationReminderEnabled)
            }
        }

        // --- APPEARANCE (Material 3 Expressive Theme Selector) ---
        ExpressiveCard {
            Text("Appearance · Dynamic Wallpaper Theme", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Adapts automatically to your phone's wallpaper (zero background polling).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(tokens.nestedSurface)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Live Wallpaper Palette",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                listOf(
                    MaterialTheme.colorScheme.primary,
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.surfaceContainerHigh,
                    MaterialTheme.colorScheme.tertiary,
                ).forEach { swatch ->
                    Box(
                        Modifier.size(20.dp)
                            .clip(CircleShape)
                            .background(swatch)
                            .border(1.dp, tokens.cardBorder, CircleShape),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    AppThemeMode.DYNAMIC_AMOLED to "Dynamic AMOLED",
                    AppThemeMode.DYNAMIC_SYSTEM to "Dynamic Auto",
                    AppThemeMode.EXPRESSIVE_LIGHT to "Dynamic Light",
                    AppThemeMode.AMOLED_AMBER to "AMOLED Amber",
                ).forEach { (m, label) ->
                    FilterChip(
                        selected = themeMode == m,
                        onClick = { vm.setThemeMode(m) },
                        label = { Text(label) },
                        shape = RoundedCornerShape(14.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    )
                }
            }
        }

        // --- DATA EXPORT ---
        ExpressiveCard {
            Text("Export CSV Data", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExportCsvButton("charging", vm::exportCharging)
                ExportCsvButton("history", vm::exportHistory)
                ExportCsvButton("apps", vm::exportApps)
            }
        }

        // --- SYSTEM ACTIONS & TWEAKS (full original ActionsScreen preserved!) ---
        ExpressiveCard(Modifier.clickable { showActions = !showActions }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Battery Tweaks & App Actions", style = MaterialTheme.typography.titleMedium)
                    Text("Reversible settings, Wi-Fi/BT scanning, restrict apps & undo log.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(if (showActions) "Hide ▲" else "Open ▼", style = MaterialTheme.typography.labelMedium, color = tokens.amber, fontWeight = FontWeight.SemiBold)
            }
        }
        AnimatedVisibility(visible = showActions) {
            ActionsScreen(vm, onAction, scrollable = false)
        }

        Text(
            "AritraBatt · No internet permission · 100% on-device math",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp),
        )
    }
}
