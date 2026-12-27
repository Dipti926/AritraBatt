package pl.foxsoftware.batterywatch.widgets

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Color as AndroidColor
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.foxsoftware.batterywatch.data.AppThemeMode
import pl.foxsoftware.batterywatch.ui.BatteryWatchTheme
import kotlin.math.roundToInt

/**
 * Material 3 Expressive per-widget customization Activity.
 * Triggered when placing a widget or choosing Edit/Reconfigure from the launcher.
 * Lets the user preview the exact widget design over dark/light wallpaper and configure
 * background opacity (0%–100%), text color, and accent color.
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
        val isUnplugged = providerClass.contains("UnpluggedSummary")
        val initial = WidgetStyleStore.load(this, appWidgetId, defaultDynamic = isUnplugged)
        val dynamicPalette = DynamicWidgetPalette.resolve(this)

        setContent {
            BatteryWatchTheme(mode = AppThemeMode.AMOLED_AMBER) {
                WidgetConfigScreen(
                    widgetLabel = when {
                        isUnplugged -> "Unplugged Summary · Dynamic (4×3)"
                        providerClass.contains("DrainGraph") -> "Drain Graph & Endurance (4×2)"
                        providerClass.contains("DozeOvernight") -> "Doze & Overnight (4×2)"
                        providerClass.contains("BatteryHealth") -> "Battery Health · 2S (2×2)"
                        else -> "Live Telemetry (4×1)"
                    },
                    providerClass = providerClass,
                    initialStyle = initial,
                    dynamicPalette = dynamicPalette,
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
    dynamicPalette: DynamicWidgetPalette,
    onCancel: () -> Unit,
    onSave: (WidgetStyle) -> Unit,
) {
    var opacity by remember { mutableIntStateOf(initialStyle.bgOpacityPct) }
    var textColor by remember { mutableIntStateOf(initialStyle.textColor) }
    var accentColor by remember { mutableIntStateOf(initialStyle.accentColor) }
    var useDynamicColor by remember { mutableStateOf(initialStyle.useDynamicColor) }
    var brightWallpaper by remember { mutableStateOf(false) }

    val darkBase = if (useDynamicColor) dynamicPalette.isDark else WidgetStyleStore.luminance(textColor) > 0.45
    val surfaceColor = if (useDynamicColor) Color(dynamicPalette.surface) else if (darkBase) Color(12, 12, 16) else Color(248, 248, 252)
    val cardBg = surfaceColor.copy(alpha = opacity / 100f)
    val borderAlpha = ((opacity / 100f) * 0.28f).coerceAtLeast(if (opacity > 4) 0.08f else 0f)
    val cardBorder = if (useDynamicColor) {
        Color(dynamicPalette.outline).copy(alpha = borderAlpha)
    } else if (darkBase) {
        Color.White.copy(alpha = borderAlpha)
    } else {
        Color.Black.copy(alpha = borderAlpha)
    }
    val fg = if (useDynamicColor) Color(dynamicPalette.onSurface) else Color(textColor)
    val fgMuted = if (useDynamicColor) Color(dynamicPalette.onSurfaceVariant) else fg.copy(alpha = 0.68f)
    val accent = if (useDynamicColor) Color(dynamicPalette.primary) else Color(accentColor)
    val secondary = if (useDynamicColor) Color(dynamicPalette.secondary) else accent
    val tertiary = if (useDynamicColor) Color(dynamicPalette.tertiary) else Color(0xFF4DA3FF)
    val container = if (useDynamicColor) Color(dynamicPalette.surfaceContainer) else surfaceColor.copy(alpha = 0.9f)
    val primaryContainer = if (useDynamicColor) Color(dynamicPalette.primaryContainer) else accent.copy(alpha = 0.18f)
    val onPrimaryContainer = if (useDynamicColor) Color(dynamicPalette.onPrimaryContainer) else accent
    val secondaryContainer = if (useDynamicColor) Color(dynamicPalette.secondaryContainer) else container
    val onSecondaryContainer = if (useDynamicColor) Color(dynamicPalette.onSecondaryContainer) else fg
    val tertiaryContainer = if (useDynamicColor) Color(dynamicPalette.tertiaryContainer) else container
    val onTertiaryContainer = if (useDynamicColor) Color(dynamicPalette.onTertiaryContainer) else fg

    Scaffold(containerColor = Color(0xFF050507)) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Customize Widget", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text(widgetLabel, color = accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }

            // Live wallpaper-backdrop preview card
            val wallpaperBrush = if (brightWallpaper) {
                Brush.linearGradient(listOf(Color(0xFF9EC5FF), Color(0xFFFFD8A8), Color(0xFFC3F0D4)))
            } else {
                Brush.linearGradient(listOf(Color(0xFF281205), Color(0xFF090D18), Color(0xFF102218)))
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(wallpaperBrush)
                    .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(26.dp))
                    .padding(horizontal = 16.dp, vertical = 22.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(cardBg)
                        .border(1.dp, cardBorder, RoundedCornerShape(24.dp))
                        .padding(14.dp),
                ) {
                    when {
                        providerClass.contains("UnpluggedSummary") -> PreviewUnpluggedSummary(
                            fg = fg,
                            muted = fgMuted,
                            primary = accent,
                            primaryContainer = primaryContainer,
                            onPrimaryContainer = onPrimaryContainer,
                            secondary = secondary,
                            secondaryContainer = secondaryContainer,
                            onSecondaryContainer = onSecondaryContainer,
                            tertiary = tertiary,
                            tertiaryContainer = tertiaryContainer,
                            onTertiaryContainer = onTertiaryContainer,
                            container = container.copy(alpha = (opacity / 100f * 0.88f).coerceIn(0.18f, 0.96f)),
                            tileAlpha = (opacity / 100f * 0.88f).coerceIn(0.18f, 0.96f),
                        )
                        providerClass.contains("DrainGraph") -> PreviewDrainGraph(fg, fgMuted, accent)
                        providerClass.contains("DozeOvernight") -> PreviewDoze(fg, fgMuted, accent)
                        providerClass.contains("BatteryHealth") -> PreviewHealth(fg, fgMuted, accent)
                        else -> PreviewLive(fg, fgMuted, accent)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Preview on bright wallpaper", color = Color(0xFFC8C8D4), fontSize = 14.sp)
                Switch(checked = brightWallpaper, onCheckedChange = { brightWallpaper = it })
            }

            // Material Expressive Dynamic Wallpaper Colors toggle
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Color(0xFF121216),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Dynamic Wallpaper Colors", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(
                            "Follow your phone's Material You wallpaper palette automatically",
                            color = Color(0xFF8E8E9A),
                            fontSize = 12.sp,
                        )
                    }
                    Switch(checked = useDynamicColor, onCheckedChange = { useDynamicColor = it })
                }
            }

            // Opacity control
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Color(0xFF121216),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Background Opacity", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("$opacity%", color = accent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                    Slider(
                        value = opacity.toFloat(),
                        onValueChange = { opacity = it.roundToInt() },
                        valueRange = 0f..100f,
                        colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("0% Glass", color = Color(0xFF8E8E9A), fontSize = 11.sp)
                        Text("50% Frosted", color = Color(0xFF8E8E9A), fontSize = 11.sp)
                        Text("100% Solid", color = Color(0xFF8E8E9A), fontSize = 11.sp)
                    }
                }
            }

            if (!useDynamicColor) {
                // Text color swatches
                ColorPaletteCard(
                    title = "Text Color",
                    palette = WidgetStyle.TEXT_PALETTE,
                    selected = textColor,
                    onSelect = { textColor = it },
                )

                // Accent color swatches
                ColorPaletteCard(
                    title = "Accent & Graph Color",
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
                    Text("Cancel", color = Color(0xFFC8C8D4))
                }
                Button(
                    onClick = {
                        onSave(
                            WidgetStyle(
                                bgOpacityPct = opacity,
                                textColor = textColor,
                                accentColor = accentColor,
                                useDynamicColor = useDynamicColor,
                            ),
                        )
                    },
                    modifier = Modifier.weight(1.4f).height(50.dp),
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = if (WidgetStyleStore.luminance(if (useDynamicColor) dynamicPalette.primary else accentColor) > 0.48) Color.Black else Color.White,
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
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color(0xFF121216),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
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
                                    color = if (isSel) Color(0xFFFF9F0A) else Color.White.copy(alpha = 0.25f),
                                    shape = CircleShape,
                                ),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(label, color = if (isSel) Color.White else Color(0xFF8E8E9A), fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewLive(fg: Color, muted: Color, accent: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column {
            Text("78%", color = fg, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("On Battery", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text("POWER", color = muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Text("1.8 W", color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text("−313 mA", color = fg.copy(alpha = 0.8f), fontSize = 10.sp)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text("PACK", color = muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Text("8.16 V", color = Color(0xFF4DA3FF), fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text("33.7 °C", color = fg.copy(alpha = 0.8f), fontSize = 10.sp)
        }
    }
}

@Composable
private fun PreviewHealth(fg: Color, muted: Color, accent: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("BATTERY HEALTH", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text("2S", color = Color(0xFF4DA3FF), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Text("Calibrating", color = fg, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("Charge <15% → 100%", color = muted, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Text("Level  78%", color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text("Temp  34°C", color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun PreviewDoze(fg: Color, muted: Color, accent: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("DOZE & OVERNIGHT", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text("EnforceDoze ON", color = Color(0xFF30D158), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text("OVERNIGHT DRAIN", color = muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text("0.38 %/h", color = fg, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("−3% · 11:45 PM → 7:20 AM", color = muted, fontSize = 10.sp)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("LAST DOZE", color = muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text("Forced Deep · 31m", color = Color(0xFF30D158), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text("0% drop · Wakeups", color = muted, fontSize = 10.sp)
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

@Composable
private fun PreviewUnpluggedSummary(
    fg: Color,
    muted: Color,
    primary: Color,
    primaryContainer: Color,
    onPrimaryContainer: Color,
    secondary: Color,
    secondaryContainer: Color,
    onSecondaryContainer: Color,
    tertiary: Color,
    tertiaryContainer: Color,
    onTertiaryContainer: Color,
    container: Color,
    tileAlpha: Float,
) {
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(modifier = Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawArc(
                        color = muted.copy(alpha = 0.25f),
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = Stroke(width = 10f, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = primary,
                        startAngle = -90f,
                        sweepAngle = 274f,
                        useCenter = false,
                        style = Stroke(width = 10f, cap = StrokeCap.Round),
                    )
                }
                Text("76%", color = fg, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("SINCE UNPLUG", color = primary, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text("−24%", color = fg, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text("100% → 76% · 6h 20m", color = muted, fontSize = 10.sp)
            }
            Column(horizontalAlignment = Alignment.End) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(primaryContainer.copy(alpha = tileAlpha.coerceAtLeast(0.75f)))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("~14h 20m left", color = onPrimaryContainer, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Text("est. backup · 3.8 %/h", color = muted, fontSize = 9.sp)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(secondaryContainer.copy(alpha = tileAlpha))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
            ) {
                Text("SCREEN ON", color = secondary, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text("3h 14m", color = onSecondaryContainer, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(tertiaryContainer.copy(alpha = tileAlpha))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
            ) {
                Text("SCREEN OFF", color = tertiary, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text("3h 06m", color = onTertiaryContainer, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(container)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("TOP 3 APPS", color = muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text("mAh", color = onPrimaryContainer, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
            listOf(
                Triple("1", "YouTube", "412 mAh · 28%") to (1f to primary),
                Triple("2", "Instagram", "268 mAh · 18%") to (0.65f to secondary),
                Triple("3", "Chrome", "145 mAh · 10%") to (0.35f to tertiary),
            ).forEach { (info, bar) ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(info.first, color = bar.second, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(14.dp))
                        Text(info.second, color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text(info.third, color = muted, fontSize = 10.sp)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp)
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(muted.copy(alpha = 0.2f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(bar.first)
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(bar.second),
                        )
                    }
                }
            }
        }
    }
}
