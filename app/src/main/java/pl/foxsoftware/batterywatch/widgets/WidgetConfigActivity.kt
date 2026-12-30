package pl.foxsoftware.batterywatch.widgets

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.foxsoftware.batterywatch.data.BatteryAppPrefs
import pl.foxsoftware.batterywatch.ui.BatteryWatchTheme
import pl.foxsoftware.batterywatch.ui.LocalBatteryTokens
import kotlin.math.roundToInt

/**
 * Material 3 Expressive per-widget customization Activity.
 * Triggered when placing a widget or choosing Edit/Reconfigure from the launcher.
 * Lets the user preview the exact widget design over dark/light wallpaper and configure
 * dynamic wallpaper colors, background opacity (0%–100%), text color, and accent color.
 */
class WidgetConfigActivity : ComponentActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setResult(Activity.RESULT_CANCELED)

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val mgr = AppWidgetManager.getInstance(this)
        val providerClass = mgr.getAppWidgetInfo(appWidgetId)?.provider?.className.orEmpty()
        val initial = WidgetStyleStore.load(this, appWidgetId, defaultDynamic = true)
        val themeMode = BatteryAppPrefs(this).themeMode

        setContent {
            BatteryWatchTheme(mode = themeMode) {
                WidgetConfigScreen(
                    widgetLabel = when {
                        providerClass.contains("DynamicSummary") -> "Dynamic Summary · Material You (4×2)"
                        providerClass.contains("DrainGraph") -> "Drain Graph & Endurance (4×2)"
                        providerClass.contains("DozeOvernight") -> "Doze & Overnight (4×2)"
                        providerClass.contains("BatteryHealth") -> "Battery Health · 2S (2×2)"
                        else -> "Live Telemetry (4×1)"
                    },
                    providerClass = providerClass,
                    initialStyle = initial,
                    onCancel = { finish() },
                    onSave = { style ->
                        WidgetStyleStore.save(this, appWidgetId, style)
                        WidgetUpdater.updateSingle(this, appWidgetId)
                        setResult(
                            Activity.RESULT_OK,
                            Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
                        )
                        finish()
                    },
                )
            }
        }
    }
}

