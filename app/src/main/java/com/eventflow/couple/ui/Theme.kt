package com.eventflow.couple.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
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

/** 深色模式（v4.0）：暖色暗调，跟随系统深色开关；启动页/背景也配了 values-night 深色。 */
private val WarmDarkColors = darkColorScheme(
    primary = Color(0xFFF0A58A),
    onPrimary = Color(0xFF4A1E10),
    primaryContainer = Color(0xFF6B3423),
    onPrimaryContainer = Color(0xFFFFDBCF),
    secondary = Color(0xFFD6B4A5),
    onSecondary = Color(0xFF3D2A21),
    secondaryContainer = Color(0xFF4E3A31),
    onSecondaryContainer = Color(0xFFFFDBCF),
    tertiary = Color(0xFFA9CCC2),
    onTertiary = Color(0xFF15352E),
    tertiaryContainer = Color(0xFF2F4B43),
    onTertiaryContainer = Color(0xFFD3E8E0),
    background = Color(0xFF1B1411),
    onBackground = Color(0xFFF2E2D9),
    surface = Color(0xFF221A16),
    onSurface = Color(0xFFF2E2D9),
    surfaceVariant = Color(0xFF332721),
    onSurfaceVariant = Color(0xFFD7C2B7),
    outline = Color(0xFF9F8A80),
    outlineVariant = Color(0xFF4A3B33),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6)
)

@Composable
fun ShiGuangTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) WarmDarkColors else WarmColors,
        typography = AppTypography,
        content = content
    )
}
