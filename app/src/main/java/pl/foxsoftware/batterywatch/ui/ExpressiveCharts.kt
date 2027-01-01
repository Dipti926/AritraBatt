package pl.foxsoftware.batterywatch.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** Material 3 Expressive rounded card container with subtle hairline border matching AMOLED aesthetic. */
@Composable
fun ExpressiveCard(
    modifier: Modifier = Modifier,
    hero: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = LocalBatteryTokens.current
    val border = if (hero) {
        Brush.verticalGradient(
            listOf(MaterialTheme.colorScheme.primary.copy(alpha = if (tokens.amoledDark) 0.45f else 0.35f), tokens.cardBorder),
        )
    } else {
        SolidColor(tokens.cardBorder)
    }
    val shape = RoundedCornerShape(if (hero) 28.dp else 22.dp)
    Surface(
        modifier = modifier.fillMaxWidth().enterStaggered()
            .then(if (onClick != null) Modifier.clip(shape).pressClickable(onClick) else Modifier),
        shape = shape,
        color = if (hero) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, border),
        tonalElevation = 0.dp,
    ) {
        Column(Modifier.animateContentSize().padding(if (hero) 20.dp else 16.dp), content = content)
    }
}

/** Nested rounded metric box inside a hero card. */
@Composable
fun NestedBox(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = LocalBatteryTokens.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = tokens.nestedSurface,
    ) {
        Column(Modifier.padding(14.dp), content = content)
    }
}

