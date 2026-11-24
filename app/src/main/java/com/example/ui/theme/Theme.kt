package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class ThemeMode(val storageValue: String) {
    LIGHT("LIGHT"),
    DARK("DARK"),
    SYSTEM("SYSTEM");

    companion object {
        fun fromStorage(value: String?): ThemeMode =
            entries.firstOrNull { it.storageValue == value } ?: SYSTEM
    }
}

private val MedicoLightColorScheme = lightColorScheme(
    primary = MedicoTealPrimary,
    onPrimary = Color.White,
    primaryContainer = MedicoTealPrimaryContainer,
    onPrimaryContainer = MedicoTealOnPrimaryContainer,
    secondary = MedicoCyanSecondary,
    onSecondary = Color.White,
    secondaryContainer = MedicoCyanSecondaryContainer,
    onSecondaryContainer = MedicoCyanOnSecondaryContainer,
    tertiary = MedicoAmberTertiary,
    onTertiary = Color.White,
    tertiaryContainer = MedicoAmberContainer,
    onTertiaryContainer = MedicoAmberOnContainer,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF8FAFC),
    surfaceContainer = Color(0xFFF1F5F9),
    surfaceContainerHigh = Color(0xFFE8EFF4),
    surfaceContainerHighest = Color(0xFFDEE7EE),
    outline = LightOutline,
    outlineVariant = Color(0xFFE2E8F0),
    error = MedicoCrimson,
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D)
)

private val MedicoDarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    tertiary = DarkTertiary,
    onTertiary = DarkOnTertiary,
    tertiaryContainer = DarkTertiaryContainer,
    onTertiaryContainer = DarkOnTertiaryContainer,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLowest = Color(0xFF091015),
    surfaceContainerLow = Color(0xFF101A22),
    surfaceContainer = Color(0xFF15222C),
    surfaceContainerHigh = Color(0xFF1C2C38),
    surfaceContainerHighest = Color(0xFF233645),
    outline = DarkOutline,
    outlineVariant = Color(0xFF253543),
    error = MedicoCrimsonDark,
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2)
)

val MedicoShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MedicoTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (isDark) MedicoDarkColorScheme else MedicoLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = MedicoTypography,
        shapes = MedicoShapes,
        content = content
    )
}
