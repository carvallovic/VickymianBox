package com.vickymianbox.rommanager.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgDeep = Color(0xFF080B1B)
val BgSidebar = Color(0xFF0B1026)
val BgCard = Color(0xFF121936)
val BgCardElevated = Color(0xFF18224A)
val BorderSubtle = Color(0xFF263368)
val NeonCyan = Color(0xFF4BE8FF)
val NeonMagenta = Color(0xFFFF4FD8)
val NeonEmerald = Color(0xFF4BE8A8)
val NeonAmber = Color(0xFFFFC857)
val ErrorCoral = Color(0xFFFF6B8B)
val TextPrimary = Color(0xFFF2F5FF)
val TextSecondary = Color(0xFF9AA8D1)

private val SynthwaveColors = darkColorScheme(
    primary = NeonCyan,
    onPrimary = Color(0xFF041320),
    secondary = NeonMagenta,
    onSecondary = Color(0xFF23051C),
    tertiary = NeonEmerald,
    onTertiary = Color(0xFF052418),
    background = BgDeep,
    onBackground = TextPrimary,
    surface = BgCard,
    onSurface = TextPrimary,
    surfaceVariant = BgCardElevated,
    onSurfaceVariant = TextSecondary,
    outline = BorderSubtle,
    error = ErrorCoral,
    onError = Color(0xFF2B0610)
)

@Composable
fun VickymianBoxTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SynthwaveColors,
        content = content
    )
}
