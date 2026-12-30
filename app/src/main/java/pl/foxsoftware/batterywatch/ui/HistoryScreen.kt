package pl.foxsoftware.batterywatch.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import pl.foxsoftware.batterywatch.R
import pl.foxsoftware.batterywatch.domain.DaySummary
import pl.foxsoftware.batterywatch.domain.FindingsEngine
import java.text.DateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(vm: MainViewModel) {
    var hours by rememberSaveable { mutableIntStateOf(24) }
    val history by vm.history.collectAsState()
    LaunchedEffect(hours) { vm.loadHistory(hours) }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                24 to "24 h",
                72 to stringResource(R.string.hist_3d),
                168 to stringResource(R.string.hist_7d),
                720 to stringResource(R.string.hist_30d),
            ).forEach { (h, label) ->
                FilterChip(
                    selected = hours == h,
                    onClick = { hours = h },
                    label = { Text(label) },
                    shape = RoundedCornerShape(12.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                )
            }
        }
        val h = history ?: return@Column
        val samples = h.samples
        val stats = h.stats
        val first = samples.firstOrNull()?.let { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it.timestamp)) }
        Text(
            if (first != null) stringResource(R.string.hist_samples_since, samples.size, first)
            else stringResource(R.string.hist_samples, samples.size),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 8.dp),
        )
        ExportCsvButton("history", vm::exportHistory, Modifier.padding(top = 8.dp), enabled = samples.isNotEmpty())
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(
                stringResource(R.string.screen_off),
                stats.screenOffPctPerHour?.let { "%.1f%%/h".format(it) } ?: "–",
                Modifier.weight(1f),
                stringResource(R.string.hist_from_hours, stats.screenOffHours),
            )
            StatTile(
                stringResource(R.string.screen_on),
                stats.screenOnPctPerHour?.let { "%.1f%%/h".format(it) } ?: "–",
                Modifier.weight(1f),
                stringResource(R.string.hist_from_hours, stats.screenOnHours),
            )
        }
        SectionTitle(stringResource(R.string.hist_level_chart))
        TimeLineChart(h.levelSeries, h.from, h.to, minY = 0f, maxY = 100f)
        SectionTitle(stringResource(R.string.chart_temperature))
        TimeLineChart(h.tempSeries, h.from, h.to)

        if (h.days.isNotEmpty()) {
            SectionTitle(stringResource(R.string.hist_days))
            Text(
                stringResource(R.string.hist_days_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    h.days.forEach { DayRow(it) }
                }
            }
        }
        Text(
            stringResource(R.string.hist_empty_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

@Composable
private fun DayRow(d: DaySummary) {
    val formatter = remember {
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEdMMM")
        DateTimeFormatter.ofPattern(pattern, Locale.getDefault())
    }
    val today = d.date == LocalDate.now()
    val date = d.date.format(formatter) + when {
        today -> " · " + stringResource(R.string.hist_day_today)
        d.partial -> " · " + stringResource(R.string.hist_day_partial)
        else -> ""
    }
    val offRate = d.screenOffPctPerHour?.let { "%.1f%%/h".format(it) } ?: "–"
    KeyValueRow(
        date,
        "${d.dropPct}%",
        stringResource(
            R.string.hist_day_sub,
            offRate,
            FindingsEngine.fmt((d.screenOnHours * 3_600_000).toLong()),
            d.charges,
            d.maxTempC,
        ),
    )
}
