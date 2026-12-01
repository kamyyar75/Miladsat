package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val SatLinkDarkColorScheme = darkColorScheme(
    primary = SignalCyan,
    onPrimary = MidnightCanvas,
    primaryContainer = MidnightCardElevated,
    onPrimaryContainer = SignalCyan,
    secondary = SignalEmerald,
    onSecondary = MidnightCanvas,
    secondaryContainer = ColorTokens.EmeraldContainer,
    onSecondaryContainer = SignalEmerald,
    tertiary = SignalAmber,
    onTertiary = MidnightCanvas,
    background = MidnightCanvas,
    onBackground = TextPrimary,
    surface = MidnightSurface,
    onSurface = TextPrimary,
    surfaceVariant = MidnightCard,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = MidnightCanvas,
    surfaceContainerLow = MidnightSurface,
    surfaceContainer = MidnightCard,
    surfaceContainerHigh = MidnightCardElevated,
    outline = MidnightBorder,
    outlineVariant = MidnightBorder,
    error = SignalCrimson,
    onError = MidnightCanvas
)

private object ColorTokens {
    val EmeraldContainer = androidx.compose.ui.graphics.Color(0xFF0B2B1E)
}

val SatLinkShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun SatLinkTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = SatLinkDarkColorScheme,
        typography = SatLinkTypography,
        shapes = SatLinkShapes,
        content = content
    )
}
