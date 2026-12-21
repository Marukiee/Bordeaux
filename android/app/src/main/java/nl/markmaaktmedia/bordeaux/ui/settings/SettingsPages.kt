package nl.markmaaktmedia.bordeaux.ui.settings

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.markmaaktmedia.bordeaux.AppLanguage
import nl.markmaaktmedia.bordeaux.R
import nl.markmaaktmedia.bordeaux.border.ExportSettings
import nl.markmaaktmedia.bordeaux.border.TestCard
import nl.markmaaktmedia.bordeaux.graph
import nl.markmaaktmedia.bordeaux.photo.Gallery
import nl.markmaaktmedia.bordeaux.photo.GalleryFilter
import nl.markmaaktmedia.bordeaux.ui.GLOW_FROM
import nl.markmaaktmedia.bordeaux.ui.PercentSlider
import nl.markmaaktmedia.bordeaux.ui.share
import nl.markmaaktmedia.bordeaux.ui.components.BordeauxDialog
import nl.markmaaktmedia.bordeaux.ui.components.PrimaryPillButton
import nl.markmaaktmedia.bordeaux.ui.ScreenHeader
import nl.markmaaktmedia.bordeaux.ui.components.ActionRow
import nl.markmaaktmedia.bordeaux.ui.components.ContentRow
import nl.markmaaktmedia.bordeaux.ui.components.SectionHeader
import nl.markmaaktmedia.bordeaux.ui.components.SegmentedPillRow
import nl.markmaaktmedia.bordeaux.ui.components.SettingsGroup
import nl.markmaaktmedia.bordeaux.ui.components.SwitchRow
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxIcons
import nl.markmaaktmedia.bordeaux.ui.theme.LocalAppearance
import nl.markmaaktmedia.bordeaux.ui.theme.ThemeMode

/** One page under Settings. */
enum class SettingsPage { Export, Gallery, Look, Updates }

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

