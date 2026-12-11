package com.example.dengbaoevidence.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private fun style(
  size: Int,
  lineHeight: Int,
  weight: FontWeight,
  letterSpacing: Double = 0.0,
) = TextStyle(
  fontFamily = FontFamily.Default,
  fontWeight = weight,
  fontSize = size.sp,
  lineHeight = lineHeight.sp,
  letterSpacing = letterSpacing.sp,
)

/**
 * Full type scale so screens no longer override weights inline.
 * Title styles carry the weight; body styles stay regular.
 */
val ClassicTypography =
  Typography(
    headlineSmall = style(24, 30, FontWeight.Bold, -0.4),
    titleLarge = style(20, 26, FontWeight.Bold, -0.3),
    titleMedium = style(16, 22, FontWeight.SemiBold, -0.1),
    titleSmall = style(15, 20, FontWeight.SemiBold),
    bodyLarge = style(16, 24, FontWeight.Normal),
    bodyMedium = style(14, 20, FontWeight.Normal),
    bodySmall = style(12, 17, FontWeight.Normal),
    labelLarge = style(14, 20, FontWeight.Medium),
    labelMedium = style(12, 16, FontWeight.SemiBold),
    labelSmall = style(11, 14, FontWeight.SemiBold),
  )

// Keep the existing public name for callers that use the classic appearance.
val Typography = ClassicTypography

/** Tabular figures keep counters such as "5/8" from shifting while values change. */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")
