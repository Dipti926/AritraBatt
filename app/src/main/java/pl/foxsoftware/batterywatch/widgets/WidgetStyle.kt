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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Resolved Material 3 Expressive wallpaper-derived color palette (Android 12+ / API 31+).
 * Adapts automatically to the phone's current wallpaper colors and dark/light system theme.
 */
data class DynamicWidgetPalette(
    val isDark: Boolean,
    val surface: Int,
    val surfaceContainer: Int,
    val outline: Int,
    val primary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val secondary: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    val tertiary: Int,
    val tertiaryContainer: Int,
    val onTertiaryContainer: Int,
    val onSurface: Int,
    val onSurfaceVariant: Int,
    val subtleText: Int,
) {
    companion object {
        fun resolve(context: Context): DynamicWidgetPalette {
            val isDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            return if (isDark) {
                DynamicWidgetPalette(
                    isDark = true,
                    surface = context.getColor(android.R.color.system_neutral1_900),
                    surfaceContainer = context.getColor(android.R.color.system_neutral2_800),
                    outline = context.getColor(android.R.color.system_neutral2_600),
                    primary = context.getColor(android.R.color.system_accent1_200),
                    primaryContainer = context.getColor(android.R.color.system_accent1_700),
                    onPrimaryContainer = context.getColor(android.R.color.system_accent1_100),
                    secondary = context.getColor(android.R.color.system_accent2_200),
                    secondaryContainer = context.getColor(android.R.color.system_accent2_700),
                    onSecondaryContainer = context.getColor(android.R.color.system_accent2_100),
                    tertiary = context.getColor(android.R.color.system_accent3_200),
                    tertiaryContainer = context.getColor(android.R.color.system_accent3_700),
                    onTertiaryContainer = context.getColor(android.R.color.system_accent3_100),
                    onSurface = context.getColor(android.R.color.system_neutral1_50),
                    onSurfaceVariant = context.getColor(android.R.color.system_neutral2_200),
                    subtleText = context.getColor(android.R.color.system_neutral2_300),
                )
            } else {
                DynamicWidgetPalette(
                    isDark = false,
                    surface = context.getColor(android.R.color.system_neutral1_50),
                    surfaceContainer = context.getColor(android.R.color.system_neutral2_100),
                    outline = context.getColor(android.R.color.system_neutral2_300),
                    primary = context.getColor(android.R.color.system_accent1_600),
                    primaryContainer = context.getColor(android.R.color.system_accent1_100),
                    onPrimaryContainer = context.getColor(android.R.color.system_accent1_900),
                    secondary = context.getColor(android.R.color.system_accent2_600),
                    secondaryContainer = context.getColor(android.R.color.system_accent2_100),
                    onSecondaryContainer = context.getColor(android.R.color.system_accent2_900),
                    tertiary = context.getColor(android.R.color.system_accent3_600),
                    tertiaryContainer = context.getColor(android.R.color.system_accent3_100),
                    onTertiaryContainer = context.getColor(android.R.color.system_accent3_900),
                    onSurface = context.getColor(android.R.color.system_neutral1_900),
                    onSurfaceVariant = context.getColor(android.R.color.system_neutral2_700),
                    subtleText = context.getColor(android.R.color.system_neutral2_600),
                )
            }
        }
    }
}

