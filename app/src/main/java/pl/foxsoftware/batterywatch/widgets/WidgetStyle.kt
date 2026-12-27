package pl.foxsoftware.batterywatch.widgets

import android.content.Context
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

/** Per-widget user customization saved in SharedPreferences (zero background cost). */
data class WidgetStyle(
    val bgOpacityPct: Int = DEFAULT_BG_OPACITY,
    val textColor: Int = DEFAULT_TEXT_COLOR,
    val accentColor: Int = DEFAULT_ACCENT_COLOR,
    val darkCardBase: Boolean = true,
    val useDynamicColors: Boolean = false,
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

/** Resolved Material 3 Expressive wallpaper-derived color palette (Android 12+ dynamic color). */
data class DynamicWidgetPalette(
    val cardBg: Int,
    val surfaceContainer: Int,
    val onSurface: Int,
    val onSurfaceMuted: Int,
    val primaryAccent: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    val isDark: Boolean,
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
            useDynamicColors = dynamic,
        )
    }

    fun save(context: Context, appWidgetId: Int, style: WidgetStyle) {
        val darkBase = luminance(style.textColor) > 0.45
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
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

    /** Reads live Material You wallpaper colors from the system theme (minSdk = 31 / Android 12+). */
    fun resolveDynamicPalette(context: Context): DynamicWidgetPalette {
        val uiMode = context.resources.configuration.uiMode
        val isDark = (uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        fun sys(resId: Int, fallbackHex: String): Int =
            runCatching { context.getColor(resId) }.getOrElse { Color.parseColor(fallbackHex) }

        return if (isDark) {
            DynamicWidgetPalette(
                cardBg = sys(android.R.color.system_neutral1_900, "#141418"),
                surfaceContainer = sys(android.R.color.system_neutral2_800, "#23232A"),
                onSurface = sys(android.R.color.system_neutral1_50, "#F4F4F6"),
                onSurfaceMuted = sys(android.R.color.system_neutral2_200, "#C4C4D0"),
                primaryAccent = sys(android.R.color.system_accent1_200, "#FFCC80"),
                primaryContainer = sys(android.R.color.system_accent1_700, "#5A3800"),
                onPrimaryContainer = sys(android.R.color.system_accent1_100, "#FFE8C4"),
                secondaryContainer = sys(android.R.color.system_accent2_800, "#263238"),
                onSecondaryContainer = sys(android.R.color.system_accent2_100, "#DCE7EC"),
                isDark = true,
            )
        } else {
            DynamicWidgetPalette(
                cardBg = sys(android.R.color.system_neutral1_50, "#F7F7FA"),
                surfaceContainer = sys(android.R.color.system_neutral2_100, "#E7E7EE"),
                onSurface = sys(android.R.color.system_neutral1_900, "#18181D"),
                onSurfaceMuted = sys(android.R.color.system_neutral2_700, "#4B4C56"),
                primaryAccent = sys(android.R.color.system_accent1_600, "#B85D00"),
                primaryContainer = sys(android.R.color.system_accent1_100, "#FFE0B2"),
                onPrimaryContainer = sys(android.R.color.system_accent1_900, "#2E1500"),
                secondaryContainer = sys(android.R.color.system_accent2_100, "#DCE7EC"),
                onSecondaryContainer = sys(android.R.color.system_accent2_800, "#1C2A30"),
                isDark = false,
            )
        }
    }
}

/** Crisp anti-aliased Bitmap renderers for custom-opacity rounded widget cards and the drain graph. */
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
        overrideBaseColor: Int? = null,
        isDarkOverride: Boolean? = null,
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
        val rect = RectF(1.5f, 1.5f, widthPx - 1.5f, heightPx - 1.5f)
        canvas.drawRoundRect(rect, cornerPx, cornerPx, fillPaint)

        // Subtle glass rim outline (stays crisp even at low opacity; invisible at 0%).
        if (alpha > 12) {
            val borderAlpha = ((alpha / 255f) * 56).toInt().coerceIn(14, 62)
            val borderColor = if (isDark) {
                Color.argb(borderAlpha, 255, 255, 255)
            } else {
                Color.argb(borderAlpha, 0, 0, 0)
            }
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = borderColor
                strokeWidth = 2.5f
                this.style = Paint.Style.STROKE
            }
            canvas.drawRoundRect(rect, cornerPx, cornerPx, strokePaint)
        }
        return bmp
    }

    /** Renders a smooth tonal pill / rounded tile surface respecting Material You dynamic colors + opacity. */
    fun renderTonalSurface(
        color: Int,
        opacityPct: Int = 92,
        widthPx: Int = 300,
        heightPx: Int = 100,
        cornerPx: Float = 28f,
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
}
