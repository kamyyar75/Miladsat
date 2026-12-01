package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DishProDarkColorScheme = darkColorScheme(
    primary = BroadcastEmerald,
    onPrimary = ObsidianCanvas,
    primaryContainer = Color(0xFF0B2F21),
    onPrimaryContainer = BroadcastEmerald,
    secondary = BroadcastAmber,
    onSecondary = ObsidianCanvas,
    secondaryContainer = Color(0xFF2D1E08),
    onSecondaryContainer = BroadcastAmber,
    tertiary = TelemetrySky,
    onTertiary = ObsidianCanvas,
    background = ObsidianCanvas,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = SlateCard,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianCanvas,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = SlateCard,
    surfaceContainerHigh = SlateCardElevated,
    outline = SlateBorder,
    outlineVariant = SlateBorder,
    error = AlertCoral,
    onError = ObsidianCanvas
)

val DishProShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun DishProTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = DishProDarkColorScheme,
        typography = DishProTypography,
        shapes = DishProShapes,
        content = content
    )
}
