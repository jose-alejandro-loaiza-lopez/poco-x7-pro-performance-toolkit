package com.josefo.rodincontrol.core.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object RodinPalette {
    val Background = Color(0xFF070B10)
    val Surface = Color(0xFF0F161F)
    val SurfaceHigh = Color(0xFF16212E)
    val SurfaceHighest = Color(0xFF1D2A3A)
    val Outline = Color(0xFF263548)
    val OnSurface = Color(0xFFE8EEF5)
    val OnSurfaceMuted = Color(0xFF93A4B8)

    val Primary = Color(0xFF5EEAD4)
    val OnPrimary = Color(0xFF00352E)
    val PrimaryContainer = Color(0xFF11413C)
    val Secondary = Color(0xFFFDBA74)
    val Tertiary = Color(0xFFC4B5FD)
    val Error = Color(0xFFFF7B72)
    val Success = Color(0xFF4ADE80)
    val Warning = Color(0xFFFACC15)

    val Little = Color(0xFF4ADE80)
    val Medium = Color(0xFF38BDF8)
    val Big = Color(0xFFFB7185)
    val Gpu = Color(0xFFFBBF24)

    fun clusterColor(policyId: Int): Color = when (policyId) {
        0 -> Little
        4 -> Medium
        7 -> Big
        else -> Primary
    }

    fun temperatureColor(tempC: Int?, limitC: Int): Color {
        if (tempC == null) return OnSurfaceMuted
        return when {
            tempC >= limitC -> Error
            tempC >= limitC - 8 -> Warning
            else -> Success
        }
    }
}

private val RodinColorScheme = darkColorScheme(
    primary = RodinPalette.Primary,
    onPrimary = RodinPalette.OnPrimary,
    primaryContainer = RodinPalette.PrimaryContainer,
    onPrimaryContainer = Color(0xFFB8FFF5),
    secondary = RodinPalette.Secondary,
    onSecondary = Color(0xFF422800),
    secondaryContainer = Color(0xFF4A3214),
    onSecondaryContainer = Color(0xFFFFE0C2),
    tertiary = RodinPalette.Tertiary,
    onTertiary = Color(0xFF2D1A5E),
    tertiaryContainer = Color(0xFF3F2C78),
    onTertiaryContainer = Color(0xFFE7DCFF),
    background = RodinPalette.Background,
    onBackground = RodinPalette.OnSurface,
    surface = RodinPalette.Surface,
    onSurface = RodinPalette.OnSurface,
    surfaceVariant = RodinPalette.SurfaceHigh,
    onSurfaceVariant = RodinPalette.OnSurfaceMuted,
    outline = RodinPalette.Outline,
    outlineVariant = Color(0xFF1C2837),
    error = RodinPalette.Error,
    onError = Color(0xFF3A0907),
    errorContainer = Color(0xFF5A1713),
    onErrorContainer = Color(0xFFFFDAD6),
    surfaceContainerLowest = Color(0xFF070B10),
    surfaceContainerLow = Color(0xFF0C121A),
    surfaceContainer = RodinPalette.Surface,
    surfaceContainerHigh = RodinPalette.SurfaceHigh,
    surfaceContainerHighest = RodinPalette.SurfaceHighest,
)

private val RodinTypography = Typography(
    displaySmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.3).sp,
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.2.sp,
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.3.sp,
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.4.sp,
    ),
)

private val RodinShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(34.dp),
)

@Composable
fun RodinTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = RodinColorScheme,
        typography = RodinTypography,
        shapes = RodinShapes,
        content = content,
    )
}
