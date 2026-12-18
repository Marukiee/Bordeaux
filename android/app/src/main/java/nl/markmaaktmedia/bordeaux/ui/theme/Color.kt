package nl.markmaaktmedia.bordeaux.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/*
 * The colours of MarkMySteps (Mark, 2026-12-18): warm paper, ink in grey blue and the orange as the one accent.
 * The schemes are MarkMySteps' LightScheme and DarkScheme from HomeNew.kt, one to one. The few roles that file leaves to
 * Material's purple defaults (tertiary, surfaceBright, surfaceVariant) come from the same app's Palette in Theme.kt
 * (teal, raised, sunken), so nothing purple shows up here.
 */

val BordeauxLightScheme = lightColorScheme(
    primary = Color(0xFFE8613C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBCF),
    onPrimaryContainer = Color(0xFF7A2610),
    // The accent on dark pills: a warm peach, not Material's default purple.
    inversePrimary = Color(0xFFFFB59D),
    secondaryContainer = Color(0xFFF6E1D6),
    onSecondaryContainer = Color(0xFF5C2E1C),
    tertiary = Color(0xFF2A8F85),
    tertiaryContainer = Color(0xFFD9ECE8),
    onTertiaryContainer = Color(0xFF14524B),
    background = Color(0xFFFBF7F2),
    onBackground = Color(0xFF1B2530),
    surface = Color(0xFFFBF7F2),
    onSurface = Color(0xFF1B2530),
    surfaceVariant = Color(0xFFF1EBE1),
    onSurfaceVariant = Color(0xFF5E6B77),
    surfaceBright = Color(0xFFFFFFFF),
    // Warm tones a step darker than the page each, so cards and rows always stand off it.
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF3ECE2),
    surfaceContainer = Color(0xFFEFE7DB),
    surfaceContainerHigh = Color(0xFFEAE1D4),
    surfaceContainerHighest = Color(0xFFE4DACB),
    outlineVariant = Color(0xFFE4DCCE),
)

val BordeauxDarkScheme = darkColorScheme(
    primary = Color(0xFFFF8A63),
    onPrimary = Color(0xFF3A1406),
    primaryContainer = Color(0xFF5A2717),
    onPrimaryContainer = Color(0xFFFFDBCE),
    // On the light pills of dark mode: a deep warm orange.
    inversePrimary = Color(0xFFB3421E),
    secondaryContainer = Color(0xFF3B2A22),
    onSecondaryContainer = Color(0xFFFFDCCB),
    tertiary = Color(0xFF38A89C),
    tertiaryContainer = Color(0xFF1C3B37),
    onTertiaryContainer = Color(0xFFB4ECE3),
    // MarkMySteps' dark paper, not OLED black: a normal dark mode.
    background = Color(0xFF14181D),
    onBackground = Color(0xFFEEF1F4),
    surface = Color(0xFF14181D),
    onSurface = Color(0xFFEEF1F4),
    surfaceVariant = Color(0xFF0F141A),
    onSurfaceVariant = Color(0xFFA7B2BD),
    surfaceBright = Color(0xFF2D3640),
    surfaceContainerLowest = Color(0xFF0F141A),
    surfaceContainerLow = Color(0xFF1A2027),
    surfaceContainer = Color(0xFF1D242C),
    surfaceContainerHigh = Color(0xFF242C35),
    surfaceContainerHighest = Color(0xFF2D3640),
    outlineVariant = Color(0xFF2B333D),
)
