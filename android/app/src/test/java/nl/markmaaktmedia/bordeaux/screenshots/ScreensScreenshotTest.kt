package nl.markmaaktmedia.bordeaux.screenshots

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import nl.markmaaktmedia.bordeaux.ExportState
import nl.markmaaktmedia.bordeaux.PhotosState
import nl.markmaaktmedia.bordeaux.R
import nl.markmaaktmedia.bordeaux.border.BorderLook
import nl.markmaaktmedia.bordeaux.border.ExportSettings
import nl.markmaaktmedia.bordeaux.border.Exported
import nl.markmaaktmedia.bordeaux.data.PhotoEdit
import nl.markmaaktmedia.bordeaux.border.Verification
import nl.markmaaktmedia.bordeaux.photo.GalleryAccess
import nl.markmaaktmedia.bordeaux.photo.GalleryFilter
import nl.markmaaktmedia.bordeaux.photo.GalleryPhoto
import nl.markmaaktmedia.bordeaux.photo.PickedPhoto
import nl.markmaaktmedia.bordeaux.photo.ThumbSource
import nl.markmaaktmedia.bordeaux.ui.GalleryActions
import nl.markmaaktmedia.bordeaux.ui.GalleryContent
import nl.markmaaktmedia.bordeaux.ui.GalleryUi
import nl.markmaaktmedia.bordeaux.ui.PhotosActions
import nl.markmaaktmedia.bordeaux.ui.PhotosScreen
import nl.markmaaktmedia.bordeaux.ui.SettingsPageScreen
import nl.markmaaktmedia.bordeaux.ui.SettingsScreen
import nl.markmaaktmedia.bordeaux.ui.settings.SettingsPage
import nl.markmaaktmedia.bordeaux.ui.components.FloatingNavBar
import nl.markmaaktmedia.bordeaux.ui.components.NavItem
import nl.markmaaktmedia.bordeaux.ui.theme.Appearance
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxIcons
import nl.markmaaktmedia.bordeaux.ui.theme.BordeauxTheme
import nl.markmaaktmedia.bordeaux.ui.theme.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The main screens as PNGs, for checking the look without a phone and for the README. Run with -Pscreenshots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class ScreensScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val padding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 112.dp)

    @Test fun photosLight() = shot("photos", ThemeMode.LIGHT, 0) { PhotosScreen(picked(), ExportSettings(), setOf(Uri.parse("content://test/3")), noThumbs, PhotosActions(), padding) }
    @Test fun photosDark() = shot("photos-dark", ThemeMode.DARK, 0) { PhotosScreen(picked(), ExportSettings(fraction = 0.08f, look = BorderLook(color = Color.BLACK)), emptySet(), noThumbs, PhotosActions(), padding) }

    /** Going through a tab: the rest of it in the strip, ticks on what was saved, and this photo saved as it is. */
    @Test fun photosFromATab() {
        RuntimeEnvironment.setQualifiers("+h1400dp")
        val at = tab[3]
        val state = PhotosState(
            editing = true, folder = tab, at = at.uri,
            read = mapOf(at.uri to PickedPhoto(at.uri, at.width, at.height, "image/jpeg", true, picture(480, 360, Color.rgb(20, 40, 60), Color.rgb(120, 180, 220)))),
        )
        shot("photos-tab", ThemeMode.LIGHT, 0) { PhotosScreen(state, ExportSettings(), setOf(tab[1].uri, tab[2].uri, at.uri), tabThumbs, PhotosActions(), padding) }
    }

    /** The whole screen after a save, on a tall window so the result card is in the picture. */
    @Test fun photosSaved() {
        RuntimeEnvironment.setQualifiers("+h1800dp")
        val settings = ExportSettings()
        val state = picked().let { s ->
            val verification = Verification(hdrExpected = true, problems = emptyList(), width = 1080, height = 1350, hasGainmap = true, borderChecked = true, xmp = true, iso = true)
            s.copy(export = ExportState.Done(s.job(listOf(s.photos[0]), settings), listOf(Exported(Uri.parse("content://test/out"), "Bordeaux_PXL_0001.jpg", verification, exif = true))))
        }
        shot("photos-saved", ThemeMode.LIGHT, 0) { PhotosScreen(state, settings, setOf(state.photos[0].uri), noThumbs, PhotosActions(), padding) }
    }

    /** A panorama cut into three slides, on a tall window so the slide controls are in the picture. */
    @Test fun photosCarousel() {
        RuntimeEnvironment.setQualifiers("+h2200dp")
        val uri = Uri.parse("content://test/pano")
        val state = PhotosState(
            chosen = listOf(uri), batch = true, editing = true, at = uri,
            read = mapOf(uri to PickedPhoto(uri, 7872, 2912, "image/jpeg", true, picture(800, 296, Color.rgb(40, 70, 150), Color.rgb(250, 170, 90)))),
            edits = mapOf(uri to PhotoEdit(slides = 3)),
        )
        shot("photos-carousel", ThemeMode.LIGHT, 0) { PhotosScreen(state, ExportSettings(), emptySet(), noThumbs, PhotosActions(), padding) }
    }

    /** A photo with its own HDR: strength and glow differ from the defaults, so both say what the default is. */
    @Test fun photosOwnHdr() {
        RuntimeEnvironment.setQualifiers("+h2000dp")
        val state = picked().let { it.edited(it.photos[0].uri) { e -> e.copy(strength = 0.7f, glow = 0.4f) } }
        shot("photos-hdr", ThemeMode.LIGHT, 0) { PhotosScreen(state, ExportSettings(), emptySet(), noThumbs, PhotosActions(), padding) }
    }

    @Test fun settingsLight() = shot("settings", ThemeMode.LIGHT, 1) { SettingsScreen({}, padding) }
    @Test fun settingsDark() = shot("settings-dark", ThemeMode.DARK, 1) { SettingsScreen({}, padding) }
    @Test fun exportSettings() = shot("settings-export", ThemeMode.LIGHT, 1) { SettingsPageScreen(SettingsPage.Export, {}, {}, padding) }
    @Test fun gallerySettings() = shot("settings-gallery", ThemeMode.LIGHT, 1) { SettingsPageScreen(SettingsPage.Gallery, {}, {}, padding) }

    /** The Photos tab: the phone's photos on All, two chosen (a panorama and a portrait), hearts on the favourites, ticks on what was saved. */
    @Test fun gallery() = galleryShot("gallery", ThemeMode.LIGHT, chosen = listOf(tab[2].uri, tab[1].uri))
    @Test fun galleryDark() = galleryShot("gallery-dark", ThemeMode.DARK, chosen = listOf(tab[2].uri, tab[1].uri))

    /** Nothing chosen: a tap opens a photo, the ticks show what is done. */
    @Test fun galleryBrowsing() = galleryShot("gallery-browsing", ThemeMode.LIGHT, chosen = emptyList())

    private fun galleryShot(name: String, mode: ThemeMode, chosen: List<Uri>) {
        val ui = GalleryUi(GalleryAccess.All, GalleryFilter.All, tab, chosen, saved = setOf(tab[0].uri, tab[3].uri, tab[6].uri))
        shot(name, mode, 0) { GalleryContent(ui, tabThumbs, GalleryActions()) }
    }

    private val tab = listOf(
        4000 to 3000, 3072 to 4096, 7872 to 2912, 4096 to 3072, 3000 to 3000, 2912 to 5184, 4000 to 3000,
        3072 to 4096, 3072 to 4096, 5184 to 2912, 4000 to 3000, 3000 to 3000, 3072 to 4096, 4000 to 3000,
    ).mapIndexed { i, (w, h) -> GalleryPhoto(Uri.parse("content://media/external/images/media/$i"), w, h, favourite = i % 4 == 1) }

    private val tabThumbs: ThumbSource by lazy {
        val colours = listOf(
            Color.rgb(36, 64, 140) to Color.rgb(250, 160, 80), Color.rgb(30, 90, 60) to Color.rgb(200, 220, 140),
            Color.rgb(120, 20, 50) to Color.rgb(255, 200, 170), Color.rgb(20, 40, 60) to Color.rgb(120, 180, 220),
        )
        object : ThumbSource {
            val made = tab.mapIndexed { i, p ->
                val (from, to) = colours[i % colours.size]
                p.uri to picture((p.ratio * 240).toInt(), 240, from, to)
            }.toMap()
            override fun cached(uri: Uri) = made[uri]
            override suspend fun load(uri: Uri, width: Int, height: Int, ratio: Float?) = made[uri]
        }
    }

    private val noThumbs = object : ThumbSource {
        override fun cached(uri: Uri): Bitmap? = null
        override suspend fun load(uri: Uri, width: Int, height: Int, ratio: Float?): Bitmap? = null
    }

    @Test fun galleryAccess() {
        val ui = GalleryUi(GalleryAccess.None, GalleryFilter.Favourites, emptyList(), emptyList())
        shot("gallery-access", ThemeMode.LIGHT, 0) { GalleryContent(ui, noThumbs, GalleryActions()) }
    }

    private fun shot(name: String, mode: ThemeMode, tab: Int, nav: Boolean = true, screen: @Composable () -> Unit) {
        compose.setContent {
            BordeauxTheme(Appearance(mode = mode)) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    Box(Modifier.padding(top = 32.dp)) { screen() }
                    if (nav) FloatingNavBar(
                        items = listOf(
                            NavItem(stringResource(R.string.nav_photos), { BordeauxIcons.Photos }),
                            NavItem(stringResource(R.string.nav_settings), { BordeauxIcons.Settings }, { BordeauxIcons.SettingsFilled }),
                        ),
                        selectedIndex = tab,
                        onSelect = {},
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
                    )
                }
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    /** Three made-up photos chosen together: a wide HDR one (on screen), a tall SDR one and a square HDR one. */
    private fun picked(): PhotosState {
        val photos = listOf(
            PickedPhoto(Uri.parse("content://test/1"), 4096, 3072, "image/jpeg", true, picture(480, 360, Color.rgb(36, 64, 140), Color.rgb(250, 160, 80))),
            PickedPhoto(Uri.parse("content://test/2"), 3072, 4096, "image/jpeg", false, picture(360, 480, Color.rgb(30, 90, 60), Color.rgb(200, 220, 140))),
            PickedPhoto(Uri.parse("content://test/3"), 3000, 3000, "image/heic", true, picture(400, 400, Color.rgb(120, 20, 50), Color.rgb(255, 200, 170))),
        )
        return PhotosState(chosen = photos.map { it.uri }, batch = true, editing = true, at = photos[0].uri, read = photos.associateBy { it.uri })
    }

    private fun picture(w: Int, h: Int, from: Int, to: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint().apply { shader = LinearGradient(0f, 0f, 0f, h.toFloat(), from, to, Shader.TileMode.CLAMP) }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = null
        paint.color = Color.rgb(255, 244, 214)
        canvas.drawCircle(w * 0.62f, h * 0.55f, minOf(w, h) / 8f, paint)
        paint.color = Color.rgb(40, 20, 30)
        canvas.drawRect(0f, h * 0.78f, w.toFloat(), h.toFloat(), paint)
        return bitmap
    }
}
