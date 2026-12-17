package com.andyread.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val LightColorScheme = lightColorScheme(
    primary = LiteraryNavy,
    onPrimary = Color.White,
    primaryContainer = LiteraryNavyContainer,
    onPrimaryContainer = OnLiteraryNavyContainer,
    secondary = WarmAmber,
    onSecondary = Color.White,
    secondaryContainer = WarmAmberContainer,
    onSecondaryContainer = OnWarmAmberContainer,
    background = PaperBackground,
    onBackground = InkPrimary,
    surface = PaperSurface,
    onSurface = InkPrimary,
    surfaceVariant = PaperSurfaceVariant,
    onSurfaceVariant = InkSecondary,
    outline = Color(0xFFC9C1B4),
    outlineVariant = Color(0xFFE3DDD3)
)

private val DarkColorScheme = darkColorScheme(
    primary = NightAccent,
    onPrimary = Color(0xFF0A203C),
    primaryContainer = NightAccentContainer,
    onPrimaryContainer = OnNightAccentContainer,
    secondary = NightAmber,
    onSecondary = Color(0xFF331D00),
    secondaryContainer = NightAmberContainer,
    onSecondaryContainer = OnNightAmberContainer,
    background = NightBackground,
    onBackground = NightInkPrimary,
    surface = NightSurface,
    onSurface = NightInkPrimary,
    surfaceVariant = NightSurfaceVariant,
    onSurfaceVariant = NightInkSecondary,
    outline = Color(0xFF474E5B),
    outlineVariant = Color(0xFF2D323C)
)

@Composable
fun AndyReadTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val dynamic = if (darkTheme) {
                dynamicDarkColorScheme(context)
            } else {
                dynamicLightColorScheme(context)
            }
            // Blend Material You dynamic accent with our eye-friendly editorial surfaces
            if (darkTheme) {
                dynamic.copy(
                    background = NightBackground,
                    surface = NightSurface
                )
            } else {
                dynamic.copy(
                    background = PaperBackground,
                    surface = PaperSurface
                )
            }
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AndyReadTypography,
        content = content
    )
}
