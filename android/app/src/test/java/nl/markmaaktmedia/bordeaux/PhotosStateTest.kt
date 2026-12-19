package nl.markmaaktmedia.bordeaux

import android.net.Uri
import nl.markmaaktmedia.bordeaux.border.BorderLook
import nl.markmaaktmedia.bordeaux.border.ExportSettings
import nl.markmaaktmedia.bordeaux.data.PhotoEdit
import nl.markmaaktmedia.bordeaux.photo.GalleryPhoto
import nl.markmaaktmedia.bordeaux.photo.PickedPhoto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The editor goes through a gallery tab, or through what was chosen in the order tapped, however the reading finishes.
 * What is set for a photo stays with the photo.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhotosStateTest {
    private val a = Uri.parse("content://media/external/images/media/1")
    private val b = Uri.parse("content://media/external/images/media/2")
    private val c = Uri.parse("content://media/external/images/media/3")

    private fun photo(uri: Uri) = PickedPhoto(uri, 4000, 3000, "image/jpeg", hdr = true, thumb = null)
    private fun batch(vararg uris: Uri) = PhotosState(chosen = uris.toList(), batch = true, editing = true, at = uris.first())

    @Test fun chosenPhotosKeepTheOrderTheyWereTappedIn() {
        // B is read before A, C last.
        val s = batch(a, b, c).read(b, photo(b)).read(a, photo(a)).read(c, photo(c))
        assertEquals(listOf(a, b, c), s.photos.map { it.uri })
        assertEquals(listOf(a, b, c), s.strip)
        assertEquals(0, s.loading)
    }

    @Test fun thePhotoOnScreenStaysWhenAnotherArrives() {
        val s = batch(a, b).copy(at = b).read(b, photo(b))
        assertEquals(b, s.current?.uri)
        assertEquals(b, s.read(a, photo(a)).current?.uri)
    }

    @Test fun aPhotoTakenOutWhileItIsReadDoesNotComeBack() {
        val s = batch(a, b).without(a).read(a, photo(a))
        assertEquals(listOf(b), s.chosen)
        assertTrue(s.photos.isEmpty())
        assertEquals(1, s.loading)
    }

    @Test fun anUnreadablePhotoDropsOutOfTheChoice() {
        val s = batch(a, b).read(a, null)
        assertEquals(listOf(b), s.chosen)
        assertEquals(1, s.unreadable)
        assertEquals(b, s.at)
        assertTrue(s.editing)
    }

    @Test fun withNothingLeftTheGalleryComesBack() {
        val s = batch(a).read(a, photo(a))
        assertTrue(s.editing)
        assertFalse(s.without(a).editing)
        assertFalse(batch(a).read(a, null).editing)
    }

    @Test fun takingOutThePhotoOnScreenShowsTheNextOne() {
        val s = batch(a, b, c).copy(at = b)
        assertEquals(c, s.without(b).at)
        // The last one taken out: the one before it is shown.
        assertEquals(b, s.copy(at = c).without(c).at)
    }

    @Test fun takingAPhotoOutKeepsWhatWasSetForIt() {
        val s = batch(a, b).edited(a) { it.copy(strength = 0.5f, slides = 3) }
        val left = s.without(a)
        assertEquals(0.5f, left.edits[a]?.strength)
        assertEquals(3, left.slidesOf(a))
    }

    @Test fun aGalleryTabIsTheStripAndHasNoSaveAll() {
        val tab = listOf(a, b, c).map { GalleryPhoto(it, 4000, 3000, favourite = true) }
        val s = PhotosState(editing = true, folder = tab, at = b, chosen = listOf(c)).read(b, photo(b))
        assertEquals(listOf(a, b, c), s.strip)
        assertEquals(b, s.current?.uri)
        // Save all is for what was chosen, not for a whole tab.
        assertTrue(s.photos.isEmpty())
        assertEquals(0, s.loading)
    }

    @Test fun anUnreadablePhotoInATabIsNotChosenAway() {
        val tab = listOf(a, b).map { GalleryPhoto(it, 4000, 3000, favourite = false) }
        val s = PhotosState(editing = true, folder = tab, at = a).read(a, null)
        assertTrue(a in s.failed)
        assertEquals(0, s.unreadable)
        assertNull(s.current)
        assertTrue(s.editing)
        assertFalse(a in s.read(a, photo(a)).failed)
    }

    @Test fun aPhotosOwnHdrOnlyChangesThatPhoto() {
        val defaults = ExportSettings(hdrStrength = 0.8f, look = BorderLook(glow = 0.2f))
        val s = batch(a, b).read(a, photo(a)).read(b, photo(b)).edited(a) { it.copy(strength = 0.4f) }
        assertEquals(0.4f, s.settingsFor(a, defaults).hdrStrength)
        // What a photo did not change follows the default.
        assertEquals(0.2f, s.settingsFor(a, defaults).look.glow)
        assertEquals(defaults, s.settingsFor(b, defaults))
        val job = s.job(s.photos, defaults)
        assertEquals(0.4f, job.settingsOf(a).hdrStrength)
        assertEquals(0.8f, job.settingsOf(b).hdrStrength)
    }

    @Test fun anEditWithNothingInItGoes() {
        val s = batch(a).edited(a) { it.copy(glow = 1f) }
        assertEquals(PhotoEdit(glow = 1f), s.edits[a])
        assertTrue(s.edited(a) { it.copy(glow = null) }.edits.isEmpty())
    }
}
