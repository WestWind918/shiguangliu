package com.eventflow.couple.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

private val WarmColors = lightColorScheme(
    primary = Color(0xFFB4634E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFE3D8),
    onPrimaryContainer = Color(0xFF3F1B10),
    secondary = Color(0xFF8C6A5D),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFEADF),
    onSecondaryContainer = Color(0xFF3A2419),
    tertiary = Color(0xFF4F6B63),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD3E8E0),
    onTertiaryContainer = Color(0xFF10241E),
    background = Color(0xFFFFF8F2),
    onBackground = Color(0xFF2E221D),
    surface = Color(0xFFFFFBF8),
    onSurface = Color(0xFF2E221D),
    surfaceVariant = Color(0xFFF3E4DB),
    onSurfaceVariant = Color(0xFF5C4A42),
    outline = Color(0xFFB9A69C),
    outlineVariant = Color(0xFFEADBD2),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002)
)

private val AppTypography = Typography().let { base ->
    base.copy(
        headlineLarge = base.headlineLarge.copy(
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.SemiBold
        ),
        headlineMedium = base.headlineMedium.copy(
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.SemiBold
        ),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold)
    )
}

@Composable
fun ShiGuangTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = WarmColors,
        typography = AppTypography,
        content = content
    )
}
