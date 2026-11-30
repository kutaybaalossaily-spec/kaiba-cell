package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val MirsalDarkColorScheme = darkColorScheme(
  primary = TealGlow,
  onPrimary = SlateNight,
  primaryContainer = TealSurface,
  onPrimaryContainer = TealGlow,
  secondary = SkySignal,
  onSecondary = SlateNight,
  secondaryContainer = SkySurface,
  onSecondaryContainer = SkySignal,
  tertiary = LavenderVip,
  onTertiary = SlateNight,
  tertiaryContainer = LavenderSurface,
  onTertiaryContainer = LavenderVip,
  background = SlateNight,
  onBackground = TextPrimary,
  surface = SlateSurface,
  onSurface = TextPrimary,
  surfaceVariant = SlateCard,
  onSurfaceVariant = TextSecondary,
  surfaceContainerLow = SlateSurface,
  surfaceContainer = SlateCard,
  surfaceContainerHigh = SlateCardElevated,
  outline = SlateBorder,
  outlineVariant = SlateDivider,
  error = StatusError,
  onError = SlateNight,
  errorContainer = StatusErrorBg,
  onErrorContainer = StatusError,
)

private val MirsalLightColorScheme = lightColorScheme(
  primary = LightTealPrimary,
  onPrimary = Color.White,
  primaryContainer = LightTealSurface,
  onPrimaryContainer = LightTealPrimary,
  secondary = LightSkyPrimary,
  onSecondary = Color.White,
  secondaryContainer = LightSkySurface,
  onSecondaryContainer = LightSkyPrimary,
  tertiary = LightLavenderPrimary,
  onTertiary = Color.White,
  tertiaryContainer = LightLavenderSurface,
  onTertiaryContainer = LightLavenderPrimary,
  background = LightCanvas,
  onBackground = LightTextPrimary,
  surface = LightSurface,
  onSurface = LightTextPrimary,
  surfaceVariant = LightCardElevated,
  onSurfaceVariant = LightTextSecondary,
  surfaceContainerLow = LightCardElevated,
  surfaceContainer = LightCard,
  surfaceContainerHigh = LightCanvas,
  outline = LightBorder,
  outlineVariant = LightDivider,
  error = LightStatusError,
  onError = Color.White,
  errorContainer = LightStatusErrorBg,
  onErrorContainer = LightStatusError,
)

private val MirsalShapes = Shapes(
  small = RoundedCornerShape(12.dp),
  medium = RoundedCornerShape(18.dp),
  large = RoundedCornerShape(24.dp),
  extraLarge = RoundedCornerShape(28.dp),
)

val LocalMirsalColors = staticCompositionLocalOf { DarkMirsalColors }

object MirsalTheme {
  val colors: MirsalColors
    @Composable
    @ReadOnlyComposable
    get() = LocalMirsalColors.current
}

@Composable
fun MirsalTheme(
  darkTheme: Boolean = true,
  content: @Composable () -> Unit,
) {
  val colorScheme = if (darkTheme) MirsalDarkColorScheme else MirsalLightColorScheme
  val customColors = if (darkTheme) DarkMirsalColors else LightMirsalColors

  CompositionLocalProvider(LocalMirsalColors provides customColors) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = AppTypography,
      shapes = MirsalShapes,
      content = content,
    )
  }
}
