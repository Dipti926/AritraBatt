package pl.foxsoftware.batterywatch.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import pl.foxsoftware.batterywatch.R
import pl.foxsoftware.batterywatch.data.AppUsage
import pl.foxsoftware.batterywatch.data.BatteryStatsParser
import pl.foxsoftware.batterywatch.data.BatteryStatsReport
import pl.foxsoftware.batterywatch.data.TimedEntry
import pl.foxsoftware.batterywatch.domain.AppSearch
import pl.foxsoftware.batterywatch.domain.Finding
import pl.foxsoftware.batterywatch.domain.FindingsEngine.fmt
import pl.foxsoftware.batterywatch.domain.FixAction
import pl.foxsoftware.batterywatch.domain.topScreenOffComponent
import java.text.DateFormat
import java.util.Date

@Composable
fun DiagnosisScreen(vm: MainViewModel, onAction: (FixAction) -> Unit) {
    val state by vm.diagnosis.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var expandedUid by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) { if (state.report == null && !state.loading) vm.analyze() }

    LazyColumn(Modifier.padding(horizontal = 16.dp)) {
        item {
            Row(Modifier.padding(top = 16.dp)) {
                Button(onClick = { vm.analyze() }, enabled = !state.loading) { Text(stringResource(R.string.diag_reanalyze)) }
                if (state.loading) CircularProgressIndicator(Modifier.padding(start = 16.dp))
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
            state.analyzedAt?.let {
                Text(
                    stringResource(R.string.diag_since, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it))),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        val r = state.report ?: return@LazyColumn

        item {
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(
                    stringResource(R.string.diag_on_battery), fmt(r.timeOnBatteryMs), Modifier.weight(1f),
                    stringResource(R.string.diag_dropped, r.dischargedPctLower, r.dischargedPctUpper),
                )
                StatTile(
                    stringResource(R.string.screen_on), "%.1f%%/h".format(r.screenOnPctPerHour), Modifier.weight(1f),
                    "${fmt(r.screenOnTimeMs)}, ${r.screenOnCount}×",
                )
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(
                    stringResource(R.string.screen_off), "%.1f%%/h".format(r.screenOffPctPerHour), Modifier.weight(1f),
                    stringResource(R.string.diag_norm),
                )
                StatTile(
                    stringResource(R.string.diag_deep_sleep), fmt(r.deepIdleMs), Modifier.weight(1f),
                    stringResource(R.string.diag_of_screen_off, fmt(r.screenOffTimeMs)),
                )
            }
        }

        item { SectionTitle(stringResource(R.string.diag_findings, state.findings.size)) }
        items(state.findings, key = { it.id }) { FindingCard(it, onAction) }

        item { SectionTitle(stringResource(R.string.diag_apps)) }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                singleLine = true,
                placeholder = { Text(stringResource(R.string.diag_search_hint)) },
                leadingIcon = { Icon(painterResource(android.R.drawable.ic_menu_search), contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(
                                painterResource(android.R.drawable.ic_menu_close_clear_cancel),
                                contentDescription = stringResource(R.string.diag_search_clear),
                            )
                        }
                    }
                },
            )
        }
        item {
            val searching = query.isNotBlank()
            val shown = remember(r, query) {
                if (searching) AppSearch.search(r.apps, query, vm.names::name, vm.names::packageOf)
                else r.apps.filter { it.onBatteryMah >= 1 }.take(25)
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    if (searching) {
                        Text(
                            if (shown.isEmpty()) stringResource(R.string.diag_search_empty)
                            else stringResource(R.string.diag_search_results, shown.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    shown.forEach { a ->
                        val off = a.topScreenOffComponent()?.let { " · " + stringResource(R.string.diag_app_top_off, it) } ?: ""
                        Column(Modifier.clickable { expandedUid = if (expandedUid == a.uid) null else a.uid }) {
                            KeyValueRow(
                                vm.names.name(a.uid),
                                "%.0f".format(a.onBatteryMah),
                                stringResource(
                                    R.string.diag_app_sub, a.onBatteryScreenOnMah, a.onBatteryScreenOffMah, fmt(a.backgroundMs),
                                ) + off,
                            )
                        }
                        if (expandedUid == a.uid) AppDetailCard(vm, r, a, onAction)
                    }
                }
            }
        }
        item { TimedList(stringResource(R.string.diag_app_wakelocks), r.partialWakelocks) { it.owner?.let { o -> vm.names.name(BatteryStatsParser.parseUid(o)) } } }
        item { TimedList(stringResource(R.string.diag_kernel_wakelocks), r.kernelWakelocks) { null } }
        item { TimedList(stringResource(R.string.diag_wakeup_reasons), r.wakeupReasons) { null } }
        item {
            SectionTitle(stringResource(R.string.diag_network))
            Card(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Column(Modifier.padding(12.dp)) {
                    KeyValueRow(stringResource(R.string.diag_conn_changes), r.connectivityChanges.toString())
                    KeyValueRow(stringResource(R.string.diag_wifi_disc), fmt(r.wifiDisconnectedMs))
                    KeyValueRow(stringResource(R.string.diag_weak_cell), stringResource(R.string.diag_pct_time, r.cellPoorSignalPct))
                    KeyValueRow(stringResource(R.string.diag_multicast), fmt(r.wifiMulticastWakelockMs))
                    KeyValueRow(stringResource(R.string.diag_bt_scan), fmt(r.bluetoothScanMs))
                }
            }
        }
    }
}

