package nl.markmaaktmedia.bordeaux

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.Gainmap
import android.net.Uri
import nl.markmaaktmedia.bordeaux.border.BorderLayout
import nl.markmaaktmedia.bordeaux.border.BorderLook
import nl.markmaaktmedia.bordeaux.border.BorderRenderer
import nl.markmaaktmedia.bordeaux.border.CarouselLayout
import nl.markmaaktmedia.bordeaux.border.ExifCopy
import nl.markmaaktmedia.bordeaux.border.ExportSize
import nl.markmaaktmedia.bordeaux.border.Format
import nl.markmaaktmedia.bordeaux.border.JpegEdit
import nl.markmaaktmedia.bordeaux.border.SlideFit
import nl.markmaaktmedia.bordeaux.border.SlideJoin
import nl.markmaaktmedia.bordeaux.data.PhotoEditStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.ByteBuffer

/** What the test sweep of 2026-12-21 found, each as small as it gets. All of these failed on 29dcaae. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// 34: Robolectric cannot make Gainmap(Gainmap, Bitmap), which BorderRenderer.copyMetadata uses from 35 on.
@Config(sdk = [34])
class ReviewFindingsTest {
    @get:Rule val folder = TemporaryFolder()

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private fun mpfJpeg(tiff: ByteArray) =
        bytes(0xFF, 0xD8) + JpegEdit.app(JpegEdit.APP2, "MPF\u0000".toByteArray() + tiff) + bytes(0xFF, 0xDA, 0, 2, 0xFF, 0xD9)

    // 1. JpegEdit.segments: fill bytes up to the end of a cut-off file read past the end (JpegEdit.kt:32-35).
    @Test fun fillBytesAtTheEndOfACutOffFile() {
        assertNull(JpegEdit.segments(bytes(0xFF, 0xD8, 0xFF, 0xFF, 0xFF, 0xFF)))
    }

    // 2. Mpf.find: an IFD offset of 2^31 or more turns negative in toInt() (JpegEdit.kt:131-133).
    @Test fun anMpfIfdOffsetPastTwoGigabytes() {
        val tiff = bytes(0x49, 0x49, 0x2A, 0, 0, 0, 0, 0x80) + ByteArray(40)
        assertNull(JpegEdit.mpfImages(mpfJpeg(tiff)))
    }

    // 3. Mpf.find: 16 * count overflows Int, so the bounds check passes (JpegEdit.kt:138-140).
    @Test fun anMpfEntryCountThatOverflows() {
        val tiff = bytes(0x49, 0x49, 0x2A, 0, 8, 0, 0, 0, 1, 0, 0x02, 0xB0, 7, 0, 0xF0, 0xFF, 0xFF, 0xFF, 26, 0, 0, 0, 0, 0, 0, 0) + ByteArray(16)
        assertNull(JpegEdit.mpfImages(mpfJpeg(tiff)))
    }

    // 4. ExifCopy: androidx ExifInterface adds LightSource = 0 to every file it reads, and LightSource is in the copied list,
    //    so "nothing to copy" never happens (ExifCopy.kt:31, 54-58).
    @Test fun aPhotoWithoutExifGivesNoSegment() {
        val f = File(folder.root, "plain.jpg")
        f.outputStream().use { Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        assertNull(ExifCopy.segment(RuntimeEnvironment.getApplication(), Uri.fromFile(f), 1080, 1080, keepLocation = true))
    }

    // 5. BorderLayout.instagram: the photo's own shape at Instagram width has no height limit (BorderLayout.kt:119-129).
    //    2 x 900 gives 1080 x 460856, past JPEG's 65535 limit: "JPEG encoder failed".
    @Test fun instagramOriginalStaysEncodable() {
        val p = BorderLayout.place(2, 900, BorderLayout.DEFAULT_FRACTION, ExportSize.Instagram, Format.Original)
        assertTrue("${p.width} x ${p.height}", p.height <= 65535)
    }

    // 6. CarouselLayout: Fill of a panorama wider than about 31:1 is over MAX_PHOTO_PIXELS at any slide count;
    //    maxSlides only bounds the case where the strip limits the width (CarouselLayout.kt:45-50, 65-68).
    @Test fun fillOfAVeryWidePanoramaStaysInBudget() {
        val c = CarouselLayout.place(40000, 1000, 2, Format.FourFive, 0f, SlideFit.Fill, SlideJoin.Seamless)
        assertTrue("${c.photoWidth} x ${c.photoHeight}", c.photoWidth.toLong() * c.photoHeight <= CarouselLayout.MAX_PHOTO_PIXELS)
    }

    // 7. Carousel seams: in Fill the decoded photo is not a multiple of 4 wide, so its gain map is not exactly a quarter
    //    and one slide shift (1080 px) is not a whole number of gain map pixels: a gain map column is skipped at a seam
    //    (BorderRenderer.kt:63-68 with CarouselLayout.kt:65-67; CarouselLayout's KDoc promises the cuts line up).
    @Test fun carouselSeamsTakeEveryGainMapColumnOnce() {
        val c = CarouselLayout.place(7872, 2912, 3, Format.FourFive, 0.025f, SlideFit.Fill, SlideJoin.Seamless)
        val photo = Bitmap.createBitmap(c.photoWidth, c.photoHeight, Bitmap.Config.ARGB_8888)
        // As Resample.to sizes it: the decoder's quarter, scaled with the photo and rounded (3498 wide -> 875).
        val gw = Math.round(c.photoWidth / 4.0).toInt()
        val gh = Math.round(c.photoHeight / 4.0).toInt()
        val map = Bitmap.createBitmap(gw, gh, Bitmap.Config.ARGB_8888, false, ColorSpace.get(ColorSpace.Named.SRGB))
        val raw = ByteArray(map.rowBytes * gh)
        for (y in 0 until gh) for (x in 0 until gw) { val o = y * map.rowBytes + x * 4; raw[o] = x.toByte(); raw[o + 1] = (x shr 8).toByte(); raw[o + 2] = 7; raw[o + 3] = -1 }
        map.copyPixelsFromBuffer(ByteBuffer.wrap(raw))
        photo.gainmap = Gainmap(map).apply { setRatioMin(0.5f, 0.5f, 0.5f); setRatioMax(8f, 8f, 8f) }
        val columns = c.slides.flatMap { s ->
            val g = BorderRenderer.render(photo, s, BorderLook()).gainmap!!.gainmapContents
            val r = ByteArray(g.rowBytes * g.height).also { g.copyPixelsToBuffer(ByteBuffer.wrap(it)) }
            val y = g.height / 2
            (0 until g.width).map { y * g.rowBytes + it * 4 }.filter { r[it + 2].toInt() == 7 }.map { (r[it].toInt() and 0xFF) + 256 * (r[it + 1].toInt() and 0xFF) }
        }
        assertEquals("every gain map column once, in order", (columns.first()..columns.last()).toList(), columns)
    }

    // 8. PhotoEditStore.load: one entry that is not an object loses every edit, and the next save writes that loss
    //    to disk (PhotoEdits.kt:72-88).
    @Test fun oneBrokenEntryCostsOnlyThatEntry() {
        val f = File(folder.root, "edits.json")
        f.writeText("""{"version":1,"photos":{"content://m/1":{"slides":3},"content://m/2":"broken","content://m/3":{"strength":0.5}}}""")
        assertEquals(2, PhotoEditStore(f).load().size)
    }

    // 9. PhotosState.read(uri, null) on the photo on screen jumps to the first chosen photo; without() goes to the next
    //    (MainViewModel.kt:94 vs 104). Small, but the two ways a photo leaves the strip behave differently.
    @Test fun anUnreadablePhotoOnScreenMakesWayForTheNext() {
        val u = (1..4).map { Uri.parse("content://media/external/images/media/$it") }
        val s = PhotosState(chosen = u, batch = true, editing = true, at = u[2])
        assertEquals(s.without(u[2]).at, s.read(u[2], null).at)
    }
}
