package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val EkamDarkColorScheme = darkColorScheme(
  primary = TealPrimaryDark,
  onPrimary = TealOnPrimaryDark,
  primaryContainer = TealContainerDark,
  onPrimaryContainer = TealOnContainerDark,
  secondary = AmberSecondaryDark,
  onSecondary = AmberOnSecondaryDark,
  secondaryContainer = AmberContainerDark,
  onSecondaryContainer = AmberOnContainerDark,
  tertiary = VioletTertiaryDark,
  onTertiary = VioletOnTertiaryDark,
  tertiaryContainer = VioletContainerDark,
  onTertiaryContainer = VioletOnContainerDark,
  background = ObsidianBackground,
  onBackground = OnSurfaceDark,
  surface = ObsidianSurface,
  onSurface = OnSurfaceDark,
  surfaceVariant = ObsidianSurfaceVariant,
  onSurfaceVariant = OnSurfaceVariantDark,
  surfaceContainerLowest = ObsidianBackground,
  surfaceContainerLow = ObsidianSurface,
  surfaceContainer = ObsidianSurfaceContainer,
  surfaceContainerHigh = ObsidianSurfaceContainerHigh,
  surfaceContainerHighest = ObsidianSurfaceVariant,
  outline = ObsidianOutline,
  outlineVariant = ObsidianOutlineVariant,
  error = ErrorDark,
  onError = OnErrorDark,
  errorContainer = ErrorContainerDark,
  onErrorContainer = OnErrorContainerDark,
)

private val EkamLightColorScheme = lightColorScheme(
  primary = TealPrimaryLight,
  onPrimary = TealOnPrimaryLight,
  primaryContainer = TealContainerLight,
  onPrimaryContainer = TealOnContainerLight,
  secondary = AmberSecondaryLight,
  onSecondary = AmberOnSecondaryLight,
  secondaryContainer = AmberContainerLight,
  onSecondaryContainer = AmberOnContainerLight,
  tertiary = VioletTertiaryLight,
  onTertiary = VioletOnTertiaryLight,
  tertiaryContainer = VioletContainerLight,
  onTertiaryContainer = VioletOnContainerLight,
  background = AlabasterBackground,
  onBackground = OnSurfaceLight,
  surface = AlabasterSurface,
  onSurface = OnSurfaceLight,
  surfaceVariant = AlabasterSurfaceVariant,
  onSurfaceVariant = OnSurfaceVariantLight,
  surfaceContainerLowest = AlabasterSurface,
  surfaceContainerLow = AlabasterBackground,
  surfaceContainer = AlabasterSurfaceContainer,
  surfaceContainerHigh = AlabasterSurfaceContainerHigh,
  surfaceContainerHighest = AlabasterSurfaceVariant,
  outline = AlabasterOutline,
  outlineVariant = AlabasterOutlineVariant,
  error = ErrorLight,
  onError = OnErrorLight,
  errorContainer = ErrorContainerLight,
  onErrorContainer = OnErrorContainerLight,
)

private val EkamShapes = Shapes(
  small = RoundedCornerShape(10.dp),
  medium = RoundedCornerShape(14.dp),
  large = RoundedCornerShape(18.dp),
  extraLarge = RoundedCornerShape(24.dp),
)

/**
 * Material 3 theme for the Ekam MVI Showcase application.
 *
 * Applies either the dark Obsidian Studio color scheme or the light Alabaster Studio color scheme
 * together with [EkamTypography] and rounded studio component shapes.
 *
 * @param darkTheme When `true` (default), applies the dark Obsidian Studio palette.
 * @param content Composable content tree rendered within this theme.
 */
@Composable
@Suppress("FunctionNaming") // Compose public API names use PascalCase by convention.
fun ekamMviTheme(
  darkTheme: Boolean = true,
  content: @Composable () -> Unit,
) {
  MaterialTheme(
    colorScheme = if (darkTheme) EkamDarkColorScheme else EkamLightColorScheme,
    typography = EkamTypography,
    shapes = EkamShapes,
    content = content,
  )
}
