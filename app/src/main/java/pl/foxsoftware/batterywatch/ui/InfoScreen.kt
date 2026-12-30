package pl.foxsoftware.batterywatch.ui

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import pl.foxsoftware.batterywatch.domain.BatteryTopologyDetector
import pl.foxsoftware.batterywatch.domain.SignalVerdict
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun InfoScreen(vm: MainViewModel) {
    val telemetry by vm.telemetry.collectAsState()
    val liveSamples by vm.live.collectAsState()
    val charging by vm.charging.collectAsState()
    val tokens = LocalBatteryTokens.current

    RepeatWhileVisible(2_000) { vm.sampleLive() }
    LaunchedEffect(Unit) { vm.refreshTelemetry(probeSysfs = true) }

    val topo = telemetry.topology
    val s = liveSamples.lastOrNull()
    val charger = charging.charger
    val sysfs = telemetry.sysfs
    val thermal = telemetry.thermal
    val sinceDate = SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(telemetry.appCountSinceTs))

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Battery Info", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(top = 4.dp))

        // --- BATTERY CARD (matches Screenshot 4 with exact dual-cell info!) ---
        ExpressiveCard(hero = true) {
            Text("Battery", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            MetricRow("Level", s?.let { "${it.levelPct}%" } ?: "–")
            MetricRow("Status", charger?.let { stringResource(it.statusLabel) } ?: "–")
            MetricRow("Health Flag", charger?.let { stringResource(it.health) } ?: "–", valueColor = tokens.good)
            MetricRow(
                "Technology (Reported By Phone)",
                charger?.technology ?: sysfs.technology ?: "Li-ion",
                sub = if (topo.isSiliconCarbon) "Silicon-Carbon dual-cell chemistry (reported as Li-ion by Android)" else null,
            )
            MetricRow(
                "Charge Counter",
                s?.chargeCounterUah?.let { formatMah(topo.correctedChargeMah(it)) } ?: "–",
                sub = if (topo.capacityMultiplier > 1.0 && s?.chargeCounterUah != null) {
                    "Raw 1-cell: ${formatMah(s.chargeCounterUah / 1000.0)} (×2 pack corrected)"
                } else null,
                valueColor = if (topo.capacityMultiplier > 1.0) tokens.infoBlue else MaterialTheme.colorScheme.onSurface,
            )
            MetricRow("Original Capacity", formatMah(topo.designCapacityMah), sub = topo.designCapacitySource)
            MetricRow(
                "Charge Cycles (Reported By Phone)",
                (charger?.cycleCount ?: sysfs.cycleCount)?.toString() ?: "Not reported",
            )
            MetricRow(
                "Charge Cycles (Counted By App)",
                "%.1f Since %s".format(telemetry.appCountedCycles, sinceDate),
                sub = "One cycle = 100% charged total (two 50% charges = 1 cycle).",
            )
            MetricRow(
                "Voltage",
                s?.let { "%.3f V".format(topo.packVoltageMv(it.voltageMv) / 1000.0) } ?: "–",
                sub = if (topo.isDualCell && s != null) "Per-cell: %.3f V (reported raw: %.3f V)".format(topo.cellVoltageMv(s.voltageMv) / 1000.0, s.voltageMv / 1000.0) else null,
            )
            MetricRow("Temperature", s?.let { "%.1f °C".format(it.temperatureC) } ?: "–")
            MetricRow(
                "Current",
                s?.let { "%+.0f mA".format(-topo.equivalentCurrentMa(it.dischargeMa)) } ?: "–",
                sub = if (topo.currentMultiplierForEquiv > 1.0 && s != null) "Series current: %+d mA".format(-s.dischargeMa) else null,
            )
            MetricRow(
                "Raw Current Value",
                s?.rawCurrentNow?.toString() ?: "–",
                sub = "Learned convention: ${telemetry.currentConvention}",
            )
            MetricRow(
                "Battery Type",
                BatteryTopologyDetector.fullLabel(topo.topology),
                sub = "${topo.confidence.name} confidence · ${topo.summary}",
                valueColor = if (topo.isDualCell) tokens.infoBlue else MaterialTheme.colorScheme.onSurface,
            )
            MetricRow("Power Source", plugLabel(s?.plugged) ?: "On Battery")
        }

        // --- DUAL-CELL TOPOLOGY SIGNALS AUDIT ---
        ExpressiveCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Dual-Cell Detection Signals", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                StatusPill(
                    BatteryTopologyDetector.shortLabel(topo.topology),
                    if (topo.isDualCell) tokens.infoBlue else tokens.good,
                    if (topo.isDualCell) MaterialTheme.colorScheme.tertiaryContainer else tokens.goodContainer,
                )
            }
            Spacer(Modifier.height(8.dp))
            topo.signals.forEachIndexed { idx, sig ->
                if (idx > 0) HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.5f))
                val vColor = when (sig.verdict) {
                    SignalVerdict.PASS_2S, SignalVerdict.PASS_2P -> tokens.infoBlue
                    SignalVerdict.PASS_1S -> tokens.good
                    SignalVerdict.INCONCLUSIVE -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Column(Modifier.padding(vertical = 8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(sig.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text(sig.verdict.name.replace('_', ' '), style = MaterialTheme.typography.labelSmall, color = vColor, fontWeight = FontWeight.Bold)
                    }
                    Text(sig.observed, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = tokens.amber)
                    Text(sig.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { vm.refreshTelemetry(probeSysfs = true) },
                enabled = !telemetry.probing,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = tokens.amber,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Text(if (telemetry.probing) "Probing System Nodes…" else "Refresh System Probe")
            }
        }

        // --- PHONE TEMPERATURE / THERMAL CARD (matches Screenshot 4) ---
        ExpressiveCard {
            Text("Phone Temperature", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            MetricRow("Battery", s?.let { "%.1f °C".format(it.temperatureC) } ?: "–")
            MetricRow("Processor (CPU)", thermal?.cpuTempC?.let { "%.1f °C".format(it) } ?: "Restricted / unavailable")
            MetricRow(
                "Phone Heat Level",
                thermal?.thermalStatusLabel ?: "Normal",
                valueColor = when (thermal?.thermalStatus ?: 0) {
                    0 -> tokens.good
                    1, 2 -> tokens.warning
                    else -> tokens.danger
                },
            )
            thermal?.headroomPctBeforeThrottle?.let { hr ->
                MetricRow("Before It Slows Down", "$hr%")
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Heat level comes from Android's Thermal API. CPU zone readings may require Shizuku on newer Android versions.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // --- KERNEL / DUMPSYS SYSTEM NODES ---
        if (sysfs.rawNodes.isNotEmpty()) {
            ExpressiveCard {
                Text("System & Kernel Nodes", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                sysfs.rawNodes.entries.take(18).forEachIndexed { idx, (k, v) ->
                    if (idx > 0) HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.4f))
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            k,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            v,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold),
                            color = tokens.amber,
                        )
                    }
                }
            }
        }

        // --- PHONE CARD (matches Screenshot 4) ---
        ExpressiveCard {
            Text("Phone", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            MetricRow("Manufacturer", Build.MANUFACTURER)
            MetricRow("Model", Build.MODEL)
            MetricRow("Device / Product", "${Build.DEVICE} / ${Build.PRODUCT}")
            MetricRow("Android", Build.VERSION.RELEASE)
            MetricRow("SDK Version", Build.VERSION.SDK_INT.toString())
            MetricRow("Build", Build.DISPLAY)
        }
        Spacer(Modifier.height(12.dp))
    }
}
