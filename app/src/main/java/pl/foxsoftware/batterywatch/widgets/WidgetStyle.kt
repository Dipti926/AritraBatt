package pl.foxsoftware.batterywatch.widgets

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import pl.foxsoftware.batterywatch.ui.DynamicColorSynthesizer
import pl.foxsoftware.batterywatch.ui.WallpaperPaletteReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** Per-widget user customization saved in SharedPreferences (zero background cost). */
data class WidgetStyle(
    val bgOpacityPct: Int = DEFAULT_BG_OPACITY,
    val textColor: Int = DEFAULT_TEXT_COLOR,
    val accentColor: Int = DEFAULT_ACCENT_COLOR,
    val darkCardBase: Boolean = true,
    val useDynamicColors: Boolean = true,
) {
    /** Slightly muted secondary label color derived cleanly from [textColor]. */
    val mutedTextColor: Int
        get() = Color.argb(180, Color.red(textColor), Color.green(textColor), Color.blue(textColor))

    val subtleTextColor: Int
        get() = Color.argb(135, Color.red(textColor), Color.green(textColor), Color.blue(textColor))

    /** Translucent pill fill tinted with [accentColor]. */
    val accentPillBg: Int
        get() = Color.argb(42, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))

    companion object {
        const val DEFAULT_BG_OPACITY = 92
        val DEFAULT_TEXT_COLOR = Color.parseColor("#FFFFFF")
        val DEFAULT_ACCENT_COLOR = Color.parseColor("#FF9F0A")

        val TEXT_PALETTE = listOf(
            "White" to Color.parseColor("#FFFFFF"),
            "Amber" to Color.parseColor("#FFBE55"),
            "Mint" to Color.parseColor("#6EE7B7"),
            "Sky" to Color.parseColor("#7CC4FF"),
            "Rose" to Color.parseColor("#FF8FA3"),
            "Charcoal" to Color.parseColor("#141418"),
        )

        val ACCENT_PALETTE = listOf(
            "Amber" to Color.parseColor("#FF9F0A"),
            "Green" to Color.parseColor("#30D158"),
            "Blue" to Color.parseColor("#4DA3FF"),
            "Coral" to Color.parseColor("#FF5A5F"),
            "Violet" to Color.parseColor("#BF5AF2"),
        )
    }
}

/** Resolved Material 3 Expressive wallpaper-derived color palette (Android 12+ dynamic color + OEM fallback). */
data class DynamicWidgetPalette(
    val cardBg: Int,
    val cardBorder: Int,
    val surfaceContainer: Int,
    val onSurface: Int,
    val onSurfaceMuted: Int,
    val primaryAccent: Int,
    val tertiaryAccent: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    val isDark: Boolean,
)

/** Effective resolved colors shared across all 5 widget providers and [WidgetConfigActivity]. */
data class ResolvedWidgetColors(
    val cardBase: Int?,
    val cardBorder: Int?,
    val isDark: Boolean,
    val fg: Int,
    val fgMuted: Int,
    val fgSubtle: Int,
    val accent: Int,
    val tertiaryAccent: Int,
    val heroPillBg: Int,
    val heroPillFg: Int,
    val tileBg: Int,
    val secPillBg: Int,
    val secPillFg: Int,
) {
    /** Semantic green with readable contrast on dark or light widget surfaces. */
    val goodColor: Int get() = if (isDark) Color.parseColor("#4ADE80") else Color.parseColor("#15803D")

    /** Semantic amber/warning with readable contrast on dark or light widget surfaces. */
    val warningColor: Int get() = if (isDark) Color.parseColor("#FBBF24") else Color.parseColor("#B45309")

    /** Semantic red/danger with readable contrast on dark or light widget surfaces. */
    val dangerColor: Int get() = if (isDark) Color.parseColor("#FF5A5F") else Color.parseColor("#DC2626")
}

/** SharedPreferences storage for per-widget opacity, text color, accent color, and dynamic wallpaper mode. */
object WidgetStyleStore {
    private const val PREFS = "widget_styles"
    private const val KEY_MIGRATED_V230 = "v230_dynamic_migrated"

