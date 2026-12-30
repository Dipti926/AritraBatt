package pl.foxsoftware.batterywatch.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.foxsoftware.batterywatch.data.AppThemeMode

/** Semantic accent tokens used alongside MaterialTheme.colorScheme for Expressive battery UI. */
data class BatteryTokens(
    val amoledDark: Boolean,
    val isDark: Boolean,
    val cardBorder: Color,
    val nestedSurface: Color,
    val good: Color,
    val goodContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
    val amber: Color,
    val amberGlow: Color,
    val infoBlue: Color,
) {
    val accent: Color get() = amber
}

val LocalBatteryTokens = staticCompositionLocalOf {
    BatteryTokens(
        amoledDark = true,
        isDark = true,
        cardBorder = Color(0xFF26262C),
        nestedSurface = Color(0xFF17171B),
        good = Color(0xFF34D399),
        goodContainer = Color(0xFF0E2B22),
        warning = Color(0xFFFF9F1C),
        warningContainer = Color(0xFF332106),
        danger = Color(0xFFFF5A5F),
        dangerContainer = Color(0xFF361215),
        amber = Color(0xFFFF7A00),
        amberGlow = Color(0xFFFF8C1A),
        infoBlue = Color(0xFF60A5FA),
    )
}

private val AmoledAmberScheme = darkColorScheme(
    primary = Color(0xFFFF7A00),
    onPrimary = Color(0xFF140800),
    primaryContainer = Color(0xFF3B1E00),
    onPrimaryContainer = Color(0xFFFFDCC2),
    secondary = Color(0xFF34D399),
    onSecondary = Color(0xFF002116),
    secondaryContainer = Color(0xFF0F2D23),
    onSecondaryContainer = Color(0xFFB3F5DC),
    tertiary = Color(0xFF60A5FA),
    onTertiary = Color(0xFF001C3A),
    tertiaryContainer = Color(0xFF132944),
    onTertiaryContainer = Color(0xFFCDE5FF),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF4F4F6),
    surface = Color(0xFF0E0E11),
    onSurface = Color(0xFFF4F4F6),
    surfaceVariant = Color(0xFF18181D),
    onSurfaceVariant = Color(0xFF9EA0AA),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF0C0C0F),
    surfaceContainer = Color(0xFF121216),
    surfaceContainerHigh = Color(0xFF19191F),
    surfaceContainerHighest = Color(0xFF23232A),
    outline = Color(0xFF3B3C45),
    outlineVariant = Color(0xFF26262C),
    error = Color(0xFFFF5A5F),
    onError = Color(0xFF3A0006),
    errorContainer = Color(0xFF3B1116),
    onErrorContainer = Color(0xFFFFDAD9),
)

/** Material 3 Expressive rounded geometry: generous hero cards, soft section containers, pill controls. */
private val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** Material 3 Expressive type scale with tabular numerals (`tnum`) for live metrics. */
private val ExpressiveTypography = Typography(
    displayLarge = TextStyle(
        fontSize = 48.sp, lineHeight = 52.sp, fontWeight = FontWeight.Bold,
        letterSpacing = (-1.2).sp, fontFeatureSettings = "tnum",
    ),
    displayMedium = TextStyle(
        fontSize = 38.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold,
        letterSpacing = (-0.8).sp, fontFeatureSettings = "tnum",
    ),
    headlineLarge = TextStyle(
        fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold,
        letterSpacing = (-0.4).sp,
    ),
    headlineMedium = TextStyle(
        fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
    ),
    headlineSmall = TextStyle(
        fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
    ),
    titleLarge = TextStyle(
        fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold,
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal,
        fontFeatureSettings = "tnum",
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Normal,
    ),
    labelLarge = TextStyle(
        fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum",
    ),
)

@Composable
fun BatteryWatchTheme(
    mode: AppThemeMode = AppThemeMode.DYNAMIC_AMOLED,
    wallpaperVersion: Int = 0,
    content: @Composable () -> Unit,
) {
    val ctx = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val resolved = remember(mode, systemDark, wallpaperVersion) {
        WallpaperPaletteReader.resolveScheme(ctx, mode, systemDark, AmoledAmberScheme)
    }
    val scheme = resolved.scheme
    val tokens = if (resolved.dark) {
        BatteryTokens(
            amoledDark = resolved.amoled,
            isDark = true,
            cardBorder = resolved.cardBorder,
            nestedSurface = scheme.surfaceContainerHigh,
            good = Color(0xFF34D399),
            goodContainer = Color(0xFF0D2B21),
            warning = Color(0xFFFF9F1C),
            warningContainer = Color(0xFF342006),
            danger = Color(0xFFFF5A5F),
            dangerContainer = Color(0xFF381216),
            amber = if (resolved.dynamic) scheme.primary else Color(0xFFFF7A00),
            amberGlow = if (resolved.dynamic) scheme.tertiary else Color(0xFFFF8F24),
            infoBlue = if (resolved.dynamic) scheme.tertiary else Color(0xFF60A5FA),
        )
    } else {
        BatteryTokens(
            amoledDark = false,
            isDark = false,
            cardBorder = resolved.cardBorder,
            nestedSurface = scheme.surfaceContainerHigh,
            good = Color(0xFF059669),
            goodContainer = Color(0xFFD1FAE5),
            warning = Color(0xFFD97706),
            warningContainer = Color(0xFFFEF3C7),
            danger = Color(0xFFDC2626),
            dangerContainer = Color(0xFFFEE2E2),
            amber = scheme.primary,
            amberGlow = scheme.tertiary,
            infoBlue = if (resolved.dynamic) scheme.tertiary else Color(0xFF2563EB),
        )
    }

    CompositionLocalProvider(LocalBatteryTokens provides tokens) {
        MaterialTheme(
            colorScheme = scheme,
            shapes = ExpressiveShapes,
            typography = ExpressiveTypography,
            content = content,
        )
    }
}