/** Pill status badge with an optional glowing indicator dot. */
@Composable
fun StatusPill(
    text: String,
    color: Color,
    containerColor: Color,
    modifier: Modifier = Modifier,
    showDot: Boolean = true,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor,
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (showDot) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(color))
            }
            Text(
                text,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

/** Thick expressive rounded horizontal progress bar with smooth spring animation. */
@Composable
fun ExpressiveProgressBar(
    fraction: Float,
    modifier: Modifier = Modifier,
    color: Color = LocalBatteryTokens.current.amber,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    height: Dp = 10.dp,
    markerFraction: Float? = null,
) {
    val anim by animateFromZero(fraction.coerceIn(0f, 1f))
    val markerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
    Canvas(modifier.fillMaxWidth().height(height)) {
        val r = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(color = trackColor, cornerRadius = r, size = size)
        if (anim > 0.005f) {
            drawRoundRect(
                color = color,
                cornerRadius = r,
                size = Size(size.width * anim, size.height),
            )
        }
        if (markerFraction != null) {
            val mx = size.width * markerFraction.coerceIn(0f, 1f)
            drawLine(
                color = markerColor,
                start = Offset(mx, -2.dp.toPx()),
                end = Offset(mx, size.height + 2.dp.toPx()),
                strokeWidth = 2.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}

/** Animated circular score arc gauge (0–100) for the Battery Care Score card. */
@Composable
fun CircularScoreGauge(
    score: Int,
    modifier: Modifier = Modifier,
    size: Dp = 84.dp,
    strokeWidth: Dp = 9.dp,
) {
    val tokens = LocalBatteryTokens.current
    val frac by animateFromZero((score / 100f).coerceIn(0f, 1f))
    val arcColor = when {
        score >= 85 -> tokens.good
        score >= 65 -> tokens.amber
        else -> tokens.danger
    }
    val track = MaterialTheme.colorScheme.surfaceVariant
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = strokeWidth.toPx()
            val inset = stroke / 2f
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            val topLeft = Offset(inset, inset)
            drawArc(
                color = track,
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            if (frac > 0.005f) {
                drawArc(
                    color = arcColor,
                    startAngle = 135f,
                    sweepAngle = 270f * frac,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        Text(
            "${(frac * 100).roundToInt()}",
            style = MaterialTheme.typography.headlineMedium.copy(
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum",
            ),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * Rich area glow chart with vertical gradient fill, dashed zero/reference line, and crisp labels.
 * Matches the amber-glow charts from the reference screenshots.
 */
@Composable
fun AreaGlowChart(
    values: List<Float>,
    modifier: Modifier = Modifier,
    height: Dp = 148.dp,
    lineColor: Color = LocalBatteryTokens.current.amber,
    minY: Float? = null,
    maxY: Float? = null,
    referenceLine: Float? = null,
    topLabel: String? = null,
    bottomLabel: String? = null,
    leftAxisLabel: String? = null,
    rightAxisLabel: String? = null,
    shade: List<Float>? = null,
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val refLineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.32f)
    val shadeColor = lineColor.copy(alpha = 0.14f)
    Column(modifier.fillMaxWidth()) {
        if (values.size < 2) {
            Box(
                Modifier.fillMaxWidth().height(height)
                    .clip(RoundedCornerShape(14.dp))
                    .background(LocalBatteryTokens.current.nestedSurface),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Collecting samples…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Column
        }
        val lo = minY ?: values.min()
        val hi = (maxY ?: values.max()).let { if (it - lo < 1e-3f) lo + 1f else it }
        topLabel?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(2.dp))
        }
        val drawIn by rememberDrawIn()
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val stepX = size.width / (values.size - 1)
            fun y(v: Float) = size.height - ((v.coerceIn(lo, hi) - lo) / (hi - lo)) * size.height

            shade?.forEachIndexed { i, s ->
                if (s > 0.05f && i > 0) {
                    drawRect(
                        shadeColor.copy(alpha = shadeColor.alpha * s.coerceIn(0f, 1f)),
                        Offset((i - 1) * stepX, 0f),
                        Size(stepX + 0.5f, size.height),
                    )
                }
            }

            // Soft horizontal gridlines
            for (g in 1..3) {
                val gy = size.height * g / 4f
                drawLine(gridColor, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1.dp.toPx())
            }

            // Optional dashed zero or target line
            if (referenceLine != null && referenceLine in lo..hi) {
                val ry = y(referenceLine)
                drawLine(
                    color = refLineColor,
                    start = Offset(0f, ry),
                    end = Offset(size.width, ry),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                )
            }

            val linePath = Path()
            val fillPath = Path()
            values.forEachIndexed { i, v ->
                val x = i * stepX
                val py = y(v)
                if (i == 0) {
                    linePath.moveTo(x, py)
                    fillPath.moveTo(x, size.height)
                    fillPath.lineTo(x, py)
                } else {
                    linePath.lineTo(x, py)
                    fillPath.lineTo(x, py)
                }
            }
            fillPath.lineTo(size.width, size.height)
            fillPath.close()

            clipRect(right = size.width * drawIn) {
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(lineColor.copy(alpha = 0.42f), lineColor.copy(alpha = 0.02f)),
                        startY = 0f,
                        endY = size.height,
                    ),
                )
                drawPath(
                    path = linePath,
                    color = lineColor,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round),
                )
            }
            // Live endpoint dot, appears when the line arrives
            if (drawIn < 0.99f) return@Canvas
            val lastY = y(values.last())
            drawCircle(color = lineColor.copy(alpha = 0.25f), radius = 7.dp.toPx(), center = Offset(size.width - 2.dp.toPx(), lastY))
            drawCircle(color = lineColor, radius = 3.5.dp.toPx(), center = Offset(size.width - 2.dp.toPx(), lastY))
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth()) {
            Text(
                leftAxisLabel ?: bottomLabel ?: "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Text(
                rightAxisLabel ?: "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Compact Expressive key-value row with muted label and tabular bold value. */
@Composable
fun MetricRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    sub: String? = null,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            sub?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f))
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
            color = valueColor,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

/** Compact label-above-value cell for 2×3 hero metric grids. */
@Composable
fun GridMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Column(modifier) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum",
            ),
            color = valueColor,
            maxLines = 1,
        )
    }
}

/** Expressive discrete slider matching the chunky amber sliders in the Settings screenshot. */
@Composable
fun ExpressiveSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = valueRange,
        steps = steps,
        modifier = modifier.fillMaxWidth(),
        colors = SliderDefaults.colors(
            thumbColor = MaterialTheme.colorScheme.primary,
            activeTrackColor = MaterialTheme.colorScheme.primary,
            inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant,
            activeTickColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.45f),
            inactiveTickColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
        ),
    )
}

/** Small helper to format minutes/hours cleanly. */
fun formatDurationCompact(ms: Long): String {
    val totalMin = (ms / 60_000L).coerceAtLeast(0L)
    val h = totalMin / 60
    val m = totalMin % 60
    return when {
        h > 0 && m > 0 -> "${h}h ${m}m"
        h > 0 -> "${h}h"
        totalMin > 0 -> "${m}m"
        else -> "${(ms / 1000L).coerceAtLeast(0L)}s"
    }
}

/** Format integer with comma thousands separator for readability (e.g. 6,000 mAh). */
fun formatMah(mah: Double): String = "%,d mAh".format(mah.roundToInt())
fun formatMah(mah: Int): String = "%,d mAh".format(mah)
