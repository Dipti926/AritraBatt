package pl.foxsoftware.batterywatch.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import pl.foxsoftware.batterywatch.domain.BatteryMath
import pl.foxsoftware.batterywatch.domain.BatteryTopologyDetector
import pl.foxsoftware.batterywatch.domain.Confidence
import pl.foxsoftware.batterywatch.domain.FindingsEngine

@Composable
fun HealthScreen(vm: MainViewModel) {
    val telemetry by vm.telemetry.collectAsState()
    val liveSamples by vm.live.collectAsState()
    val charging by vm.charging.collectAsState()
    val diagnosis by vm.diagnosis.collectAsState()
    val shizuku by vm.shizuku.collectAsState()
    val perms by vm.permissions.collectAsState()
    val overrideCap by vm.designCapOverride.collectAsState()
    val tokens = LocalBatteryTokens.current

    RepeatWhileVisible(2_000) { vm.sampleLive() }
    LaunchedEffect(Unit) {
        vm.refreshTelemetry(probeSysfs = true)
        vm.refreshCharging(full = true)
        if (diagnosis.report == null && !diagnosis.loading) vm.analyze()
    }

    val topo = telemetry.topology
    val est = telemetry.healthEstimate
    val live = liveSamples.lastOrNull()
    val charger = charging.charger
    val report = diagnosis.report
    val healthPct = est?.healthPct ?: 0.0
    val healthColor = when {
        est == null -> MaterialTheme.colorScheme.onSurfaceVariant
        healthPct >= 85 -> tokens.good
        healthPct >= 75 -> tokens.amber
        else -> tokens.danger
    }

    var capacityDraft by rememberSaveable(topo.designCapacityMah, overrideCap) {
        mutableStateOf(if (overrideCap > 0) overrideCap.toString() else topo.designCapacityMah.toString())
    }
    val shownHealthPct by animateFromZero(healthPct.toFloat())

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Battery health",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            when {
                shizuku.granted -> StatusPill("Shizuku Live", tokens.good, tokens.goodContainer)
                perms.allAdbGranted -> StatusPill("ADB Active", tokens.good, tokens.goodContainer)
                else -> StatusPill("Basic Mode", tokens.warning, tokens.warningContainer)
            }
        }

        // --- HERO: one number, its verdict, three facts ---
        val systemSoh = est?.systemSohPct ?: telemetry.systemSohPct
        ExpressiveCard(hero = true) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                HealthRing(
                    fraction = (healthPct / 100.0).toFloat(),
                    color = healthColor,
                    marker = systemSoh?.let { it / 100f },
                ) {
                    Text(
                        if (est != null) "%.1f%%".format(shownHealthPct) else "–",
                        style = MaterialTheme.typography.displayLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        when {
                            est == null -> "Calibrating"
                            healthPct >= 85 -> "Good condition"
                            healthPct >= 75 -> "Fair condition"
                            else -> "Degraded"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (est != null) healthColor else tokens.amber,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    if (est != null) "${formatMah(est.measuredFullMah)} of ${formatMah(est.designCapacityMah)}"
                    else "Charge continuously by ≥65% for an accurate measurement",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Text(
                    "%.1f Wh · ".format(topo.energyWh(est?.measuredFullMah ?: topo.designCapacityMah.toDouble())) +
                        BatteryTopologyDetector.shortLabel(topo.topology) +
                        (if (topo.isSiliconCarbon) " Si-C" else "") +
                        (if (topo.capacityMultiplier > 1.0) " · ×2" else "") +
                        (topo.matchedDeviceName?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = tokens.cardBorder)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GridMetric("System SoH", systemSoh?.let { "$it%" } ?: "–", Modifier.weight(1f))
                GridMetric(
                    "Cycles",
                    (charger?.cycleCount ?: telemetry.sysfs.cycleCount)?.toString()
                        ?: "%.1f".format(telemetry.appCountedCycles),
                    Modifier.weight(1f),
                )
                GridMetric(
                    "Confidence",
                    (est?.confidence ?: Confidence.LOW).name.lowercase().replaceFirstChar { it.uppercase() },
                    Modifier.weight(1f),
                )
            }
        }

        // --- LIVE ---
        SectionLabel("Live")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ExpressiveCard(Modifier.weight(1f)) {
                GridMetric(
                    "Temperature",
                    live?.let { "%.1f °C".format(it.temperatureC) } ?: "–",
                    valueColor = when {
                        (live?.temperatureC ?: 0.0) >= 42.0 -> tokens.danger
                        (live?.temperatureC ?: 0.0) >= 38.0 -> tokens.warning
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                )
            }
            ExpressiveCard(Modifier.weight(1f)) {
                GridMetric("Pack voltage", live?.let { "%.3f V".format(topo.packVoltageMv(it.voltageMv) / 1000.0) } ?: "–")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ExpressiveCard(Modifier.weight(1f)) {
                GridMetric("Screen on", report?.let { FindingsEngine.fmt(it.screenOnTimeMs) } ?: "–")
            }
            ExpressiveCard(Modifier.weight(1f)) {
                GridMetric("Used since charge", report?.let { "${it.dischargedPctUpper}%" } ?: "–")
            }
        }

        // --- TIME TO 80% ---
        if (live != null) {
            val equivChargeMa = if (live.charging && live.dischargeMa < 0) {
                topo.equivalentCurrentMa(-live.dischargeMa)
            } else 0.0
            val capForEta = est?.measuredFullMah?.toInt() ?: topo.designCapacityMah
            val eta80 = if (live.levelPct < 80 && equivChargeMa > 30) {
                BatteryMath.chargeEtaMs(live.levelPct, 80, equivChargeMa, capForEta)
            } else null
            ExpressiveCard {
                Text("Time To 80%", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    when {
                        live.levelPct >= 80 -> "At ${live.levelPct}% (above 80%)"
                        eta80 != null -> formatDurationCompact(eta80)
                        else -> "Plug in to estimate"
                    },
                    style = MaterialTheme.typography.headlineMedium,
                    color = tokens.amber,
                )
                Spacer(Modifier.height(10.dp))
                ExpressiveProgressBar(
                    fraction = live.levelPct / 100f,
                    color = if (live.levelPct >= 80) tokens.good else tokens.amber,
                    height = 12.dp,
                    markerFraction = 0.8f,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "CC-CV model applies a realistic current taper above 80%. Stopping at 80–85% reduces cell voltage stress.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // --- TOP USE ---
        val topApps = report?.apps?.filter { it.onBatteryMah >= 1.0 }?.take(3).orEmpty()
        if (report != null && topApps.isNotEmpty() && report.dischargeMah > 0) {
            ExpressiveCard {
                Text("Top use since charge", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                topApps.forEach { app ->
                    val share = (app.onBatteryMah / report.dischargeMah).coerceIn(0.0, 1.0)
                    MetricRow(
                        label = vm.names.name(app.uid),
                        value = "%.0f%% · %.0f mAh".format(share * 100, app.onBatteryMah),
                    )
                    ExpressiveProgressBar(share.toFloat(), height = 4.dp)
                }
            }
        }

        SectionLabel("Trends")
        // --- BATTERY CARE SCORE ---
        val care = telemetry.careScore
        ExpressiveCard {
            Text("Battery Care Score", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CircularScoreGauge(score = care.totalScore)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        care.ratingLabel,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        "Scored from your charging limit, time at 100%, charging temperature, throttling, and deep discharges.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            care.factors.forEachIndexed { idx, f ->
                if (idx > 0) HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.6f))
                val rColor = when (f.rating) {
                    "Great", "Good" -> tokens.good
                    "Fair" -> tokens.warning
                    else -> tokens.danger
                }
                MetricRow(
                    label = f.label,
                    value = "${f.rating} · ${f.score}/${f.maxScore}",
                    sub = f.detail,
                    valueColor = rColor,
                )
            }
        }

        // --- HEALTH HISTORY CHART ---
        val qualifyingReadings = telemetry.readings.filter { r ->
            BatteryMath.isQualifyingFullCharge(r) &&
                kotlin.math.abs(r.topologyMultiplier - topo.capacityMultiplier) <= 0.1
        }
        val histPoints = qualifyingReadings.reversed().map { r ->
            (r.measuredFullMah / topo.designCapacityMah * 100.0).toFloat().coerceIn(0f, 115f)
        }
        ExpressiveCard {
            Text("Health History", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            AreaGlowChart(
                values = histPoints,
                lineColor = tokens.amber,
                minY = (histPoints.minOrNull()?.minus(5f) ?: 60f).coerceAtLeast(0f),
                maxY = (histPoints.maxOrNull()?.plus(5f) ?: 105f).coerceAtMost(115f),
                referenceLine = est?.systemSohPct?.toFloat() ?: telemetry.systemSohPct?.toFloat() ?: 100f,
                leftAxisLabel = qualifyingReadings.lastOrNull()?.let { shortDate(it.timestamp) },
                rightAxisLabel = qualifyingReadings.firstOrNull()?.let { shortDate(it.timestamp) },
            )
        }

        SectionLabel("Details")
        ExpandableCard("How it's measured", "Formula, sources and uncertainty") {
            Spacer(Modifier.height(8.dp))
            NestedBox {
                Text(
                    est?.formulaText ?: "Charge continuously for at least 65% of capacity. Shorter top-ups are ignored.",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = tokens.amber,
                )
                est?.stdDevMah?.let { sd ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Uncertainty ±%,d mAh across %d reading(s) (total ΔSoC %d%%)".format(
                            sd.roundToInt(), est.readingCount, est.totalDeltaSoc,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            MetricRow(
                "Cell Multiplier",
                "×${topo.capacityMultiplier.toInt()} (${BatteryTopologyDetector.shortLabel(topo.topology)})",
                sub = if (topo.capacityMultiplier > 1.0) "HAL reports 1 cell of a dual-cell pack" else "HAL reports full pack capacity",
            )
            MetricRow(
                "Primary Source",
                when (est?.primarySource) {
                    "counter_ols" -> "OLS Regression (Charge Counter)"
                    "discharge_test" -> "Full Discharge Test"
                    "counter_delta" -> "Charge Counter Delta"
                    "coulomb_integral" -> "Trapezoidal I·dt Integral"
                    "system_soh" -> "System State of Health"
                    "live_counter" -> "Live Charge Counter"
                    else -> "Needs ≥65% charge"
                },
            )
            MetricRow("Design Capacity Source", topo.designCapacitySource)
            est?.diffFromSystemPct?.let { diff ->
                MetricRow(
                    "Difference vs System SoH",
                    "%+.1f%%".format(diff),
                    valueColor = if (abs(diff) <= 5.0) tokens.good else tokens.warning,
                )
            }
        }

        ExpandableCard("Design capacity", formatMah(topo.designCapacityMah)) {
            Text(
                "Set your phone's rated design capacity if auto-detection differs from official specs. Dual-cell phones should use the combined marketed capacity (e.g., 6000 mAh for iQOO 13).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = capacityDraft,
                    onValueChange = { s -> capacityDraft = s.filter { it.isDigit() }.take(5) },
                    label = { Text("Original Capacity (mAh)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                )
                Button(
                    onClick = {
                        val v = capacityDraft.toIntOrNull()
                        if (v != null && v in 1000..15000) vm.setDesignCapacityOverride(v)
                    },
                    shape = RoundedCornerShape(16.dp),
                ) { Text("Save") }
            }
            if (overrideCap > 0) {
                TextButton(onClick = { vm.setDesignCapacityOverride(0) }) { Text("Reset to Auto-Detect") }
            }

            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { vm.captureLiveCalibrationReading() },
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Calibration Rule: ≥65% continuous charge", fontWeight = FontWeight.SemiBold)
            }
        }

        ExpandableCard("Full-charge readings", "${telemetry.readings.size} saved") {
            if (telemetry.readings.isNotEmpty()) {
                TextButton(onClick = { vm.clearHealthReadings() }) { Text("Clear", color = tokens.danger) }
            }
            if (telemetry.readings.isEmpty()) {
                Text(
                    "Only continuous charging sessions gaining ≥65% of capacity are saved and used for Real Battery Health. Shorter top-ups are ignored.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                telemetry.readings.take(10).forEachIndexed { i, r ->
                    if (i > 0) HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.6f))
                    val pct = r.measuredFullMah / topo.designCapacityMah * 100.0
                    val included = BatteryMath.isQualifyingFullCharge(r) &&
                        kotlin.math.abs(r.topologyMultiplier - topo.capacityMultiplier) <= 0.1 &&
                        pct in 45.0..125.0
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "${shortDateTime(r.timestamp)} · ${r.startLevelPct}% → ${r.endLevelPct}%",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                if (!included) {
                                    StatusPill("Excluded", MaterialTheme.colorScheme.onSurfaceVariant, tokens.nestedSurface, showDot = false)
                                }
                            }
                            Text(
                                "${r.source.replace('_', ' ')} · %.1f °C".format(r.avgTempC) +
                                    (r.rSquared?.let { " · R² %.3f".format(it) } ?: "") +
                                    (if (r.topologyMultiplier > 1.0) " · ×2" else ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            "${formatMah(r.measuredFullMah)} (%.1f%%)".format(pct),
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (included) tokens.amber else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        ExpandableCard("How it works", "Dual-cell maths and regression") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "• Dual-Cell Series (2S) Math: Modern fast-charging phones like iQOO 13 (I2401) wire two 3000 mAh cells in series (7.74 V, ~23.2 Wh). Marketed capacity is 1S-equivalent (2 × 3000 = 6000 mAh). Android HALs often report only 1 cell's voltage (~4.0 V) and charge counter (~2400 mAh), causing naive apps to falsely report ~40% health.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "• Exact Power Conservation: P = V_pack × I_series = (2 × V_cell) × I_series. This app checks live voltage, sysfs nodes, device specs, and current/counter integrals so power is never halved or double-counted.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "• OLS Regression + Weighted Mean: Full capacity is fit with Ordinary Least Squares across all samples of a charge session (eliminating ±1% integer SoC rounding noise), then weighted by ΔSoC², source quality, temperature, and R².",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** 270° health gauge. [marker] is the system's own figure, drawn as a tick on the ring. */
@Composable
private fun HealthRing(fraction: Float, color: Color, marker: Float?, content: @Composable ColumnScope.() -> Unit) {
    val sweep by animateFromZero(fraction.coerceIn(0f, 1f))
    val track = MaterialTheme.colorScheme.surfaceVariant
    val tick = MaterialTheme.colorScheme.onSurface
    Box(Modifier.size(216.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val width = 12.dp.toPx()
            val topLeft = Offset(width / 2, width / 2)
            val arc = Size(size.width - width, size.height - width)
            val stroke = Stroke(width, cap = StrokeCap.Round)
            drawArc(track, 135f, 270f, false, topLeft, arc, style = stroke)
            if (sweep > 0.005f) drawArc(color, 135f, 270f * sweep, false, topLeft, arc, style = stroke)
            if (marker != null) {
                rotate(135f + 270f * marker.coerceIn(0f, 1f)) {
                    drawLine(tick, Offset(size.width - width, center.y), Offset(size.width, center.y), 2.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, content = content)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.2.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 12.dp),
    )
}

/** Card that shows a title and one-line summary until tapped. */
@Composable
private fun ExpandableCard(title: String, summary: String, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, Motion.touch(), label = "chevron")
    val chevron = MaterialTheme.colorScheme.onSurfaceVariant
    ExpressiveCard {
        Row(Modifier.fillMaxWidth().pressClickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(summary, style = MaterialTheme.typography.bodySmall, color = chevron)
            }
            Canvas(Modifier.size(16.dp).rotate(turn).semantics { contentDescription = if (open) "Collapse" else "Expand" }) {
                val w = 2.dp.toPx()
                drawLine(chevron, Offset(size.width * 0.2f, size.height * 0.38f), Offset(size.width / 2, size.height * 0.66f), w, StrokeCap.Round)
                drawLine(chevron, Offset(size.width / 2, size.height * 0.66f), Offset(size.width * 0.8f, size.height * 0.38f), w, StrokeCap.Round)
            }
        }
        if (open) {
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

private fun shortDate(ts: Long): String = SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(ts))
private fun shortDateTime(ts: Long): String = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(ts))
