package pl.foxsoftware.batterywatch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pl.foxsoftware.batterywatch.R
import pl.foxsoftware.batterywatch.domain.FindingsEngine
import pl.foxsoftware.batterywatch.domain.Txt
import pl.foxsoftware.batterywatch.domain.txt
import pl.foxsoftware.batterywatch.domain.FindingsEngine.fmt
import pl.foxsoftware.batterywatch.domain.FixAction

@Composable
fun ActionsScreen(vm: MainViewModel, onAction: (FixAction) -> Unit, scrollable: Boolean = true) {
    val snap by vm.snapshot.collectAsState()
    val shizuku by vm.shizuku.collectAsState()
    val applied by vm.applied.collectAsState()
    val diagnosis by vm.diagnosis.collectAsState()
    val restricted by vm.restricted.collectAsState()
    val stopped by vm.stopped.collectAsState()
    LaunchedEffect(Unit) { vm.refreshStatus() }

    val mod = if (scrollable) Modifier.verticalScroll(rememberScrollState()).padding(16.dp) else Modifier.fillMaxWidth()
    Column(mod) {
        SectionTitle(stringResource(R.string.act_settings))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                SwitchRow(stringResource(R.string.act_auto_brightness), snap.autoBrightness) {
                    onAction(
                        FixAction.SetSystem(
                            "screen_brightness_mode", if (it) 1 else 0,
                            txt(if (it) R.string.action_enable_auto_brightness else R.string.action_disable_auto_brightness),
                        ),
                    )
                }
                Text(stringResource(R.string.act_timeout, snap.screenOffTimeoutMs?.let(::fmt) ?: "?"), Modifier.padding(top = 8.dp))
                // Jeden rząd, zaznaczona bieżąca wartość (wcześniej 10 min nie było na liście, a „5 min” spadało do drugiego rzędu)
                // Własne przyciski o równej szerokości: SegmentedButton ma stały margines i przy dużej czcionce ucinał „10 min”
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TIMEOUTS.forEach { t ->
                        val onClick = { onAction(FixAction.SetSystem("screen_off_timeout", t.toInt(), txt(R.string.action_timeout_after, fmt(t)))) }
                        val label: @Composable RowScope.() -> Unit = { Text(fmt(t), maxLines = 1, softWrap = false) }
                        val m = Modifier.weight(1f)
                        val pad = PaddingValues(horizontal = 2.dp)
                        if (snap.screenOffTimeoutMs == t) {
                            FilledTonalButton(onClick, m, shape = MaterialTheme.shapes.small, contentPadding = pad, content = label)
                        } else {
                            OutlinedButton(onClick, m, shape = MaterialTheme.shapes.small, contentPadding = pad, content = label)
                        }
                    }
                }
                SwitchRow(stringResource(R.string.act_bt_scan), snap.bleScanAlways) {
                    onAction(
                        FixAction.SetGlobal(
                            "ble_scan_always_enabled", if (it) 1 else 0,
                            txt(if (it) R.string.action_enable_bt_scan else R.string.action_disable_bt_scan),
                        ),
                    )
                }
                SwitchRow(stringResource(R.string.act_wifi_scan), snap.wifiScanAlways) {
                    val v = if (it) "enabled" else "disabled"
                    onAction(
                        FixAction.ShellCommand(
                            "cmd wifi set-scan-always-available $v",
                            "cmd wifi set-scan-always-available ${if (it) "disabled" else "enabled"}",
                            txt(if (it) R.string.action_enable_wifi_scan else R.string.action_disable_wifi_scan),
                            FixAction.OpenSettings(FindingsEngine.ACTION_SCANNING_SETTINGS, txt(R.string.action_scanning_settings)),
                        ),
                    )
                }
                // Równe przyciski w jednym rzędzie (gestów nie ma na każdym telefonie, wtedy są dwa)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    snap.gesturesShortcut?.let { shortcut ->
                        ShortcutButton(stringResource(R.string.act_gestures_btn)) { onAction(shortcut) }
                    }
                    ShortcutButton(stringResource(R.string.act_display_btn)) {
                        onAction(FixAction.OpenSettings(FindingsEngine.ACTION_DISPLAY_SETTINGS, txt(R.string.action_display_aod)))
                    }
                    ShortcutButton("Wi-Fi") {
                        onAction(FixAction.OpenSettings(FindingsEngine.ACTION_WIFI_SETTINGS, Txt.Raw("Wi-Fi")))
                    }
                }
            }
        }

        SectionTitle(stringResource(R.string.act_shizuku_title))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text(
                    stringResource(
                        when {
                            shizuku.granted -> R.string.shizuku_granted
                            shizuku.running -> R.string.shizuku_no_perm
                            else -> R.string.shizuku_off
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (shizuku.running && !shizuku.granted) {
                    TextButton(onClick = { vm.requestShizuku() }) { Text(stringResource(R.string.shizuku_grant)) }
                }
            }
        }

        val report = diagnosis.report
        if (report != null) {
            SectionTitle(stringResource(R.string.act_apps))
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                    val rows = report.apps.mapNotNull { a -> diagnosis.restrictable[a.uid]?.let { a to it } }
                        .filter { it.first.onBatteryMah >= 1 && it.second !in stopped }
                        .take(15)
                    rows.forEachIndexed { i, (a, pkg) ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        AppRow(
                            name = vm.names.name(a.uid),
                            mah = "%.0f mAh".format(a.onBatteryMah),
                            // Alarmy tylko, gdy są: bez nich linia mieści się w jednym wierszu
                            sub = if (a.wakeupAlarms > 0) {
                                stringResource(R.string.act_app_sub, a.onBatteryScreenOffMah, fmt(a.backgroundMs), a.wakeupAlarms)
                            } else {
                                stringResource(R.string.act_app_sub_no_alarms, a.onBatteryScreenOffMah, fmt(a.backgroundMs))
                            },
                            restricted = pkg in restricted,
                            onRestrict = { onAction(FixAction.RestrictApp(pkg)) },
                            onStop = { vm.forceStop(pkg) },
                        )
                    }
                }
            }
        } else {
            Text(stringResource(R.string.act_apps_after_diag), style = MaterialTheme.typography.bodySmall)
        }

        SectionTitle(stringResource(R.string.act_applied))
        if (applied.isEmpty()) Text(stringResource(R.string.act_none), style = MaterialTheme.typography.bodySmall)
        applied.forEach { a ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(a.description, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { vm.undo(a) }) { Text(stringResource(R.string.undo)) }
            }
        }
    }
}

private val TIMEOUTS = listOf(30_000L, 60_000L, 120_000L, 300_000L, 600_000L)

@Composable
private fun RowScope.ShortcutButton(label: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp)) {
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Nazwa i mAh w jednym wierszu, statystyki pod spodem, przyciski wyrównane do lewej krawędzi tekstu. */
@Composable
private fun AppRow(name: String, mah: String, sub: String, restricted: Boolean, onRestrict: () -> Unit, onStop: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(mah, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
        Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            val compact = PaddingValues(horizontal = 0.dp, vertical = 4.dp)
            if (restricted) {
                RestrictedLabel()
            } else {
                TextButton(onClick = onRestrict, contentPadding = compact) { Text(stringResource(R.string.action_restrict_background)) }
            }
            TextButton(onClick = onStop, contentPadding = compact) { Text(stringResource(R.string.stop)) }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean?, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (checked == null) stringResource(R.string.unknown_suffix, label) else label, Modifier.weight(1f))
        Switch(checked = checked == true, onCheckedChange = onChange)
    }
}
