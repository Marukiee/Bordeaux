package nl.markmaaktmedia.bordeaux.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * The palette used when the user turns wallpaper colours off, or on a phone that
 * cannot provide them.
 *
 * Built around one idea: a cool indigo that reads as "thinking", with a warm rose as
 * the only other voice in the room. Two hues and nothing else, so the accent means
 * something when it does show up. The tilted capsule in the launcher icon is drawn in
 * the same indigo, which is what ties the icon to the app it opens.
 */
object BordeauxPalette {
    val Indigo10 = Color(0xFF0B0A2B)
    val Indigo20 = Color(0xFF1B1A4A)
    val Indigo30 = Color(0xFF2E2C6B)
    val Indigo40 = Color(0xFF454391)
    val Indigo50 = Color(0xFF5B5BD6)
    val Indigo70 = Color(0xFF9E9DF0)
    val Indigo80 = Color(0xFFBEBDF8)
    val Indigo90 = Color(0xFFE2E1FF)
    val Indigo95 = Color(0xFFF1F0FF)

    val Rose10 = Color(0xFF3A0720)
    val Rose20 = Color(0xFF561433)
    val Rose30 = Color(0xFF742C4B)
    val Rose40 = Color(0xFF934464)
    val Rose80 = Color(0xFFFFB0CB)
    val Rose90 = Color(0xFFFFD9E4)

    val Neutral0 = Color(0xFF000000)
    val Neutral6 = Color(0xFF0E0E13)
    val Neutral10 = Color(0xFF15141B)
    val Neutral12 = Color(0xFF1A1922)
    val Neutral17 = Color(0xFF232230)
    val Neutral22 = Color(0xFF2C2B3A)
    val Neutral24 = Color(0xFF302F3F)
    val Neutral80 = Color(0xFFC8C5D5)
    val Neutral90 = Color(0xFFE5E1F0)
    val Neutral95 = Color(0xFFF3F0FB)
    val Neutral98 = Color(0xFFFCFAFF)
    val Neutral100 = Color(0xFFFFFFFF)

    val Error40 = Color(0xFFBA1A1A)
    val Error80 = Color(0xFFFFB4AB)
    val Error90 = Color(0xFFFFDAD6)
    val Error10 = Color(0xFF410002)

    /** Reserved for the urgent badge, so nothing else is allowed to be this loud. */
    val Urgent = Color(0xFFE8613C)
    val UrgentContainerLight = Color(0xFFFFE3DA)
    val UrgentContainerDark = Color(0xFF5A2113)
}

val BordeauxLightColors = lightColorScheme(
    primary = BordeauxPalette.Indigo50,
    onPrimary = BordeauxPalette.Neutral100,
    primaryContainer = BordeauxPalette.Indigo90,
    onPrimaryContainer = BordeauxPalette.Indigo20,
    secondary = BordeauxPalette.Indigo40,
    onSecondary = BordeauxPalette.Neutral100,
    secondaryContainer = BordeauxPalette.Indigo95,
    onSecondaryContainer = BordeauxPalette.Indigo30,
    tertiary = BordeauxPalette.Rose40,
    onTertiary = BordeauxPalette.Neutral100,
    tertiaryContainer = BordeauxPalette.Rose90,
    onTertiaryContainer = BordeauxPalette.Rose20,
    background = BordeauxPalette.Neutral98,
    onBackground = BordeauxPalette.Neutral10,
    surface = BordeauxPalette.Neutral98,
    onSurface = BordeauxPalette.Neutral10,
    surfaceVariant = BordeauxPalette.Neutral95,
    onSurfaceVariant = Color(0xFF49475A),
    surfaceContainerLowest = BordeauxPalette.Neutral100,
    surfaceContainerLow = Color(0xFFFAF7FF),
    surfaceContainer = Color(0xFFF4F1FC),
    surfaceContainerHigh = Color(0xFFEEEBF7),
    surfaceContainerHighest = Color(0xFFE8E5F2),
    outline = Color(0xFF7B7890),
    outlineVariant = Color(0xFFCBC7DA),
    error = BordeauxPalette.Error40,
    onError = BordeauxPalette.Neutral100,
    errorContainer = BordeauxPalette.Error90,
    onErrorContainer = BordeauxPalette.Error10,
    inverseSurface = BordeauxPalette.Neutral17,
    inverseOnSurface = BordeauxPalette.Neutral95,
    inversePrimary = BordeauxPalette.Indigo80,
)

val BordeauxDarkColors = darkColorScheme(
    primary = BordeauxPalette.Indigo80,
    onPrimary = BordeauxPalette.Indigo20,
    primaryContainer = BordeauxPalette.Indigo30,
    onPrimaryContainer = BordeauxPalette.Indigo90,
    secondary = BordeauxPalette.Indigo70,
    onSecondary = BordeauxPalette.Indigo20,
    secondaryContainer = BordeauxPalette.Indigo30,
    onSecondaryContainer = BordeauxPalette.Indigo90,
    tertiary = BordeauxPalette.Rose80,
    onTertiary = BordeauxPalette.Rose20,
    tertiaryContainer = BordeauxPalette.Rose30,
    onTertiaryContainer = BordeauxPalette.Rose90,
    background = BordeauxPalette.Neutral10,
    onBackground = BordeauxPalette.Neutral90,
    surface = BordeauxPalette.Neutral10,
    onSurface = BordeauxPalette.Neutral90,
    surfaceVariant = BordeauxPalette.Neutral22,
    onSurfaceVariant = BordeauxPalette.Neutral80,
    surfaceContainerLowest = BordeauxPalette.Neutral6,
    surfaceContainerLow = BordeauxPalette.Neutral12,
    surfaceContainer = BordeauxPalette.Neutral17,
    surfaceContainerHigh = BordeauxPalette.Neutral22,
    surfaceContainerHighest = BordeauxPalette.Neutral24,
    outline = Color(0xFF908DA3),
    outlineVariant = Color(0xFF49475A),
    error = BordeauxPalette.Error80,
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = BordeauxPalette.Error90,
    inverseSurface = BordeauxPalette.Neutral90,
    inverseOnSurface = BordeauxPalette.Neutral17,
    inversePrimary = BordeauxPalette.Indigo50,
)
