package nl.markmaaktmedia.bordeaux.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import nl.markmaaktmedia.bordeaux.AppLanguage
import nl.markmaaktmedia.bordeaux.R
import nl.markmaaktmedia.bordeaux.border.ExportSettings
import nl.markmaaktmedia.bordeaux.graph
import nl.markmaaktmedia.bordeaux.ui.ScreenHeader
import nl.markmaaktmedia.bordeaux.ui.components.ContentRow
import nl.markmaaktmedia.bordeaux.ui.components.SectionHeader
import nl.markmaaktmedia.bordeaux.ui.components.SegmentedPillRow
import nl.markmaaktmedia.bordeaux.ui.components.SettingsGroup
import nl.markmaaktmedia.bordeaux.ui.components.SwitchRow
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxIcons
import nl.markmaaktmedia.bordeaux.ui.theme.LocalAppearance
import nl.markmaaktmedia.bordeaux.ui.theme.ThemeMode

/** One page under Settings. */
enum class SettingsPage { Export, Look, Updates }

/** The frame of every settings page: back button and title, the groups below. Scrolls as one column, with room for the navigation bar. */
@Composable
internal fun SettingsPageFrame(title: String, onBack: () -> Unit, contentPadding: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ScreenHeader(title, onBack = onBack)
        content()
    }
}

/** Light or dark, the accent and the language: the whole look on one page, as in MarkMySteps. */
@Composable
internal fun LookPage(onBack: () -> Unit, contentPadding: PaddingValues) {
    val context = LocalContext.current
    val prefs = context.graph.prefs
    val scope = rememberCoroutineScope()
    val appearance = LocalAppearance.current

    SettingsPageFrame(stringResource(R.string.settings_look), onBack, contentPadding) {
        SectionHeader(stringResource(R.string.appearance_theme))
        SettingsGroup {
            ContentRow(0, 2, BordeauxIcons.DarkMode, stringResource(R.string.appearance_mode)) {
                val names = mapOf(
                    ThemeMode.SYSTEM to stringResource(R.string.appearance_system),
                    ThemeMode.LIGHT to stringResource(R.string.appearance_light),
                    ThemeMode.DARK to stringResource(R.string.appearance_dark),
                )
                SegmentedPillRow(ThemeMode.entries, appearance.mode, { names.getValue(it) }, { scope.launch { prefs.setThemeMode(it) } }, equalWidth = true)
            }
            SwitchRow(
                1, 2, BordeauxIcons.Palette, stringResource(R.string.appearance_wallpaper_accent), stringResource(R.string.appearance_wallpaper_accent_sub),
                appearance.wallpaperAccent, { scope.launch { prefs.setWallpaperAccent(it) } },
            )
        }
        Spacer(Modifier.height(12.dp))
        SettingsGroup {
            ContentRow(0, 1, BordeauxIcons.Language, stringResource(R.string.settings_language)) {
                // Changing it restarts the activity, so the current choice always comes from the live configuration.
                val current = AppLanguage.chosen(context)
                val names = mapOf(
                    "" to stringResource(R.string.language_system),
                    "en" to stringResource(R.string.language_english),
                    "nl" to stringResource(R.string.language_dutch),
                )
                SegmentedPillRow(listOf("", "en", "nl"), current.takeIf { it in names } ?: "", { names.getValue(it) }, { AppLanguage.set(context, it) }, equalWidth = true)
            }
        }
    }
}

/** The qualities on offer. 95 is the default: Instagram recompresses anyway, and below 92 the sky starts to band. */
internal val Qualities = listOf(90, 92, 95, 98)

/** What every export keeps or leaves out. Border width, colour and size are chosen on the photo itself. */
@Composable
internal fun ExportPage(onBack: () -> Unit, contentPadding: PaddingValues) {
    val prefs = LocalContext.current.graph.prefs
    val scope = rememberCoroutineScope()
    val settings by prefs.export.collectAsState(ExportSettings())

    SettingsPageFrame(stringResource(R.string.settings_export), onBack, contentPadding) {
        SectionHeader(stringResource(R.string.badge_hdr))
        SettingsGroup {
            SwitchRow(
                0, 2, BordeauxIcons.Hdr, stringResource(R.string.settings_keep_hdr), stringResource(R.string.settings_keep_hdr_sub),
                settings.look.keepHdr, { scope.launch { prefs.setKeepHdr(it) } },
            )
            // Only means something while the gain map is written.
            SwitchRow(
                1, 2, BordeauxIcons.Bright, stringResource(R.string.settings_bright_border), stringResource(R.string.settings_bright_border_sub),
                settings.look.brightBorder, { scope.launch { prefs.setBrightBorder(it) } }, enabled = settings.look.keepHdr,
            )
        }
        Spacer(Modifier.height(12.dp))
        SettingsGroup {
            ContentRow(0, 2, BordeauxIcons.Quality, stringResource(R.string.settings_quality)) {
                SegmentedPillRow(Qualities, settings.quality.takeIf { it in Qualities } ?: 95, { it.toString() }, { scope.launch { prefs.setQuality(it) } }, equalWidth = true)
            }
            SwitchRow(
                1, 2, BordeauxIcons.LocationOff, stringResource(R.string.settings_remove_location), stringResource(R.string.settings_remove_location_sub),
                !settings.keepLocation, { scope.launch { prefs.setKeepLocation(!it) } },
            )
        }
    }
}
