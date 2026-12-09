package com.dataspace.syncds.monitor.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.dataspace.syncds.monitor.core.security.ThemeMode

private val AccentCobalt = Color(0xFF2563EB)
private val AccentCobaltDark = Color(0xFF3B82F6)
private val StatusGreen = Color(0xFF22C55E)

private val LightColors = lightColorScheme(
    primary = AccentCobalt,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEFF4FF),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = Color(0xFF16A34A),
    background = Color(0xFFF6F7F9),
    onBackground = Color(0xFF101317),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF101317),
    surfaceVariant = Color(0xFFECEFF3),
    onSurfaceVariant = Color(0xFF5A6370),
    outline = Color(0x18101317),
    error = Color(0xFFDC2626),
    errorContainer = Color(0xFFFEF2F2),
    onErrorContainer = Color(0xFF7F1D1D),
)

private val DarkColors = darkColorScheme(
    primary = AccentCobaltDark,
    onPrimary = Color(0xFF0A192F),
    primaryContainer = Color(0xFF142238),
    onPrimaryContainer = Color(0xFFBFDBFE),
    secondary = StatusGreen,
    background = Color(0xFF0D0F12),
    onBackground = Color(0xFFF1F3F5),
    surface = Color(0xFF14171C),
    onSurface = Color(0xFFF1F3F5),
    surfaceVariant = Color(0xFF1D2229),
    onSurfaceVariant = Color(0xFF939CA8),
    outline = Color(0x18FFFFFF),
    error = Color(0xFFF87171),
    errorContainer = Color(0xFF381616),
    onErrorContainer = Color(0xFFFEE2E2),
)

private val AmoledColors = DarkColors.copy(
    background = Color.Black,
    surface = Color(0xFF08090C),
    surfaceVariant = Color(0xFF111318),
    outline = Color(0x1AFFFFFF),
)

@Composable
fun SyncDsTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val colors = when (mode) {
        ThemeMode.LIGHT -> LightColors
        ThemeMode.DARK -> DarkColors
        ThemeMode.AMOLED -> AmoledColors
        ThemeMode.SYSTEM -> if (isSystemInDarkTheme()) DarkColors else LightColors
    }
    MaterialTheme(
        colorScheme = colors,
        typography = Typography(),
        content = content,
    )
}
