package com.myscanner.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
    primary = Color(0xFF1B5E8C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E7F5),
    onPrimaryContainer = Color(0xFF0A2F49),
    secondary = Color(0xFF46606F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDDE8EF),
    onSecondaryContainer = Color(0xFF172A35),
    tertiary = Color(0xFF8A5A00),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE3B0),
    onTertiaryContainer = Color(0xFF3A2600),
    error = Color(0xFFB3261E),
    background = Color(0xFFF5F8FB),
    onBackground = Color(0xFF172026),
    surface = Color(0xFFF5F8FB),
    onSurface = Color(0xFF172026),
    surfaceVariant = Color(0xFFDFE6EB),
    onSurfaceVariant = Color(0xFF45525B),
    outline = Color(0xFF6D7B85),
    outlineVariant = Color(0xFFC5CFD6),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFEDF2F6),
    surfaceContainerHigh = Color(0xFFE7EDF2),
    surfaceContainerHighest = Color(0xFFE1E8ED),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF93CBEF),
    onPrimary = Color(0xFF00344F),
    primaryContainer = Color(0xFF17496B),
    onPrimaryContainer = Color(0xFFD3E7F5),
    secondary = Color(0xFFB4C9D6),
    onSecondary = Color(0xFF1F333E),
    secondaryContainer = Color(0xFF2B3E4A),
    onSecondaryContainer = Color(0xFFD5E4EE),
    tertiary = Color(0xFFF6BD5A),
    onTertiary = Color(0xFF442C00),
    tertiaryContainer = Color(0xFF5B3F08),
    onTertiaryContainer = Color(0xFFFFE3B0),
    background = Color(0xFF0F1519),
    onBackground = Color(0xFFE2E8EC),
    surface = Color(0xFF0F1519),
    onSurface = Color(0xFFE2E8EC),
    surfaceVariant = Color(0xFF3D4A53),
    onSurfaceVariant = Color(0xFFBFCAD2),
    outline = Color(0xFF89969F),
    outlineVariant = Color(0xFF3D4A53),
    surfaceContainerLowest = Color(0xFF0A0F12),
    surfaceContainerLow = Color(0xFF182026),
    surfaceContainer = Color(0xFF1C252B),
    surfaceContainerHigh = Color(0xFF263037),
    surfaceContainerHighest = Color(0xFF313B43),
)

/** A little larger than usual, so everyone can read it comfortably. */
private val LargeType = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.copy(fontSize = 18.sp, lineHeight = 26.sp),
        bodyMedium = bodyMedium.copy(fontSize = 16.sp, lineHeight = 23.sp),
        labelLarge = labelLarge.copy(fontSize = 17.sp, lineHeight = 22.sp),
        labelMedium = labelMedium.copy(fontSize = 14.sp, lineHeight = 18.sp),
    )
}

private val RoundShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun ScannerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        shapes = RoundShapes,
        typography = LargeType,
        content = content,
    )
}
