package com.dataspace.syncds.monitor.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

enum class MonitorThemeMode {
    LIGHT,
    DARK_SLATE,
    BLACK_OLED,
}

private val LightColors = lightColorScheme(
    primary = CobaltPrimary,
    onPrimary = Color.White,
    secondary = CyanTelemetry,
    background = LightCanvas,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceAlt,
    onSurfaceVariant = LightTextSecondary,
    outline = LightOutline,
    error = StatusDanger,
)

private val DarkSlateColors = darkColorScheme(
    primary = CobaltBright,
    onPrimary = Color.White,
    secondary = CyanTelemetry,
    background = DarkCanvas,
    onBackground = DarkTextPrimary,
    surface = DarkSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkSurfaceAlt,
    onSurfaceVariant = DarkTextSecondary,
    outline = DarkOutline,
    error = StatusDanger,
)

private val BlackOledColors = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color.Black,
    secondary = CyanTelemetry,
    background = OledCanvas,
    onBackground = DarkTextPrimary,
    surface = OledSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = OledSurfaceAlt,
    onSurfaceVariant = DarkTextSecondary,
    outline = OledOutline,
    error = StatusDanger,
)

@Composable
fun SyncDsMonitorTheme(
    themeMode: MonitorThemeMode = MonitorThemeMode.DARK_SLATE,
    content: @Composable () -> Unit,
) {
    val colors = when (themeMode) {
        MonitorThemeMode.LIGHT -> LightColors
        MonitorThemeMode.DARK_SLATE -> DarkSlateColors
        MonitorThemeMode.BLACK_OLED -> BlackOledColors
    }
    MaterialTheme(
        colorScheme = colors,
        typography = SyncDsTypography,
        content = content,
    )
}