/** Per-widget user customization saved in SharedPreferences (zero background cost). */
data class WidgetStyle(
    val bgOpacityPct: Int = DEFAULT_BG_OPACITY,
    val textColor: Int = DEFAULT_TEXT_COLOR,
    val accentColor: Int = DEFAULT_ACCENT_COLOR,
    val darkCardBase: Boolean = true,
    val useDynamicColor: Boolean = false,
) {
    /** Slightly muted secondary label color derived cleanly from [textColor]. */
    val mutedTextColor: Int
        get() = Color.argb(180, Color.red(textColor), Color.green(textColor), Color.blue(textColor))

    val subtleTextColor: Int
        get() = Color.argb(135, Color.red(textColor), Color.green(textColor), Color.blue(textColor))

    /** Translucent pill fill tinted with [accentColor]. */
    val accentPillBg: Int
        get() = Color.argb(42, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))

    /**
     * Resolves this style against the phone's live wallpaper colors when [useDynamicColor] is true;
     * otherwise returns this style untouched so existing customized widgets stay identical.
     */
    fun resolveDynamic(context: Context): ResolvedWidgetColors {
        if (!useDynamicColor) {
            val baseSurface = if (darkCardBase) Color.rgb(12, 12, 16) else Color.rgb(248, 248, 252)
            val baseContainer = if (darkCardBase) Color.rgb(28, 28, 34) else Color.rgb(232, 232, 240)
            val outline = if (darkCardBase) Color.rgb(255, 255, 255) else Color.rgb(0, 0, 0)
            val primaryContainer = Color.argb(46, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            return ResolvedWidgetColors(
                isDark = darkCardBase,
                bgOpacityPct = bgOpacityPct,
                surface = baseSurface,
                surfaceContainer = baseContainer,
                outline = outline,
                primary = accentColor,
                primaryContainer = primaryContainer,
                onPrimaryContainer = accentColor,
                secondary = accentColor,
                secondaryContainer = baseContainer,
                onSecondaryContainer = textColor,
                tertiary = Color.parseColor("#4DA3FF"),
                tertiaryContainer = baseContainer,
                onTertiaryContainer = textColor,
                onSurface = textColor,
                onSurfaceVariant = mutedTextColor,
                subtleText = subtleTextColor,
                trackColor = Color.argb(44, Color.red(textColor), Color.green(textColor), Color.blue(textColor)),
            )
        }
        val p = DynamicWidgetPalette.resolve(context)
        return ResolvedWidgetColors(
            isDark = p.isDark,
            bgOpacityPct = bgOpacityPct,
            surface = p.surface,
            surfaceContainer = p.surfaceContainer,
            outline = p.outline,
            primary = p.primary,
            primaryContainer = p.primaryContainer,
            onPrimaryContainer = p.onPrimaryContainer,
            secondary = p.secondary,
            secondaryContainer = p.secondaryContainer,
            onSecondaryContainer = p.onSecondaryContainer,
            tertiary = p.tertiary,
            tertiaryContainer = p.tertiaryContainer,
            onTertiaryContainer = p.onTertiaryContainer,
            onSurface = p.onSurface,
            onSurfaceVariant = p.onSurfaceVariant,
            subtleText = p.subtleText,
            trackColor = Color.argb(
                if (p.isDark) 62 else 46,
                Color.red(p.outline),
                Color.green(p.outline),
                Color.blue(p.outline),
            ),
        )
    }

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

/** Fully resolved ARGB palette ready to paint into RemoteViews and Bitmaps. */
data class ResolvedWidgetColors(
    val isDark: Boolean,
    val bgOpacityPct: Int,
    val surface: Int,
    val surfaceContainer: Int,
    val outline: Int,
    val primary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val secondary: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    val tertiary: Int,
    val tertiaryContainer: Int,
    val onTertiaryContainer: Int,
    val onSurface: Int,
    val onSurfaceVariant: Int,
    val subtleText: Int,
    val trackColor: Int,
)

/** SharedPreferences storage for per-widget opacity, text color, accent color, and dynamic wallpaper mode. */
object WidgetStyleStore {
    private const val PREFS = "widget_styles"

    fun load(context: Context, appWidgetId: Int, defaultDynamic: Boolean = false): WidgetStyle {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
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
            useDynamicColor = dynamic,
        )
    }

    fun save(context: Context, appWidgetId: Int, style: WidgetStyle) {
        val darkBase = luminance(style.textColor) > 0.45
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("opacity_$appWidgetId", style.bgOpacityPct.coerceIn(0, 100))
            .putInt("text_$appWidgetId", style.textColor)
            .putInt("accent_$appWidgetId", style.accentColor)
            .putBoolean("dark_$appWidgetId", darkBase)
            .putBoolean("dynamic_$appWidgetId", style.useDynamicColor)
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
}

/** Crisp anti-aliased Bitmap renderers for custom-opacity rounded widget cards, pills, bars, and the drain graph. */
object WidgetBitmapRenderer {

    /**
     * Renders a rounded card background matching the exact requested opacity (0%–100%).
     * Guarantees smooth alpha glass look across OriginOS 7, One UI, Pixel Launcher, and HyperOS.
     */
    fun renderCardBackground(
        style: WidgetStyle,
        widthPx: Int = 560,
        heightPx: Int = 220,
        cornerPx: Float = 42f,
    ): Bitmap {
        val baseColor = if (style.darkCardBase) Color.rgb(12, 12, 16) else Color.rgb(248, 248, 252)
        val borderBase = if (style.darkCardBase) Color.WHITE else Color.BLACK
        return renderTonalRoundedRect(
            fillColor = baseColor,
            strokeColor = borderBase,
            opacityPct = style.bgOpacityPct,
            widthPx = widthPx,
            heightPx = heightPx,
            cornerPx = cornerPx,
            strokeWidthPx = 2.5f,
            maxBorderAlpha = 58,
        )
    }

    /**
     * Renders a Material 3 Expressive wallpaper-dynamic rounded surface/pill/tile Bitmap
     * respecting exact glass opacity (`0%`–`100%`).
     */
    fun renderTonalRoundedRect(
        fillColor: Int,
        strokeColor: Int? = null,
        opacityPct: Int = 100,
        widthPx: Int = 560,
        heightPx: Int = 220,
        cornerPx: Float = 42f,
        strokeWidthPx: Float = 2.2f,
        maxBorderAlpha: Int = 78,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val alpha = (opacityPct.coerceIn(0, 100) * 255 / 100)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alpha, Color.red(fillColor), Color.green(fillColor), Color.blue(fillColor))
            this.style = Paint.Style.FILL
        }
        val inset = strokeWidthPx / 2f + 0.5f
        val rect = RectF(inset, inset, widthPx - inset, heightPx - inset)
        canvas.drawRoundRect(rect, cornerPx, cornerPx, fillPaint)

        if (strokeColor != null && alpha > 12) {
            val borderAlpha = ((alpha / 255f) * maxBorderAlpha).toInt().coerceIn(14, maxBorderAlpha)
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(borderAlpha, Color.red(strokeColor), Color.green(strokeColor), Color.blue(strokeColor))
                strokeWidth = strokeWidthPx
                this.style = Paint.Style.STROKE
            }
            canvas.drawRoundRect(rect, cornerPx, cornerPx, strokePaint)
        }
        return bmp
    }

    /** Renders a smooth pill-shaped horizontal progress bar for top draining apps. */
    fun renderProgressBar(
        fraction: Float,
        fillColor: Int,
        trackColor: Int,
        widthPx: Int = 420,
        heightPx: Int = 14,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val radius = heightPx / 2f

        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = trackColor
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(RectF(0f, 0f, widthPx.toFloat(), heightPx.toFloat()), radius, radius, trackPaint)

        val clamped = fraction.coerceIn(0f, 1f)
        if (clamped > 0.01f) {
            val fillWidth = (widthPx * clamped).coerceAtLeast(heightPx.toFloat())
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = fillColor
                style = Paint.Style.FILL
            }
            canvas.drawRoundRect(RectF(0f, 0f, fillWidth, heightPx.toFloat()), radius, radius, fillPaint)
        }
        return bmp
    }

    /** Renders a subtle Material Expressive circular battery-loss gauge ring next to the hero metric. */
    fun renderLossRing(
        remainingPct: Int,
        activeColor: Int,
        trackColor: Int,
        sizePx: Int = 96,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val stroke = sizePx * 0.14f
        val pad = stroke / 2f + 2f
        val rect = RectF(pad, pad, sizePx - pad, sizePx - pad)

        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = trackColor
            strokeWidth = stroke
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawArc(rect, -90f, 360f, false, trackPaint)

        val sweep = (remainingPct.coerceIn(0, 100) / 100f) * 360f
        if (sweep > 1f) {
            val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = activeColor
                strokeWidth = stroke
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
            }
            canvas.drawArc(rect, -90f, sweep, false, activePaint)
        }
        return bmp
    }

    /**
     * Renders a crisp battery-drain line + gradient-area graph since last unplugged into a Bitmap.
     */
    fun renderDrainGraph(
        points: List<Pair<Long, Int>>,
        style: WidgetStyle,
        widthPx: Int = 680,
        heightPx: Int = 180,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val padL = 46f
        val padR = 16f
        val padT = 16f
        val padB = 30f
        val chartW = widthPx - padL - padR
        val chartH = heightPx - padT - padB

        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(38, Color.red(style.textColor), Color.green(style.textColor), Color.blue(style.textColor))
            strokeWidth = 1.5f
            pathEffect = DashPathEffect(floatArrayOf(6f, 6f), 0f)
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(150, Color.red(style.textColor), Color.green(style.textColor), Color.blue(style.textColor))
            textSize = 18f
        }

        // Fixed clean Y-axis scale (0–100% or zoomed to min-5..100 for readability).
        val minVal = ((points.minOfOrNull { it.second } ?: 0) - 5).coerceIn(0, 80)
        val maxVal = ((points.maxOfOrNull { it.second } ?: 100) + 2).coerceIn(minVal + 20, 100)
        val spanY = (maxVal - minVal).coerceAtLeast(10).toFloat()

        listOf(maxVal, (maxVal + minVal) / 2, minVal).forEach { yVal ->
            val y = padT + chartH * (1f - (yVal - minVal) / spanY)
            canvas.drawLine(padL, y, widthPx - padR, y, gridPaint)
            canvas.drawText("$yVal%", 4f, y + 6f, labelPaint)
        }

        if (points.size < 2) {
            val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = style.mutedTextColor
                textSize = 21f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("Collecting discharge curve since unplug…", padL + chartW / 2f, padT + chartH / 2f, emptyPaint)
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

        val r = Color.red(style.accentColor)
        val g = Color.green(style.accentColor)
        val b = Color.blue(style.accentColor)
        val areaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, padT, 0f, padT + chartH,
                Color.argb(92, r, g, b),
                Color.argb(6, r, g, b),
                Shader.TileMode.CLAMP,
            )
            this.style = Paint.Style.FILL
        }
        canvas.drawPath(areaPath, areaPaint)

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = style.accentColor
            strokeWidth = 4.5f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.style = Paint.Style.STROKE
        }
        canvas.drawPath(linePath, linePaint)

        // Glowing endpoint dot
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(85, r, g, b)
            this.style = Paint.Style.FILL
        }
        canvas.drawCircle(lastX, lastY, 12f, glowPaint)
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = style.accentColor
            this.style = Paint.Style.FILL
        }
        canvas.drawCircle(lastX, lastY, 6f, dotPaint)
        val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            this.style = Paint.Style.FILL
        }
        canvas.drawCircle(lastX, lastY, 2.5f, corePaint)

        // Start & end time labels
        val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
        labelPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(fmt.format(Date(tMin)), padL, heightPx - 6f, labelPaint)
        labelPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(fmt.format(Date(tMax)), widthPx - padR, heightPx - 6f, labelPaint)

        // Subtle drop delta caption when meaningful
        val drop = points.first().second - points.last().second
        if (abs(drop) >= 1) {
            labelPaint.textAlign = Paint.Align.CENTER
            val sign = if (drop > 0) "−" else "+"
            canvas.drawText("$sign${abs(drop)}% since unplug", padL + chartW / 2f, heightPx - 6f, labelPaint)
        }

        return bmp
    }

    /** Renders a crisp tinted refresh icon Bitmap matching the active dynamic/custom accent color. */
    fun renderRefreshIcon(tintColor: Int, sizePx: Int = 56): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = sizePx / 2f
        val cy = sizePx / 2f
        val r = sizePx * 0.32f
        val stroke = sizePx * 0.1f

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tintColor
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val oval = RectF(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(oval, -35f, 285f, false, paint)

        val arrow = Path().apply {
            val tipX = cx + r * 0.85f
            val tipY = cy - r * 0.52f
            moveTo(tipX - sizePx * 0.16f, tipY + sizePx * 0.02f)
            lineTo(tipX + sizePx * 0.05f, tipY + sizePx * 0.05f)
            lineTo(tipX + sizePx * 0.01f, tipY - sizePx * 0.16f)
        }
        canvas.drawPath(arrow, paint)
        return bmp
    }
}
