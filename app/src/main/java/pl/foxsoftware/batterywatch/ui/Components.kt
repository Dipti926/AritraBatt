package pl.foxsoftware.batterywatch.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import pl.foxsoftware.batterywatch.R
import pl.foxsoftware.batterywatch.data.Plug
import pl.foxsoftware.batterywatch.domain.FixAction
import pl.foxsoftware.batterywatch.domain.Severity
import pl.foxsoftware.batterywatch.domain.TimePoint
import pl.foxsoftware.batterywatch.domain.Txt

import pl.foxsoftware.batterywatch.domain.resolve
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

/**
 * Wywołuje [block] co [periodMs], ale tylko gdy aplikacja jest widoczna (cykl życia co najmniej STARTED).
 * Po wyjściu do ekranu głównego albo zgaszeniu ekranu pętla staje, a po powrocie rusza od razu.
 * Zwykły LaunchedEffect działałby dalej w tle, dopóki istnieje aktywność.
 */
@Composable
fun RepeatWhileVisible(periodMs: Long, block: suspend () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val current by rememberUpdatedState(block)
    LaunchedEffect(owner, periodMs) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                current()
                delay(periodMs)
            }
        }
    }
}

/** Rozwiązuje [Txt] z warstwy domeny w bieżącym języku. */
@Composable
fun Txt.asString(): String = resolve(LocalResources.current)

/** Przetłumaczona nazwa rodzaju zasilania albo null, gdy na baterii. */
@Composable
fun plugLabel(code: String?): String? = Plug.label(code)?.let { stringResource(it) }

/** Zamiast przycisku „Ogranicz w tle”, gdy aplikacja już ma odebraną pracę w tle. */
@Composable
fun RestrictedLabel(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.restricted_in_background),
        modifier = modifier,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
}

