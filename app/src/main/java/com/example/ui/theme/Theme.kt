package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ColorTapColorScheme =
  darkColorScheme(
    primary = TapBlue,
    onPrimary = InkPrimary,
    primaryContainer = TapBlueContainer,
    onPrimaryContainer = InkPrimary,
    secondary = ArmedEmerald,
    onSecondary = ObsidianBg,
    secondaryContainer = ArmedEmeraldContainer,
    onSecondaryContainer = ArmedEmerald,
    tertiary = SensorRed,
    onTertiary = InkPrimary,
    tertiaryContainer = SensorRedContainer,
    onTertiaryContainer = SensorRed,
    background = ObsidianBg,
    onBackground = InkPrimary,
    surface = GraphiteSurface,
    onSurface = InkPrimary,
    surfaceVariant = SlateContainer,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = GraphiteSurface,
    surfaceContainer = SlateContainer,
    surfaceContainerHigh = SteelContainerHigh,
    outline = HairlineBorder,
    outlineVariant = HairlineBorder,
    error = SensorRed,
    onError = InkPrimary,
    errorContainer = SensorRedContainer,
    onErrorContainer = SensorRed,
  )

private val ColorTapShapes =
  Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
  )

@Composable
fun ColorTapTheme(content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme = ColorTapColorScheme,
    typography = AppTypography,
    shapes = ColorTapShapes,
    content = content,
  )
}
