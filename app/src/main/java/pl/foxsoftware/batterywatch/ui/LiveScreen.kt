package pl.foxsoftware.batterywatch.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontFamily
import pl.foxsoftware.batterywatch.R
import pl.foxsoftware.batterywatch.domain.FindingsEngine
import pl.foxsoftware.batterywatch.overlay.OverlayField

@Composable
fun LiveScreen(vm: MainViewModel) {
    val samples by vm.live.collectAsState()
    val cpu by vm.cpu.collectAsState()
    val diagnosis by vm.diagnosis.collectAsState()

    // Odświeżanie tylko, gdy ten ekran jest widoczny (w tle i przy zgaszonym ekranie pętle stoją)
    RepeatWhileVisible(2_000) { vm.sampleLive() }
    RepeatWhileVisible(10_000) { vm.refreshCpu() }

    val s = samples.lastOrNull()
    val capacity = diagnosis.report?.estimatedCapacityMah?.takeIf { it > 0 } ?: 5500
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
        OverlayCard(vm)
        if (s == null) {
            Text(stringResource(R.string.live_reading))
            return@Column
        }
        // Średnia z ostatnich 30 s wygładza skoki prądu
        val recent = samples.takeLast(15)
        val avgMa = recent.map { it.dischargeMa }.average()
        val pctPerHour = avgMa / capacity * 100

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(
                stringResource(R.string.live_battery), "${s.levelPct}%", Modifier.weight(1f),
                plugLabel(s.plugged)?.let { stringResource(R.string.live_charging_via, it) } ?: stringResource(R.string.live_on_battery),
            )
            StatTile(
                // Według kierunku prądu: na ładowarce telefon może brać więcej, niż ona daje
                stringResource(if (s.dischargeMa < 0) R.string.live_charge_current else R.string.live_draw),
                "${kotlin.math.abs(s.dischargeMa)} mA",
                Modifier.weight(1f),
                "%.2f W".format(kotlin.math.abs(s.powerMw) / 1000),
            )
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(stringResource(R.string.temperature), "%.1f °C".format(s.temperatureC), Modifier.weight(1f), "${s.voltageMv} mV")
            StatTile(
                stringResource(R.string.live_rate),
                if (s.charging) "–" else "%.1f %%/h".format(pctPerHour),
                Modifier.weight(1f),
                if (!s.charging && pctPerHour > 0.1) stringResource(R.string.live_time_to_empty, s.levelPct / pctPerHour) else null,
            )
        }

        // Na ładowarce wykres pokazuje głównie prąd ładowania (wartości ujemne), więc „Pobór” byłby mylący
        SectionTitle(
            stringResource(
                if (s.plugged != null) R.string.live_chart_title_charging else R.string.live_chart_title,
                samples.size * 2 / 60,
            ),
        )
        // Przy ładowaniu prąd jest ujemny: z minY = 0 wykres byłby płaską linią na zerze
        val currents = samples.map { it.dischargeMa.toFloat() }
        LineChart(
            currents,
            minY = if (currents.any { it < 0f }) null else 0f,
            caption = stringResource(R.string.live_every_2s),
        )
        Text(
            stringResource(R.string.live_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )

        val state = cpu
        val c = state?.info
        SectionTitle(
            c?.windowSeconds?.let { stringResource(R.string.live_top_processes_window, it) }
                ?: (stringResource(R.string.live_top_processes) + (c?.windowRaw?.let { " ($it)" } ?: "")),
        )
        when {
            state == null -> Text(stringResource(R.string.live_reading), style = MaterialTheme.typography.bodySmall)
            state.unavailable -> CpuSinceChargeCard(vm)
            state.error != null -> Text(state.error, style = MaterialTheme.typography.bodySmall)
            c == null -> Text(stringResource(R.string.live_no_cpu), style = MaterialTheme.typography.bodySmall)
            c.processes.isEmpty() -> Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        stringResource(if (c.rawHead.isNullOrBlank()) R.string.live_cpu_empty else R.string.live_cpu_unrecognized),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    c.rawHead?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
            else -> Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    c.load?.let { Text(stringResource(R.string.live_load, it), style = MaterialTheme.typography.bodySmall) }
                    c.processes.take(12).forEach { p ->
                        KeyValueRow(p.name, "%.1f%%".format(p.totalPct), "pid ${p.pid} · user %.1f%% + kernel %.1f%%".format(p.userPct, p.kernelPct))
                    }
                }
            }
        }
    }
}

/** Przełącznik pływającej nakładki i wybór pokazywanych wartości; bez uprawnienia otwiera ekran „Wyświetlanie nad innymi aplikacjami”. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OverlayCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val running by vm.overlayRunning.collectAsState()
    val fields by vm.overlayFields.collectAsState()
    val needPerm = stringResource(R.string.overlay_perm_needed)
    Card(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Column(Modifier.padding(12.dp)) {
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
            // Wybór pól tylko przy włączonej nakładce, żeby karta była zwarta
            if (running) {
                // Kompaktowy wybór: chipy z samymi jednostkami, pełna nazwa dla czytnika ekranu
                FlowRow(
                    Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OverlayField.entries.forEach { f ->
                        val checked = f in fields
                        val name = stringResource(f.label)
                        FilterChip(
                            selected = checked,
                            onClick = { vm.setOverlayField(f, !checked) },
                            label = { Text(f.unit) },
                            // Ostatniego zaznaczonego nie da się odznaczyć: pusty dymek nie ma sensu
                            enabled = !(checked && fields.size == 1),
                            modifier = Modifier.semantics { contentDescription = name },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Zastępstwo, gdy system nie daje aplikacji cpuinfo: aplikacje wg zużycia baterii od ostatniego ładowania
 * (szacunek systemu z batterystats, te same dane co w Diagnozie), z czasem CPU jako szczegółem.
 */
@Composable
private fun CpuSinceChargeCard(vm: MainViewModel) {
    val diagnosis by vm.diagnosis.collectAsState()
    LaunchedEffect(Unit) { if (diagnosis.report == null && !diagnosis.loading) vm.analyze() }
    Text(
        stringResource(R.string.live_cpu_unavailable),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 8.dp),
    )
    val report = diagnosis.report
    val apps = report?.apps
        ?.filter { it.onBatteryMah >= 1 }
        ?.sortedByDescending { it.onBatteryMah }
        ?.take(12)
    when {
        report == null || apps == null -> Text(stringResource(R.string.live_reading), style = MaterialTheme.typography.bodySmall)
        apps.isEmpty() -> Text(stringResource(R.string.live_cpu_empty), style = MaterialTheme.typography.bodySmall)
        else -> Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text(
                    stringResource(R.string.live_battery_since_charge, FindingsEngine.fmt(report.timeOnBatteryMs)),
                    style = MaterialTheme.typography.bodySmall,
                )
                val capacity = report.estimatedCapacityMah.takeIf { it > 0 }
                apps.forEach { a ->
                    val value = "%.0f mAh".format(a.onBatteryMah) +
                        (capacity?.let { " · %.1f%%".format(a.onBatteryMah / it * 100) } ?: "")
                    val cpuMs = a.cpuUserMs + a.cpuSystemMs
                    val sub = stringResource(R.string.live_app_battery_sub, a.onBatteryScreenOffMah) +
                        (if (cpuMs > 0) " · " + stringResource(R.string.live_app_cpu, FindingsEngine.fmt(cpuMs)) else "")
                    KeyValueRow(vm.names.name(a.uid), value, sub)
                }
            }
        }
    }
}
