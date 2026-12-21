package nl.markmaaktmedia.bordeaux.photo

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** All is newest first, also for photos without an Exif date: those count by when their file was written. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GalleryOrderTest {
    private fun dated(id: Long, date: Long) =
        Gallery.Dated(GalleryPhoto(Uri.parse("content://media/external/images/media/$id"), 4000, 3000, favourite = false), date, id)

    @Test fun newestFirstWhateverTheId() {
        // 3 is a download from today (its file date), 1 and 2 camera photos from last year.
        val order = Gallery.newestFirst(listOf(dated(1, 1_700_000_000_000), dated(3, 1_766_000_000_000), dated(2, 1_700_000_500_000)))
        assertEquals(listOf("3", "2", "1"), order.map { it.uri.lastPathSegment })
    }

    @Test fun onTheSameDateTheLastAddedComesFirst() {
        val order = Gallery.newestFirst(listOf(dated(7, 1_000), dated(9, 1_000), dated(8, 1_000)))
        assertEquals(listOf("9", "8", "7"), order.map { it.uri.lastPathSegment })
    }
}
