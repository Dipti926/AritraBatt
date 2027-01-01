package pl.foxsoftware.batterywatch.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import pl.foxsoftware.batterywatch.domain.BatteryMath
import pl.foxsoftware.batterywatch.domain.BatteryTopologyDetector
import pl.foxsoftware.batterywatch.domain.Confidence
import pl.foxsoftware.batterywatch.domain.FindingsEngine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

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
    var showHowItWorks by rememberSaveable { mutableStateOf(false) }
    val shownHealthPct by animateFromZero(healthPct.toFloat())

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Screen Header with Live Elevated Access Badge
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Real Battery Health",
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
        Text(
            "Accurate capacity & health using system telemetry, OLS regression, and dual-cell (2S/2P) pack correction.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // --- HERO HEALTH CARD ---
        ExpressiveCard(hero = true) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "REAL BATTERY HEALTH",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.amber,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                StatusPill(
                    BatteryTopologyDetector.shortLabel(topo.topology) + if (topo.capacityMultiplier > 1.0) " · ×2" else "",
                    if (topo.isDualCell) tokens.infoBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                    if (topo.isDualCell) MaterialTheme.colorScheme.tertiaryContainer else tokens.nestedSurface,
                    showDot = topo.isDualCell,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(
                    if (est != null) "%.1f%%".format(shownHealthPct) else "Calibrating",
                    style = if (est != null) MaterialTheme.typography.displayLarge else MaterialTheme.typography.headlineLarge,
                    color = if (est != null) MaterialTheme.colorScheme.onSurface else tokens.amber,
                    modifier = Modifier.weight(1f),
                )
                (est?.systemSohPct ?: telemetry.systemSohPct)?.let { soh ->
                    Column(horizontalAlignment = Alignment.End) {
                        Text("SYSTEM", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "$soh%",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = tokens.good,
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (est != null) "${formatMah(est.measuredFullMah)} / ${formatMah(est.designCapacityMah)}"
                    else "Charge continuously by ≥65% for an accurate measurement",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "%.1f Wh".format(topo.energyWh(est?.measuredFullMah ?: topo.designCapacityMah.toDouble())),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            ExpressiveProgressBar(
                fraction = if (est != null) (est.healthPct / 100.0).toFloat() else 0f,
                color = healthColor,
                height = 12.dp,
                markerFraction = (est?.systemSohPct ?: telemetry.systemSohPct)?.let { it / 100f },
            )
            if (topo.matchedDeviceName != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Detected ${topo.matchedDeviceName} · ${topo.summary}",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.infoBlue,
                )
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = tokens.cardBorder)
            Spacer(Modifier.height(12.dp))

            // 2×3 Hero Metrics Grid
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GridMetric(
                    "Screen On",
                    report?.let { FindingsEngine.fmt(it.screenOnTimeMs) } ?: "–",
                    Modifier.weight(1f),
                )
                GridMetric(
                    "Used Since Charge",
                    report?.let { "${it.dischargedPctUpper}%" } ?: "–",
                    Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GridMetric(
                    "Temperature",
                    live?.let { "%.1f °C".format(it.temperatureC) } ?: "–",
                    Modifier.weight(1f),
                    valueColor = when {
                        (live?.temperatureC ?: 0.0) >= 42.0 -> tokens.danger
                        (live?.temperatureC ?: 0.0) >= 38.0 -> tokens.warning
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                )
                GridMetric(
                    "Cycle Count",
                    (charger?.cycleCount ?: telemetry.sysfs.cycleCount)?.toString()
                        ?: "%.1f".format(telemetry.appCountedCycles),
                    Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GridMetric(
                    "Battery Type",
                    BatteryTopologyDetector.shortLabel(topo.topology) + if (topo.isSiliconCarbon) " Si-C" else "",
                    Modifier.weight(1f),
                )
                GridMetric(
                    "Pack Voltage",
                    live?.let { "%.3f V".format(topo.packVoltageMv(it.voltageMv) / 1000.0) } ?: "–",
                    Modifier.weight(1f),
                )
            }

            // Top 3 Drainers mini-list
            val topApps = report?.apps?.filter { it.onBatteryMah >= 1.0 }?.take(3).orEmpty()
            if (report != null && topApps.isNotEmpty() && report.dischargeMah > 0) {
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = tokens.cardBorder)
                Spacer(Modifier.height(10.dp))
                Text(
                    "TOP BATTERY USE SINCE CHARGE",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                topApps.forEach { app ->
                    val share = (app.onBatteryMah / report.dischargeMah * 100.0).coerceIn(0.0, 100.0)
                    MetricRow(
                        label = vm.names.name(app.uid),
                        value = "%.0f%%".format(share),
                        sub = "%.0f mAh".format(app.onBatteryMah),
                    )
                }
            }
        }

        // --- HOW IT'S MEASURED / FORMULA TRANSPARENCY CARD ---
        ExpressiveCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("How It's Measured", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                val conf = est?.confidence ?: Confidence.LOW
                val (cColor, cBg) = when (conf) {
                    Confidence.HIGH -> tokens.good to tokens.goodContainer
                    Confidence.MEDIUM -> tokens.amber to tokens.warningContainer
                    Confidence.LOW -> tokens.warning to tokens.warningContainer
                }
                StatusPill("${conf.name} confidence", cColor, cBg)
            }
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

        // --- COMPARE WITH / DESIGN CAPACITY CALIBRATION ---
        ExpressiveCard {
            Text("Compare & Calibrate", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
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

            if (est != null && est.systemSohPct != null) {
                Spacer(Modifier.height(8.dp))
                Text("System SoH: ${est.systemSohPct}%", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(4.dp))
                ExpressiveProgressBar(est.systemSohPct / 100f, color = tokens.good, height = 8.dp)
                Spacer(Modifier.height(8.dp))
                Text("Measured Health: %.1f%%".format(est.healthPct), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(4.dp))
                ExpressiveProgressBar((est.healthPct / 100.0).toFloat(), color = tokens.amber, height = 8.dp)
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

        // --- SAVED FULL-CHARGE READINGS ---
        ExpressiveCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Saved Full-Charge Readings", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (telemetry.readings.isNotEmpty()) {
                    TextButton(onClick = { vm.clearHealthReadings() }) { Text("Clear", color = tokens.danger) }
                }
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

        // --- HOW IT WORKS ---
        ExpressiveCard(onClick = { showHowItWorks = !showHowItWorks }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("How It Works", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(if (showHowItWorks) "Hide ▲" else "Learn ▼", style = MaterialTheme.typography.labelMedium, color = tokens.amber)
            }
            AnimatedVisibility(visible = showHowItWorks) {
                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
        }
        Spacer(Modifier.height(12.dp))
    }
}

private fun shortDate(ts: Long): String = SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(ts))
private fun shortDateTime(ts: Long): String = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(ts))
