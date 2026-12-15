package com.lifetrack.app.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min

enum class WidgetTheme(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }
enum class WidgetBackground(val label: String) { SOLID("Solid"), TRANSLUCENT("See-through") }
enum class WidgetLayout(val label: String) { DETAILED("Detailed"), COMPACT("Compact") }

/** Accent colours offered in the widget settings. */
val widgetAccents = listOf(
    "Indigo" to 0xFF4F46E5.toInt(), "Teal" to 0xFF0D9488.toInt(), "Rose" to 0xFFE11D48.toInt(),
    "Amber" to 0xFFD97706.toInt(), "Violet" to 0xFF7C3AED.toInt(), "Emerald" to 0xFF059669.toInt()
)

/** Per-widget settings, saved separately for every widget instance (keyed by its appWidgetId). */
data class WidgetConfig(
    val theme: WidgetTheme = WidgetTheme.SYSTEM,
    val accent: Int = widgetAccents[0].second,
    val background: WidgetBackground = WidgetBackground.SOLID,
    val layout: WidgetLayout = WidgetLayout.DETAILED,
    /** Habit widget: which habits to show (empty = all of today's habits). */
    val habitIds: Set<Long> = emptySet(),
    /** Study widget: subject the Start button studies (null = general study). */
    val courseId: Long? = null,
    val showStudy: Boolean = true,
    val showStreak: Boolean = true
)

object WidgetPrefs {
    private const val FILE = "widget_prefs"
    private fun p(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(context: Context, id: Int): WidgetConfig {
        val p = p(context)
        fun <E : Enum<E>> e(key: String, values: Array<E>, d: E) = values.firstOrNull { it.name == p.getString("w${id}_$key", null) } ?: d
        return WidgetConfig(
            theme = e("theme", WidgetTheme.entries.toTypedArray(), WidgetTheme.SYSTEM),
            accent = p.getInt("w${id}_accent", widgetAccents[0].second),
            background = e("bg", WidgetBackground.entries.toTypedArray(), WidgetBackground.SOLID),
            layout = e("layout", WidgetLayout.entries.toTypedArray(), WidgetLayout.DETAILED),
            habitIds = p.getString("w${id}_habits", "")!!.split(',').mapNotNull { it.toLongOrNull() }.toSet(),
            courseId = p.getLong("w${id}_course", -1).takeIf { it > 0 },
            showStudy = p.getBoolean("w${id}_study", true),
            showStreak = p.getBoolean("w${id}_streak", true)
        )
    }

    fun save(context: Context, id: Int, c: WidgetConfig) {
        p(context).edit()
            .putString("w${id}_theme", c.theme.name).putInt("w${id}_accent", c.accent)
            .putString("w${id}_bg", c.background.name).putString("w${id}_layout", c.layout.name)
            .putString("w${id}_habits", c.habitIds.joinToString(","))
            .putLong("w${id}_course", c.courseId ?: -1)
            .putBoolean("w${id}_study", c.showStudy).putBoolean("w${id}_streak", c.showStreak)
            .apply()
    }

    fun delete(context: Context, ids: IntArray) {
        val e = p(context).edit()
        val all = p(context).all.keys
        ids.forEach { id -> all.filter { it.startsWith("w${id}_") }.forEach(e::remove) }
        e.apply()
    }
}

/** Colours for one widget, from its theme, accent and background settings. */
data class WidgetColors(val surface: Int, val surfaceAlpha: Int, val onSurface: Int, val muted: Int, val accent: Int, val track: Int, val soft: Int, val danger: Int, val success: Int, val dark: Boolean) {
    companion object {
        fun of(context: Context, cfg: WidgetConfig): WidgetColors {
            val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val dark = when (cfg.theme) { WidgetTheme.SYSTEM -> night; WidgetTheme.DARK -> true; WidgetTheme.LIGHT -> false }
            val alpha = if (cfg.background == WidgetBackground.TRANSLUCENT) 150 else 255
            return if (dark) WidgetColors(
                0xFF15171E.toInt(), alpha, 0xFFF3F4F6.toInt(), 0xFF9CA3AF.toInt(), lighten(cfg.accent, 0.25f),
                0x33FFFFFF, mix(lighten(cfg.accent, 0.25f), 0xFF15171E.toInt(), 0.22f), 0xFFF87171.toInt(), 0xFF34D399.toInt(), true
            ) else WidgetColors(
                0xFFFFFFFF.toInt(), alpha, 0xFF111827.toInt(), 0xFF6B7280.toInt(), cfg.accent,
                withAlpha(cfg.accent, 0x26), mix(cfg.accent, 0xFFFFFFFF.toInt(), 0.12f), 0xFFDC2626.toInt(), 0xFF059669.toInt(), false
            )
        }
        /** Opaque colour: [f] of [a] over [b] (tinted drawables need opaque colours). */
        fun mix(a: Int, b: Int, f: Float): Int {
            fun ch(x: Int, y: Int) = (x * f + y * (1 - f)).toInt().coerceIn(0, 255)
            return Color.rgb(ch(Color.red(a), Color.red(b)), ch(Color.green(a), Color.green(b)), ch(Color.blue(a), Color.blue(b)))
        }
        fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a shl 24)
        fun lighten(c: Int, f: Float): Int {
            fun ch(v: Int) = (v + (255 - v) * f).toInt().coerceIn(0, 255)
            return Color.rgb(ch(Color.red(c)), ch(Color.green(c)), ch(Color.blue(c)))
        }
    }
}

