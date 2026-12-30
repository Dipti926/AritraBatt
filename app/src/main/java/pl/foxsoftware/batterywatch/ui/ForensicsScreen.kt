package pl.foxsoftware.batterywatch.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pl.foxsoftware.batterywatch.data.BatteryStatsParser
import pl.foxsoftware.batterywatch.data.BatteryStatsReport
import pl.foxsoftware.batterywatch.domain.FindingsEngine
import pl.foxsoftware.batterywatch.domain.ForensicsEngine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ForensicsScreen(
    vm: MainViewModel,
    onOpenApp: (AppControlTarget) -> Unit,
) {
    val diagnosis by vm.diagnosis.collectAsState()
    val telemetry by vm.telemetry.collectAsState()
    val baseline by vm.forensicsBaseline.collectAsState()
    val autoSleep by vm.autoSleepTracker.collectAsState()
    val liveSamples by vm.live.collectAsState()
    val shizuku by vm.shizuku.collectAsState()
    val dozeSessions by vm.dozeSessions.collectAsState()
    val dozeEvents by vm.dozeEvents.collectAsState()
    val dozeServiceState by vm.dozeCurrentState.collectAsState()
    val dozeFallbackSnap by vm.dozeLiveSnapshot.collectAsState()
    val tokens = LocalBatteryTokens.current

    val dozeSnap = if (dozeServiceState.deepState != "UNKNOWN") dozeServiceState else dozeFallbackSnap

    var subStateTab by rememberSaveable { mutableIntStateOf(0) } // 0=Total, 1=Screen Off, 2=Screen On
    var attrTab by rememberSaveable { mutableIntStateOf(0) } // 0=App Wakelocks, 1=Kernel, 2=Alarms

    LaunchedEffect(Unit) {
        vm.refreshDozeData()
        if (diagnosis.report == null && !diagnosis.loading) vm.analyze()
    }

    val report = diagnosis.report
    val designMah = telemetry.topology.designCapacityMah.coerceAtLeast(1000)
    val live = liveSamples.lastOrNull()

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // --- HEADER ACTIONS ---
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            StatusPill(
                if (shizuku.granted) "Shizuku Live · Deep Sleep Engine" else "ADB / Basic Mode",
                if (shizuku.granted) tokens.good else tokens.warning,
                if (shizuku.granted) tokens.goodContainer else tokens.warningContainer,
            )
            Spacer(Modifier.weight(1f))
            if (diagnosis.loading) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = tokens.amber)
                Spacer(Modifier.width(8.dp))
            }
            OutlinedButton(
                onClick = {
                    vm.refreshDozeData()
                    vm.analyze()
                },
                enabled = !diagnosis.loading,
                shape = RoundedCornerShape(12.dp),
            ) { Text("Refresh") }
        }

        if (report == null) {
            ExpressiveCard {
                Text("Loading Deep Sleep Forensics…", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    diagnosis.error ?: "Grant DUMP / Shizuku permission in Settings to unlock full Deep Sleep ON/OFF breakdown, subsystem energy attribution, and wakelock controls.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (diagnosis.error != null) tokens.danger else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DozeLogCard(dozeSnap, dozeSessions, dozeEvents, shizuku.granted, vm::clearDozeLogs)
            Spacer(Modifier.height(12.dp))
            return@Column
        }

        val bd = ForensicsEngine.breakdown(report, designMah)

        // --- SINCE LAST CHARGE HERO CARD (matches Screenshot 1) ---
        ExpressiveCard(hero = true) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Since Last Charge", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "On battery ${formatDurationCompact(bd.totalOnBatteryMs)} · ${report.dischargedPctLower}–${report.dischargedPctUpper}% used",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ExportCsvButton("apps", vm::exportApps)
            }
            Spacer(Modifier.height(12.dp))

            // 4-segment proportional bar: Deep Sleep (green), Light Doze (amber), Screen-Off Awake (coral), Screen On (blue)
            val wDeep = bd.deepSleepSharePct.toFloat().coerceAtLeast(0.5f)
            val wLight = bd.lightDozeSharePct.toFloat().coerceAtLeast(if (bd.lightDozeMs > 0) 0.5f else 0f)
            val wAwake = bd.screenOffAwakeSharePct.toFloat().coerceAtLeast(if (bd.screenOffAwakeMs > 0) 0.5f else 0f)
            val wOn = bd.screenOnSharePct.toFloat().coerceAtLeast(0.5f)
            Row(
                Modifier.fillMaxWidth().height(14.dp).clip(CircleShape),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Box(Modifier.weight(wDeep).height(14.dp).background(tokens.good))
                if (wLight > 0f) Box(Modifier.weight(wLight).height(14.dp).background(tokens.warning))
                if (wAwake > 0f) Box(Modifier.weight(wAwake).height(14.dp).background(tokens.danger))
                Box(Modifier.weight(wOn).height(14.dp).background(tokens.infoBlue))
            }
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LegendDot("Deep ${ForensicsEngine.pctText(bd.deepSleepSharePct)}", tokens.good, Modifier.weight(1f))
                    LegendDot("Light ${ForensicsEngine.pctText(bd.lightDozeSharePct)}", tokens.warning, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LegendDot("Awake ${ForensicsEngine.pctText(bd.screenOffAwakeSharePct)}", tokens.danger, Modifier.weight(1f))
                    LegendDot("Screen ${ForensicsEngine.pctText(bd.screenOnSharePct)}", tokens.infoBlue, Modifier.weight(1f))
                }
            }
            diagnosis.mahCalibrationNote?.let { note ->
                Spacer(Modifier.height(8.dp))
                StatusPill(note, tokens.infoBlue, MaterialTheme.colorScheme.tertiaryContainer, showDot = false)
            }
            Spacer(Modifier.height(12.dp))

            // 3 summary metric boxes
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NestedBox(Modifier.weight(1f)) {
                    Text("Total Drain", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    Text("%.0f mAh".format(bd.totalDrainMah), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), maxLines = 1)
                    Text("%.1f%% cap".format(bd.totalDrainMah / designMah * 100.0), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                NestedBox(Modifier.weight(1f)) {
                    Text("Screen-Off", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    Text("%.0f mAh".format(bd.screenOffDrainMah), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = tokens.amber, maxLines = 1)
                    Text("Deep " + "%.0f".format(bd.deepSleepDrainMah) + " mAh", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                NestedBox(Modifier.weight(1f)) {
                    Text("Off Awake", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    Text(formatDurationCompact(bd.screenOffAwakeMs), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = tokens.danger, maxLines = 1)
                    Text("Doze OFF", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = tokens.cardBorder)
            Spacer(Modifier.height(8.dp))
            Text("DEEP SLEEP ON vs OFF ENERGY TABLE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            MetricRow(
                "Deep Sleep (Doze ON)",
                "%.0f mAh · %.2f%%/\u2060h".format(bd.deepSleepDrainMah, bd.deepSleepPctPerHour),
                sub = "${formatDurationCompact(bd.deepSleepMs)} · avg " + "%.1f mA".format(bd.deepSleepMaAvg),
                valueColor = tokens.good,
            )
            MetricRow(
                "Light Doze",
                "%.0f mAh".format(bd.lightDozeDrainMah),
                sub = formatDurationCompact(bd.lightDozeMs),
                valueColor = tokens.warning,
            )
            MetricRow(
                "Screen-Off Awake (Doze OFF)",
                "%.0f mAh · %.2f%%/\u2060h".format(bd.screenOffAwakeDrainMah, bd.screenOffAwakePctPerHour),
                sub = "${formatDurationCompact(bd.screenOffAwakeMs)} · avg " + "%.1f mA".format(bd.screenOffAwakeMaAvg),
                valueColor = tokens.danger,
            )
            MetricRow(
                "Screen On",
                "%.0f mAh · %.1f%%/\u2060h".format(bd.screenOnDrainMah, bd.screenOnPctPerHour),
                sub = "${formatDurationCompact(bd.screenOnMs)} · avg " + "%.0f mA".format(bd.screenOnMaAvg),
                valueColor = tokens.infoBlue,
            )
        }

        // --- SLEEP SESSION & BASELINE DELTAS CARD (matches Screenshot 1) ---
        ExpressiveCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Sleep Session & Baseline Deltas", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                StatusPill(
                    if (autoSleep) "Tracking ON" else "Manual",
                    if (autoSleep) tokens.good else MaterialTheme.colorScheme.onSurfaceVariant,
                    if (autoSleep) tokens.goodContainer else tokens.nestedSurface,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Automatic Sleep Tracker", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text("Measures exact Deep Sleep ON vs Awake drain between checkpoints.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = autoSleep, onCheckedChange = vm::setAutoSleepTracker)
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { vm.markForensicsBaseline() },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = tokens.infoBlue,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Mark Baseline Now", fontWeight = FontWeight.Bold) }

            val activeBase = baseline
            if (activeBase != null) {
                val delta = ForensicsEngine.computeDelta(activeBase, report, live?.levelPct ?: activeBase.levelPct)
                Spacer(Modifier.height(10.dp))
                NestedBox {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Delta Since ${shortClock(activeBase.timestamp)}",
                            style = MaterialTheme.typography.titleSmall,
                            color = tokens.infoBlue,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            formatDurationCompact(delta.elapsedMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GridMetric("Δ Drain", "%.1f mAh".format(delta.deltaDrainMah), Modifier.weight(1f))
                        GridMetric("Δ Deep Sleep", "${delta.deepSleepPct.toInt()}%", Modifier.weight(1f), if (delta.deepSleepPct >= 70) tokens.good else tokens.danger)
                        GridMetric("Δ Awake", formatDurationCompact(delta.deltaAwakeMs), Modifier.weight(1f))
                    }
                    if (delta.topApps.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("APPS ACTIVE SINCE BASELINE (TAP TO CONTROL)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        delta.topApps.forEach { d ->
                            val usage = report.apps.firstOrNull { it.uid == d.uid }
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable {
                                        onOpenApp(
                                            AppControlTarget(d.uid, vm.names.packageOf(d.uid), vm.names.name(d.uid), usage),
                                        )
                                    }
                                    .padding(vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(vm.names.name(d.uid), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("+%.1f mAh".format(d.deltaMah), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = tokens.amber)
                            }
                        }
                    }
                }
            }
        }

        // --- SUBSYSTEM ENERGY BREAKDOWN CARD (matches Screenshot 1) ---
        val stateKey = when (subStateTab) {
            1 -> BatteryStatsReport.STATE_BATTERY_SCREEN_OFF
            2 -> BatteryStatsReport.STATE_BATTERY_SCREEN_ON
            else -> BatteryStatsReport.STATE_TOTAL
        }
        val subsystems = ForensicsEngine.subsystems(report, stateKey)
        ExpressiveCard {
            Text("Subsystem Energy Breakdown", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Total", "Screen Off / Sleep", "Screen On").forEachIndexed { idx, lbl ->
                    FilterChip(
                        selected = subStateTab == idx,
                        onClick = { subStateTab = idx },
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
            if (subsystems.isEmpty()) {
                Text("No component breakdown reported for this state.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val maxShare = subsystems.maxOf { it.sharePct }.coerceAtLeast(1.0)
                subsystems.take(10).forEachIndexed { idx, sub ->
                    val barColor = when (idx) {
                        0 -> tokens.danger
                        1 -> MaterialTheme.colorScheme.tertiary
                        2 -> tokens.amber
                        3 -> tokens.good
                        else -> tokens.infoBlue
                    }
                    Column(Modifier.padding(vertical = 5.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(sub.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(
                                "%.1f mAh · ".format(sub.mah) +
                                    (sub.durationMs?.let { "${FindingsEngine.fmt(it)} · " } ?: "") +
                                    "${sub.sharePct.toInt()}%",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        ExpressiveProgressBar(
                            fraction = (sub.sharePct / maxShare).toFloat(),
                            color = barColor,
                            height = 6.dp,
                        )
                    }
                }
            }
        }

        // --- DETAILED ATTRIBUTION CARD (matches Screenshot 1 — tap any app to open AppControlSheet!) ---
        ExpressiveCard {
            Text("Detailed Attribution", style = MaterialTheme.typography.titleMedium)
            Text(
                "Tap any app wakelock or alarm row to restrict background running or block wakelocks.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("App Wakelocks", "Kernel", "Alarms").forEachIndexed { idx, lbl ->
                    FilterChip(
                        selected = attrTab == idx,
                        onClick = { attrTab = idx },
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
            when (attrTab) {
                0 -> {
                    val list = report.partialWakelocks.take(20)
                    val maxDur = list.maxOfOrNull { it.durationMs }?.coerceAtLeast(1L) ?: 1L
                    if (list.isEmpty()) {
                        Text("No partial app wakelocks recorded.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        list.forEachIndexed { i, wl ->
                            if (i > 0) HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.45f))
                            val uid = wl.owner?.let(BatteryStatsParser::parseUid) ?: -1
                            val appName = if (uid >= 0) vm.names.name(uid) else (wl.owner ?: "System")
                            val pkg = if (uid >= 0) vm.names.packageOf(uid) else null
                            val usage = report.apps.firstOrNull { it.uid == uid }
                            Column(
                                Modifier.fillMaxWidth()
                                    .clickable {
                                        if (uid >= 0) onOpenApp(AppControlTarget(uid, pkg, appName, usage))
                                    }
                                    .padding(vertical = 8.dp),
                            ) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(appName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(FindingsEngine.fmt(wl.durationMs), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = tokens.amber)
                                }
                                Text(
                                    "${wl.name} · ${wl.count}× acquired",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(4.dp))
                                ExpressiveProgressBar((wl.durationMs.toFloat() / maxDur).coerceIn(0f, 1f), color = tokens.infoBlue, height = 5.dp)
                            }
                        }
                    }
                }
                1 -> {
                    val list = report.kernelWakelocks.take(20)
                    val maxDur = list.maxOfOrNull { it.durationMs }?.coerceAtLeast(1L) ?: 1L
                    if (list.isEmpty()) {
                        Text("No kernel wakelocks recorded.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        list.forEachIndexed { i, wl ->
                            if (i > 0) HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.45f))
                            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(wl.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(FindingsEngine.fmt(wl.durationMs), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = tokens.danger)
                                }
                                Text("${wl.count}× wakeups", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(4.dp))
                                ExpressiveProgressBar((wl.durationMs.toFloat() / maxDur).coerceIn(0f, 1f), color = tokens.danger, height = 5.dp)
                            }
                        }
                    }
                }
                else -> {
                    val alarmApps = report.apps.filter { it.wakeupAlarms > 0 }.sortedByDescending { it.wakeupAlarms }.take(20)
                    val maxAlarms = alarmApps.maxOfOrNull { it.wakeupAlarms }?.coerceAtLeast(1) ?: 1
                    if (alarmApps.isEmpty()) {
                        Text("No wakeup alarms recorded.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        alarmApps.forEachIndexed { i, app ->
                            if (i > 0) HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.45f))
                            val name = vm.names.name(app.uid)
                            val pkg = vm.names.packageOf(app.uid)
                            Column(
                                Modifier.fillMaxWidth()
                                    .clickable { onOpenApp(AppControlTarget(app.uid, pkg, name, app)) }
                                    .padding(vertical = 8.dp),
                            ) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    Text("${app.wakeupAlarms}×", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = tokens.warning)
                                }
                                Text(
                                    "Screen off " + "%.1f mAh".format(app.onBatteryScreenOffMah) + " · Bg ${FindingsEngine.fmt(app.backgroundMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(4.dp))
                                ExpressiveProgressBar((app.wakeupAlarms.toFloat() / maxAlarms).coerceIn(0f, 1f), color = tokens.warning, height = 5.dp)
                            }
                        }
                    }
                }
            }
        }
        DozeLogCard(dozeSnap, dozeSessions, dozeEvents, shizuku.granted, vm::clearDozeLogs)
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
internal fun DozeLogCard(
    dozeSnap: pl.foxsoftware.batterywatch.domain.DeviceIdleSnapshot,
    sessions: List<pl.foxsoftware.batterywatch.data.DozeSessionRecord>,
    events: List<pl.foxsoftware.batterywatch.data.DozeEventRecord>,
    shizukuGranted: Boolean,
    onClear: () -> Unit,
) {
    val tokens = LocalBatteryTokens.current
    ExpressiveCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Doze Sessions & Event Log", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Tracks Deep vs Light Doze duration, battery used, breaker wakelocks, resisting apps & Auto-Close events.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (sessions.isNotEmpty() || events.isNotEmpty()) {
                TextButton(onClick = onClear) {
                    Text("Clear", color = tokens.danger)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val pillColor = when {
                dozeSnap.isDeepDoze && dozeSnap.forceIdle -> tokens.amber
                dozeSnap.isDeepDoze -> tokens.good
                dozeSnap.isLightDoze -> tokens.infoBlue
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val pillBg = when {
                dozeSnap.isDeepDoze && dozeSnap.forceIdle -> tokens.warningContainer
                dozeSnap.isDeepDoze -> tokens.goodContainer
                else -> tokens.nestedSurface
            }
            StatusPill(
                text = if (shizukuGranted) dozeSnap.modeLabel else "Shizuku needed for Doze log",
                color = pillColor,
                containerColor = pillBg,
            )
            dozeSnap.motionEnabled?.let { motionOn ->
                StatusPill(
                    text = if (motionOn) "Motion ON" else "Motion OFF",
                    color = if (motionOn) tokens.warning else tokens.good,
                    containerColor = tokens.nestedSurface,
                    showDot = false,
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Text("RECORDED DOZE SESSIONS (${sessions.size})", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        if (sessions.isEmpty()) {
            Text(
                "No Doze sessions recorded yet. Turn on Force Deep Doze in Settings and turn off the screen to start logging.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            sessions.take(15).forEachIndexed { idx, s ->
                if (idx > 0) Spacer(Modifier.height(6.dp))
                val (modeText, modeColor, modeBg) = when (s.mode) {
                    "FORCED_DEEP" -> Triple("FORCED DEEP", tokens.amber, tokens.warningContainer)
                    "DEEP" -> Triple("DEEP DOZE", tokens.good, tokens.goodContainer)
                    "LIGHT" -> Triple("LIGHT DOZE", tokens.infoBlue, tokens.nestedSurface)
                    else -> Triple("BLOCKED / AWAKE", tokens.danger, tokens.dangerContainer)
                }
                NestedBox {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        StatusPill(modeText, modeColor, modeBg, showDot = false)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${shortDateClock(s.startTs)} → ${shortClock(s.endTs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            formatDurationCompact(s.durationMs),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "−${s.levelDrop}% (${s.startLevel}% → ${s.endLevel}%) · " +
                            "%.1f mAh".format(s.mahUsed) +
                            if (s.breakerReason.isNotBlank()) " · Exit: ${s.breakerReason}" else "",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (s.breakerWakelocks.isNotBlank()) {
                        Text(
                            "Breaker wakelocks: ${s.breakerWakelocks}",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.danger,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (s.resistingApps.isNotBlank()) {
                        Text(
                            "Resisted Deep Doze: ${s.resistingApps}",
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.warning,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = tokens.cardBorder)
        Spacer(Modifier.height(8.dp))
        Text("EVENT TIMELINE (${events.size})", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        if (events.isEmpty()) {
            Text(
                "Doze transitions, maintenance windows, and Auto-Close actions will appear here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            events.take(25).forEachIndexed { idx, ev ->
                if (idx > 0) HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.4f))
                val evColor = when (ev.eventType) {
                    "FORCED_DEEP", "ENTER_DEEP", "RE_ENFORCE", "KEEP_FORCED" -> tokens.good
                    "ENTER_LIGHT", "MAINTENANCE" -> tokens.infoBlue
                    "AUTO_CLOSE" -> tokens.amber
                    "EXIT_DOZE", "UNFORCE" -> tokens.warning
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        shortDateClock(ev.timestamp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(68.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${ev.eventType} (${ev.state})",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = evColor,
                        )
                        if (ev.detail.isNotBlank()) {
                            Text(
                                ev.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun shortClock(ts: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ts))
private fun shortDateClock(ts: Long): String = SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(Date(ts))
