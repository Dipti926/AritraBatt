package pl.foxsoftware.batterywatch.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import pl.foxsoftware.batterywatch.R
import pl.foxsoftware.batterywatch.data.ChargeSession
import pl.foxsoftware.batterywatch.data.ChargerInfo
import pl.foxsoftware.batterywatch.domain.BatteryMath
import pl.foxsoftware.batterywatch.domain.BatteryTopologyDetector
import pl.foxsoftware.batterywatch.domain.ChargeNote
import pl.foxsoftware.batterywatch.domain.ChargingAnalyzer
import pl.foxsoftware.batterywatch.overlay.OverlayField
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@Composable
fun ChargingScreen(vm: MainViewModel) {
    val state by vm.charging.collectAsState()
    val liveSamples by vm.live.collectAsState()
    val active by vm.chargingActive.collectAsState()
    val settings by vm.chargingSettings.collectAsState()
    val telemetry by vm.telemetry.collectAsState()
    val activeTest by vm.activeChargerTest.collectAsState()
    val ctx = LocalContext.current
    val tokens = LocalBatteryTokens.current

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun ensureNotifications() {
        if (ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(Unit) {
        ensureNotifications()
        vm.refreshCharging(full = true)
        vm.refreshTelemetry(probeSysfs = false)
    }
    RepeatWhileVisible(2_000) { vm.sampleLive() }
    RepeatWhileVisible(ChargingMonitorInterval) { vm.refreshCharging() }
    LaunchedEffect(active) { vm.refreshCharging(full = active == null) }

    val topo = telemetry.topology
    val s = liveSamples.lastOrNull()
    val capMah = telemetry.healthEstimate?.measuredFullMah?.toInt() ?: topo.designCapacityMah

    // Live signed current: positive = charging into battery, negative = discharging from battery
    val currentSeriesMa = liveSamples.takeLast(60).map { (-topo.equivalentCurrentMa(it.dischargeMa)).toFloat() }
    val liveSignedMa = s?.let { -topo.equivalentCurrentMa(it.dischargeMa) } ?: 0.0
    val livePowerW = s?.let { abs(topo.packPowerW(-it.dischargeMa, it.voltageMv)) } ?: 0.0
    val avg1MinMa = liveSamples.takeLast(30).takeIf { it.isNotEmpty() }
        ?.map { topo.equivalentCurrentMa(it.dischargeMa) }?.average() ?: 0.0
    val isChargingNow = s?.charging == true && liveSignedMa >= -10
    val ratePctPerHour = if (capMah > 0) abs(avg1MinMa) / capMah * 100.0 else 0.0
    val timeLeftMs = when {
        s == null || ratePctPerHour < 0.05 -> null
        isChargingNow && s.levelPct < 100 -> BatteryMath.chargeEtaMs(s.levelPct, 100, abs(avg1MinMa), capMah)
        !isChargingNow -> ((s.levelPct / ratePctPerHour) * 3_600_000.0).toLong()
        else -> null
    }
    var testName by remember { mutableStateOf("") }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Charging", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(top = 4.dp))

        // --- HERO LIVE POWER CARD (matches Screenshot 2) ---
        ExpressiveCard(hero = true) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                StatusPill(
                    text = s?.let { "${it.levelPct}% ${if (isChargingNow) "Charging" else "Discharging"}" } ?: "Reading…",
                    color = if (isChargingNow) tokens.good else tokens.amber,
                    containerColor = if (isChargingNow) tokens.goodContainer else tokens.warningContainer,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    BatteryTopologyDetector.shortLabel(topo.topology),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (topo.isDualCell) tokens.infoBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                if (isChargingNow) "Power Into Battery" else "Power From Battery",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    "%.1f".format(livePowerW),
                    style = MaterialTheme.typography.displayLarge,
                    color = if (isChargingNow) tokens.good else tokens.amber,
                )
                Text(
                    " W",
                    style = MaterialTheme.typography.headlineMedium,
                    color = (if (isChargingNow) tokens.good else tokens.amber).copy(alpha = 0.8f),
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            Spacer(Modifier.height(10.dp))

            // Nested summary box
            NestedBox {
                Text(
                    if (isChargingNow) "Estimated Time To Full" else "Time Left At This Rate",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    timeLeftMs?.let(::formatDurationCompact) ?: "–",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(8.dp))
                MetricRow(
                    if (isChargingNow) "Charge Rate" else "Drain",
                    "%.1f%%/hour".format(ratePctPerHour),
                )
                MetricRow(
                    "Average Current (1 min)",
                    "%.0f mA".format(abs(avg1MinMa)),
                )
                Text(
                    "Exact pack power P = V_pack × I_series (${if (topo.isDualCell) "2S/2P corrected" else "1S"}).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Current", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(
                    "%+.0f mA".format(liveSignedMa),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (liveSignedMa >= 0) tokens.good else tokens.amber,
                )
            }
            Spacer(Modifier.height(6.dp))
            AreaGlowChart(
                values = currentSeriesMa,
                height = 140.dp,
                lineColor = if (isChargingNow) tokens.good else tokens.amber,
                referenceLine = 0f,
                leftAxisLabel = "Last ~2 min while open · >0 charging, <0 discharging",
            )

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = tokens.cardBorder)
            Spacer(Modifier.height(6.dp))
            MetricRow("Source", plugLabel(s?.plugged) ?: "On Battery")
            MetricRow("Status", state.charger?.let { stringResource(it.statusLabel) } ?: "–")
            MetricRow("Level", s?.let { "${it.levelPct}%" } ?: "–")
            MetricRow(
                "Current (1S-Equiv)",
                "%+.0f mA".format(liveSignedMa),
                sub = if (topo.currentMultiplierForEquiv > 1.0 && s != null) "Series loop: %+d mA".format(-s.dischargeMa) else null,
            )
            MetricRow(
                "Voltage",
                s?.let { "%.3f V".format(topo.packVoltageMv(it.voltageMv) / 1000.0) } ?: "–",
                sub = if (topo.isDualCell && s != null) "Per-cell: %.3f V".format(topo.cellVoltageMv(s.voltageMv) / 1000.0) else null,
            )
            MetricRow("Battery Type", BatteryTopologyDetector.fullLabel(topo.topology))
            MetricRow("Temperature", s?.let { "%.1f °C".format(it.temperatureC) } ?: "–")
            Spacer(Modifier.height(6.dp))
            Text(
                "This is the net power entering/leaving the battery pack. Charger ratings (e.g. 120 W FlashCharge / SUPERVOOC) are peak input; part is lost as heat and part powers the phone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // --- CHARGER AND CABLE TEST CARD (matches Screenshot 2) ---
        ExpressiveCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Charger And Cable Test", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(
                    plugLabel(s?.plugged) ?: "On Battery",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (s?.plugged != null) tokens.good else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Plug in the charger and cable you want to benchmark. Best between 20% and 70% while the phone is cool.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            if (activeTest != null) {
                NestedBox {
                    Text("Testing in progress… (${activeTest!!.powerSamplesW.size} samples)", style = MaterialTheme.typography.labelMedium, color = tokens.amber)
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        GridMetric("Peak Power", "%.1f W".format(activeTest!!.peakW), Modifier.weight(1f), tokens.good)
                        GridMetric("Avg Power", "%.1f W".format(activeTest!!.avgW), Modifier.weight(1f))
                        GridMetric("Max Temp", "%.1f °C".format(activeTest!!.maxTempC), Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = testName,
                        onValueChange = { testName = it },
                        label = { Text("Label (e.g. 120W Stock Cable)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { vm.stopAndSaveChargerTest(testName); testName = "" },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f),
                        ) { Text("Save Result") }
                        OutlinedButton(
                            onClick = vm::cancelChargerTest,
                            shape = RoundedCornerShape(14.dp),
                        ) { Text("Cancel") }
                    }
                }
            } else {
                Button(
                    onClick = vm::startChargerTest,
                    enabled = s?.charging == true,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.amber,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Text(if (s?.charging == true) "Start Charger Test" else "Plug In To Test")
                }
            }

            if (telemetry.chargerTests.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text("YOUR CHARGERS AND CABLES", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                telemetry.chargerTests.forEachIndexed { idx, t ->
                    if (idx > 0) HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.6f))
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(t.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                "${dateTime(t.timestamp)} · avg %.1f W · max %.1f °C".format(t.avgW, t.maxTempC),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            "%.1f W".format(t.peakW),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = tokens.amber,
                        )
                        TextButton(onClick = { vm.deleteChargerTest(t.id) }) {
                            Text("×", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        // --- FLOATING LIVE OVERLAY ---
        CompactOverlayCard(vm)

        // --- AUTOMATIC MONITOR CONTROLS ---
        MonitorCard(
            charger = state.charger,
            active = active != null,
            activeSince = state.sessions.firstOrNull { it.id == active }?.startTs,
            autoMonitor = settings.autoMonitor,
            autoStartFailedAt = settings.autoStartFailedAt,
            onStart = { ensureNotifications(); vm.startChargingMonitor() },
            onStop = vm::stopChargingMonitor,
            onAuto = vm::setAutoMonitor,
        )

        // --- CHARGE HISTORY & SELECTED SESSION DETAIL ---
        val d = state.detail
        ExpressiveCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Charge History", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                ExportCsvButton("charging", vm::exportCharging, enabled = state.sessions.isNotEmpty())
            }
            Spacer(Modifier.height(6.dp))
            if (state.sessions.isEmpty()) {
                Text(
                    stringResource(R.string.ch_no_sessions),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                state.sessions.forEachIndexed { idx, session ->
                    if (idx > 0) HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.6f))
                    SessionRow(
                        session,
                        selected = session.id == d?.session?.id,
                        onClick = { vm.selectChargingSession(session.id) },
                    )
                }
            }
        }

        if (d != null && d.summary != null) {
            val sum = d.summary
            ExpressiveCard {
                Text(
                    if (d.session.active) "Current Session Detail" else "Session ${dateTime(d.session.startTs)}",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GridMetric("Level", "${sum.startLevel}→${sum.endLevel}%", Modifier.weight(1f))
                    GridMetric("Added", "%.0f mAh".format(sum.mahAdded), Modifier.weight(1f))
                    GridMetric("Energy", "%.2f Wh".format(sum.energyWh), Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GridMetric("Peak Power", "%.1f W".format(sum.peakPowerW), Modifier.weight(1f), tokens.amber)
                    GridMetric("Avg Power", "%.1f W".format(sum.avgPowerW), Modifier.weight(1f))
                    GridMetric("Max Temp", "%.1f °C".format(sum.maxTempC), Modifier.weight(1f))
                }
                sum.estimatedCapacityMah?.let { estCap ->
                    Spacer(Modifier.height(8.dp))
                    MetricRow(
                        "OLS Capacity Estimate",
                        formatMah(estCap),
                        sub = sum.rSquared?.let { "R² = %.3f".format(it) } ?: "Endpoint delta",
                        valueColor = tokens.good,
                    )
                }
                d.notes.forEach { NoteCard(it) }
                if (d.samples.size >= 2) {
                    val down = { v: List<Float> -> ChargingAnalyzer.downsample(v) }
                    Spacer(Modifier.height(10.dp))
                    Text("Charging Power [W]", style = MaterialTheme.typography.labelMedium)
                    AreaGlowChart(down(d.samples.map { abs(topo.packPowerW(it.currentMa, it.voltageMv)).toFloat() }), height = 110.dp, minY = 0f)
                    Spacer(Modifier.height(8.dp))
                    Text("Temperature [°C]", style = MaterialTheme.typography.labelMedium)
                    AreaGlowChart(down(d.samples.map { it.temperatureC.toFloat() }), height = 100.dp, lineColor = tokens.warning)
                }
                if (!d.session.active) {
                    Row(Modifier.padding(top = 6.dp)) {
                        TextButton(onClick = { vm.selectChargingSession(null) }) { Text(stringResource(R.string.ch_show_latest)) }
                        TextButton(onClick = { vm.deleteChargingSession(d.session.id) }) {
                            Text(stringResource(R.string.ch_delete_session), color = tokens.danger)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

private const val ChargingMonitorInterval = 10_000L

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompactOverlayCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val running by vm.overlayRunning.collectAsState()
    val fields by vm.overlayFields.collectAsState()
    val needPerm = stringResource(R.string.overlay_perm_needed)
    ExpressiveCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.overlay_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.overlay_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = running, onCheckedChange = { on ->
                if (on && !Settings.canDrawOverlays(ctx)) {
                    vm.wantOverlayAfterPermission()
                    Toast.makeText(ctx, needPerm, Toast.LENGTH_LONG).show()
                    ctx.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")),
                    )
                } else {
                    vm.setOverlay(on)
                }
            })
        }
        if (running) {
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OverlayField.entries.forEach { f ->
                    val checked = f in fields
                    val name = stringResource(f.label)
                    FilterChip(
                        selected = checked,
                        onClick = { vm.setOverlayField(f, !checked) },
                        label = { Text(f.unit) },
                        enabled = !(checked && fields.size == 1),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                        modifier = Modifier.semantics { contentDescription = name },
                    )
                }
            }
        }
    }
}

@Composable
private fun MonitorCard(
    charger: ChargerInfo?,
    active: Boolean,
    activeSince: Long?,
    autoMonitor: Boolean,
    autoStartFailedAt: Long,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onAuto: (Boolean) -> Unit,
) {
    val tokens = LocalBatteryTokens.current
    ExpressiveCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        active -> activeSince?.let { stringResource(R.string.ch_monitor_active_since, time(it)) }
                            ?: stringResource(R.string.ch_monitor_active)
                        charger?.connected == true -> stringResource(R.string.ch_plugged_monitor_off, plugLabel(charger.plugged).orEmpty())
                        else -> "Charge Session Recorder"
                    },
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    if (active) stringResource(R.string.ch_active_desc) else stringResource(R.string.ch_auto_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (active) {
                OutlinedButton(onClick = onStop, shape = RoundedCornerShape(14.dp)) { Text(stringResource(R.string.stop)) }
            } else {
                Button(
                    onClick = onStart,
                    enabled = charger?.connected == true,
                    shape = RoundedCornerShape(14.dp),
                ) { Text("Record") }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.ch_auto_start), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(checked = autoMonitor, onCheckedChange = onAuto)
        }
        if (autoMonitor && autoStartFailedAt > 0 && !active) {
            Text(
                stringResource(R.string.ch_auto_blocked, dateTime(autoStartFailedAt)),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.danger,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun NoteCard(n: ChargeNote) {
    NestedBox(Modifier.padding(top = 8.dp)) {
        Text(n.title.asString(), style = MaterialTheme.typography.titleSmall, color = severityColor(n.severity))
        Text(n.detail.asString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SessionRow(s: ChargeSession, selected: Boolean, onClick: () -> Unit) {
    val tokens = LocalBatteryTokens.current
    val levels = if (s.startLevel != null && s.endLevel != null) "${s.startLevel}% → ${s.endLevel}%" else "–"
    val dur = formatDurationCompact((s.endTs ?: System.currentTimeMillis()) - s.startTs)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (s.active) stringResource(R.string.ch_ongoing, dateTime(s.startTs)) else dateTime(s.startTs),
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) tokens.amber else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
            Text(
                "$dur · " + (plugLabel(s.plug) ?: "AC") + (s.maxTempC?.let { " · Max %.1f °C".format(it) } ?: ""),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(levels, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
            s.peakMa?.let { Text("$it mA", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

private fun format(skeleton: String, ts: Long): String {
    val locale = Locale.getDefault()
    return SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(Date(ts))
}

private fun time(ts: Long) = format("jm", ts)
private fun dateTime(ts: Long) = format("dMMMjm", ts)
