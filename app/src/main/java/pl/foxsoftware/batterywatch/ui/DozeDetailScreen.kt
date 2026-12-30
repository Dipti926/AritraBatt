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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pl.foxsoftware.batterywatch.domain.DozeStatsAnalyzer
import pl.foxsoftware.batterywatch.domain.FindingsEngine

/**
 * Dedicated Usage → Doze & Wakeups screen showing exact time spent in Deep Doze, Light Doze,
 * Screen-Off Awake, and Screen-On since last unplug, plus every app that woke the phone up
 * (alarm count, partial wakelock count/time, Doze resists, and kernel wakeup reasons).
 */
@Composable
fun DozeDetailScreen(
    vm: MainViewModel,
    onOpenApp: (AppControlTarget) -> Unit,
) {
    val diagnosis by vm.diagnosis.collectAsState()
    val telemetry by vm.telemetry.collectAsState()
    val shizuku by vm.shizuku.collectAsState()
    val dozeSessions by vm.dozeSessions.collectAsState()
    val dozeEvents by vm.dozeEvents.collectAsState()
    val dozeServiceState by vm.dozeCurrentState.collectAsState()
    val dozeFallbackSnap by vm.dozeLiveSnapshot.collectAsState()
    val tokens = LocalBatteryTokens.current

    val dozeSnap = if (dozeServiceState.deepState != "UNKNOWN") dozeServiceState else dozeFallbackSnap
    var sortMode by rememberSaveable { mutableIntStateOf(0) } // 0=Alarms, 1=Wakelocks, 2=Screen-Off mAh, 3=Resists

    LaunchedEffect(Unit) {
        vm.refreshDozeData()
        if (diagnosis.report == null && !diagnosis.loading) vm.analyze()
    }

    val report = diagnosis.report
    val designMah = telemetry.topology.designCapacityMah.coerceAtLeast(1000)

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            StatusPill(
                if (shizuku.granted) "Live: ${dozeSnap.modeLabel}" else "Grant Shizuku for Full Doze Data",
                if (shizuku.granted) (if (dozeSnap.isDeepDoze) tokens.good else tokens.infoBlue) else tokens.warning,
                if (shizuku.granted) (if (dozeSnap.isDeepDoze) tokens.goodContainer else tokens.nestedSurface) else tokens.warningContainer,
                modifier = Modifier.weight(1f, fill = false),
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
            ) { Text("Refresh", maxLines = 1) }
        }

        if (report == null) {
            ExpressiveCard {
                Text("Loading Doze & Wakeup Analysis…", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    diagnosis.error ?: "Grant DUMP / Shizuku access in Settings to inspect Light Doze, Deep Doze, Awake time, and wakeup culprit apps since unplug.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (diagnosis.error != null) tokens.danger else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DozeLogCard(dozeSnap, dozeSessions, dozeEvents, shizuku.granted, vm::clearDozeLogs)
            Spacer(Modifier.height(12.dp))
            return@Column
        }

        val summary = remember(report, designMah, dozeSessions) {
            DozeStatsAnalyzer.analyze(
                report = report,
                designCapacityMah = designMah,
                dozeSessions = dozeSessions,
                packageToUid = { pkg ->
                    report.apps.firstOrNull { vm.names.packageOf(it.uid) == pkg }?.uid
                },
            )
        }

        // --- HERO: LIGHT DOZE, DEEP DOZE & WAKE STATE SINCE UNPLUG ---
        ExpressiveCard(hero = true) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("SINCE UNPLUGGED", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Doze Efficiency", style = MaterialTheme.typography.titleLarge)
                }
                val (rColor, rBg) = when (summary.rating) {
                    "Excellent", "Good" -> tokens.good to tokens.goodContainer
                    "Fair" -> tokens.warning to tokens.warningContainer
                    else -> tokens.danger to tokens.dangerContainer
                }
                StatusPill(summary.rating, rColor, rBg)
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    DozeStatsAnalyzer.pctInt(summary.deepPctOfScreenOff),
                    style = MaterialTheme.typography.displayMedium,
                    color = tokens.good,
                )
                Text(
                    " of screen-off in Deep Doze",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            Spacer(Modifier.height(10.dp))

            val wDeep = summary.deepPctOfTotal.toFloat().coerceAtLeast(if (summary.deepDozeMs > 0) 0.5f else 0f)
            val wLight = summary.lightPctOfTotal.toFloat().coerceAtLeast(if (summary.lightDozeMs > 0) 0.5f else 0f)
            val wAwake = summary.awakePctOfTotal.toFloat().coerceAtLeast(if (summary.awakeMs > 0) 0.5f else 0f)
            val wOn = summary.screenOnPctOfTotal.toFloat().coerceAtLeast(if (summary.screenOnMs > 0) 0.5f else 0f)
            if (wDeep + wLight + wAwake + wOn > 0f) {
                Row(
                    Modifier.fillMaxWidth().height(14.dp).clip(CircleShape),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (wDeep > 0f) Box(Modifier.weight(wDeep).height(14.dp).background(tokens.good))
                    if (wLight > 0f) Box(Modifier.weight(wLight).height(14.dp).background(tokens.warning))
                    if (wAwake > 0f) Box(Modifier.weight(wAwake).height(14.dp).background(tokens.danger))
                    if (wOn > 0f) Box(Modifier.weight(wOn).height(14.dp).background(tokens.infoBlue))
                }
                Spacer(Modifier.height(12.dp))
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NestedBox(Modifier.weight(1f)) {
                    Text("Deep Doze", style = MaterialTheme.typography.labelSmall, color = tokens.good, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(formatDurationCompact(summary.deepDozeMs), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(DozeStatsAnalyzer.formatOffSummary(summary.deepPctOfScreenOff, summary.deepMah), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                }
                NestedBox(Modifier.weight(1f)) {
                    Text("Light Doze", style = MaterialTheme.typography.labelSmall, color = tokens.warning, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(formatDurationCompact(summary.lightDozeMs), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(DozeStatsAnalyzer.formatOffSummary(summary.lightPctOfScreenOff, summary.lightMah), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                }
                NestedBox(Modifier.weight(1f)) {
                    Text("Awake (Off)", style = MaterialTheme.typography.labelSmall, color = tokens.danger, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(formatDurationCompact(summary.awakeMs), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(DozeStatsAnalyzer.formatOffSummary(summary.awakePctOfScreenOff, summary.awakeMah), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                }
            }
            Spacer(Modifier.height(10.dp))
            MetricRow("Total Screen-Off Time", formatDurationCompact(summary.screenOffMs))
            MetricRow("Screen-On Time", formatDurationCompact(summary.screenOnMs))
            MetricRow("Total Wakeup Alarms", "${summary.totalWakeupAlarms}×")
            MetricRow(
                "Partial Wakelocks",
                "${summary.totalPartialWakelockCount}× (${FindingsEngine.fmt(summary.totalPartialWakelockMs)})",
            )
            MetricRow("Avg Deep vs Awake Draw", "%.1f mA vs %.1f mA".format(summary.deepMaAvg, summary.awakeMaAvg))
        }

        // --- APPS THAT WOKE UP DURING DOZE ---
        val appByUid = remember(report) { report.apps.associateBy { it.uid } }
        val sortedCulprits = remember(summary, sortMode) {
            when (sortMode) {
                0 -> summary.culprits.sortedWith(compareByDescending<pl.foxsoftware.batterywatch.domain.DozeCulpritApp> { it.wakeupAlarms }.thenByDescending { it.partialWakelockCount })
                1 -> summary.culprits.sortedWith(compareByDescending<pl.foxsoftware.batterywatch.domain.DozeCulpritApp> { it.partialWakelockCount }.thenByDescending { it.partialWakelockMs })
                2 -> summary.culprits.sortedByDescending { it.screenOffMah }
                else -> summary.culprits.sortedWith(compareByDescending<pl.foxsoftware.batterywatch.domain.DozeCulpritApp> { it.dozeResistCount }.thenByDescending { it.wakeupAlarms })
            }
        }

        ExpressiveCard {
            Text("Apps That Woke Up in Doze (${sortedCulprits.size})", style = MaterialTheme.typography.titleMedium)
            Text(
                "Tap any app to open controls (block CPU wakelocks, restrict background, force-stop, or Auto-Close).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Alarms", "Wakelocks", "Screen-Off mAh", "Doze Resists").forEachIndexed { idx, lbl ->
                    FilterChip(
                        selected = sortMode == idx,
                        onClick = { sortMode = idx },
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
            if (sortedCulprits.isEmpty()) {
                Text(
                    "No significant app wakeups recorded since last unplug.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                sortedCulprits.take(25).forEachIndexed { idx, c ->
                    if (idx > 0) HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.5f))
                    val name = vm.names.name(c.uid)
                    val pkg = vm.names.packageOf(c.uid)
                    val rawApp = appByUid[c.uid]
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { onOpenApp(AppControlTarget(c.uid, pkg, name, rawApp)) }
                            .padding(vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (c.dozeResistCount > 0) {
                                    StatusPill("Resisted ${c.dozeResistCount}×", tokens.danger, tokens.dangerContainer, showDot = false)
                                }
                            }
                            Text(
                                buildList {
                                    if (c.wakeupAlarms > 0) add("${c.wakeupAlarms}× alarms")
                                    if (c.partialWakelockCount > 0) add("${c.partialWakelockCount}× locks (${FindingsEngine.fmt(c.partialWakelockMs)})")
                                    if (c.screenOffMah >= 0.5) add("%.1f mAh off".format(c.screenOffMah))
                                }.joinToString(" · ").ifEmpty { pkg ?: "UID ${c.uid}" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (c.topWakelockTags.isNotEmpty()) {
                                Text(
                                    "Tags: ${c.topWakelockTags.joinToString(", ")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tokens.amber.copy(alpha = 0.9f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                when (sortMode) {
                                    0 -> "${c.wakeupAlarms}×"
                                    1 -> "${c.partialWakelockCount}×"
                                    2 -> "%.1f mAh".format(c.screenOffMah)
                                    else -> "${c.dozeResistCount}×"
                                },
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (sortMode == 3 && c.dozeResistCount > 0) tokens.danger else tokens.amber,
                            )
                            Text(
                                when (sortMode) {
                                    0 -> "alarms"
                                    1 -> "locks"
                                    2 -> "off drain"
                                    else -> "resists"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // --- KERNEL & HARDWARE WAKEUP REASONS ---
        if (report.wakeupReasons.isNotEmpty() || report.kernelWakelocks.isNotEmpty()) {
            ExpressiveCard {
                Text("Hardware & Kernel Wakeups", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                if (report.wakeupReasons.isNotEmpty()) {
                    Text("TOP WAKEUP REASONS (IRQ / MODEM / ALARMS)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    report.wakeupReasons.sortedByDescending { it.count }.take(8).forEachIndexed { idx, w ->
                        if (idx > 0) HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.4f))
                        MetricRow(w.name, "${w.count}×", sub = FindingsEngine.fmt(w.durationMs))
                    }
                }
                if (report.kernelWakelocks.isNotEmpty()) {
                    if (report.wakeupReasons.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider(color = tokens.cardBorder)
                        Spacer(Modifier.height(8.dp))
                    }
                    Text("TOP KERNEL WAKELOCKS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    report.kernelWakelocks.take(8).forEachIndexed { idx, k ->
                        if (idx > 0) HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.4f))
                        MetricRow(k.name, FindingsEngine.fmt(k.durationMs), sub = "${k.count}× acquired")
                    }
                }
            }
        }

        DozeLogCard(dozeSnap, dozeSessions, dozeEvents, shizuku.granted, vm::clearDozeLogs)
        Spacer(Modifier.height(12.dp))
    }
}