    fun load(context: Context, appWidgetId: Int, defaultDynamic: Boolean = true): WidgetStyle {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!sp.getBoolean(KEY_MIGRATED_V230, false)) {
            val edit = sp.edit()
            val existingIds = sp.all.keys.mapNotNull { key ->
                val idx = key.lastIndexOf('_')
                if (idx > 0) key.substring(idx + 1).toIntOrNull() else null
            }.toSet()
            existingIds.forEach { id -> edit.putBoolean("dynamic_$id", true) }
            edit.putBoolean(KEY_MIGRATED_V230, true).apply()
        }
        val opacity = sp.getInt("opacity_$appWidgetId", WidgetStyle.DEFAULT_BG_OPACITY).coerceIn(0, 100)
        val text = sp.getInt("text_$appWidgetId", WidgetStyle.DEFAULT_TEXT_COLOR)
        val accent = sp.getInt("accent_$appWidgetId", WidgetStyle.DEFAULT_ACCENT_COLOR)
        val darkBase = sp.getBoolean("dark_$appWidgetId", luminance(text) > 0.45)
        val dynamic = sp.getBoolean("dynamic_$appWidgetId", defaultDynamic)
        return WidgetStyle(
            bgOpacityPct = opacity,
            textColor = text,
            accentColor = accent,
            darkCardBase = darkBase,
            useDynamicColors = dynamic,
        )
    }

    fun save(context: Context, appWidgetId: Int, style: WidgetStyle) {
        val darkBase = luminance(style.textColor) > 0.45
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_MIGRATED_V230, true)
            .putInt("opacity_$appWidgetId", style.bgOpacityPct.coerceIn(0, 100))
            .putInt("text_$appWidgetId", style.textColor)
            .putInt("accent_$appWidgetId", style.accentColor)
            .putBoolean("dark_$appWidgetId", darkBase)
            .putBoolean("dynamic_$appWidgetId", style.useDynamicColors)
            .apply()
    }

    fun delete(context: Context, appWidgetId: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove("opacity_$appWidgetId")
            .remove("text_$appWidgetId")
            .remove("accent_$appWidgetId")
            .remove("dark_$appWidgetId")
            .remove("dynamic_$appWidgetId")
            .apply()
    }

    fun luminance(color: Int): Double =
        (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0

    private fun blendArgb(c1: Int, c2: Int, fraction: Float): Int {
        val t = fraction.coerceIn(0f, 1f)
        val r = (Color.red(c1) + (Color.red(c2) - Color.red(c1)) * t).toInt().coerceIn(0, 255)
        val g = (Color.green(c1) + (Color.green(c2) - Color.green(c1)) * t).toInt().coerceIn(0, 255)
        val b = (Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * t).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    /**
     * Reads live wallpaper colors combining Android 12+ system Monet with zero-permission
     * `WallpaperManager.getWallpaperColors(FLAG_SYSTEM)` fallback for OEM ROMs (OriginOS/HyperOS).
     */
    fun resolveDynamicPalette(context: Context): DynamicWidgetPalette {
        val uiMode = context.resources.configuration.uiMode
        val isDark = (uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        fun sys(resId: Int, fallbackHex: String): Int =
            runCatching { context.getColor(resId) }.getOrElse { Color.parseColor(fallbackHex) }

        val monetPrimary = if (isDark) {
            sys(android.R.color.system_accent1_200, "#FFCC80")
        } else {
            sys(android.R.color.system_accent1_600, "#B85D00")
        }
        val seeds = WallpaperPaletteReader.readWallpaperSeeds(context)
        if (seeds != null && DynamicColorSynthesizer.shouldUseWallpaperOverride(monetPrimary, seeds.first)) {
            val p = DynamicColorSynthesizer.synthesize(
                seedArgb = seeds.first,
                secondarySeedArgb = seeds.second,
                tertiarySeedArgb = seeds.third,
                dark = isDark,
                amoled = false,
            )
            return DynamicWidgetPalette(
                cardBg = p.surfaceContainerLow,
                cardBorder = p.cardBorder,
                surfaceContainer = p.surfaceContainerHigh,
                onSurface = p.onSurface,
                onSurfaceMuted = p.onSurfaceVariant,
                primaryAccent = p.primary,
                tertiaryAccent = p.tertiary,
                primaryContainer = p.primaryContainer,
                onPrimaryContainer = p.onPrimaryContainer,
                secondaryContainer = p.secondaryContainer,
                onSecondaryContainer = p.onSecondaryContainer,
                isDark = isDark,
            )
        }

        return if (isDark) {
            val cardBg = sys(android.R.color.system_neutral1_900, "#141418")
            val surface = sys(android.R.color.system_neutral2_800, "#23232A")
            val border = blendArgb(sys(android.R.color.system_neutral2_700, "#383844"), monetPrimary, 0.28f)
            DynamicWidgetPalette(
                cardBg = cardBg,
                cardBorder = border,
                surfaceContainer = surface,
                onSurface = sys(android.R.color.system_neutral1_50, "#F4F4F6"),
                onSurfaceMuted = sys(android.R.color.system_neutral2_200, "#C4C4D0"),
                primaryAccent = monetPrimary,
                tertiaryAccent = sys(android.R.color.system_accent3_200, "#A8C7FA"),
                primaryContainer = sys(android.R.color.system_accent1_700, "#5A3800"),
                onPrimaryContainer = sys(android.R.color.system_accent1_100, "#FFE8C4"),
                secondaryContainer = sys(android.R.color.system_accent2_800, "#263238"),
                onSecondaryContainer = sys(android.R.color.system_accent2_100, "#DCE7EC"),
                isDark = true,
            )
        } else {
            val cardBg = sys(android.R.color.system_neutral1_50, "#F7F7FA")
            val surface = sys(android.R.color.system_neutral2_100, "#E7E7EE")
            val border = blendArgb(sys(android.R.color.system_neutral2_200, "#CBCBD6"), monetPrimary, 0.22f)
            DynamicWidgetPalette(
                cardBg = cardBg,
                cardBorder = border,
                surfaceContainer = surface,
                onSurface = sys(android.R.color.system_neutral1_900, "#18181D"),
                onSurfaceMuted = sys(android.R.color.system_neutral2_700, "#4B4C56"),
                primaryAccent = monetPrimary,
                tertiaryAccent = sys(android.R.color.system_accent3_600, "#3B66A8"),
                primaryContainer = sys(android.R.color.system_accent1_100, "#FFE0B2"),
                onPrimaryContainer = sys(android.R.color.system_accent1_900, "#2E1500"),
                secondaryContainer = sys(android.R.color.system_accent2_100, "#DCE7EC"),
                onSecondaryContainer = sys(android.R.color.system_accent2_800, "#1C2A30"),
                isDark = false,
            )
        }
    }

    /** Resolves final widget colors for either dynamic wallpaper mode or manual custom colors. */
    fun resolveEffectiveColors(style: WidgetStyle, dyn: DynamicWidgetPalette): ResolvedWidgetColors {
        if (style.useDynamicColors) {
            val subtle = Color.argb(
                172,
                Color.red(dyn.onSurfaceMuted),
                Color.green(dyn.onSurfaceMuted),
                Color.blue(dyn.onSurfaceMuted),
            )
            return ResolvedWidgetColors(
                cardBase = dyn.cardBg,
                cardBorder = dyn.cardBorder,
                isDark = dyn.isDark,
                fg = dyn.onSurface,
                fgMuted = dyn.onSurfaceMuted,
                fgSubtle = subtle,
                accent = dyn.primaryAccent,
                tertiaryAccent = dyn.tertiaryAccent,
                heroPillBg = dyn.primaryContainer,
                heroPillFg = dyn.onPrimaryContainer,
                tileBg = dyn.surfaceContainer,
                secPillBg = dyn.secondaryContainer,
                secPillFg = dyn.onSecondaryContainer,
            )
        }
        val isDark = style.darkCardBase
        val tile = if (isDark) 0xFF1A1A22.toInt() else 0xFFE6E6EE.toInt()
        return ResolvedWidgetColors(
            cardBase = null,
            cardBorder = null,
            isDark = isDark,
            fg = style.textColor,
            fgMuted = style.mutedTextColor,
            fgSubtle = style.subtleTextColor,
            accent = style.accentColor,
            tertiaryAccent = Color.parseColor("#4DA3FF"),
            heroPillBg = Color.rgb(
                ((Color.red(style.accentColor) * 0.22f) + (if (isDark) 18f else 230f) * 0.78f).toInt().coerceIn(0, 255),
                ((Color.green(style.accentColor) * 0.22f) + (if (isDark) 18f else 230f) * 0.78f).toInt().coerceIn(0, 255),
                ((Color.blue(style.accentColor) * 0.22f) + (if (isDark) 22f else 236f) * 0.78f).toInt().coerceIn(0, 255),
            ),
            heroPillFg = style.accentColor,
            tileBg = tile,
            secPillBg = tile,
            secPillFg = style.textColor,
        )
    }
}

/** Crisp anti-aliased compact Bitmap renderers staying well under Android 17 RemoteViews memory limits. */
object WidgetBitmapRenderer {

    /**
     * Renders a rounded card background matching the exact requested opacity (0%–100%).
     * Guarantees smooth alpha glass look across OriginOS 7, One UI, Pixel Launcher, and HyperOS.
     */
    fun renderCardBackground(
        style: WidgetStyle,
        widthPx: Int = 440,
        heightPx: Int = 210,
        cornerPx: Float = 36f,
        overrideBaseColor: Int? = null,
        isDarkOverride: Boolean? = null,
        overrideBorderColor: Int? = null,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val alpha = (style.bgOpacityPct.coerceIn(0, 100) * 255 / 100)
        val isDark = isDarkOverride ?: style.darkCardBase
        val baseColor = overrideBaseColor ?: if (isDark) Color.rgb(12, 12, 16) else Color.rgb(248, 248, 252)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alpha, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
            this.style = Paint.Style.FILL
        }
        val rect = RectF(1.25f, 1.25f, widthPx - 1.25f, heightPx - 1.25f)
        canvas.drawRoundRect(rect, cornerPx, cornerPx, fillPaint)

        // Subtle wallpaper-tinted glass rim outline (invisible at 0% opacity).
        if (alpha > 12) {
            val borderAlpha = ((alpha / 255f) * (if (overrideBorderColor != null) 115 else 56)).toInt().coerceIn(14, 120)
            val borderColor = if (overrideBorderColor != null) {
                Color.argb(
                    borderAlpha,
                    Color.red(overrideBorderColor),
                    Color.green(overrideBorderColor),
                    Color.blue(overrideBorderColor),
                )
            } else if (isDark) {
                Color.argb(borderAlpha, 255, 255, 255)
            } else {
                Color.argb(borderAlpha, 0, 0, 0)
            }
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = borderColor
                strokeWidth = 2f
                this.style = Paint.Style.STROKE
            }
            canvas.drawRoundRect(rect, cornerPx, cornerPx, strokePaint)
        }
        return bmp
    }

    /** Renders a smooth tonal pill / rounded tile surface respecting dynamic wallpaper colors + opacity. */
    fun renderTonalSurface(
        color: Int,
        opacityPct: Int = 92,
        widthPx: Int = 180,
        heightPx: Int = 72,
        cornerPx: Float = 20f,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val a = ((opacityPct.coerceIn(0, 100) * 0.88f) * 255 / 100).toInt().coerceIn(0, 255)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
            this.style = Paint.Style.FILL
        }
        canvas.drawRoundRect(RectF(0f, 0f, widthPx.toFloat(), heightPx.toFloat()), cornerPx, cornerPx, paint)
        return bmp
    }

    /** Renders a crisp tinted refresh icon bitmap (avoids non-remotable `setBackgroundTintList` / filter issues). */
    fun renderRefreshIcon(tintColor: Int, sizePx: Int = 48): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val scale = sizePx / 24f
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tintColor
            style = Paint.Style.STROKE
            strokeWidth = 2.3f * scale
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val oval = RectF(5f * scale, 5f * scale, 19f * scale, 19f * scale)
        canvas.drawArc(oval, -20f, 300f, false, stroke)
        val arrow = Path().apply {
            moveTo(15.2f * scale, 5.2f * scale)
            lineTo(19.6f * scale, 5.2f * scale)
            lineTo(19.6f * scale, 9.6f * scale)
            close()
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tintColor
            style = Paint.Style.FILL
        }
        canvas.drawPath(arrow, fill)
        return bmp
    }

    /** Renders a crisp battery-drain line + gradient-area graph since last unplugged into a compact Bitmap. */
    fun renderDrainGraph(
        points: List<Pair<Long, Int>>,
        style: WidgetStyle,
        widthPx: Int = 420,
        heightPx: Int = 112,
        textColorOverride: Int = style.textColor,
        mutedTextColorOverride: Int = style.mutedTextColor,
        accentColorOverride: Int = style.accentColor,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val s = (widthPx / 640f).coerceIn(0.62f, 1.15f)

        val padL = 44f * s
        val padR = 14f * s
        val padT = 14f * s
        val padB = 26f * s
        val chartW = widthPx - padL - padR
        val chartH = heightPx - padT - padB

        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(40, Color.red(textColorOverride), Color.green(textColorOverride), Color.blue(textColorOverride))
            strokeWidth = 1.4f * s
            pathEffect = DashPathEffect(floatArrayOf(6f * s, 6f * s), 0f)
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(170, Color.red(textColorOverride), Color.green(textColorOverride), Color.blue(textColorOverride))
            textSize = 18f * s
        }

        val minVal = ((points.minOfOrNull { it.second } ?: 0) - 5).coerceIn(0, 80)
        val maxVal = ((points.maxOfOrNull { it.second } ?: 100) + 2).coerceIn(minVal + 20, 100)
        val spanY = (maxVal - minVal).coerceAtLeast(10).toFloat()

        listOf(maxVal, (maxVal + minVal) / 2, minVal).forEach { yVal ->
            val y = padT + chartH * (1f - (yVal - minVal) / spanY)
            canvas.drawLine(padL, y, widthPx - padR, y, gridPaint)
            canvas.drawText("$yVal%", 3f * s, y + 6f * s, labelPaint)
        }

        if (points.size < 2) {
            val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = mutedTextColorOverride
                textSize = 20f * s
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("Collecting discharge curve…", padL + chartW / 2f, padT + chartH / 2f, emptyPaint)
            return bmp
        }

        val tMin = points.first().first
        val tMax = points.last().first.coerceAtLeast(tMin + 60_000L)
        val spanT = (tMax - tMin).toFloat()

        fun xOf(t: Long) = padL + chartW * ((t - tMin) / spanT)
        fun yOf(pct: Int) = padT + chartH * (1f - ((pct - minVal) / spanY).coerceIn(0f, 1f))

        val linePath = Path()
        val areaPath = Path()
        points.forEachIndexed { idx, (t, pct) ->
            val x = xOf(t)
            val y = yOf(pct)
            if (idx == 0) {
                linePath.moveTo(x, y)
                areaPath.moveTo(x, padT + chartH)
                areaPath.lineTo(x, y)
            } else {
                val prev = points[idx - 1]
                val cx = (xOf(prev.first) + x) / 2f
                val py = yOf(prev.second)
                linePath.cubicTo(cx, py, cx, y, x, y)
                areaPath.cubicTo(cx, py, cx, y, x, y)
            }
        }
        val lastX = xOf(points.last().first)
        val lastY = yOf(points.last().second)
        areaPath.lineTo(lastX, padT + chartH)
        areaPath.close()

        val r = Color.red(accentColorOverride)
        val g = Color.green(accentColorOverride)
        val b = Color.blue(accentColorOverride)
        val areaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, padT, 0f, padT + chartH,
                Color.argb(96, r, g, b),
                Color.argb(6, r, g, b),
                Shader.TileMode.CLAMP,
            )
            this.style = Paint.Style.FILL
        }
        canvas.drawPath(areaPath, areaPaint)

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColorOverride
            strokeWidth = 4.5f * s
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.style = Paint.Style.STROKE
        }
        canvas.drawPath(linePath, linePaint)

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(88, r, g, b)
            this.style = Paint.Style.FILL
        }
        canvas.drawCircle(lastX, lastY, 11f * s, glowPaint)
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColorOverride
            this.style = Paint.Style.FILL
        }
        canvas.drawCircle(lastX, lastY, 5.8f * s, dotPaint)
        val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (WidgetStyleStore.luminance(accentColorOverride) > 0.55) Color.BLACK else Color.WHITE
            this.style = Paint.Style.FILL
        }
        canvas.drawCircle(lastX, lastY, 2.3f * s, corePaint)

        val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
        labelPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(fmt.format(Date(tMin)), padL, heightPx - 5f * s, labelPaint)
        labelPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(fmt.format(Date(tMax)), widthPx - padR, heightPx - 5f * s, labelPaint)

        val drop = points.first().second - points.last().second
        if (abs(drop) >= 1) {
            labelPaint.textAlign = Paint.Align.CENTER
            val sign = if (drop > 0) "−" else "+"
            canvas.drawText("$sign${abs(drop)}% since unplug", padL + chartW / 2f, heightPx - 5f * s, labelPaint)
        }

        return bmp
    }
}