@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier, sub: String? = null) {
    Card(modifier) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
fun severityColor(s: Severity): Color = when (s) {
    Severity.HIGH -> MaterialTheme.colorScheme.error
    Severity.MEDIUM -> Color(0xFFE08A00)
    Severity.LOW -> MaterialTheme.colorScheme.primary
    Severity.INFO -> MaterialTheme.colorScheme.outline
}

/** Wiersz "nazwa ........ wartość". */
@Composable
fun KeyValueRow(key: String, value: String, sub: String? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(key, style = MaterialTheme.typography.bodyMedium)
            sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Spacer(Modifier.width(8.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

/**
 * Prosty wykres liniowy. [shade] (0..1 na punkt) rysuje tło, np. udział włączonego ekranu.
 */
@Composable
fun LineChart(
    values: List<Float>,
    modifier: Modifier = Modifier,
    minY: Float? = null,
    maxY: Float? = null,
    shade: List<Float>? = null,
    caption: String? = null,
) {
    val lineColor = MaterialTheme.colorScheme.primary
    val shadeColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.18f)
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors()) {
        Column(Modifier.padding(12.dp)) {
            if (values.size < 2) {
                Text(stringResource(R.string.chart_not_enough), style = MaterialTheme.typography.bodySmall)
                return@Column
            }
            val lo = minY ?: values.min()
            val hi = (maxY ?: values.max()).let { if (it - lo < 1e-3f) lo + 1f else it }
            Row {
                Text("%.0f".format(hi), style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.weight(1f))
                caption?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
            }
            Canvas(Modifier.fillMaxWidth().height(140.dp)) {
                val stepX = size.width / (values.size - 1)
                fun y(v: Float) = size.height - (v - lo) / (hi - lo) * size.height
                shade?.forEachIndexed { i, s ->
                    if (s > 0.01f && i > 0) {
                        drawRect(shadeColor.copy(alpha = shadeColor.alpha * s * 2), Offset((i - 1) * stepX, 0f), Size(stepX, size.height))
                    }
                }
                for (g in 0..4) {
                    val gy = size.height * g / 4
                    drawLine(gridColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
                }
                val path = Path()
                values.forEachIndexed { i, v ->
                    val p = Offset(i * stepX, y(v.coerceIn(lo, hi)))
                    if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                }
                drawPath(path, lineColor, style = Stroke(width = 4f))
            }
            Text("%.0f".format(lo), style = MaterialTheme.typography.labelSmall)
        }
    }
}

/**
 * Wykres z osią czasu: punkty rozłożone wg [TimePoint.t] w zakresie [from]..[to], osobna linia dla każdego
 * odcinka (przerwa w danych = przerwa w linii), tło cieniowane wg udziału włączonego ekranu, podpisy czasu pod spodem.
 */
@Composable
fun TimeLineChart(
    segments: List<List<TimePoint>>,
    from: Long,
    to: Long,
    modifier: Modifier = Modifier,
    minY: Float? = null,
    maxY: Float? = null,
) {
    val lineColor = MaterialTheme.colorScheme.primary
    val shadeColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.18f)
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val values = segments.flatten()
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors()) {
        Column(Modifier.padding(12.dp)) {
            if (values.size < 2 || to <= from) {
                Text(stringResource(R.string.chart_not_enough), style = MaterialTheme.typography.bodySmall)
                return@Column
            }
            val lo = minY ?: values.minOf { it.value }
            val hi = (maxY ?: values.maxOf { it.value }).let { if (it - lo < 1e-3f) lo + 1f else it }
            Text("%.0f".format(hi), style = MaterialTheme.typography.labelSmall)
            Canvas(Modifier.fillMaxWidth().height(140.dp)) {
                fun x(t: Long) = ((t - from).toFloat() / (to - from)).coerceIn(0f, 1f) * size.width
                fun y(v: Float) = size.height - (v.coerceIn(lo, hi) - lo) / (hi - lo) * size.height
                for (seg in segments) {
                    for ((a, b) in seg.zipWithNext()) {
                        if (b.shade > 0.01f) {
                            drawRect(
                                shadeColor.copy(alpha = shadeColor.alpha * b.shade * 2),
                                Offset(x(a.t), 0f), Size(x(b.t) - x(a.t), size.height),
                            )
                        }
                    }
                }
                for (g in 0..4) {
                    val gy = size.height * g / 4
                    drawLine(gridColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
                }
                for (seg in segments) {
                    if (seg.size == 1) {
                        drawCircle(lineColor, radius = 3f, center = Offset(x(seg[0].t), y(seg[0].value)))
                        continue
                    }
                    val path = Path()
                    seg.forEachIndexed { i, p ->
                        if (i == 0) path.moveTo(x(p.t), y(p.value)) else path.lineTo(x(p.t), y(p.value))
                    }
                    drawPath(path, lineColor, style = Stroke(width = 4f))
                }
            }
            Row {
                Text("%.0f".format(lo), style = MaterialTheme.typography.labelSmall)
            }
            val pattern = remember(from, to) {
                val skeleton = if (to - from <= 26 * 3_600_000L) "Hm" else "dMMM"
                android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton)
            }
            val fmt = remember(pattern) { SimpleDateFormat(pattern, Locale.getDefault()) }
            Row(Modifier.fillMaxWidth()) {
                val label = MaterialTheme.typography.labelSmall
                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                Text(fmt.format(Date(from)), style = label, color = muted)
                Spacer(Modifier.weight(1f))
                Text(fmt.format(Date(from + (to - from) / 2)), style = label, color = muted)
                Spacer(Modifier.weight(1f))
                Text(fmt.format(Date(to)), style = label, color = muted)
            }
        }
    }
}

/** Potwierdzenie przed każdą zmianą w telefonie. */
@Composable
fun ConfirmDialog(action: FixAction?, onConfirm: (FixAction) -> Unit, onDismiss: () -> Unit) {
    if (action == null) return
    val details = when (action) {
        is FixAction.SetGlobal -> stringResource(R.string.confirm_setting, action.key, action.value)
        is FixAction.SetSystem -> stringResource(R.string.confirm_setting, action.key, action.value)
        is FixAction.ShellCommand -> stringResource(R.string.confirm_shell, action.command)
        is FixAction.OpenSettings -> stringResource(R.string.confirm_open_settings)
        is FixAction.RestrictApp -> stringResource(R.string.confirm_restrict, action.packageName)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(action.label.asString()) },
        text = { Text(details) },
        confirmButton = { TextButton(onClick = { onConfirm(action) }) { Text(stringResource(R.string.confirm_run)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Przycisk „Eksportuj CSV”: systemowe okno zapisu pliku (bez uprawnień do pamięci), potem [onPick]. */
@Composable
fun ExportCsvButton(name: String, onPick: (Uri) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        uri?.let(onPick)
    }
    OutlinedButton(onClick = { launcher.launch("batterywatch-$name-${LocalDate.now()}.csv") }, modifier = modifier, enabled = enabled) {
        Text(stringResource(R.string.export_csv))
    }
}
