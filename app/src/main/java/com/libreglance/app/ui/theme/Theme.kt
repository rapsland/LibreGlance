package com.libreglance.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgDark = Color(0xFF0B1120)
val SurfaceCard = Color(0xFF151E31)
val SurfaceElevated = Color(0xFF1E293B)
val AccentCyan = Color(0xFF38BDF8)
val GlucoseGreen = Color(0xFF22C55E)
val GlucoseAmber = Color(0xFFF59E0B)
val GlucoseRed = Color(0xFFEF4444)
val TextMuted = Color(0xFF94A3B8)

private val LibreGlanceDarkScheme = darkColorScheme(
    primary = AccentCyan,
    onPrimary = Color(0xFF082F49),
    secondary = GlucoseGreen,
    onSecondary = Color(0xFF052E16),
    background = BgDark,
    onBackground = Color(0xFFF8FAFC),
    surface = SurfaceCard,
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextMuted,
    error = GlucoseRed,
    onError = Color.White
)

@Composable
fun LibreGlanceTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LibreGlanceDarkScheme,
        content = content
    )
}
