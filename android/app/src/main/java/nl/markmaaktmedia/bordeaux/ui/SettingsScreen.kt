package nl.markmaaktmedia.bordeaux.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.markmaaktmedia.bordeaux.BuildConfig
import nl.markmaaktmedia.bordeaux.R
import nl.markmaaktmedia.bordeaux.border.ExportSettings
import nl.markmaaktmedia.bordeaux.graph
import nl.markmaaktmedia.bordeaux.ui.components.ActionRow
import nl.markmaaktmedia.bordeaux.ui.components.InfoRow
import nl.markmaaktmedia.bordeaux.ui.components.SettingsGroup
import nl.markmaaktmedia.bordeaux.ui.components.SwitchRow
import nl.markmaaktmedia.bordeaux.photo.GalleryFilter
import nl.markmaaktmedia.bordeaux.ui.settings.ExportPage
import nl.markmaaktmedia.bordeaux.ui.settings.GalleryPage
import nl.markmaaktmedia.bordeaux.ui.settings.galleryTabName
import nl.markmaaktmedia.bordeaux.ui.settings.LookPage
import nl.markmaaktmedia.bordeaux.ui.settings.SettingsPage
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxIcons
import nl.markmaaktmedia.bordeaux.ui.theme.LocalAppearance
import nl.markmaaktmedia.bordeaux.ui.theme.ThemeMode
import nl.markmaaktmedia.bordeaux.ui.update.bordeauxUpdateStyle
import nl.markmaaktmedia.markupdate.UpdateState
import nl.markmaaktmedia.markupdate.ui.UpdateBar

/** The categories on the overview, in groups as in Tandem and Keeper; each opens its own page. */
private enum class SettingsCategory(val page: SettingsPage, val title: Int) {
    Export(SettingsPage.Export, R.string.settings_export),
    Gallery(SettingsPage.Gallery, R.string.settings_gallery),
    Look(SettingsPage.Look, R.string.settings_look),
    Updates(SettingsPage.Updates, R.string.settings_updates),
}

private val Groups = listOf(
    listOf(SettingsCategory.Export, SettingsCategory.Gallery, SettingsCategory.Look),
    listOf(SettingsCategory.Updates),
)

@Composable
private fun SettingsCategory.icon(): Painter = when (this) {
    SettingsCategory.Export -> BordeauxIcons.Save
    SettingsCategory.Gallery -> BordeauxIcons.Photos
    SettingsCategory.Look -> BordeauxIcons.Palette
    SettingsCategory.Updates -> BordeauxIcons.Update
}

/** The line under each category, live from the settings: what is chosen, so it shows without opening the page. */
@Composable
private fun rememberCategorySummaries(): Map<SettingsCategory, String> {
    val graph = LocalContext.current.graph
    val appearance = LocalAppearance.current
    val locale = LocalConfiguration.current.locales[0]
    val languageName = stringResource(if (locale.language == "nl") R.string.language_dutch else R.string.language_english)
    // Following the system is the default and says nothing, so only a chosen theme is named.
    val mode = when (appearance.mode) {
        ThemeMode.LIGHT -> stringResource(R.string.appearance_light)
        ThemeMode.DARK -> stringResource(R.string.appearance_dark)
        ThemeMode.SYSTEM -> null
    }
    val accent = if (appearance.wallpaperAccent) stringResource(R.string.appearance_wallpaper_accent_short) else null
    val look = listOfNotNull(mode, accent, languageName).joinToString(", ")
    val update by graph.updater.state.collectAsState()
    val updates = if (update is UpdateState.Available) stringResource(R.string.settings_updates_summary_available, BuildConfig.VERSION_NAME)
        else stringResource(R.string.settings_updates_summary, BuildConfig.VERSION_NAME)
    val export by graph.prefs.export.collectAsState(ExportSettings())
    val exportLine = stringResource(
        if (export.look.keepHdr) R.string.settings_export_summary_hdr else R.string.settings_export_summary, export.quality,
    )
    val start by graph.prefs.galleryStart.collectAsState(GalleryFilter.All)
    val gallery = stringResource(R.string.settings_gallery_summary, galleryTabName(start))
    return mapOf(SettingsCategory.Export to exportLine, SettingsCategory.Gallery to gallery, SettingsCategory.Look to look, SettingsCategory.Updates to updates)
}

/** The Settings tab: the categories with their line. A tap opens the page; what is on it lives in `ui/settings`. */
@Composable
fun SettingsScreen(onOpen: (SettingsPage) -> Unit, contentPadding: PaddingValues) {
    val summaries = rememberCategorySummaries()
    LazyColumn(Modifier.fillMaxWidth(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenHeader(stringResource(R.string.settings_title)) }
        items(Groups.size) { group ->
            SettingsGroup {
                Groups[group].forEachIndexed { position, category ->
                    ActionRow(position, Groups[group].size, category.icon(), stringResource(category.title), summaries[category].orEmpty(), { onOpen(category.page) })
                }
            }
        }
    }
}

/** The page that belongs to [page]. Back goes to the overview. */
@Composable
fun SettingsPageScreen(page: SettingsPage, onOpen: (SettingsPage) -> Unit, onBack: () -> Unit, contentPadding: PaddingValues) {
    when (page) {
        SettingsPage.Export -> ExportPage(onBack, contentPadding)
        SettingsPage.Gallery -> GalleryPage(onBack, contentPadding)
        SettingsPage.Look -> LookPage(onBack, contentPadding)
        SettingsPage.Updates -> UpdatesScreen(onBack, contentPadding)
    }
}

/** Version and updates, as in Keeper: check by hand, and automatically when the app opens. */
@Composable
fun UpdatesScreen(onBack: () -> Unit, contentPadding: PaddingValues) {
    val graph = LocalContext.current.graph
    val auto by graph.updater.autoCheck.collectAsState()
    val state by graph.updater.state.collectAsState()
    LazyColumn(Modifier.fillMaxWidth(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item { ScreenHeader(stringResource(R.string.settings_updates), onBack = onBack) }
        item {
            SettingsGroup {
                InfoRow(0, 3, BordeauxIcons.Info, stringResource(R.string.settings_version), BuildConfig.VERSION_NAME)
                SwitchRow(1, 3, BordeauxIcons.Update, stringResource(R.string.settings_auto_update), stringResource(R.string.settings_auto_update_sub), auto, { graph.updater.setAutoCheck(it) })
                ActionRow(
                    2, 3, BordeauxIcons.Refresh, stringResource(R.string.settings_check_update),
                    when (val s = state) {
                        is UpdateState.Checking -> stringResource(R.string.settings_checking)
                        is UpdateState.UpToDate -> stringResource(R.string.settings_up_to_date)
                        is UpdateState.Failed -> s.reason
                        is UpdateState.NeedsPermission -> stringResource(R.string.update_needs_permission)
                        else -> null
                    },
                    { graph.updater.checkAsync() },
                )
            }
        }
        // The bar of the update card, here too: only when there is a newer version, also after Later on the card.
        item { UpdateBar(Modifier.fillMaxWidth().padding(top = 8.dp), style = bordeauxUpdateStyle()) }
    }
}
