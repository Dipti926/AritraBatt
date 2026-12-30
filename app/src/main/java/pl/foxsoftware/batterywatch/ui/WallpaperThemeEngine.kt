package pl.foxsoftware.batterywatch.ui

import android.app.WallpaperManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import pl.foxsoftware.batterywatch.data.AppThemeMode
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Pure-Kotlin Material 3 Expressive tonal palette synthesized directly from wallpaper seed colors.
 * Used on the JVM in unit tests and as a seamless fallback when OEM ROMs (OriginOS, HyperOS, etc.)
 * do not keep Android's system Monet resources synced with the active wallpaper.
 */
data class SynthesizedPalette(
    val primary: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val secondary: Int,
    val onSecondary: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    val tertiary: Int,
    val onTertiary: Int,
    val tertiaryContainer: Int,
    val onTertiaryContainer: Int,
    val background: Int,
    val onBackground: Int,
    val surface: Int,
    val onSurface: Int,
    val surfaceVariant: Int,
    val onSurfaceVariant: Int,
    val surfaceContainerLowest: Int,
    val surfaceContainerLow: Int,
    val surfaceContainer: Int,
    val surfaceContainerHigh: Int,
    val surfaceContainerHighest: Int,
    val outline: Int,
    val outlineVariant: Int,
    val cardBorder: Int,
)

object DynamicColorSynthesizer {

