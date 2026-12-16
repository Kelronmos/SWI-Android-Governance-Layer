package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val SwiDarkColorScheme = darkColorScheme(
    primary = SwiOrange,
    onPrimary = SwiBlack,
    primaryContainer = SwiSurfaceElevated,
    onPrimaryContainer = SwiOrangeSoft,
    secondary = SwiBlue,
    onSecondary = SwiWhite,
    secondaryContainer = ColorTokens.DarkBlueContainer,
    onSecondaryContainer = SwiBlueSoft,
    background = SwiBlack,
    onBackground = SwiWhite,
    surface = SwiSurfaceDark,
    onSurface = SwiWhite,
    surfaceVariant = SwiSurfaceElevated,
    onSurfaceVariant = SwiMutedText,
    outline = SwiBorderDark,
    error = StatusFailedRed,
    onError = SwiWhite
)

private val SwiLightColorScheme = lightColorScheme(
    primary = SwiOrange,
    onPrimary = SwiWhite,
    primaryContainer = ColorTokens.LightOrangeContainer,
    onPrimaryContainer = SwiBlack,
    secondary = SwiBlue,
    onSecondary = SwiWhite,
    secondaryContainer = ColorTokens.LightBlueContainer,
    onSecondaryContainer = SwiBlack,
    background = SwiLightBackground,
    onBackground = SwiLightText,
    surface = SwiLightSurface,
    onSurface = SwiLightText,
    surfaceVariant = SwiLightSurfaceVariant,
    onSurfaceVariant = SwiLightMuted,
    outline = ColorTokens.LightBorder,
    error = StatusFailedRed,
    onError = SwiWhite
)

private object ColorTokens {
    val DarkBlueContainer = androidx.compose.ui.graphics.Color(0xFF102447)
    val LightOrangeContainer = androidx.compose.ui.graphics.Color(0xFFFFE5D6)
    val LightBlueContainer = androidx.compose.ui.graphics.Color(0xFFDBEAFE)
    val LightBorder = androidx.compose.ui.graphics.Color(0xFFCBD5E1)
}

private val SwiShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp)
)

@Composable
fun SwiUniversalTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) SwiDarkColorScheme else SwiLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = SwiTypography,
        shapes = SwiShapes,
        content = content
    )
}
