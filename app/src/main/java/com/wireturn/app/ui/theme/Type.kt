package com.wireturn.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Titles and body text without Material's tracking: the system Settings set theirs at 0, and
// with it the same text runs wider than theirs.
private val baseTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = systemSans(opticalSize = 57f),
        fontWeight = FontWeight.Normal,
        fontSize = 57.sp,
        lineHeight = 64.sp,
        letterSpacing = (-0.25).sp
    ),
    displayMedium = TextStyle(
        fontFamily = systemSans(opticalSize = 45f),
        fontWeight = FontWeight.Normal,
        fontSize = 45.sp,
        lineHeight = 52.sp,
        letterSpacing = 0.sp
    ),
    displaySmall = TextStyle(
        fontFamily = systemSans(opticalSize = 36f),
        fontWeight = FontWeight.Normal,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        letterSpacing = 0.sp
    ),
    headlineLarge = TextStyle(
        fontFamily = systemSans(opticalSize = 36f),
        fontWeight = FontWeight.Medium,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        letterSpacing = 0.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = systemSans(opticalSize = 28f),
        fontWeight = FontWeight.Normal,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        letterSpacing = 0.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = systemSans(opticalSize = 24f),
        fontWeight = FontWeight.Normal,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = 0.sp
    ),
    titleLarge = TextStyle(
        fontFamily = systemSans(opticalSize = 22f),
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.sp
    ),
    titleMedium = TextStyle(
        fontFamily = systemSans(opticalSize = 16f),
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp
    ),
    titleSmall = TextStyle(
        fontFamily = systemSans(opticalSize = 14f),
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = systemSans(opticalSize = 16f),
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = systemSans(opticalSize = 14f),
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp
    ),
    bodySmall = TextStyle(
        fontFamily = systemSans(opticalSize = 12f),
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.sp
    ),
    labelLarge = TextStyle(
        fontFamily = systemSans(opticalSize = 14f),
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontFamily = systemSans(opticalSize = 12f),
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    ),
    labelSmall = TextStyle(
        fontFamily = systemSans(opticalSize = 11f),
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    )
)

private fun TextStyle.inSystemSans() = copy(fontFamily = systemSans(opticalSize = fontSize.value))

// The Expressive emphasized styles keep Material's own sizes and weights, in the same font.
val Typography = baseTypography.copy(
    displayLargeEmphasized = baseTypography.displayLargeEmphasized.inSystemSans(),
    displayMediumEmphasized = baseTypography.displayMediumEmphasized.inSystemSans(),
    displaySmallEmphasized = baseTypography.displaySmallEmphasized.inSystemSans(),
    headlineLargeEmphasized = baseTypography.headlineLargeEmphasized.inSystemSans(),
    headlineMediumEmphasized = baseTypography.headlineMediumEmphasized.inSystemSans(),
    headlineSmallEmphasized = baseTypography.headlineSmallEmphasized.inSystemSans(),
    titleLargeEmphasized = baseTypography.titleLargeEmphasized.inSystemSans(),
    titleMediumEmphasized = baseTypography.titleMediumEmphasized.inSystemSans(),
    titleSmallEmphasized = baseTypography.titleSmallEmphasized.inSystemSans(),
    bodyLargeEmphasized = baseTypography.bodyLargeEmphasized.inSystemSans(),
    bodyMediumEmphasized = baseTypography.bodyMediumEmphasized.inSystemSans(),
    bodySmallEmphasized = baseTypography.bodySmallEmphasized.inSystemSans(),
    labelLargeEmphasized = baseTypography.labelLargeEmphasized.inSystemSans(),
    labelMediumEmphasized = baseTypography.labelMediumEmphasized.inSystemSans(),
    labelSmallEmphasized = baseTypography.labelSmallEmphasized.inSystemSans()
)
