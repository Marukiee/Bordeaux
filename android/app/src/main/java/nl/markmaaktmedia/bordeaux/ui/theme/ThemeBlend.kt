package nl.markmaaktmedia.bordeaux.ui.theme

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * The scheme with Android's wallpaper accent in place of the orange, as MarkMySteps does it: only the accent and what sits
 * on it. The paper, ink and surfaces stay the app's own.
 */
fun withWallpaperAccent(base: ColorScheme, dark: Boolean, context: Context): ColorScheme {
    val d = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    return base.copy(
        primary = d.primary, onPrimary = d.onPrimary, primaryContainer = d.primaryContainer, onPrimaryContainer = d.onPrimaryContainer,
        inversePrimary = d.inversePrimary, secondaryContainer = d.secondaryContainer, onSecondaryContainer = d.onSecondaryContainer,
        tertiary = d.tertiary, tertiaryContainer = d.tertiaryContainer, onTertiaryContainer = d.onTertiaryContainer,
    )
}

/**
 * Every colour role, blended. One function so no role can be forgotten: a role left
 * out of this list would jump to its new value on the first frame of a theme change,
 * which is the flash this exists to prevent. SchemeBlendTest checks the list against
 * the real class.
 */
fun blendSchemes(from: ColorScheme, to: ColorScheme, fraction: Float): ColorScheme {
    if (fraction <= 0f) return from
    if (fraction >= 1f) return to
    fun mix(a: Color, b: Color) = lerp(a, b, fraction)
    return from.copy(
        primary = mix(from.primary, to.primary),
        onPrimary = mix(from.onPrimary, to.onPrimary),
        primaryContainer = mix(from.primaryContainer, to.primaryContainer),
        onPrimaryContainer = mix(from.onPrimaryContainer, to.onPrimaryContainer),
        inversePrimary = mix(from.inversePrimary, to.inversePrimary),
        secondary = mix(from.secondary, to.secondary),
        onSecondary = mix(from.onSecondary, to.onSecondary),
        secondaryContainer = mix(from.secondaryContainer, to.secondaryContainer),
        onSecondaryContainer = mix(from.onSecondaryContainer, to.onSecondaryContainer),
        tertiary = mix(from.tertiary, to.tertiary),
        onTertiary = mix(from.onTertiary, to.onTertiary),
        tertiaryContainer = mix(from.tertiaryContainer, to.tertiaryContainer),
        onTertiaryContainer = mix(from.onTertiaryContainer, to.onTertiaryContainer),
        background = mix(from.background, to.background),
        onBackground = mix(from.onBackground, to.onBackground),
        surface = mix(from.surface, to.surface),
        onSurface = mix(from.onSurface, to.onSurface),
        surfaceVariant = mix(from.surfaceVariant, to.surfaceVariant),
        onSurfaceVariant = mix(from.onSurfaceVariant, to.onSurfaceVariant),
        surfaceTint = mix(from.surfaceTint, to.surfaceTint),
        inverseSurface = mix(from.inverseSurface, to.inverseSurface),
        inverseOnSurface = mix(from.inverseOnSurface, to.inverseOnSurface),
        error = mix(from.error, to.error),
        onError = mix(from.onError, to.onError),
        errorContainer = mix(from.errorContainer, to.errorContainer),
        onErrorContainer = mix(from.onErrorContainer, to.onErrorContainer),
        outline = mix(from.outline, to.outline),
        outlineVariant = mix(from.outlineVariant, to.outlineVariant),
        scrim = mix(from.scrim, to.scrim),
        surfaceBright = mix(from.surfaceBright, to.surfaceBright),
        surfaceDim = mix(from.surfaceDim, to.surfaceDim),
        surfaceContainer = mix(from.surfaceContainer, to.surfaceContainer),
        surfaceContainerHigh = mix(from.surfaceContainerHigh, to.surfaceContainerHigh),
        surfaceContainerHighest = mix(from.surfaceContainerHighest, to.surfaceContainerHighest),
        surfaceContainerLow = mix(from.surfaceContainerLow, to.surfaceContainerLow),
        surfaceContainerLowest = mix(from.surfaceContainerLowest, to.surfaceContainerLowest),
    )
}

/**
 * Soft in and soft out, unlike [BordeauxMotion.Standard] which is nearly all in the
 * first tenth. That easing is right for a small chip and wrong for a whole screen
 * changing from light to dark: it puts most of the change in the first two frames,
 * which reads as a flash followed by a slow tail.
 */
private val ThemeEasing = CubicBezierEasing(0.32f, 0f, 0.16f, 1f)
private const val ThemeMillis = 460

/**
 * Follows [target] with one shared progress value instead of one animation per role.
 *
 * Every colour therefore moves in lockstep along the same curve, and a change that
 * arrives half way through starts from what is on screen right now instead of from
 * either end, so quickly tapping through palettes never snaps. The first composition
 * is not animated: the app starts in its look rather than fading into it.
 *
 * [target] must keep its identity until the look really changes (wrap it in
 * `remember`), because a new instance is what starts the next transition.
 */
@Composable
fun <T> rememberBlended(target: T, blend: (from: T, to: T, fraction: Float) -> T): T {
    val progress = remember { Animatable(1f) }
    var from by remember { mutableStateOf(target) }
    var to by remember { mutableStateOf(target) }

    LaunchedEffect(target) {
        if (target === to) return@LaunchedEffect
        from = blend(from, to, progress.value)
        to = target
        progress.snapTo(0f)
        progress.animateTo(1f, tween(ThemeMillis, easing = ThemeEasing))
    }
    return blend(from, to, progress.value)
}
