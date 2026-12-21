package nl.markmaaktmedia.bordeaux.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import nl.markmaaktmedia.bordeaux.border.BorderLook
import nl.markmaaktmedia.bordeaux.border.ExportSettings
import nl.markmaaktmedia.bordeaux.border.ExportSize
import nl.markmaaktmedia.bordeaux.border.Format
import nl.markmaaktmedia.bordeaux.border.SlideFit
import nl.markmaaktmedia.bordeaux.border.SlideJoin
import nl.markmaaktmedia.bordeaux.photo.GalleryFilter
import nl.markmaaktmedia.bordeaux.ui.theme.Appearance
import nl.markmaaktmedia.bordeaux.ui.theme.ThemeMode

private val Context.store by preferencesDataStore("bordeaux")

/** De instellingen van de app. Niets hiervan wijzigt ooit een origineel: Bordeaux schrijft alleen nieuwe bestanden. */
class BordeauxPrefs(private val context: Context) {
    private val data get() = context.store.data

    private object K {
        val themeMode = stringPreferencesKey("theme_mode")
        val wallpaperAccent = booleanPreferencesKey("wallpaper_accent")
        // "border_fraction" held widths from before 2.5% became the default (2026-12-19); a new key starts everyone there once.
        val fraction = floatPreferencesKey("border_width")
        val colour = intPreferencesKey("border_colour")
        val size = stringPreferencesKey("export_size")
        val quality = intPreferencesKey("jpeg_quality")
        val keepHdr = booleanPreferencesKey("keep_hdr")
        // The on/off "bright border" from before the glow slider; on counts as a full glow.
        val bright = booleanPreferencesKey("bright_border")
        val glow = floatPreferencesKey("border_glow")
        val strength = floatPreferencesKey("hdr_strength")
        val keepLocation = booleanPreferencesKey("keep_location")
        val gridSdr = booleanPreferencesKey("grid_sdr")
        val format = stringPreferencesKey("format")
        val fit = stringPreferencesKey("slide_fit")
        val join = stringPreferencesKey("slide_join")
        val galleryStart = stringPreferencesKey("gallery_start")
    }

    val appearance: Flow<Appearance> = data.map { p ->
        Appearance(
            mode = p[K.themeMode]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
            wallpaperAccent = p[K.wallpaperAccent] ?: false,
        )
    }.distinctUntilChanged()
    /** How the next export looks and what it keeps. The defaults are the Instagram preset (see [ExportSettings]). */
    val export: Flow<ExportSettings> = data.map { p ->
        val d = ExportSettings()
        ExportSettings(
            fraction = p[K.fraction] ?: d.fraction,
            hdrStrength = p[K.strength] ?: d.hdrStrength,
            look = BorderLook(
                color = p[K.colour] ?: d.look.color,
                keepHdr = p[K.keepHdr] ?: d.look.keepHdr,
                glow = p[K.glow] ?: if (p[K.bright] == true) 1f else d.look.glow,
            ),
            size = p[K.size]?.let { runCatching { ExportSize.valueOf(it) }.getOrNull() } ?: d.size,
            quality = p[K.quality] ?: d.quality,
            keepLocation = p[K.keepLocation] ?: d.keepLocation,
            // On unless turned off (Mark, 2026-12-21): his posts should sit in the grid like the SDR ones.
            gridSdr = p[K.gridSdr] ?: true,
            format = p[K.format]?.let { runCatching { Format.valueOf(it) }.getOrNull() } ?: d.format,
            fit = p[K.fit]?.let { runCatching { SlideFit.valueOf(it) }.getOrNull() } ?: d.fit,
            join = p[K.join]?.let { runCatching { SlideJoin.valueOf(it) }.getOrNull() } ?: d.join,
        )
    }.distinctUntilChanged()
    suspend fun setFraction(v: Float) = edit { it[K.fraction] = v }
    suspend fun setColour(v: Int) = edit { it[K.colour] = v }
    suspend fun setSize(v: ExportSize) = edit { it[K.size] = v.name }
    suspend fun setQuality(v: Int) = edit { it[K.quality] = v }
    suspend fun setKeepHdr(v: Boolean) = edit { it[K.keepHdr] = v }
    suspend fun setGlow(v: Float) = edit { it[K.glow] = v }
    suspend fun setHdrStrength(v: Float) = edit { it[K.strength] = v }
    suspend fun setKeepLocation(v: Boolean) = edit { it[K.keepLocation] = v }
    suspend fun setGridSdr(v: Boolean) = edit { it[K.gridSdr] = v }
    suspend fun setFormat(v: Format) = edit { it[K.format] = v.name }
    suspend fun setFit(v: SlideFit) = edit { it[K.fit] = v.name }
    suspend fun setJoin(v: SlideJoin) = edit { it[K.join] = v.name }

    /** The gallery tab the Photos tab opens on (Mark, 2026-12-19: Favourites, for him). */
    val galleryStart: Flow<GalleryFilter> = data.map { p ->
        p[K.galleryStart]?.let { runCatching { GalleryFilter.valueOf(it) }.getOrNull() } ?: GalleryFilter.All
    }.distinctUntilChanged()
    suspend fun setGalleryStart(v: GalleryFilter) = edit { it[K.galleryStart] = v.name }

    suspend fun setThemeMode(mode: ThemeMode) = edit { it[K.themeMode] = mode.name }
    suspend fun setWallpaperAccent(on: Boolean) = edit { it[K.wallpaperAccent] = on }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit): Preferences =
        context.store.edit { block(it) }
}
