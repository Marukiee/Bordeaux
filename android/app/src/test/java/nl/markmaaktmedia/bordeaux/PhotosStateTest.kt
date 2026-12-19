package nl.markmaaktmedia.bordeaux

import android.net.Uri
import nl.markmaaktmedia.bordeaux.photo.PickedPhoto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What is chosen in the gallery is the editor's strip: in the order tapped, however the reading finishes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhotosStateTest {
    private val a = Uri.parse("content://media/external/images/media/1")
    private val b = Uri.parse("content://media/external/images/media/2")
    private val c = Uri.parse("content://media/external/images/media/3")

    private fun photo(uri: Uri) = PickedPhoto(uri, 4000, 3000, "image/jpeg", hdr = true, thumb = null)

    @Test fun photosKeepTheOrderTheyWereTappedIn() {
        // B is read before A, C last.
        val s = PhotosState(chosen = listOf(a, b, c)).read(b, photo(b)).read(a, photo(a)).read(c, photo(c))
        assertEquals(listOf(a, b, c), s.photos.map { it.uri })
        assertEquals(0, s.loading)
    }

    @Test fun thePhotoOnScreenStaysWhenAnEarlierOneArrives() {
        val s = PhotosState(chosen = listOf(a, b)).read(b, photo(b))
        assertEquals(b, s.current?.uri)
        val later = s.read(a, photo(a))
        assertEquals(b, later.current?.uri)
        assertEquals(1, later.selected)
    }

    @Test fun aPhotoTakenOutWhileItIsReadDoesNotComeBack() {
        val s = PhotosState(chosen = listOf(a, b)).without(a).read(a, photo(a))
        assertEquals(listOf(b), s.chosen)
        assertTrue(s.photos.isEmpty())
        assertEquals(1, s.loading)
    }

    @Test fun anUnreadablePhotoDropsOutOfTheChoice() {
        val s = PhotosState(chosen = listOf(a, b), editing = true).read(a, null)
        assertEquals(listOf(b), s.chosen)
        assertEquals(1, s.unreadable)
        assertTrue(s.editing)
    }

    @Test fun withNothingLeftTheGalleryComesBack() {
        val s = PhotosState(chosen = listOf(a), editing = true).read(a, photo(a))
        assertTrue(s.editing)
        assertFalse(s.without(a).editing)
        assertFalse(PhotosState(chosen = listOf(a), editing = true).read(a, null).editing)
    }

    @Test fun takingOutThePhotoOnScreenShowsTheNextOne() {
        val s = PhotosState(chosen = listOf(a, b, c), photos = listOf(photo(a), photo(b), photo(c)), selected = 1, slides = mapOf(b to 3))
        val left = s.without(b)
        assertEquals(c, left.current?.uri)
        assertTrue(b !in left.slides)
        // The last one taken out: the one before it is shown.
        assertEquals(b, s.copy(selected = 2).without(c).current?.uri)
    }
}