@Composable
private fun FindingCard(f: Finding, onAction: (FixAction) -> Unit) {
    Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(stringResource(f.severity.label).uppercase(), color = severityColor(f.severity), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            Text(f.title.asString(), style = MaterialTheme.typography.titleSmall)
            Text(f.detail.asString(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp))
            if (f.actions.isNotEmpty()) {
                FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    f.actions.forEach { a -> OutlinedButton(onClick = { onAction(a) }) { Text(a.label.asString()) } }
                }
            }
        }
    }
}

/** Szczegóły zużycia jednej aplikacji, rozwijane pod jej wierszem. */
@Composable
private fun AppDetailCard(vm: MainViewModel, r: BatteryStatsReport, a: AppUsage, onAction: (FixAction) -> Unit) {
    val pkg = vm.names.packageOf(a.uid)
    val diagnosis by vm.diagnosis.collectAsState()
    val restrictable = diagnosis.restrictable[a.uid]
    val restricted by vm.restricted.collectAsState()
    val wakelocks = remember(r, a.uid) { AppSearch.wakelocksOf(r, a.uid) }
    Card(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(12.dp)) {
            pkg?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            KeyValueRow(
                stringResource(R.string.app_detail_on_battery), mah(a.onBatteryMah),
                r.dischargeMah.takeIf { it > 0 }?.let { stringResource(R.string.app_detail_share, a.onBatteryMah / it * 100) },
            )
            KeyValueRow(stringResource(R.string.screen_on), mah(a.onBatteryScreenOnMah))
            KeyValueRow(stringResource(R.string.screen_off), mah(a.onBatteryScreenOffMah))
            KeyValueRow(stringResource(R.string.app_detail_charging), mah(a.chargingMah))

            val components = a.screenOffComponents.entries.filter { it.value.mah > 0.1 }.sortedByDescending { it.value.mah }
            if (components.isNotEmpty()) {
                DetailHeader(stringResource(R.string.app_detail_components))
                components.forEach { (k, c) -> KeyValueRow(k, mah(c.mah), c.durationMs?.let(::fmt)) }
            }

            DetailHeader("")
            KeyValueRow(stringResource(R.string.app_detail_top), fmt(a.topMs))
            KeyValueRow(stringResource(R.string.app_detail_fgs), fmt(a.fgServiceMs))
            KeyValueRow(stringResource(R.string.app_detail_bg), fmt(a.backgroundMs))
            KeyValueRow(stringResource(R.string.app_detail_cached), fmt(a.cachedMs))
            KeyValueRow(
                stringResource(R.string.app_detail_cpu), fmt(a.cpuUserMs + a.cpuSystemMs),
                stringResource(R.string.app_detail_cpu_sub, fmt(a.cpuUserMs), fmt(a.cpuSystemMs)),
            )
            KeyValueRow(stringResource(R.string.app_detail_alarms), a.wakeupAlarms.toString())
            KeyValueRow(stringResource(R.string.app_detail_wifi_rx), mb(a.wifiRxBytes))
            KeyValueRow(stringResource(R.string.app_detail_mobile_rx), mb(a.mobileRxBytes))

            if (wakelocks.isNotEmpty()) {
                DetailHeader(stringResource(R.string.app_detail_wakelocks))
                wakelocks.take(5).forEach { e -> KeyValueRow(e.name, fmt(e.durationMs), "${e.count}×") }
            }

            // Te same wykluczenia co przy ograniczaniu: launchera i rdzenia systemu nie zatrzymujemy.
            restrictable?.let { p ->
                FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (p in restricted) {
                        RestrictedLabel(Modifier.align(Alignment.CenterVertically))
                    } else {
                        OutlinedButton(onClick = { onAction(FixAction.RestrictApp(p)) }) {
                            Text(stringResource(R.string.action_restrict_background))
                        }
                    }
                    OutlinedButton(onClick = { vm.forceStop(p) }) { Text(stringResource(R.string.stop)) }
                }
            }
        }
    }
}

@Composable
private fun DetailHeader(text: String) {
    if (text.isEmpty()) {
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
    } else {
        Text(text, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
    }
}

private fun mah(v: Double) = "%.1f mAh".format(v)
private fun mb(bytes: Long) = "%.1f MB".format(bytes / (1024.0 * 1024))

@Composable
private fun TimedList(title: String, entries: List<TimedEntry>, owner: (TimedEntry) -> String?) {
    var expanded by remember { mutableStateOf(false) }
    SectionTitle(title)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            if (entries.isEmpty()) Text(stringResource(R.string.no_data), style = MaterialTheme.typography.bodySmall)
            entries.take(if (expanded) 40 else 6).forEach { e ->
                KeyValueRow(e.name, fmt(e.durationMs), listOfNotNull(owner(e), "${e.count}×").joinToString(" · "))
            }
            if (entries.size > 6) {
                Text(
                    if (expanded) stringResource(R.string.collapse) else stringResource(R.string.show_more, entries.size),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp).clickable { expanded = !expanded },
                )
            }
        }
    }
}
