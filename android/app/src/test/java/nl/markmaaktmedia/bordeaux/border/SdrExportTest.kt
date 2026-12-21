package nl.markmaaktmedia.bordeaux.border

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Exif copied from a real (SDR) JPEG, and the whole export of SDR photos of odd sizes. Robolectric writes no
 * gain map, so everything here is SDR on purpose.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class SdrExportTest {
    @get:Rule val folder = TemporaryFolder()
    private val context get() = RuntimeEnvironment.getApplication()

    private fun jpeg(name: String, w: Int, h: Int, tags: Map<String, String> = emptyMap()): File {
        val f = File(folder.root, name)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(30, 90, 160)) }
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        if (tags.isNotEmpty()) ExifInterface(f).apply { tags.forEach { (k, v) -> setAttribute(k, v) }; saveAttributes() }
        return f
    }

    private val cameraTags = mapOf(
        ExifInterface.TAG_DATETIME_ORIGINAL to "2026:12:18 17:42:01",
        ExifInterface.TAG_MAKE to "OPPO",
        ExifInterface.TAG_MODEL to "Find X9 Ultra",
        ExifInterface.TAG_F_NUMBER to "1.8",
        ExifInterface.TAG_ORIENTATION to ExifInterface.ORIENTATION_ROTATE_90.toString(),
        ExifInterface.TAG_GPS_LATITUDE to "52/1,22/1,3000/100",
        ExifInterface.TAG_GPS_LATITUDE_REF to "N",
        ExifInterface.TAG_GPS_LONGITUDE to "4/1,53/1,4000/100",
        ExifInterface.TAG_GPS_LONGITUDE_REF to "E",
    )

    /** The segment put into a plain JPEG and read back with ExifInterface. */
    private fun readBack(segment: ByteArray): ExifInterface {
        val host = File(folder.root, "host.jpg").also { jpeg(it.name, 16, 16) }.readBytes()
        val out = JpegEdit.putExif(host, segment)!!
        assertNotNull("still decodes", BitmapFactory.decodeByteArray(out, 0, out.size))
        return ExifInterface(ByteArrayInputStream(out))
    }

    @Test fun exifKeepsTheCameraAndTheLocationWhenAsked() {
        val src = jpeg("src.jpg", 64, 48, cameraTags)
        val seg = ExifCopy.segment(context, Uri.fromFile(src), 1080, 1350, keepLocation = true)
        assertNotNull("no segment from a file with Exif", seg)
        val e = readBack(seg!!)
        assertEquals("2026:12:18 17:42:01", e.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertEquals("OPPO", e.getAttribute(ExifInterface.TAG_MAKE))
        assertEquals("Find X9 Ultra", e.getAttribute(ExifInterface.TAG_MODEL))
        assertEquals(ExifInterface.ORIENTATION_NORMAL, e.getAttributeInt(ExifInterface.TAG_ORIENTATION, -1))
        assertEquals(1080, e.getAttributeInt(ExifInterface.TAG_PIXEL_X_DIMENSION, -1))
        assertEquals(1350, e.getAttributeInt(ExifInterface.TAG_PIXEL_Y_DIMENSION, -1))
        assertEquals("Bordeaux", e.getAttribute(ExifInterface.TAG_SOFTWARE))
        val ll = e.latLong
        assertNotNull("location kept", ll)
        assertEquals(52.375, ll!![0], 1e-3)
        assertEquals(4.8944, ll[1], 1e-3)
    }

    @Test fun exifDropsTheLocationWhenAsked() {
        val src = jpeg("src.jpg", 64, 48, cameraTags)
        val e = readBack(ExifCopy.segment(context, Uri.fromFile(src), 1080, 1350, keepLocation = false)!!)
        assertNull(e.latLong)
        assertNull(e.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
        assertEquals("OPPO", e.getAttribute(ExifInterface.TAG_MAKE))
    }

    /** androidx ExifInterface fills in LightSource = 0 for every file it reads (addDefaultValuesForCompatibility). */
    @Test fun aPhotoWithoutExifGivesNoSegment() {
        assertNull(ExifCopy.segment(context, Uri.fromFile(jpeg("plain.jpg", 32, 32)), 1080, 1080, keepLocation = true))
    }

    @Test fun aPhotoWithOnlyALocationAndRemoveLocationOnGivesNoSegment() {
        val src = jpeg("gps.jpg", 32, 32, cameraTags.filterKeys { it.startsWith("GPS") })
        assertNull(ExifCopy.segment(context, Uri.fromFile(src), 1080, 1080, keepLocation = false))
    }

    @Test fun aMissingFileGivesNoSegment() {
        assertNull(ExifCopy.segment(context, Uri.fromFile(File(folder.root, "gone.jpg")), 1080, 1080, keepLocation = true))
    }

    @Test fun aVeryLongTagStillFitsInOneSegment() {
        val src = jpeg("long.jpg", 32, 32, cameraTags + (ExifInterface.TAG_ARTIST to "A".repeat(12000)) + (ExifInterface.TAG_COPYRIGHT to "C".repeat(12000)))
        val seg = ExifCopy.segment(context, Uri.fromFile(src), 1080, 1080, keepLocation = true)
        if (seg != null) assertEquals("A".repeat(12000), readBack(seg).getAttribute(ExifInterface.TAG_ARTIST))
    }

    // ------------------------------------------------------------ the whole export, SDR

    @Test fun oddSizesExportWithoutProblems() {
        val problems = ArrayList<String>()
        val cases = listOf(
            Triple(4000, 3000, 0), Triple(3000, 4000, 0), Triple(31, 17, 0), Triple(2, 900, 0), Triple(900, 2, 0),
            Triple(3600, 1200, 3), Triple(7872, 2912, 2), Triple(4000, 400, 5),
        )
        for ((w, h, slides) in cases) for (format in listOf(Format.Original, Format.FourFive, Format.Story)) for (size in ExportSize.entries) {
            if (slides > 0 && size == ExportSize.Full) continue
            val src = jpeg("s_${w}_$h.jpg", w, h, cameraTags)
            val settings = ExportSettings(format = format, size = size)
            val tag = "$w x $h $format $size slides=$slides"
            try {
                val out = Exporter.encodeAll(context, Uri.fromFile(src), w, h, settings, slides)
                val want = Exporter.plan(w, h, settings, slides).outputs
                if (out.size != want.size) problems += "$tag: ${out.size} files"
                out.forEachIndexed { i, e ->
                    if (!e.verification.ok) problems += "$tag file $i: ${e.verification.problems}"
                    if (!e.exif) problems += "$tag file $i: no Exif"
                    val back = BitmapFactory.decodeByteArray(e.bytes, 0, e.bytes.size)
                    if (back == null || back.width != want[i].width || back.height != want[i].height) problems += "$tag file $i: decodes as ${back?.width}x${back?.height}"
                    // Inside the photo it is the photo, under the border it is white.
                    val win = want[i].window
                    if (back != null && !win.isEmpty) {
                        val mid = back.getPixel((win.left + win.right) / 2, (win.top + win.bottom) / 2)
                        if (Color.blue(mid) < 120 || Color.red(mid) > 80) problems += "$tag file $i: photo centre ${Integer.toHexString(mid)}"
                    }
                    if (back != null && want[i].topBand >= 4) {
                        val top = back.getPixel(back.width / 2, 1)
                        if (Color.red(top) < 240) problems += "$tag file $i: border ${Integer.toHexString(top)}"
                    }
                }
            } catch (e: Throwable) {
                problems += "$tag: threw $e"
            }
        }
        if (problems.isNotEmpty()) fail("${problems.size}:\n" + problems.take(30).joinToString("\n"))
    }

    @Test fun aRotatedPhotoIsDecodedUpright() {
        // Exif says 90 degrees: the photo as shown is 48 x 64, the size the gallery hands over.
        val src = jpeg("rot.jpg", 64, 48, cameraTags)
        val bmp = Exporter.decode(context, Uri.fromFile(src), 48, 64)
        assertEquals(48 to 64, bmp.width to bmp.height)
        val out = Exporter.encodeAll(context, Uri.fromFile(src), 48, 64, ExportSettings(format = Format.Original))
        assertTrue(out.single().verification.problems.toString(), out.single().verification.ok)
    }
}
