package com.example.dengbaoevidence.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
  primary = ClassicPrimaryDark,
  secondary = ClassicSecondaryDark,
  error = Color(0xFFFFB4AB),
  background = ClassicSurfaceDark,
  surface = ClassicSurfaceDark,
)

private val ClassicLightColorScheme = lightColorScheme(
  primary = ClassicPrimary,
  onPrimary = Color.White,
  primaryContainer = Color(0xFFFFF0ED),
  onPrimaryContainer = Color(0xFF7C251F),
  secondary = ClassicSecondary,
  secondaryContainer = Color(0xFFEAEAE7),
  onSecondaryContainer = Color(0xFF343431),
  error = ClassicError,
  background = ClassicBackground,
  surface = Color.White,
  surfaceContainerLow = Color.White,
  surfaceContainer = Color.White,
  surfaceContainerHigh = Color.White,
  onBackground = Color(0xFF252525),
  onSurface = Color(0xFF252525),
  onSurfaceVariant = Color(0xFF6E6E69),
  outline = Color(0xFFC9CDD1),
  outlineVariant = Color(0xFFE5E9EC),
)

private val PaperBlueLightColorScheme = lightColorScheme(
  primary = PaperBluePrimary,
  onPrimary = Color.White,
  primaryContainer = PaperBlueSoft,
  onPrimaryContainer = PaperBlueDeep,
  secondary = PaperBlueSecondary,
  onSecondary = Color.White,
  secondaryContainer = PaperBlueSurfaceVariant,
  onSecondaryContainer = PaperBlueText,
  error = PaperBlueEvidenceColors.danger,
  errorContainer = PaperBlueEvidenceColors.dangerSoft,
  onErrorContainer = PaperBlueEvidenceColors.danger,
  background = PaperBlueBackground,
  onBackground = PaperBlueText,
  surface = PaperBlueSurface,
  surfaceContainerLow = PaperBlueSurface,
  surfaceContainer = PaperBlueSurface,
  surfaceContainerHigh = PaperBlueSurface,
  onSurface = PaperBlueText,
  surfaceVariant = PaperBlueSurfaceVariant,
  onSurfaceVariant = PaperBlueMutedText,
  outline = PaperBlueOutline,
  outlineVariant = Color(0x33212340),
)

/**
 * Corner radii by hierarchy: badges and chips are smallest, list cards medium,
 * page-level cards and dialogs largest.
 */
private val ClassicShapes = Shapes(
  extraSmall = RoundedCornerShape(6.dp),
  small = RoundedCornerShape(10.dp),
  medium = RoundedCornerShape(14.dp),
  large = RoundedCornerShape(20.dp),
  extraLarge = RoundedCornerShape(28.dp),
)

/** One spacing scale for every screen: 4 / 8 / 12 / 16 / 24. */
@Immutable
data class Spacing(
  val xs: Dp = 4.dp,
  val s: Dp = 8.dp,
  val m: Dp = 12.dp,
  val l: Dp = 16.dp,
  val xl: Dp = 24.dp,
)

val LocalSpacing = staticCompositionLocalOf { Spacing() }

@Composable
fun DengBaoEvidenceTheme(
  appearance: AppAppearance = AppAppearance.CLASSIC,
  darkTheme: Boolean = isSystemInDarkTheme(),
  content: @Composable () -> Unit,
) {
  val usePaperBlue = appearance == AppAppearance.PAPER_BLUE
  val colorScheme = when {
    darkTheme -> DarkColorScheme
    usePaperBlue -> PaperBlueLightColorScheme
    else -> ClassicLightColorScheme
  }
  CompositionLocalProvider(
    LocalEvidenceColors provides if (usePaperBlue) PaperBlueEvidenceColors else ClassicEvidenceColors,
    LocalSpacing provides Spacing(),
  ) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = ClassicTypography,
      shapes = ClassicShapes,
      content = content,
    )
  }
}
