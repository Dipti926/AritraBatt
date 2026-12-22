package pl.foxsoftware.batterywatch.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
)

val LocalBatteryTokens = staticCompositionLocalOf {
    BatteryTokens(
        amoledDark = true,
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

private val ExpressiveLightScheme = lightColorScheme(
    primary = Color(0xFFD96200),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFE5CC),
    onPrimaryContainer = Color(0xFF361600),
    secondary = Color(0xFF059669),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD1FAE5),
    onSecondaryContainer = Color(0xFF002116),
    tertiary = Color(0xFF2563EB),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFDBEAFE),
    onTertiaryContainer = Color(0xFF001944),
    background = Color(0xFFF6F6F9),
    onBackground = Color(0xFF141418),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF141418),
    surfaceVariant = Color(0xFFECECF1),
    onSurfaceVariant = Color(0xFF5A5C66),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF9F9FC),
    surfaceContainer = Color(0xFFF2F2F6),
    surfaceContainerHigh = Color(0xFFECECF1),
    surfaceContainerHighest = Color(0xFFE3E3EA),
    outline = Color(0xFF7B7D88),
    outlineVariant = Color(0xFFD8D9E2),
    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF450A0A),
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
    mode: AppThemeMode = AppThemeMode.AMOLED_AMBER,
    content: @Composable () -> Unit,
) {
    val ctx = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val dark = when (mode) {
        AppThemeMode.AMOLED_AMBER -> true
        AppThemeMode.EXPRESSIVE_LIGHT -> false
        AppThemeMode.DYNAMIC_SYSTEM -> systemDark
    }
    val scheme: ColorScheme = when (mode) {
        AppThemeMode.AMOLED_AMBER -> AmoledAmberScheme
        AppThemeMode.EXPRESSIVE_LIGHT -> ExpressiveLightScheme
        AppThemeMode.DYNAMIC_SYSTEM -> if (Build.VERSION.SDK_INT >= 31) {
            if (systemDark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        } else {
            if (systemDark) AmoledAmberScheme else ExpressiveLightScheme
        }
    }
    val tokens = if (dark) {
        BatteryTokens(
            amoledDark = mode == AppThemeMode.AMOLED_AMBER,
            cardBorder = Color(0xFF24242B),
            nestedSurface = if (mode == AppThemeMode.AMOLED_AMBER) Color(0xFF17171B) else scheme.surfaceContainerHigh,
            good = Color(0xFF34D399),
            goodContainer = Color(0xFF0D2B21),
            warning = Color(0xFFFF9F1C),
            warningContainer = Color(0xFF342006),
            danger = Color(0xFFFF5A5F),
            dangerContainer = Color(0xFF381216),
            amber = if (mode == AppThemeMode.AMOLED_AMBER) Color(0xFFFF7A00) else scheme.primary,
            amberGlow = if (mode == AppThemeMode.AMOLED_AMBER) Color(0xFFFF8F24) else scheme.primary,
            infoBlue = Color(0xFF60A5FA),
        )
    } else {
        BatteryTokens(
            amoledDark = false,
            cardBorder = Color(0xFFE1E2EA),
            nestedSurface = Color(0xFFF3F3F7),
            good = Color(0xFF059669),
            goodContainer = Color(0xFFD1FAE5),
            warning = Color(0xFFD97706),
            warningContainer = Color(0xFFFEF3C7),
            danger = Color(0xFFDC2626),
            dangerContainer = Color(0xFFFEE2E2),
            amber = if (mode == AppThemeMode.EXPRESSIVE_LIGHT) Color(0xFFD96200) else scheme.primary,
            amberGlow = if (mode == AppThemeMode.EXPRESSIVE_LIGHT) Color(0xFFEA720B) else scheme.primary,
            infoBlue = Color(0xFF2563EB),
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
