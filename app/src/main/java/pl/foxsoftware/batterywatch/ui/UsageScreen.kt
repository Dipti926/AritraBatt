package pl.foxsoftware.batterywatch.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pl.foxsoftware.batterywatch.domain.AppSearch
import pl.foxsoftware.batterywatch.domain.FindingsEngine
import pl.foxsoftware.batterywatch.domain.FixAction
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun UsageScreen(vm: MainViewModel, onAction: (FixAction) -> Unit) {
    var subTab by rememberSaveable { mutableIntStateOf(0) } // 0=Forensics, 1=Doze, 2=Apps, 3=Overview, 4=Diagnosis, 5=History
    var selectedApp by remember { mutableStateOf<AppControlTarget?>(null) }
    val tokens = LocalBatteryTokens.current

    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(
                when (subTab) {
                    0 -> "Energy Forensics"
                    1 -> "Doze & Wakeups"
                    2 -> "App Control"
                    else -> "Usage"
                },
                style = MaterialTheme.typography.headlineLarge,
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Forensics", "Doze", "Apps", "Overview", "Diagnosis", "History").forEachIndexed { idx, label ->
                    FilterChip(
                        selected = subTab == idx,
                        onClick = { subTab = idx },
                        label = { Text(label, fontWeight = if (subTab == idx) FontWeight.SemiBold else FontWeight.Normal) },
                        shape = RoundedCornerShape(14.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    )
                }
            }
        }
        MotionPages(subTab, index = { it }, modifier = Modifier.fillMaxSize()) { tab ->
            when (tab) {
                0 -> ForensicsScreen(vm, onOpenApp = { selectedApp = it })
                1 -> DozeDetailScreen(vm, onOpenApp = { selectedApp = it })
                2 -> AppManagerTab(vm, onOpenApp = { selectedApp = it })
                3 -> UsageOverview(vm, onAction, onOpenApp = { selectedApp = it })
                4 -> DiagnosisScreen(vm, onAction)
                else -> HistoryScreen(vm)
            }
        }
    }

    selectedApp?.let { target ->
        AppControlSheet(
            target = target,
            vm = vm,
            onDismiss = { selectedApp = null },
        )
    }
}

