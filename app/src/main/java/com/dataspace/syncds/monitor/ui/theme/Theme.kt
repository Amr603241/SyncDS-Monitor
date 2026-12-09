package com.dataspace.syncds.monitor.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.dataspace.syncds.monitor.core.security.ThemeMode

private val AccentBlue = Color(0xFF0A84FF)
private val SuccessGreen = Color(0xFF30D158)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0066CC),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE5F1FF),
    onPrimaryContainer = Color(0xFF003366),
    secondary = Color(0xFF1B873F),
    background = Color(0xFFF5F6F8),
    onBackground = Color(0xFF111418),
    surface = Color.White,
    onSurface = Color(0xFF111418),
    surfaceVariant = Color(0xFFECEEF2),
    onSurfaceVariant = Color(0xFF5C6470),
    outline = Color(0xFFDDE1E8),
    error = Color(0xFFD92D20),
    errorContainer = Color(0xFFFEE4E2),
    onErrorContainer = Color(0xFF7A271A),
)

private val DarkColors = darkColorScheme(
    primary = AccentBlue,
    onPrimary = Color(0xFF001C3B),
    primaryContainer = Color(0xFF0C2D4D),
    onPrimaryContainer = Color(0xFFD1E6FF),
    secondary = SuccessGreen,
    background = Color(0xFF0F1115),
    onBackground = Color(0xFFF2F4F7),
    surface = Color(0xFF171A21),
    onSurface = Color(0xFFF2F4F7),
    surfaceVariant = Color(0xFF212630),
    onSurfaceVariant = Color(0xFF9AA3B2),
    outline = Color(0xFF2B313D),
    error = Color(0xFFFF6B6B),
    errorContainer = Color(0xFF471818),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val AmoledColors = DarkColors.copy(
    background = Color.Black,
    surface = Color(0xFF090A0D),
    surfaceVariant = Color(0xFF12141A),
    outline = Color(0xFF1F232D),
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
