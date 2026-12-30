package pl.foxsoftware.batterywatch.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import pl.foxsoftware.batterywatch.data.AppUsage
import pl.foxsoftware.batterywatch.data.BatteryStatsParser
import pl.foxsoftware.batterywatch.domain.AppControlCodec
import pl.foxsoftware.batterywatch.domain.FindingsEngine
import pl.foxsoftware.batterywatch.domain.QuarantinePreset

/** Target app selected for the detailed per-app control & quarantine sheet. */
data class AppControlTarget(
    val uid: Int,
    val packageName: String?,
    val displayName: String,
    val usage: AppUsage?,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AppControlSheet(
    target: AppControlTarget,
    vm: MainViewModel,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val state by vm.appControlState.collectAsState()
    val busy by vm.appControlBusy.collectAsState()
    val sheetMsg by vm.appControlMessage.collectAsState()
    val autoClosePkgs by vm.autoClosePackages.collectAsState()
    val diagnosis by vm.diagnosis.collectAsState()
    val ctx = LocalContext.current
    val tokens = LocalBatteryTokens.current

    var confirmSuspend by remember { mutableStateOf(false) }

    val pkg = target.packageName
    LaunchedEffect(target.uid, pkg) {
        vm.clearAppControlMessage()
        if (pkg != null) vm.inspectApp(pkg, target.uid)
    }

    val appIcon = remember(pkg) {
        if (pkg == null) null
        else runCatching {
            ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
        }.getOrNull()
    }

    val appWakelocks = remember(diagnosis.report, target.uid) {
        diagnosis.report?.partialWakelocks?.filter { w ->
            w.owner != null && BatteryStatsParser.parseUid(w.owner) == target.uid
        }.orEmpty()
    }
    val totalWlMs = appWakelocks.sumOf { it.durationMs }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // --- HEADER ---
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (appIcon != null) {
                    Image(
                        bitmap = appIcon,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)),
                    )
                } else {
                    Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(tokens.nestedSurface),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            target.displayName.take(2).uppercase(),
                            style = MaterialTheme.typography.titleMedium,
                            color = tokens.amber,
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        target.displayName,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${pkg ?: "System UID"} · UID ${target.uid}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                state?.let { st ->
                    if (st.shizukuAvailable) {
                        StatusPill(
                            text = "${st.standbyBucket} ${AppControlCodec.bucketName(st.standbyBucket)}",
                            color = if (st.standbyBucket >= 40) tokens.danger else tokens.infoBlue,
                            containerColor = if (st.standbyBucket >= 40) tokens.dangerContainer else MaterialTheme.colorScheme.tertiaryContainer,
                            showDot = false,
                        )
                    }
                }
            }

            // --- 2×2 SUMMARY METRICS GRID (matches Screenshot 2) ---
            val usage = target.usage
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NestedBox(Modifier.weight(1f)) {
                    Text("Energy Draw", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        usage?.let { "%.1f mAh".format(it.onBatteryMah) } ?: "–",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    )
                    Text(
                        usage?.let { "Off " + "%.1f mAh".format(it.onBatteryScreenOffMah) + " · CPU ${FindingsEngine.fmt(it.cpuUserMs + it.cpuSystemMs)}" } ?: "No cycle data",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                NestedBox(Modifier.weight(1f)) {
                    Text("Memory (PSS)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        state?.takeIf { it.shizukuAvailable }?.let { "%.0f MB".format(it.totalPssMb) } ?: "–",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = tokens.infoBlue,
                    )
                    Text(
                        state?.takeIf { it.shizukuAvailable }?.let { "${it.processes.size} active proc(s)" } ?: "Needs Shizuku",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NestedBox(Modifier.weight(1f)) {
                    Text("Cumulative Wakelocks", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        FindingsEngine.fmt(totalWlMs),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = if (totalWlMs > 5 * 60_000L) tokens.danger else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        "${state?.heldWakelocks?.size ?: 0} currently held",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                NestedBox(Modifier.weight(1f)) {
                    Text("Alarm Wakeups", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        "${usage?.wakeupAlarms ?: 0}",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    )
                    Text(
                        usage?.let { "Bg ${FindingsEngine.fmt(it.backgroundMs)}" } ?: "Since last charge",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (pkg == null) {
                ExpressiveCard {
                    Text("System / Kernel Account", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "This entry is a shared kernel or system UID without an individual package, so per-app restrictions cannot be applied directly.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                return@Column
            }

            val st = state
            if (st == null || (busy && st.packageName != pkg)) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = tokens.amber)
                }
                return@Column
            }

            if (!st.shizukuAvailable) {
                ExpressiveCard {
                    Text("Shizuku Needed for Live Controls", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Start Shizuku to control background execution, block CPU wakelocks, change standby buckets, suspend apps, and inspect live memory/wakelocks directly inside AritraBatt.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            runCatching {
                                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = tokens.amber,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) { Text("Open App Settings") }
                }
                return@Column
            }

            if (st.isProtectedSystem) {
                StatusPill(
                    "Protected core system app — Strict/Freeze/Suspend disabled for safety",
                    tokens.warning,
                    tokens.warningContainer,
                )
            }

            // --- QUARANTINE PRESETS CARD (matches Screenshot 2) ---
            ExpressiveCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Quarantine Presets", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    StatusPill("Caution", tokens.warning, tokens.warningContainer, showDot = false)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Presets apply immediately via Shizuku. Your original settings are backed up automatically so you can restore anytime.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuarantinePreset.entries.forEach { preset ->
                        val bg = when (preset) {
                            QuarantinePreset.SOFT -> MaterialTheme.colorScheme.surfaceVariant
                            QuarantinePreset.STRICT -> tokens.danger
                            QuarantinePreset.FREEZE -> MaterialTheme.colorScheme.tertiary
                        }
                        val fg = when (preset) {
                            QuarantinePreset.SOFT -> MaterialTheme.colorScheme.onSurface
                            QuarantinePreset.STRICT -> Color.Black
                            QuarantinePreset.FREEZE -> MaterialTheme.colorScheme.onTertiary
                        }
                        Button(
                            onClick = { vm.applyAppPreset(st, preset) },
                            enabled = !busy && (!st.isProtectedSystem || preset == QuarantinePreset.SOFT),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = bg, contentColor = fg),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(preset.label, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
                if (st.hasBackup) {
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { vm.restoreAppDefaults(pkg) },
                        enabled = !busy,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.good, contentColor = Color.Black),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Restore Pre-Quarantine Defaults", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // --- INLINE FEEDBACK BANNER (visible above ModalBottomSheet, unlike Scaffold Snackbar) ---
            if (sheetMsg != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(tokens.nestedSurface)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        sheetMsg.orEmpty(),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = if (sheetMsg.orEmpty().contains("fail", ignoreCase = true) || sheetMsg.orEmpty().contains("required", ignoreCase = true)) {
                            tokens.danger
                        } else {
                            tokens.good
                        },
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = vm::clearAppControlMessage) {
                        Text("OK", color = tokens.amber)
                    }
                }
            }

            // --- GRANULAR OS CONTROLS CARD (matches Screenshot 2) ---
            ExpressiveCard {
                Text("Granular OS Controls", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                Text("App Standby Bucket", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(10 to "Active", 20 to "Working", 30 to "Frequent", 40 to "Rare", 45 to "Restricted").forEach { (b, lbl) ->
                        FilterChip(
                            selected = st.standbyBucket in (b - 4)..(b + 4),
                            onClick = { if (!busy) vm.setAppStandbyBucket(st, b) },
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

                // Allow Background Execution
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Allow Background Execution", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text("RUN_ANY_IN_BACKGROUND = ${st.runAnyInBg}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = st.bgAllowed, enabled = !busy, onCheckedChange = { vm.setAppBgAllowed(st, it) })
                }

                // Allow CPU Wake Locks
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Allow CPU Wake Locks", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text("Controls whether this app can keep the CPU awake (WAKE_LOCK = ${st.wakeLockOp})", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = st.wakeLockAllowed, enabled = !busy, onCheckedChange = { vm.setAppWakeLockAllowed(st, it) })
                }

                // Doze Battery Exemption
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Doze Battery Exemption", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text("Bypass Android's Deep Sleep idle limits", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = st.dozeWhitelisted, enabled = !busy, onCheckedChange = { vm.setAppDozeExempt(st, it) })
                }

                // Auto-Close When Left / Recents
                val autoCloseOn = pkg in autoClosePkgs
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Auto-Close When Left / Recents", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text("Uses Shizuku to force-stop this app when you leave it or swipe it from Recents", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = autoCloseOn,
                        enabled = !st.isProtectedSystem,
                        onCheckedChange = { vm.setAutoClosePackage(pkg, it) },
                    )
                }

                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { vm.forceStopAndRefresh(st) },
                        enabled = !busy,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f),
                    ) { Text("Force Stop", color = tokens.danger, fontWeight = FontWeight.SemiBold) }
                    OutlinedButton(
                        onClick = { if (st.suspended) vm.setAppSuspended(st, false) else confirmSuspend = true },
                        enabled = !busy && (!st.isProtectedSystem || st.suspended),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            if (st.suspended) "Unsuspend" else "Suspend App",
                            color = if (st.suspended) tokens.good else MaterialTheme.colorScheme.tertiary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                TextButton(
                    onClick = {
                        runCatching {
                            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
                        }
                    },
                    modifier = Modifier.padding(top = 4.dp),
                ) { Text("Open OriginOS / Android App Info", color = tokens.amber) }
            }

            // --- CURRENTLY HELD WAKELOCKS ---
            if (st.heldWakelocks.isNotEmpty()) {
                ExpressiveCard {
                    Text("Currently Held Wakelocks (${st.heldWakelocks.size})", style = MaterialTheme.typography.titleMedium, color = tokens.danger)
                    Spacer(Modifier.height(6.dp))
                    st.heldWakelocks.forEachIndexed { i, wl ->
                        if (i > 0) HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.5f))
                        MetricRow(
                            label = wl.tag,
                            value = wl.durationText,
                            sub = wl.type + (wl.pid?.let { " · PID $it" } ?: ""),
                            valueColor = tokens.danger,
                        )
                    }
                }
            }

            // --- HISTORICAL WAKELOCKS (from batterystats) ---
            if (appWakelocks.isNotEmpty()) {
                ExpressiveCard {
                    Text("Cumulative Wakelocks (${appWakelocks.size})", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    appWakelocks.take(10).forEachIndexed { i, wl ->
                        if (i > 0) HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.5f))
                        MetricRow(
                            label = wl.name,
                            value = FindingsEngine.fmt(wl.durationMs),
                            sub = "${wl.count}× acquired",
                            valueColor = if (wl.durationMs > 60_000L) tokens.amber else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            // --- RUNNING PROCESSES ---
            ExpressiveCard {
                Text("Running Processes (${st.processes.size})", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                if (st.processes.isEmpty()) {
                    Text("No active processes running right now.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    st.processes.forEachIndexed { i, p ->
                        if (i > 0) HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.5f))
                        MetricRow(
                            label = p.name,
                            value = "%.1f MB RSS".format(p.pssMb),
                            sub = "PID ${p.pid}",
                            valueColor = tokens.infoBlue,
                        )
                    }
                }
            }

            if (confirmSuspend) {
                AlertDialog(
                    onDismissRequest = { confirmSuspend = false },
                    title = { Text("Suspend ${target.displayName}?") },
                    text = { Text("Suspended apps cannot launch or run in the background until unsuspended here (your data is kept safe).") },
                    confirmButton = {
                        TextButton(onClick = { confirmSuspend = false; vm.setAppSuspended(st, true) }) { Text("Suspend", color = tokens.danger) }
                    },
                    dismissButton = {
                        TextButton(onClick = { confirmSuspend = false }) { Text("Cancel") }
                    },
                )
            }
        }
    }
}