@Composable
private fun WidgetConfigScreen(
    widgetLabel: String,
    providerClass: String,
    initialStyle: WidgetStyle,
    onCancel: () -> Unit,
    onSave: (WidgetStyle) -> Unit,
) {
    val context = LocalContext.current
    val tokens = LocalBatteryTokens.current
    val dynPalette = remember { WidgetStyleStore.resolveDynamicPalette(context) }

    var useDynamic by remember { mutableStateOf(initialStyle.useDynamicColors) }
    var opacity by remember { mutableIntStateOf(initialStyle.bgOpacityPct) }
    var textColor by remember { mutableIntStateOf(initialStyle.textColor) }
    var accentColor by remember { mutableIntStateOf(initialStyle.accentColor) }
    var brightWallpaper by remember { mutableStateOf(false) }

    val draftStyle = WidgetStyle(
        bgOpacityPct = opacity,
        textColor = textColor,
        accentColor = accentColor,
        darkCardBase = WidgetStyleStore.luminance(textColor) > 0.45,
        useDynamicColors = useDynamic,
    )
    val resolved = WidgetStyleStore.resolveEffectiveColors(draftStyle, dynPalette)

    val rawCardColor = resolved.cardBase?.let { Color(it) }
        ?: if (resolved.isDark) Color(12, 12, 16) else Color(248, 248, 252)
    val cardBg = rawCardColor.copy(alpha = opacity / 100f)
    val borderAlpha = ((opacity / 100f) * if (resolved.cardBorder != null) 0.45f else 0.22f)
        .coerceAtLeast(if (opacity > 4) 0.08f else 0f)
    val cardBorder = (resolved.cardBorder?.let { Color(it) } ?: if (resolved.isDark) Color.White else Color.Black)
        .copy(alpha = borderAlpha)
    val fg = Color(resolved.fg)
    val fgMuted = Color(resolved.fgMuted)
    val accent = Color(resolved.accent)
    val tertiary = Color(resolved.tertiaryAccent)
    val pillBg = Color(resolved.heroPillBg)
    val pillFg = Color(resolved.heroPillFg)
    val secBg = Color(resolved.secPillBg)
    val secFg = Color(resolved.secPillFg)
    val boxBg = Color(resolved.tileBg)
    val goodColor = Color(resolved.goodColor)
    val statusGreenBg = if (resolved.isDark) Color(0xFF133320) else Color(0xFFD4F5E0)

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Customize Widget",
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    widgetLabel,
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            // Live wallpaper-backdrop preview card
            val wallpaperBrush = if (brightWallpaper) {
                Brush.linearGradient(listOf(Color(0xFF9EC5FF), Color(0xFFFFD8A8), Color(0xFFC3F0D4)))
            } else {
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        Color(0xFF090D18),
                        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                    ),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(wallpaperBrush)
                    .border(1.dp, tokens.cardBorder, RoundedCornerShape(26.dp))
                    .padding(horizontal = 16.dp, vertical = 22.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(26.dp))
                        .background(cardBg)
                        .border(1.dp, cardBorder, RoundedCornerShape(26.dp))
                        .padding(16.dp),
                ) {
                    when {
                        providerClass.contains("DynamicSummary") -> PreviewDynamicSummary(fg, fgMuted, accent, pillBg, pillFg, secBg, secFg, boxBg)
                        providerClass.contains("DrainGraph") -> PreviewDrainGraph(fg, fgMuted, accent)
                        providerClass.contains("DozeOvernight") -> PreviewDoze(fg, fgMuted, accent, statusGreenBg, goodColor, boxBg)
                        providerClass.contains("BatteryHealth") -> PreviewHealth(fg, fgMuted, accent, tertiary, secBg, boxBg, goodColor)
                        else -> PreviewLive(fg, fgMuted, accent, tertiary, pillBg, pillFg, boxBg)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Preview on bright wallpaper", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                Switch(checked = brightWallpaper, onCheckedChange = { brightWallpaper = it })
            }

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = androidx.compose.foundation.BorderStroke(1.dp, tokens.cardBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            "Match Wallpaper Colors",
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                        )
                        Text(
                            "Adapts automatically to your phone's wallpaper (zero background polling).",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                        )
                    }
                    Switch(checked = useDynamic, onCheckedChange = { useDynamic = it })
                }
            }

            // Opacity control
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = androidx.compose.foundation.BorderStroke(1.dp, tokens.cardBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Background Opacity", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("$opacity%", color = accent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                    Slider(
                        value = opacity.toFloat(),
                        onValueChange = { opacity = it.roundToInt() },
                        valueRange = 0f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                        ),
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("0% Glass", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                        Text("50% Frosted", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                        Text("100% Solid", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                    }
                }
            }

            if (!useDynamic) {
                ColorPaletteCard(
                    title = "Text Color",
                    palette = WidgetStyle.TEXT_PALETTE,
                    selected = textColor,
                    onSelect = { textColor = it },
                )

                ColorPaletteCard(
                    title = "Accent & Highlight Color",
                    palette = WidgetStyle.ACCENT_PALETTE,
                    selected = accentColor,
                    onSelect = { accentColor = it },
                )
            }

            Spacer(Modifier.height(4.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Button(
                    onClick = {
                        onSave(
                            WidgetStyle(
                                bgOpacityPct = opacity,
                                textColor = textColor,
                                accentColor = accentColor,
                                useDynamicColors = useDynamic,
                            ),
                        )
                    },
                    modifier = Modifier.weight(1.4f).height(50.dp),
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Text("Save Widget", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ColorPaletteCard(
    title: String,
    palette: List<Pair<String, Int>>,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    val tokens = LocalBatteryTokens.current
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = androidx.compose.foundation.BorderStroke(1.dp, tokens.cardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                palette.forEach { (label, hex) ->
                    val isSel = hex == selected
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clickable { onSelect(hex) },
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(hex))
                                .border(
                                    width = if (isSel) 3.dp else 1.dp,
                                    color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    shape = CircleShape,
                                ),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            label,
                            color = if (isSel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 10.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewDynamicSummary(
    fg: Color,
    muted: Color,
    accent: Color,
    pillBg: Color,
    pillFg: Color,
    secBg: Color,
    secFg: Color,
    boxBg: Color,
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("LOST SINCE UNPLUG", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("−22%", color = fg, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text("100→78%", color = muted, fontSize = 10.sp, modifier = Modifier.padding(bottom = 4.dp))
            }
            Box(
                modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(pillBg).padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text("~14h 20m left", color = pillFg, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(secBg).padding(8.dp)) {
                    Column {
                        Text("ON", color = secFg.copy(alpha = 0.7f), fontSize = 8.sp, fontWeight = FontWeight.Bold)
                        Text("3h 14m", color = secFg, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Box(modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(secBg).padding(8.dp)) {
                    Column {
                        Text("OFF", color = secFg.copy(alpha = 0.7f), fontSize = 8.sp, fontWeight = FontWeight.Bold)
                        Text("3h 46m", color = secFg, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Box(modifier = Modifier.weight(1.05f).clip(RoundedCornerShape(18.dp)).background(boxBg).padding(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("TOP 3 DRAINERS", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text("1. YouTube · 39%", color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Text("2. Android Sys · 15%", color = muted, fontSize = 11.sp)
                Text("3. Chrome · 12%", color = muted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun PreviewLive(
    fg: Color,
    muted: Color,
    accent: Color,
    tertiary: Color,
    pillBg: Color,
    pillFg: Color,
    boxBg: Color,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("78%", color = fg, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Box(
                modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(pillBg).padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text("On Battery", color = pillFg, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.width(12.dp))
        Box(modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(boxBg).padding(8.dp)) {
            Column {
                Text("POWER", color = muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text("1.8 W", color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("−313 mA", color = muted, fontSize = 10.sp)
            }
        }
        Spacer(Modifier.width(6.dp))
        Box(modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(boxBg).padding(8.dp)) {
            Column {
                Text("PACK", color = muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text("8.16 V", color = tertiary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("33.7 °C", color = muted, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun PreviewHealth(
    fg: Color,
    muted: Color,
    accent: Color,
    tertiary: Color,
    secBg: Color,
    boxBg: Color,
    goodColor: Color,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("BATTERY HEALTH", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Box(modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(secBg).padding(horizontal = 8.dp, vertical = 2.dp)) {
                Text("2S", color = tertiary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text("Calibrating", color = fg, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Charge ≥65% continuously", color = muted, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(boxBg).padding(8.dp)) {
                Column {
                    Text("LEVEL", color = muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    Text("78%", color = goodColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
            Box(modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(boxBg).padding(8.dp)) {
                Column {
                    Text("TEMP", color = muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    Text("34°C", color = fg, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun PreviewDoze(
    fg: Color,
    muted: Color,
    accent: Color,
    badgeBg: Color,
    goodColor: Color,
    boxBg: Color,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("DOZE & OVERNIGHT", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Box(modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(badgeBg).padding(horizontal = 8.dp, vertical = 2.dp)) {
                Text("EnforceDoze ON", color = goodColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(boxBg).padding(10.dp)) {
                Column {
                    Text("OVERNIGHT DRAIN", color = muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    Text("0.38 %/h", color = fg, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("−3% · 11:45 PM → 7:20 AM", color = muted, fontSize = 10.sp)
                }
            }
            Box(modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(boxBg).padding(10.dp)) {
                Column {
                    Text("LAST DOZE", color = muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    Text("Forced Deep · 31m", color = goodColor, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("0% drop · Wakeups", color = muted, fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
private fun PreviewDrainGraph(fg: Color, muted: Color, accent: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("BATTERY ENDURANCE", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text("~14h 20m left", color = fg, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("78%", color = accent, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text("5.2 %/h", color = muted, fontSize = 10.sp)
            }
        }
        Canvas(modifier = Modifier.fillMaxWidth().height(54.dp)) {
            val pts = listOf(1f, 0.94f, 0.9f, 0.87f, 0.85f, 0.72f, 0.56f, 0.45f, 0.34f)
            val p = Path()
            pts.forEachIndexed { idx, v ->
                val x = size.width * (idx / (pts.size - 1).toFloat())
                val y = size.height * (1f - v)
                if (idx == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            drawPath(p, color = accent, style = Stroke(width = 4f, cap = StrokeCap.Round))
            val lastX = size.width
            val lastY = size.height * (1f - pts.last())
            drawCircle(color = accent, radius = 6f, center = Offset(lastX, lastY))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("SoT  3h 14m", color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Text("Est. Left  ~5h 10m", color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Text("Off  3h 46m", color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