    /** Converts packed ARGB int to `[hue 0..360, saturation 0..1, lightness 0..1]`. */
    fun rgbToHsl(argb: Int): FloatArray {
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        val l = (maxC + minC) / 2f
        if (delta < 1e-5f) return floatArrayOf(0f, 0f, l)
        val s = if (l > 0.5f) delta / (2f - maxC - minC) else delta / (maxC + minC)
        val h = when (maxC) {
            r -> ((g - b) / delta + (if (g < b) 6f else 0f)) * 60f
            g -> ((b - r) / delta + 2f) * 60f
            else -> ((r - g) / delta + 4f) * 60f
        }
        return floatArrayOf(((h % 360f) + 360f) % 360f, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
    }

    /** Converts HSL (`h` 0..360, `s` 0..1, `l` 0..1) into an opaque packed ARGB int. */
    fun hslToArgb(h: Float, s: Float, l: Float): Int {
        val hue = ((h % 360f) + 360f) % 360f
        val sat = s.coerceIn(0f, 1f)
        val lig = l.coerceIn(0f, 1f)
        if (sat <= 1e-5f) {
            val v = (lig * 255f).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val q = if (lig < 0.5f) lig * (1f + sat) else lig + sat - lig * sat
        val p = 2f * lig - q
        val hk = hue / 360f
        val r = (hueToRgb(p, q, hk + 1f / 3f) * 255f).toInt().coerceIn(0, 255)
        val g = (hueToRgb(p, q, hk) * 255f).toInt().coerceIn(0, 255)
        val b = (hueToRgb(p, q, hk - 1f / 3f) * 255f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun hueToRgb(p: Float, q: Float, tRaw: Float): Float {
        var t = tRaw
        if (t < 0f) t += 1f
        if (t > 1f) t -= 1f
        return when {
            t < 1f / 6f -> p + (q - p) * 6f * t
            t < 1f / 2f -> q
            t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
            else -> p
        }
    }

    /** Shortest circular distance between two hues in degrees (`0..180`). */
    fun hueDistanceDeg(h1: Float, h2: Float): Float {
        val d = abs((((h1 - h2) % 360f) + 360f) % 360f)
        return min(d, 360f - d)
    }

    /** WCAG relative luminance (`0.0..1.0`). */
    fun relativeLuminance(argb: Int): Double {
        fun channel(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        val r = channel((argb ushr 16) and 0xFF)
        val g = channel((argb ushr 8) and 0xFF)
        val b = channel(argb and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /** WCAG contrast ratio (`1.0..21.0`). */
    fun contrastRatio(fgArgb: Int, bgArgb: Int): Double {
        val l1 = relativeLuminance(fgArgb)
        val l2 = relativeLuminance(bgArgb)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    /**
     * Returns `true` when Android's system Monet accent diverges from a chromatic wallpaper
     * (common on OriginOS / HyperOS / custom launchers that don't propagate live wallpaper tints).
     */
    fun shouldUseWallpaperOverride(monetPrimaryArgb: Int, wallpaperPrimaryArgb: Int?): Boolean {
        if (wallpaperPrimaryArgb == null) return false
        val wallHsl = rgbToHsl(wallpaperPrimaryArgb)
        if (wallHsl[1] < 0.14f) return false
        val monetHsl = rgbToHsl(monetPrimaryArgb)
        return hueDistanceDeg(monetHsl[0], wallHsl[0]) > 48f
    }

    private fun pickOnColor(bgArgb: Int, darkCandidate: Int, lightCandidate: Int): Int =
        if (contrastRatio(darkCandidate, bgArgb) >= contrastRatio(lightCandidate, bgArgb)) darkCandidate else lightCandidate

    /**
     * Generates a balanced, WCAG-compliant Material 3 Expressive palette tinted to [seedArgb].
     */
    fun synthesize(
        seedArgb: Int,
        secondarySeedArgb: Int? = null,
        tertiarySeedArgb: Int? = null,
        dark: Boolean,
        amoled: Boolean,
    ): SynthesizedPalette {
        val pHsl = rgbToHsl(seedArgb)
        val h = pHsl[0]
        val baseS = pHsl[1].let { if (it < 0.10f) 0.35f else it.coerceIn(0.28f, 0.88f) }

        val secH = secondarySeedArgb?.let {
            val sh = rgbToHsl(it)
            if (sh[1] >= 0.14f) sh[0] else (h + 24f) % 360f
        } ?: ((h + 24f) % 360f)

        val terH = tertiarySeedArgb?.let {
            val th = rgbToHsl(it)
            if (th[1] >= 0.14f) th[0] else (h + 52f) % 360f
        } ?: ((h + 52f) % 360f)

        return if (dark) {
            val primary = hslToArgb(h, (baseS * 0.88f).coerceIn(0.42f, 0.88f), 0.78f)
            val onPrimary = pickOnColor(primary, hslToArgb(h, 0.65f, 0.08f), hslToArgb(h, 0.25f, 0.97f))
            val primaryContainer = hslToArgb(h, (baseS * 0.62f).coerceIn(0.30f, 0.68f), 0.22f)
            val onPrimaryContainer = pickOnColor(primaryContainer, hslToArgb(h, 0.50f, 0.08f), hslToArgb(h, 0.65f, 0.92f))

            val secondary = hslToArgb(secH, (baseS * 0.55f).coerceIn(0.26f, 0.58f), 0.76f)
            val onSecondary = pickOnColor(secondary, hslToArgb(secH, 0.50f, 0.09f), hslToArgb(secH, 0.20f, 0.96f))
            val secondaryContainer = hslToArgb(secH, (baseS * 0.40f).coerceIn(0.20f, 0.45f), 0.20f)
            val onSecondaryContainer = pickOnColor(secondaryContainer, hslToArgb(secH, 0.45f, 0.08f), hslToArgb(secH, 0.45f, 0.90f))

            val tertiary = hslToArgb(terH, (baseS * 0.72f).coerceIn(0.38f, 0.76f), 0.76f)
            val onTertiary = pickOnColor(tertiary, hslToArgb(terH, 0.55f, 0.08f), hslToArgb(terH, 0.20f, 0.96f))
            val tertiaryContainer = hslToArgb(terH, (baseS * 0.48f).coerceIn(0.24f, 0.52f), 0.21f)
            val onTertiaryContainer = pickOnColor(tertiaryContainer, hslToArgb(terH, 0.50f, 0.08f), hslToArgb(terH, 0.55f, 0.91f))

            val bg = if (amoled) 0xFF000000.toInt() else hslToArgb(h, baseS * 0.20f, 0.055f)
            val surface = hslToArgb(h, baseS * 0.24f, if (amoled) 0.07f else 0.09f)
            val onSurface = hslToArgb(h, baseS * 0.14f, 0.94f)
            val onSurfaceVariant = hslToArgb(h, baseS * 0.16f, 0.73f)

            SynthesizedPalette(
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = primaryContainer,
                onPrimaryContainer = onPrimaryContainer,
                secondary = secondary,
                onSecondary = onSecondary,
                secondaryContainer = secondaryContainer,
                onSecondaryContainer = onSecondaryContainer,
                tertiary = tertiary,
                onTertiary = onTertiary,
                tertiaryContainer = tertiaryContainer,
                onTertiaryContainer = onTertiaryContainer,
                background = bg,
                onBackground = onSurface,
                surface = surface,
                onSurface = onSurface,
                surfaceVariant = hslToArgb(h, baseS * 0.24f, if (amoled) 0.125f else 0.145f),
                onSurfaceVariant = onSurfaceVariant,
                surfaceContainerLowest = if (amoled) 0xFF000000.toInt() else hslToArgb(h, baseS * 0.18f, 0.035f),
                surfaceContainerLow = hslToArgb(h, baseS * 0.22f, if (amoled) 0.06f else 0.078f),
                surfaceContainer = hslToArgb(h, baseS * 0.25f, if (amoled) 0.088f else 0.105f),
                surfaceContainerHigh = hslToArgb(h, baseS * 0.28f, if (amoled) 0.122f else 0.14f),
                surfaceContainerHighest = hslToArgb(h, baseS * 0.28f, if (amoled) 0.16f else 0.18f),
                outline = hslToArgb(h, baseS * 0.24f, 0.42f),
                outlineVariant = hslToArgb(h, baseS * 0.26f, if (amoled) 0.185f else 0.21f),
                cardBorder = hslToArgb(h, baseS * 0.34f, if (amoled) 0.21f else 0.23f),
            )
        } else {
            val primaryL = if (h in 40f..175f) 0.28f else 0.36f
            val primary = hslToArgb(h, (baseS * 0.80f).coerceIn(0.45f, 0.84f), primaryL)
            val onPrimary = pickOnColor(primary, hslToArgb(h, 0.45f, 0.06f), 0xFFFFFFFF.toInt())
            val primaryContainer = hslToArgb(h, (baseS * 0.68f).coerceIn(0.38f, 0.78f), 0.89f)
            val onPrimaryContainer = pickOnColor(primaryContainer, hslToArgb(h, 0.60f, 0.12f), 0xFFFFFFFF.toInt())

            val secL = if (secH in 40f..175f) 0.29f else 0.37f
            val secondary = hslToArgb(secH, (baseS * 0.48f).coerceIn(0.24f, 0.56f), secL)
            val onSecondary = pickOnColor(secondary, hslToArgb(secH, 0.40f, 0.06f), 0xFFFFFFFF.toInt())
            val secondaryContainer = hslToArgb(secH, (baseS * 0.45f).coerceIn(0.22f, 0.55f), 0.90f)
            val onSecondaryContainer = pickOnColor(secondaryContainer, hslToArgb(secH, 0.50f, 0.13f), 0xFFFFFFFF.toInt())

            val terL = if (terH in 40f..175f) 0.29f else 0.36f
            val tertiary = hslToArgb(terH, (baseS * 0.65f).coerceIn(0.34f, 0.72f), terL)
            val onTertiary = pickOnColor(tertiary, hslToArgb(terH, 0.45f, 0.06f), 0xFFFFFFFF.toInt())
            val tertiaryContainer = hslToArgb(terH, (baseS * 0.58f).coerceIn(0.30f, 0.68f), 0.90f)
            val onTertiaryContainer = pickOnColor(tertiaryContainer, hslToArgb(terH, 0.55f, 0.13f), 0xFFFFFFFF.toInt())

            val bg = hslToArgb(h, baseS * 0.28f, 0.97f)
            val surface = hslToArgb(h, baseS * 0.24f, 0.985f)
            val onSurface = hslToArgb(h, baseS * 0.18f, 0.10f)
            val onSurfaceVariant = hslToArgb(h, baseS * 0.18f, 0.34f)

            SynthesizedPalette(
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = primaryContainer,
                onPrimaryContainer = onPrimaryContainer,
                secondary = secondary,
                onSecondary = onSecondary,
                secondaryContainer = secondaryContainer,
                onSecondaryContainer = onSecondaryContainer,
                tertiary = tertiary,
                onTertiary = onTertiary,
                tertiaryContainer = tertiaryContainer,
                onTertiaryContainer = onTertiaryContainer,
                background = bg,
                onBackground = onSurface,
                surface = surface,
                onSurface = onSurface,
                surfaceVariant = hslToArgb(h, baseS * 0.28f, 0.91f),
                onSurfaceVariant = onSurfaceVariant,
                surfaceContainerLowest = 0xFFFFFFFF.toInt(),
                surfaceContainerLow = hslToArgb(h, baseS * 0.28f, 0.955f),
                surfaceContainer = hslToArgb(h, baseS * 0.30f, 0.93f),
                surfaceContainerHigh = hslToArgb(h, baseS * 0.30f, 0.90f),
                surfaceContainerHighest = hslToArgb(h, baseS * 0.32f, 0.87f),
                outline = hslToArgb(h, baseS * 0.22f, 0.52f),
                outlineVariant = hslToArgb(h, baseS * 0.28f, 0.82f),
                cardBorder = hslToArgb(h, baseS * 0.32f, 0.81f),
            )
        }
    }
}

/** Resolved Material 3 Expressive color scheme plus metadata for semantic BatteryTokens. */
data class ResolvedAppTheme(
    val scheme: ColorScheme,
    val dark: Boolean,
    val amoled: Boolean,
    val dynamic: Boolean,
    val cardBorder: Color,
)

/** Zero-permission, zero-polling reader combining Android Monet with WallpaperColors OEM fallback. */
object WallpaperPaletteReader {

    /** Reads live wallpaper seed colors via `WallpaperManager.getWallpaperColors(FLAG_SYSTEM)` (0 permissions). */
    fun readWallpaperSeeds(context: Context): Triple<Int, Int?, Int?>? = runCatching {
        val colors = WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            ?: return@runCatching null
        Triple(
            colors.primaryColor.toArgb(),
            colors.secondaryColor?.toArgb(),
            colors.tertiaryColor?.toArgb(),
        )
    }.getOrNull()

    /** Fast hash representing the active wallpaper + Monet + night-mode state to avoid redundant redraws. */
    fun wallpaperSignature(context: Context): Int {
        val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
        val monetAccent = runCatching { context.getColor(android.R.color.system_accent1_500) }.getOrDefault(0)
        val seeds = readWallpaperSeeds(context)
        var h = night
        h = 31 * h + monetAccent
        if (seeds != null) {
            h = 31 * h + seeds.first
            h = 31 * h + (seeds.second ?: 0)
            h = 31 * h + (seeds.third ?: 0)
        }
        return h
    }

    /** Resolves the effective Compose [ColorScheme] and surface tokens for the chosen [AppThemeMode]. */
    fun resolveScheme(
        context: Context,
        mode: AppThemeMode,
        systemDark: Boolean,
        amoledAmberScheme: ColorScheme,
    ): ResolvedAppTheme {
        if (mode == AppThemeMode.AMOLED_AMBER) {
            return ResolvedAppTheme(
                scheme = amoledAmberScheme,
                dark = true,
                amoled = true,
                dynamic = false,
                cardBorder = Color(0xFF26262C),
            )
        }

        val dark = when (mode) {
            AppThemeMode.DYNAMIC_AMOLED -> true
            AppThemeMode.EXPRESSIVE_LIGHT -> false
            AppThemeMode.DYNAMIC_SYSTEM -> systemDark
            AppThemeMode.AMOLED_AMBER -> true
        }
        val amoled = mode == AppThemeMode.DYNAMIC_AMOLED
        val seeds = readWallpaperSeeds(context)
        val monetScheme = if (Build.VERSION.SDK_INT >= 31) {
            runCatching {
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }.getOrNull()
        } else {
            null
        }

        val useSynthesized = monetScheme == null ||
            DynamicColorSynthesizer.shouldUseWallpaperOverride(monetScheme.primary.toArgb(), seeds?.first)

        if (useSynthesized && seeds != null) {
            val p = DynamicColorSynthesizer.synthesize(
                seedArgb = seeds.first,
                secondarySeedArgb = seeds.second,
                tertiarySeedArgb = seeds.third,
                dark = dark,
                amoled = amoled,
            )
            return ResolvedAppTheme(
                scheme = p.toColorScheme(dark),
                dark = dark,
                amoled = amoled,
                dynamic = true,
                cardBorder = Color(p.cardBorder),
            )
        }

        if (monetScheme != null) {
            val adjusted = if (amoled) {
                val baseDark = Color(0xFF060609)
                monetScheme.copy(
                    background = Color.Black,
                    surfaceContainerLowest = Color.Black,
                    surface = lerp(baseDark, monetScheme.surfaceContainerLow, 0.80f),
                    surfaceContainerLow = lerp(baseDark, monetScheme.surfaceContainerLow, 0.72f),
                    surfaceContainer = lerp(baseDark, monetScheme.surfaceContainer, 0.80f),
                    surfaceContainerHigh = lerp(baseDark, monetScheme.surfaceContainerHigh, 0.86f),
                    surfaceContainerHighest = lerp(baseDark, monetScheme.surfaceContainerHighest, 0.90f),
                )
            } else {
                monetScheme
            }
            val border = lerp(adjusted.outlineVariant, adjusted.primary, if (dark) 0.22f else 0.16f)
            return ResolvedAppTheme(
                scheme = adjusted,
                dark = dark,
                amoled = amoled,
                dynamic = true,
                cardBorder = border,
            )
        }

        val fallback = DynamicColorSynthesizer.synthesize(
            seedArgb = 0xFFFF7A00.toInt(),
            dark = dark,
            amoled = amoled,
        )
        return ResolvedAppTheme(
            scheme = fallback.toColorScheme(dark),
            dark = dark,
            amoled = amoled,
            dynamic = false,
            cardBorder = Color(fallback.cardBorder),
        )
    }

    private fun SynthesizedPalette.toColorScheme(dark: Boolean): ColorScheme = if (dark) {
        darkColorScheme(
            primary = Color(primary),
            onPrimary = Color(onPrimary),
            primaryContainer = Color(primaryContainer),
            onPrimaryContainer = Color(onPrimaryContainer),
            secondary = Color(secondary),
            onSecondary = Color(onSecondary),
            secondaryContainer = Color(secondaryContainer),
            onSecondaryContainer = Color(onSecondaryContainer),
            tertiary = Color(tertiary),
            onTertiary = Color(onTertiary),
            tertiaryContainer = Color(tertiaryContainer),
            onTertiaryContainer = Color(onTertiaryContainer),
            background = Color(background),
            onBackground = Color(onBackground),
            surface = Color(surface),
            onSurface = Color(onSurface),
            surfaceVariant = Color(surfaceVariant),
            onSurfaceVariant = Color(onSurfaceVariant),
            surfaceContainerLowest = Color(surfaceContainerLowest),
            surfaceContainerLow = Color(surfaceContainerLow),
            surfaceContainer = Color(surfaceContainer),
            surfaceContainerHigh = Color(surfaceContainerHigh),
            surfaceContainerHighest = Color(surfaceContainerHighest),
            outline = Color(outline),
            outlineVariant = Color(outlineVariant),
            error = Color(0xFFFF5A5F),
            onError = Color(0xFF3A0006),
            errorContainer = Color(0xFF3B1116),
            onErrorContainer = Color(0xFFFFDAD9),
        )
    } else {
        lightColorScheme(
            primary = Color(primary),
            onPrimary = Color(onPrimary),
            primaryContainer = Color(primaryContainer),
            onPrimaryContainer = Color(onPrimaryContainer),
            secondary = Color(secondary),
            onSecondary = Color(onSecondary),
            secondaryContainer = Color(secondaryContainer),
            onSecondaryContainer = Color(onSecondaryContainer),
            tertiary = Color(tertiary),
            onTertiary = Color(onTertiary),
            tertiaryContainer = Color(tertiaryContainer),
            onTertiaryContainer = Color(onTertiaryContainer),
            background = Color(background),
            onBackground = Color(onBackground),
            surface = Color(surface),
            onSurface = Color(onSurface),
            surfaceVariant = Color(surfaceVariant),
            onSurfaceVariant = Color(onSurfaceVariant),
            surfaceContainerLowest = Color(surfaceContainerLowest),
            surfaceContainerLow = Color(surfaceContainerLow),
            surfaceContainer = Color(surfaceContainer),
            surfaceContainerHigh = Color(surfaceContainerHigh),
            surfaceContainerHighest = Color(surfaceContainerHighest),
            outline = Color(outline),
            outlineVariant = Color(outlineVariant),
            error = Color(0xFFDC2626),
            onError = Color(0xFFFFFFFF),
            errorContainer = Color(0xFFFEE2E2),
            onErrorContainer = Color(0xFF450A0A),
        )
    }
}
