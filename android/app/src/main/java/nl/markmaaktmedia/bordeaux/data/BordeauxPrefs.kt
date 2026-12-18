package nl.markmaaktmedia.bordeaux.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import nl.markmaaktmedia.bordeaux.ui.theme.Appearance
import nl.markmaaktmedia.bordeaux.ui.theme.ThemeMode

private val Context.store by preferencesDataStore("bordeaux")

/** De instellingen van de app. Niets hiervan wijzigt ooit een origineel: Bordeaux schrijft alleen nieuwe bestanden. */
class BordeauxPrefs(private val context: Context) {
    private val data get() = context.store.data

    private object K {
        val themeMode = stringPreferencesKey("theme_mode")
        val wallpaperAccent = booleanPreferencesKey("wallpaper_accent")
    }

    val appearance: Flow<Appearance> = data.map { p ->
        Appearance(
            mode = p[K.themeMode]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
            wallpaperAccent = p[K.wallpaperAccent] ?: false,
        )
    }.distinctUntilChanged()
    suspend fun setThemeMode(mode: ThemeMode) = edit { it[K.themeMode] = mode.name }
    suspend fun setWallpaperAccent(on: Boolean) = edit { it[K.wallpaperAccent] = on }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit): Preferences =
        context.store.edit { block(it) }
}
