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
  primary = BrandPrimary,
  onPrimary = BrandBackground,
  primaryContainer = TealSurface,
  onPrimaryContainer = BrandPrimary,
  secondary = BrandAccept,
  onSecondary = BrandBackground,
  secondaryContainer = StatusConnectedBg,
  onSecondaryContainer = BrandAccept,
  tertiary = LavenderVip,
  onTertiary = BrandBackground,
  tertiaryContainer = LavenderSurface,
  onTertiaryContainer = LavenderVip,
  background = BrandBackground,
  onBackground = BrandTextPrimary,
  surface = BrandCard,
  onSurface = BrandTextPrimary,
  surfaceVariant = BrandCard,
  onSurfaceVariant = BrandTextSecondary,
  surfaceContainerLow = SlateSurface,
  surfaceContainer = BrandCard,
  surfaceContainerHigh = SlateCardElevated,
  outline = SlateBorder,
  outlineVariant = SlateDivider,
  error = BrandDecline,
  onError = Color.White,
  errorContainer = StatusErrorBg,
  onErrorContainer = BrandDecline,
)

private val MirsalLightColorScheme = lightColorScheme(
  primary = LightTealPrimary,
  onPrimary = Color.White,
  primaryContainer = LightTealSurface,
  onPrimaryContainer = LightTealPrimary,
  secondary = BrandAccept,
  onSecondary = Color.White,
  secondaryContainer = LightStatusConnectedBg,
  onSecondaryContainer = BrandAccept,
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
  error = BrandDecline,
  onError = Color.White,
  errorContainer = LightStatusErrorBg,
  onErrorContainer = BrandDecline,
)

private val MirsalShapes = Shapes(
  extraSmall = RoundedCornerShape(16.dp),
  small = RoundedCornerShape(16.dp),
  medium = RoundedCornerShape(20.dp),
  large = RoundedCornerShape(24.dp),
  extraLarge = RoundedCornerShape(24.dp),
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