/** Searchable per-app control & quarantine directory — tap any app to open AppControlSheet. */
@Composable
private fun AppManagerTab(vm: MainViewModel, onOpenApp: (AppControlTarget) -> Unit) {
    val diagnosis by vm.diagnosis.collectAsState()
    val restricted by vm.restricted.collectAsState()
    val stopped by vm.stopped.collectAsState()
    val shizuku by vm.shizuku.collectAsState()
    val tokens = LocalBatteryTokens.current
    var query by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(Unit) {
        if (diagnosis.report == null && !diagnosis.loading) vm.analyze()
    }

    val report = diagnosis.report
    val apps = remember(report, query) {
        val list = report?.apps.orEmpty()
        if (query.isBlank()) list.filter { it.onBatteryMah >= 0.5 }.sortedByDescending { it.onBatteryMah }.take(60)
        else AppSearch.search(list, query, vm.names::name, vm.names::packageOf)
    }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StatusPill(
            if (shizuku.granted) "Shizuku Live · Wakelock & Background Control Ready" else "Grant Shizuku for Direct App Control",
            if (shizuku.granted) tokens.good else tokens.warning,
            if (shizuku.granted) tokens.goodContainer else tokens.warningContainer,
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search apps by name or package…") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        ExpressiveCard {
            Text("Installed & Active Apps (${apps.size})", style = MaterialTheme.typography.titleMedium)
            Text(
                "Tap any app to open its control page: Soft/Strict/Freeze presets, Standby Bucket, Background Execution, CPU Wake Locks, Doze exemption, Force Stop & Suspend.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            if (apps.isEmpty()) {
                Text(
                    "No matching apps yet. Refresh Forensics or clear your search.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                apps.forEachIndexed { idx, app ->
                    if (idx > 0) HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.5f))
                    val name = vm.names.name(app.uid)
                    val pkg = vm.names.packageOf(app.uid)
                    val isRestricted = pkg != null && pkg in restricted
                    val isStopped = pkg != null && pkg in stopped
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { onOpenApp(AppControlTarget(app.uid, pkg, name, app)) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (isRestricted) StatusPill("Restricted", tokens.danger, tokens.dangerContainer, showDot = false)
                                if (isStopped) StatusPill("Stopped", MaterialTheme.colorScheme.onSurfaceVariant, tokens.nestedSurface, showDot = false)
                            }
                            Text(
                                (pkg ?: "UID ${app.uid}") + " · Off " + "%.1f mAh".format(app.onBatteryScreenOffMah) +
                                    if (app.wakeupAlarms > 0) " · ${app.wakeupAlarms} alarms" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            "%.1f mAh".format(app.onBatteryMah),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = tokens.amber,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun UsageOverview(
    vm: MainViewModel,
    onAction: (FixAction) -> Unit,
    onOpenApp: (AppControlTarget) -> Unit,
) {
    val diagnosis by vm.diagnosis.collectAsState()
    val history by vm.history.collectAsState()
    val telemetry by vm.telemetry.collectAsState()
    val dischargeTest by vm.dischargeTest.collectAsState()
    val liveSamples by vm.live.collectAsState()
    val cpu by vm.cpu.collectAsState()
    val tokens = LocalBatteryTokens.current

    LaunchedEffect(Unit) {
        vm.loadHistory(24)
        vm.refreshCpu()
        vm.refreshTelemetry(probeSysfs = false)
        if (diagnosis.report == null && !diagnosis.loading) vm.analyze()
    }

    val report = diagnosis.report
    val topo = telemetry.topology
    val live = liveSamples.lastOrNull()
    val levelPoints = history?.samples?.takeLast(96)?.map { it.levelPct.toFloat() }.orEmpty()
    val shadePoints = history?.samples?.takeLast(96)?.map { it.screenOnFraction.toFloat() }.orEmpty()

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ExpressiveCard(hero = true) {
            Text("SINCE UNPLUG", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(2.dp))
            Text("Screen On", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                report?.let { formatDurationCompact(it.screenOnTimeMs) } ?: "–",
                style = MaterialTheme.typography.displayMedium,
                color = tokens.amber,
            )
            Spacer(Modifier.height(10.dp))
            AreaGlowChart(
                values = levelPoints,
                height = 128.dp,
                lineColor = tokens.amber,
                minY = 0f,
                maxY = 100f,
                shade = shadePoints,
                leftAxisLabel = "Battery % · shaded = screen on",
                rightAxisLabel = "24h",
            )
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = tokens.cardBorder)
            Spacer(Modifier.height(6.dp))
            MetricRow("Screen Off", report?.let { formatDurationCompact(it.screenOffTimeMs) } ?: "–")
            MetricRow("Deep Sleep", report?.let { formatDurationCompact(it.deepIdleMs) } ?: "–")
            MetricRow("Remaining Battery", live?.let { "${it.levelPct}%" } ?: "–")
            MetricRow(
                "Drain (Screen On)",
                report?.let { "%.1f%%/h · %.0f mAh".format(it.screenOnPctPerHour, it.screenOnDischargeMah) } ?: "–",
            )
            MetricRow(
                "Drain (Screen Off)",
                report?.let { "%.1f%%/h · %.0f mAh".format(it.screenOffPctPerHour, it.screenOffDischargeMah) } ?: "–",
                valueColor = when {
                    (report?.screenOffPctPerHour ?: 0.0) <= 0.8 -> tokens.good
                    (report?.screenOffPctPerHour ?: 0.0) <= 1.5 -> tokens.warning
                    else -> tokens.danger
                },
            )
            MetricRow(
                "Battery Used",
                report?.let { "${it.dischargedPctUpper}% · " + "%.0f mAh".format(it.dischargeMah) } ?: "–",
            )
        }

        val overnight = telemetry.overnightDrain
        ExpressiveCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Overnight Drain", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                overnight?.let { o ->
                    val (c, bg) = when (o.rating) {
                        "Excellent", "Good" -> tokens.good to tokens.goodContainer
                        "Fair" -> tokens.warning to tokens.warningContainer
                        else -> tokens.danger to tokens.dangerContainer
                    }
                    StatusPill(o.rating, c, bg)
                }
            }
            Spacer(Modifier.height(6.dp))
            if (overnight == null) {
                Text(
                    "Leave your phone unplugged with the screen off for 3+ hours overnight. Overnight drain will be detected automatically from 15-minute history samples.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("%.2f".format(overnight.pctPerHour), style = MaterialTheme.typography.displayMedium, color = tokens.amber)
                    Text(" %/hour", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
                }
                Spacer(Modifier.height(8.dp))
                MetricRow("Window", "${clockTime(overnight.startTs)} → ${clockTime(overnight.endTs)} (${formatDurationCompact(overnight.durationMs)})")
                MetricRow("Battery", "${overnight.startLevel}% → ${overnight.endLevel}% (−${overnight.dropPct}%, −" + "%.0f mAh".format(overnight.dropMah) + ")")
                MetricRow("Average Draw", "%.1f mA · %.1f °C".format(overnight.maAvg, overnight.avgTempC))
                MetricRow("Estimated Deep Sleep", "${overnight.deepSleepEstimatePct}% of the night", valueColor = tokens.good)
            }
        }

        val apps = report?.apps?.filter { it.onBatteryMah >= 1.0 }?.sortedByDescending { it.onBatteryMah }?.take(10).orEmpty()
        ExpressiveCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("What Used Your Battery", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                ExportCsvButton("apps", vm::exportApps, enabled = apps.isNotEmpty())
            }
            Spacer(Modifier.height(4.dp))
            if (apps.isEmpty()) {
                Text(
                    "Grant DUMP / Shizuku access in Settings to see accurate per-app battery use from dumpsys batterystats.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val cap = topo.designCapacityMah.takeIf { it > 0 } ?: 5000
                apps.forEachIndexed { idx, app ->
                    if (idx > 0) HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.6f))
                    val pct = app.onBatteryMah / cap * 100.0
                    val name = vm.names.name(app.uid)
                    val pkg = vm.names.packageOf(app.uid)
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { onOpenApp(AppControlTarget(app.uid, pkg, name, app)) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                "Screen off " + "%.0f mAh".format(app.onBatteryScreenOffMah) +
                                    " · Bg ${FindingsEngine.fmt(app.backgroundMs)}" +
                                    if (app.wakeupAlarms > 0) " · ${app.wakeupAlarms} alarms" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("%.1f%%".format(pct), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = tokens.amber)
                            Text("%.0f mAh".format(app.onBatteryMah), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        val cpuProcs = cpu?.info?.processes.orEmpty()
        if (cpuProcs.isNotEmpty()) {
            ExpressiveCard {
                Text("Live Top CPU Processes", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                cpuProcs.take(6).forEachIndexed { i, p ->
                    if (i > 0) HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.5f))
                    MetricRow(p.name, "%.1f%%".format(p.totalPct), sub = "user %.1f%% · kernel %.1f%%".format(p.userPct, p.kernelPct))
                }
            }
        }

        ExpressiveCard {
            Text("Full Discharge Capacity Test", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            if (dischargeTest == null) {
                Text(
                    "Measures real usable capacity from the charge counter as your phone discharges normally. Start at a high charge and finish after dropping ≥10% (ideally 80% → 20%).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = vm::startDischargeTest,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.amber,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) { Text("Start Discharge Test") }
            } else {
                val dropped = (dischargeTest!!.startLevel - (live?.levelPct ?: dischargeTest!!.startLevel)).coerceAtLeast(0)
                NestedBox {
                    Text("Test Running", style = MaterialTheme.typography.titleSmall, color = tokens.good)
                    Spacer(Modifier.height(4.dp))
                    Text("Started at ${dischargeTest!!.startLevel}% · Now ${live?.levelPct ?: "–"}% (dropped $dropped%)", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = vm::finishDischargeTest,
                        enabled = dropped >= 10,
                        shape = RoundedCornerShape(14.dp),
                    ) { Text(if (dropped >= 10) "Finish & Save Result" else "Drop ≥10% to Finish") }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

private fun clockTime(ts: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ts))