/** Bitmaps drawn for the widgets (progress rings, the 7-day chart): RemoteViews can't draw these by themselves. */
object WidgetArt {
    private fun px(context: Context, dp: Float) = (dp * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)

    /** A progress ring [dp] wide; [fraction] 0..1. Rounded ends, gentle second ring as the track. */
    fun ring(context: Context, dp: Float, fraction: Float, color: Int, track: Int, strokeDp: Float = dp / 9f): Bitmap {
        val size = min(px(context, dp), 420)
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(b)
        val stroke = size * strokeDp / dp
        val r = RectF(stroke / 2 + 1, stroke / 2 + 1, size - stroke / 2 - 1, size - stroke / 2 - 1)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND }
        p.color = track; canvas.drawArc(r, 0f, 360f, false, p)
        val f = fraction.coerceIn(0f, 1f)
        if (f > 0f) { p.color = color; canvas.drawArc(r, -90f, max(f * 360f, 2f), false, p) }
        return b
    }

    /** Seven rounded bars (null days are shown as a small dot) with today's bar highlighted. */
    fun bars(context: Context, wDp: Float, hDp: Float, values: List<Int?>, color: Int, track: Int): Bitmap {
        val w = min(px(context, wDp), 900); val h = min(px(context, hDp), 300)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(b)
        val n = values.size.coerceAtLeast(1)
        val slot = w.toFloat() / n
        val barW = slot * 0.5f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        values.forEachIndexed { i, v ->
            val x = i * slot + (slot - barW) / 2
            p.color = track
            canvas.drawRoundRect(RectF(x, 0f, x + barW, h.toFloat()), barW / 2, barW / 2, p)
            if (v != null) {
                val top = h - max(h * v / 100f, barW)
                p.color = if (i == values.lastIndex) color else WidgetColors.withAlpha(color, 0xA0)
                canvas.drawRoundRect(RectF(x, top, x + barW, h.toFloat()), barW / 2, barW / 2, p)
            }
        }
        return b
    }

    /** Small trend arrow (up / down / flat). */
    fun trendArrow(context: Context, dp: Float, trend: String?, color: Int): Bitmap {
        val s = px(context, dp)
        val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.STROKE; strokeWidth = s / 8f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        val path = Path()
        when (trend) {
            "up" -> { path.moveTo(s * .2f, s * .7f); path.lineTo(s * .5f, s * .3f); path.lineTo(s * .8f, s * .7f) }
            "down" -> { path.moveTo(s * .2f, s * .3f); path.lineTo(s * .5f, s * .7f); path.lineTo(s * .8f, s * .3f) }
            else -> { path.moveTo(s * .2f, s * .5f); path.lineTo(s * .8f, s * .5f) }
        }
        canvas.drawPath(path, p)
        return b
    }
}