/** Which gallery tab the Photos tab opens on. */
@Composable
internal fun GalleryPage(onBack: () -> Unit, contentPadding: PaddingValues) {
    val prefs = LocalContext.current.graph.prefs
    val scope = rememberCoroutineScope()
    val start by prefs.galleryStart.collectAsState(null)

    SettingsPageFrame(stringResource(R.string.settings_gallery), onBack, contentPadding) {
        SettingsGroup {
            ContentRow(0, 1, BordeauxIcons.Photos, stringResource(R.string.settings_gallery_start)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val names = GalleryFilter.entries.associateWith { galleryTabName(it) }
                    SegmentedPillRow(
                        GalleryFilter.entries, start ?: GalleryFilter.All, { names.getValue(it) }, { scope.launch { prefs.setGalleryStart(it) } },
                        // Each as wide as its name: in a slab, four equal ones leave "Favourites" too little room.
                        equalWidth = false,
                    )
                    Text(stringResource(R.string.settings_gallery_start_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** The name of a gallery tab, as on the tab itself. */
@Composable
internal fun galleryTabName(filter: GalleryFilter): String = stringResource(
    when (filter) {
        GalleryFilter.All -> R.string.gallery_all
        GalleryFilter.Favourites -> R.string.gallery_favourites
        GalleryFilter.Camera -> R.string.gallery_camera
        GalleryFilter.Keeper -> R.string.gallery_keeper
    },
)

/** The qualities on offer. 95 is the default: Instagram recompresses anyway, and below 92 the sky starts to band. */
internal val Qualities = listOf(90, 92, 95, 98)

/** What every export keeps or leaves out. Border width, colour and size are chosen on the photo itself. */
@Composable
internal fun ExportPage(onBack: () -> Unit, contentPadding: PaddingValues) {
    val context = LocalContext.current
    val prefs = context.graph.prefs
    val scope = rememberCoroutineScope()
    val settings by prefs.export.collectAsState(ExportSettings())
    // Asked for with the photos, but it can be missing (turned off later): then the location is lost without a word.
    var location by remember { mutableStateOf(Gallery.locationAllowed(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { location = Gallery.locationAllowed(context) }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        location = ok
        // Android no longer asks: the app's own settings page is the way.
        if (!ok) runCatching {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
    }
    val locationMissing = settings.keepLocation && !location

    SettingsPageFrame(stringResource(R.string.settings_export), onBack, contentPadding) {
        SectionHeader(stringResource(R.string.badge_hdr))
        // The sliders move at once and are saved when let go, so a drag is not fifty writes.
        var strength by remember(settings.hdrStrength) { mutableFloatStateOf(settings.hdrStrength) }
        var glow by remember(settings.look.glow) { mutableFloatStateOf(settings.look.glow) }
        var cardBusy by remember { mutableStateOf(false) }
        var cardSaved by remember { mutableStateOf(false) }
        var cardError by remember { mutableStateOf<Int?>(null) }
        // What went wrong, for a screenshot: this is a tool to test with.
        var cardErrorDetail by remember { mutableStateOf<String?>(null) }
        SettingsGroup {
            SwitchRow(
                0, 4, BordeauxIcons.Hdr, stringResource(R.string.settings_keep_hdr), stringResource(R.string.settings_keep_hdr_sub),
                settings.look.keepHdr, { scope.launch { prefs.setKeepHdr(it) } },
            )
            // These two only mean something while the gain map is written.
            ContentRow(1, 4, BordeauxIcons.Hdr, stringResource(R.string.hdr_strength)) {
                DefaultSlider(strength, { strength = it }, { scope.launch { prefs.setHdrStrength(strength) } },
                    stringResource(R.string.badge_sdr), stringResource(R.string.badge_hdr), stringResource(R.string.settings_hdr_strength_sub), settings.look.keepHdr)
            }
            ContentRow(2, 4, BordeauxIcons.Bright, stringResource(R.string.border_glow)) {
                DefaultSlider(glow, { glow = it }, { scope.launch { prefs.setGlow(glow) } },
                    stringResource(R.string.border_glow_low), stringResource(R.string.border_glow_high), stringResource(R.string.settings_glow_sub), settings.look.keepHdr, GLOW_FROM)
            }
            // Made from the newest camera photo with the default HDR strength, so a patch's number is what the slider above should say.
            ActionRow(
                3, 4, BordeauxIcons.Image, stringResource(R.string.testcard_title),
                stringResource(if (cardSaved) R.string.testcard_saved else R.string.testcard_sub),
                onClick = {
                    if (!cardBusy) {
                        cardBusy = true
                        scope.launch {
                            val made = runCatching { withContext(Dispatchers.IO) { TestCard.save(context, settings.hdrStrength) } }
                            cardBusy = false
                            made.onSuccess { cardSaved = true; share(context, listOf(it)) }.onFailure {
                                Log.w("Bordeaux", "test card", it)
                                cardError = if (it is TestCard.NoHdrPhoto) R.string.testcard_no_photo else R.string.testcard_failed
                                cardErrorDetail = if (it is TestCard.NoHdrPhoto) null else "${it.javaClass.simpleName}: ${it.message}"
                            }
                        }
                    }
                },
            )
        }
        cardError?.let { error ->
            BordeauxDialog(
                title = stringResource(error), onDismiss = { cardError = null }, body = cardErrorDetail,
                icon = BordeauxIcons.Error, iconTint = MaterialTheme.colorScheme.error,
                actions = { PrimaryPillButton(label = stringResource(R.string.generic_ok), onClick = { cardError = null }) },
            )
        }
        Spacer(Modifier.height(12.dp))
        val rows = if (locationMissing) 3 else 2
        SettingsGroup {
            ContentRow(0, rows, BordeauxIcons.Quality, stringResource(R.string.settings_quality)) {
                SegmentedPillRow(Qualities, settings.quality.takeIf { it in Qualities } ?: 95, { it.toString() }, { scope.launch { prefs.setQuality(it) } }, equalWidth = true)
            }
            SwitchRow(
                1, rows, BordeauxIcons.LocationOff, stringResource(R.string.settings_remove_location), stringResource(R.string.settings_remove_location_sub),
                !settings.keepLocation, { scope.launch { prefs.setKeepLocation(!it) } },
            )
            if (locationMissing) ActionRow(
                2, rows, BordeauxIcons.Info, stringResource(R.string.settings_location_missing), stringResource(R.string.settings_location_missing_sub),
                { askLocation.launch(Manifest.permission.ACCESS_MEDIA_LOCATION) },
            )
        }
    }
}

/** A default as a percent slider with a line under it on what it does. */
@Composable
private fun DefaultSlider(value: Float, onChange: (Float) -> Unit, onFinished: () -> Unit, start: String, end: String, note: String, enabled: Boolean, from: Int = 0) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        PercentSlider(value, onChange, start, end, onFinished, enabled, from)
        Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
