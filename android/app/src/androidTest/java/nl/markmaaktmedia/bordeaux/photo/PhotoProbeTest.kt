package nl.markmaaktmedia.bordeaux.photo

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PhotoProbeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "probe-test").apply { mkdirs() }

    @Test
    fun ultraHdrIsSeenAsHdrWithItsFullSize() {
        val file = UltraHdrFixtures.writeUltraHdr(File(dir, "hdr.jpg"), 1600, 1200)
        val probe = PhotoProbe.probe(context.contentResolver, Uri.fromFile(file))
        val photo = (probe as Probe.Ok).photo
        assertTrue("gain map expected", photo.hdr)
        assertEquals(1600, photo.width)
        assertEquals(1200, photo.height)
        assertEquals("image/jpeg", photo.mimeType)
        // The thumbnail is small and keeps the gain map, so the strip can show HDR too.
        val thumb = assertNotNullAndGet(photo.thumb)
        assertEquals(PhotoProbe.THUMB_EDGE, maxOf(thumb.width, thumb.height))
        assertTrue(thumb.hasGainmap())
    }

    @Test
    fun plainJpegIsNotHdr() {
        val file = UltraHdrFixtures.writeSdr(File(dir, "sdr.jpg"), 800, 600)
        val photo = (PhotoProbe.probe(context.contentResolver, Uri.fromFile(file)) as Probe.Ok).photo
        assertFalse(photo.hdr)
        assertEquals(800, photo.width)
    }

    @Test
    fun brokenFileIsReportedNotDropped() {
        val file = File(dir, "broken.jpg").apply { writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3)) }
        assertTrue(PhotoProbe.probe(context.contentResolver, Uri.fromFile(file)) is Probe.Unreadable)
    }

    @Test
    fun previewKeepsTheGainMap() {
        val file = UltraHdrFixtures.writeUltraHdr(File(dir, "preview.jpg"), 3000, 2000)
        val preview = assertNotNullAndGet(PhotoProbe.preview(context.contentResolver, Uri.fromFile(file), 1000))
        assertEquals(1000, preview.width)
        assertTrue(preview.hasGainmap())
    }

    private fun <T> assertNotNullAndGet(value: T?): T {
        assertNotNull(value)
        return value!!
    }
}
