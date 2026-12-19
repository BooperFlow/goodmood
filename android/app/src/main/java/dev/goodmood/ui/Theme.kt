package dev.goodmood.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

data class Extra(
    val empty: Color, val muted: Color, val line: Color,
    val warm: Color, val cool: Color, val pink: Color, val accentSoft: Color,
)

private val LightExtra = Extra(
    Color(0xFFF1ECE6), Color(0xFF8A8290), Color(0xFFEEE7DF),
    Color(0xFFFCE9DE), Color(0xFFE6ECF7), Color(0xFFFBE4EC), Color(0xFFEFEAFE),
)
private val DarkExtra = Extra(
    Color(0xFF322E3A), Color(0xFFA49CAD), Color(0xFF36323E),
    Color(0xFF4A352E), Color(0xFF2D3548), Color(0xFF47303A), Color(0xFF352F4C),
)

val LocalExtra = staticCompositionLocalOf { LightExtra }

private val Light = lightColorScheme(
    primary = Color(0xFF8B6CF0), onPrimary = Color.White,
    background = Color(0xFFFBF7F2), onBackground = Color(0xFF2A2630),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF2A2630),
    surfaceVariant = Color(0xFFF1ECE6), onSurfaceVariant = Color(0xFF8A8290),
    surfaceContainer = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFBF7F2),
    secondaryContainer = Color(0xFFEFEAFE), error = Color(0xFFD2544B),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFA993FF), onPrimary = Color(0xFF1C1A22),
    background = Color(0xFF1C1A22), onBackground = Color(0xFFF1EDF4),
    surface = Color(0xFF27242E), onSurface = Color(0xFFF1EDF4),
    surfaceVariant = Color(0xFF322E3A), onSurfaceVariant = Color(0xFFA49CAD),
    surfaceContainer = Color(0xFF27242E), surfaceContainerLow = Color(0xFF27242E),
    surfaceContainerHigh = Color(0xFF1C1A22),
    secondaryContainer = Color(0xFF352F4C), error = Color(0xFFE57373),
)

@Composable
fun GoodMoodTheme(mode: String = "system", content: @Composable () -> Unit) {
    val dark = when (mode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    CompositionLocalProvider(LocalExtra provides if (dark) DarkExtra else LightExtra) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
    }
}
