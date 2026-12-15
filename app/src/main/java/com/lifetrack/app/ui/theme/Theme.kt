package com.lifetrack.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.lifetrack.app.data.prefs.ThemeMode

private val Indigo = Color(0xFF4F46E5)
private val IndigoLight = Color(0xFFA5B4FC)

private val LightColors = lightColorScheme(
    primary = Indigo,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0E7FF),
    onPrimaryContainer = Color(0xFF1E1B4B),
    secondary = Color(0xFF0D9488),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCFBF1),
    onSecondaryContainer = Color(0xFF042F2E),
    tertiary = Color(0xFFDB2777),
    tertiaryContainer = Color(0xFFFCE7F3),
    onTertiaryContainer = Color(0xFF500724),
    background = Color(0xFFF8F9FC),
    onBackground = Color(0xFF111827),
    surface = Color(0xFFF8F9FC),
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFE5E7EB),
    onSurfaceVariant = Color(0xFF4B5563),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF3F4F8),
    surfaceContainer = Color(0xFFEEF0F5),
    surfaceContainerHigh = Color(0xFFE8EAF0),
    surfaceContainerHighest = Color(0xFFE2E5EC),
    outline = Color(0xFF9CA3AF),
    outlineVariant = Color(0xFFD1D5DB),
    error = Color(0xFFDC2626),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D)
)

private val DarkColors = darkColorScheme(
    primary = IndigoLight,
    onPrimary = Color(0xFF1E1B4B),
    primaryContainer = Color(0xFF3730A3),
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = Color(0xFF5EEAD4),
    onSecondary = Color(0xFF042F2E),
    secondaryContainer = Color(0xFF115E59),
    onSecondaryContainer = Color(0xFFCCFBF1),
    tertiary = Color(0xFFF9A8D4),
    tertiaryContainer = Color(0xFF9D174D),
    onTertiaryContainer = Color(0xFFFCE7F3),
    background = Color(0xFF0F1117),
    onBackground = Color(0xFFE5E7EB),
    surface = Color(0xFF0F1117),
    onSurface = Color(0xFFE5E7EB),
    surfaceVariant = Color(0xFF2A2F3A),
    onSurfaceVariant = Color(0xFFAEB4C0),
    surfaceContainerLowest = Color(0xFF0B0D12),
    surfaceContainerLow = Color(0xFF161922),
    surfaceContainer = Color(0xFF1B1F29),
    surfaceContainerHigh = Color(0xFF232733),
    surfaceContainerHighest = Color(0xFF2B303D),
    outline = Color(0xFF6B7280),
    outlineVariant = Color(0xFF374151),
    error = Color(0xFFF87171),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2)
)

/** Semantic status colors used across lists, calendars and charts. */
@Immutable
data class StatusColors(
    val completed: Color,
    val missed: Color,
    val skipped: Color,
    val pending: Color,
    val empty: Color,
    val heat: List<Color>
)

private val LightStatus = StatusColors(
    completed = Color(0xFF16A34A),
    missed = Color(0xFFDC2626),
    skipped = Color(0xFFF59E0B),
    pending = Color(0xFF6366F1),
    empty = Color(0xFFE5E7EB),
    heat = listOf(Color(0xFFE5E7EB), Color(0xFFBBF7D0), Color(0xFF86EFAC), Color(0xFF22C55E), Color(0xFF15803D))
)

private val DarkStatus = StatusColors(
    completed = Color(0xFF4ADE80),
    missed = Color(0xFFF87171),
    skipped = Color(0xFFFBBF24),
    pending = Color(0xFFA5B4FC),
    empty = Color(0xFF2A2F3A),
    heat = listOf(Color(0xFF2A2F3A), Color(0xFF14532D), Color(0xFF166534), Color(0xFF16A34A), Color(0xFF4ADE80))
)

val LocalStatusColors = staticCompositionLocalOf { LightStatus }

/** Palette users can pick for habits. */
val HabitPalette = listOf(
    Color(0xFF6366F1), Color(0xFF0EA5E9), Color(0xFF14B8A6), Color(0xFF22C55E),
    Color(0xFFF59E0B), Color(0xFFF97316), Color(0xFFEF4444), Color(0xFFEC4899),
    Color(0xFF8B5CF6), Color(0xFF64748B)
)

fun habitColor(index: Int): Color = HabitPalette[Math.floorMod(index, HabitPalette.size)]

private val AppTypography = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold),
        displaySmall = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, lineHeight = 40.sp)
    )
}

@Composable
fun LifeTrackTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
        dark -> DarkColors
        else -> LightColors
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalStatusColors provides if (dark) DarkStatus else LightStatus) {
        MaterialTheme(colorScheme = colors, typography = AppTypography, content = content)
    }
}
