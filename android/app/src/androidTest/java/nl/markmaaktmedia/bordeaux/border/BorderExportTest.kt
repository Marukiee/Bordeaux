package nl.markmaaktmedia.bordeaux.border

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import nl.markmaaktmedia.bordeaux.photo.PhotoProbe
import nl.markmaaktmedia.bordeaux.photo.Probe
import nl.markmaaktmedia.bordeaux.photo.UltraHdrFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * The border pipeline end to end on a real Android: Ultra HDR in, border, Ultra HDR out, read back. HDR itself cannot be
 * seen on the emulator; what makes it HDR can be checked: the gain map, its settings and its values.
 */
@RunWith(AndroidJUnit4::class)
class BorderExportTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    // ratioMin 1/2 and ratioMax 8: no boost is 64, the photo's own background 140. A border of 0 or 140 would be wrong.
    private val neutral = 64
    private fun hdrSource(name: String, width: Int = 2000, height: Int = 1500): File = UltraHdrFixtures.writeUltraHdr(
        File(context.cacheDir, name), width, height,
        gainmap = UltraHdrFixtures.gainmap(width, height, ratioMin = 0.5f, ratioMax = 8f, background = 140),
    )

    private fun decode(bytes: ByteArray): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { d, _, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }

    /** The raw first channel of the gain map at a point given in output pixels. */
    private fun gainAt(bitmap: Bitmap, x: Int, y: Int): Int {
        val g = bitmap.gainmap!!.gainmapContents
        val gx = (x.toLong() * g.width / bitmap.width).toInt().coerceIn(0, g.width - 1)
        val gy = (y.toLong() * g.height / bitmap.height).toInt().coerceIn(0, g.height - 1)
        val raw = ByteArray(g.rowBytes * g.height)
        g.copyPixelsToBuffer(ByteBuffer.wrap(raw))
        val bpp = if (g.config == Bitmap.Config.ALPHA_8) 1 else 4
        return raw[gy * g.rowBytes + gx * bpp].toInt() and 0xFF
    }

    @Test fun ultraHdrStaysUltraHdrWithANeutralBorder() {
        val src = hdrSource("hdr.jpg")
        val out = Exporter.encode(context, Uri.fromFile(src), 2000, 1500, ExportSettings(fraction = 0.1f, format = Format.Original))
        val v = out.verification
        assertTrue("problems: ${v.problems}", v.ok)
        assertTrue(v.hdrOk)
        assertTrue("border wide enough to measure", v.borderChecked)
        assertTrue("Ultra HDR XMP", v.xmp)
        Log.i("BorderExportTest", "ISO 21496-1 block written: ${v.iso} on API ${Build.VERSION.SDK_INT}")
        assertEquals("at its own size", 2000, out.placement.photoWidth)
        assertEquals(out.placement.width, v.width)
        assertEquals(out.placement.height, v.height)

        val back = decode(out.bytes)
        assertTrue(back.hasGainmap())
        val p = out.placement
        // Border: neutral on all four sides. Photo: still its own gain map, the dark background and the bright sun.
        for ((x, y) in listOf(p.width / 2 to p.photoY / 2, p.width / 2 to p.height - p.photoY / 2, p.photoX / 2 to p.height / 2, p.width - p.photoX / 2 to p.height / 2)) {
            assertEquals("border at $x,$y", neutral.toDouble(), gainAt(back, x, y).toDouble(), 3.0)
        }
        assertEquals("photo background", 140.0, gainAt(back, p.photoX + p.photoWidth / 10, p.photoY + p.photoHeight / 10).toDouble(), 4.0)
        assertTrue("sun", gainAt(back, p.width / 2, p.height / 2) > 240)
    }

    @Test fun metadataIsCopiedAsIs() {
        val src = hdrSource("meta.jpg")
        val out = Exporter.encode(context, Uri.fromFile(src), 2000, 1500, ExportSettings())
        val g = decode(out.bytes).gainmap!!
        assertEquals(0.5f, g.ratioMin[0], 0.01f)
        assertEquals(8f, g.ratioMax[0], 0.08f)
        assertEquals(1f, g.gamma[0], 0.01f)
        assertEquals(1f / 64, g.epsilonSdr[0], 0.001f)
        assertEquals(1f / 64, g.epsilonHdr[0], 0.001f)
        assertEquals(4f, g.displayRatioForFullHdr, 0.04f)
        assertEquals(1f, g.minDisplayRatioForHdrTransition, 0.01f)
    }

    @Test fun theDefaultBorderIsCheckedInACorner() {
        // 2.5% of a 1000 x 750 photo in its own shape: 20 px, 5 gain map pixels, too thin for a band, so a corner is read.
        val src = hdrSource("thin.jpg", 1000, 750)
        val out = Exporter.encode(context, Uri.fromFile(src), 1000, 750, ExportSettings(format = Format.Original))
        assertTrue("problems: ${out.verification.problems}", out.verification.ok)
        assertEquals(20, out.placement.border)
        assertTrue(out.verification.hdrOk)
        assertTrue("corner measured", out.verification.borderChecked)
    }

    @Test fun aBusyPhotoNextToAThinBorderIsNotCalledWrong() {
        // The photo's gain map changes as hard as it can right up to the border, in three channels and at quality 90:
        // what JPEG rings into the corner it reads must stay within its tolerance. In colour, as a 4:2:0 JPEG.
        val w = 2000
        val h = 1500
        val contents = Bitmap.createBitmap(w / 4, h / 4, Bitmap.Config.ARGB_8888)
        for (y in 0 until contents.height) for (x in 0 until contents.width) {
            val on = (x / 6 + y / 6) % 2 == 0
            contents.setPixel(x, y, if (on) Color.rgb(255, 0, 255) else Color.rgb(0, 255, 0))
        }
        val gainmap = UltraHdrFixtures.gainmap(w, h, config = Bitmap.Config.ARGB_8888, ratioMin = 0.5f, ratioMax = 8f).apply {
            gainmapContents = contents
        }
        val src = UltraHdrFixtures.writeUltraHdr(File(context.cacheDir, "busy.jpg"), w, h, gainmap = gainmap)
        val out = Exporter.encode(context, Uri.fromFile(src), w, h, ExportSettings(format = Format.Original, quality = 90))
        val back = decode(out.bytes)
        val read = ExportCheck.borderValue(back.gainmap!!.gainmapContents, out.placement)?.values?.toList()
        Log.i("BorderExportTest", "busy photo, thin border: read $read where 64 was meant")
        assertTrue("problems: ${out.verification.problems}, read $read", out.verification.ok)
        assertTrue("corner measured", out.verification.borderChecked)
    }

    @Test fun aFullGlowUsesTheFullBoost() {
        val src = hdrSource("bright.jpg")
        val out = Exporter.encode(context, Uri.fromFile(src), 2000, 1500, ExportSettings(fraction = 0.1f, look = BorderLook(glow = 1f)))
        assertTrue("problems: ${out.verification.problems}", out.verification.ok)
        assertTrue(out.verification.borderChecked)
        val back = decode(out.bytes)
        assertTrue(gainAt(back, out.placement.width / 2, out.placement.photoY / 2) > 250)
    }

    @Test fun halfAGlowIsCheckedAgainstItsOwnValue() {
        val src = hdrSource("glow.jpg")
        val out = Exporter.encode(context, Uri.fromFile(src), 2000, 1500, ExportSettings(fraction = 0.1f, look = BorderLook(glow = 0.5f)))
        assertTrue("problems: ${out.verification.problems}", out.verification.ok)
        assertTrue(out.verification.borderChecked)
        val expected = GainmapMath.glowByte(0.5f, 8f, 1f, 0.5f)
        assertTrue("brighter than neutral", expected > neutral + 20)
        val back = decode(out.bytes)
        assertEquals(expected.toDouble(), gainAt(back, out.placement.width / 2, out.placement.photoY / 2).toDouble(), 3.0)
    }

    @Test fun aDimmedBorderGoesUnderAMapThatStartsAtNoBoost() {
        // As the Oppo writes it, 0 to 2.3 stops: the file gets a lower floor, the border sits on it, the photo keeps its boost.
        val src = UltraHdrFixtures.writeUltraHdr(
            File(context.cacheDir, "dim.jpg"), 2000, 1500,
            gainmap = UltraHdrFixtures.gainmap(2000, 1500, ratioMin = 1f, ratioMax = 4.9f, background = 140),
        )
        val out = Exporter.encode(context, Uri.fromFile(src), 2000, 1500, ExportSettings(fraction = 0.1f, look = BorderLook(glow = -0.3f)))
        assertTrue("problems: ${out.verification.problems}", out.verification.ok)
        assertTrue(out.verification.hdrOk)
        assertTrue(out.verification.borderChecked)
        val back = decode(out.bytes)
        val g = back.gainmap!!
        val floor = Math.pow(4.9, -0.3).toFloat()
        assertEquals(floor, g.ratioMin[0], 0.01f)
        assertEquals(4.9f, g.ratioMax[0], 0.05f)
        val p = out.placement
        assertEquals("border at the floor", 0.0, gainAt(back, p.width / 2, p.photoY / 2).toDouble(), 3.0)
        val photo = gainAt(back, p.photoX + p.photoWidth / 10, p.photoY + p.photoHeight / 10)
        assertEquals(
            "the photo's boost",
            GainmapMath.boost(140 / 255f, 1f, 4.9f, 1f),
            GainmapMath.boost(photo / 255f, g.ratioMin[0], g.ratioMax[0], g.gamma[0]),
            0.05f,
        )
    }

    @Test fun theGridFloorKeepsBorderAndPhotoAsTheyWere() {
        // For Instagram's grid: the file's floor goes a stop and a quarter under white, nothing on screen moves.
        val src = UltraHdrFixtures.writeUltraHdr(
            File(context.cacheDir, "grid.jpg"), 2000, 1500,
            gainmap = UltraHdrFixtures.gainmap(2000, 1500, ratioMin = 1f, ratioMax = 4.9f, background = 140),
        )
        val out = Exporter.encode(context, Uri.fromFile(src), 2000, 1500, ExportSettings(fraction = 0.1f, gridSdr = true))
        assertTrue("problems: ${out.verification.problems}", out.verification.ok)
        assertTrue(out.verification.hdrOk)
        assertTrue(out.verification.borderChecked)
        val back = decode(out.bytes)
        val g = back.gainmap!!
        assertEquals(Math.pow(2.0, GainmapMath.GRID_FLOOR_STOPS).toFloat(), g.ratioMin[0], 0.01f)
        assertEquals(4.9f, g.ratioMax[0], 0.05f)
        val p = out.placement
        fun boost(b: Int) = GainmapMath.boost(b / 255f, g.ratioMin[0], g.ratioMax[0], g.gamma[0])
        assertEquals("border at no boost", 1f, boost(gainAt(back, p.width / 2, p.photoY / 2)), 0.05f)
        assertEquals(
            "the photo's boost",
            GainmapMath.boost(140 / 255f, 1f, 4.9f, 1f),
            boost(gainAt(back, p.photoX + p.photoWidth / 10, p.photoY + p.photoHeight / 10)),
            0.05f,
        )
    }

    @Test fun halfTheStrengthHalvesTheStops() {
        val src = hdrSource("strength.jpg")
        val out = Exporter.encode(context, Uri.fromFile(src), 2000, 1500, ExportSettings(fraction = 0.1f, hdrStrength = 0.5f))
        val v = out.verification
        assertTrue("problems: ${v.problems}", v.ok)
        assertTrue(v.hdrOk)
        assertTrue(v.borderChecked)
        val back = decode(out.bytes)
        val g = back.gainmap!!
        assertEquals(Math.sqrt(8.0).toFloat(), g.ratioMax[0], 0.05f)
        assertEquals(Math.sqrt(0.5).toFloat(), g.ratioMin[0], 0.01f)
        // The display ratios stay, so a screen weighs the map as before; the pixels of the map are the photo's own.
        assertEquals(4f, g.displayRatioForFullHdr, 0.04f)
        val p = out.placement
        assertEquals("border still neutral", neutral.toDouble(), gainAt(back, p.width / 2, p.photoY / 2).toDouble(), 3.0)
        assertEquals("photo background", 140.0, gainAt(back, p.photoX + p.photoWidth / 10, p.photoY + p.photoHeight / 10).toDouble(), 4.0)
    }

    @Test fun noStrengthIsPlainSdr() {
        val src = hdrSource("strength-0.jpg")
        val out = Exporter.encode(context, Uri.fromFile(src), 2000, 1500, ExportSettings(hdrStrength = 0f))
        assertTrue(out.verification.ok)
        assertFalse(out.verification.hdrExpected)
        assertFalse(decode(out.bytes).hasGainmap())
    }

    @Test fun keepHdrOffGivesAPlainJpeg() {
        val src = hdrSource("sdr-out.jpg")
        val out = Exporter.encode(context, Uri.fromFile(src), 2000, 1500, ExportSettings(look = BorderLook(keepHdr = false)))
        assertTrue(out.verification.ok)
        assertFalse(out.verification.hdrExpected)
        assertFalse(decode(out.bytes).hasGainmap())
    }

    @Test fun sdrInIsSdrOut() {
        val src = UltraHdrFixtures.writeSdr(File(context.cacheDir, "sdr.jpg"), 1600, 1200)
        val out = Exporter.encode(context, Uri.fromFile(src), 1600, 1200, ExportSettings())
        assertTrue(out.verification.ok)
        assertFalse(out.verification.hasGainmap)
    }

    @Test fun borderColourIsTheBase() {
        for (colour in listOf(Color.WHITE, Color.BLACK)) {
            val src = hdrSource("colour.jpg")
            val out = Exporter.encode(context, Uri.fromFile(src), 2000, 1500, ExportSettings(fraction = 0.1f, look = BorderLook(color = colour)))
            val back = decode(out.bytes)
            val c = Color.valueOf(back.getPixel(out.placement.width / 2, out.placement.photoY / 2))
            val expected = if (colour == Color.WHITE) 1f else 0f
            assertEquals(expected, c.red(), 0.02f); assertEquals(expected, c.green(), 0.02f); assertEquals(expected, c.blue(), 0.02f)
        }
    }

    @Test fun fullSizeKeepsThePixels() {
        val src = hdrSource("full.jpg", 3000, 2000)
        val out = Exporter.encode(context, Uri.fromFile(src), 3000, 2000, ExportSettings(fraction = 0.05f, format = Format.Original))
        assertTrue("problems: ${out.verification.problems}", out.verification.ok)
        assertEquals(3000, out.placement.photoWidth)
        assertEquals(out.placement.width, out.verification.width)
    }

    @Test fun exifKeepsDateAndCameraAndDropsLocation() {
        val src = withExif(hdrSource("exif-src.jpg"), orientation = ExifInterface.ORIENTATION_NORMAL)
        val out = Exporter.encode(context, Uri.fromFile(src), 2000, 1500, ExportSettings(keepLocation = false))
        assertTrue("Exif written", out.exif)
        assertTrue("gain map survives the Exif: ${out.verification.problems}", out.verification.hdrOk)
        val exif = ExifInterface(out.bytes.inputStream())
        assertEquals("2026:12:18 10:11:12", exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertEquals("OPPO", exif.getAttribute(ExifInterface.TAG_MAKE))
        assertEquals(ExifInterface.ORIENTATION_NORMAL, exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        assertEquals(out.placement.width, exif.getAttributeInt(ExifInterface.TAG_PIXEL_X_DIMENSION, 0))
        assertNull("location stripped", exif.latLong)

        val kept = Exporter.encode(context, Uri.fromFile(src), 2000, 1500, ExportSettings())
        val loc = ExifInterface(kept.bytes.inputStream()).latLong
        assertNotNull("location kept by default", loc)
        assertEquals(44.84, loc!![0], 0.001)
    }

    @Test fun aRotatedPhotoComesOutUpright() {
        // Stored landscape with "rotate 90" in the Exif, as a phone held upright writes it.
        val src = withExif(hdrSource("rotated.jpg", 2000, 1500), orientation = ExifInterface.ORIENTATION_ROTATE_90)
        val probe = PhotoProbe.probe(context.contentResolver, Uri.fromFile(src)) as Probe.Ok
        assertEquals("seen upright", 1500, probe.photo.width)
        assertEquals(2000, probe.photo.height)
        val out = Exporter.encode(context, Uri.fromFile(src), probe.photo.width, probe.photo.height, ExportSettings(fraction = 0.1f, format = Format.Original))
        assertTrue("problems: ${out.verification.problems}", out.verification.ok)
        assertTrue(out.placement.height > out.placement.width)
        assertEquals(ExifInterface.ORIENTATION_NORMAL, ExifInterface(out.bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
    }

    @Test fun savesIntoPicturesBordeaux() {
        val src = hdrSource("save.jpg")
        val saved = Exporter.export(context, Uri.fromFile(src), 2000, 1500, ExportSettings()).single()
        try {
            context.contentResolver.query(saved.uri, arrayOf(MediaStore.Images.Media.RELATIVE_PATH, MediaStore.Images.Media.DISPLAY_NAME), null, null, null)!!.use {
                assertTrue(it.moveToFirst())
                assertTrue(it.getString(0).startsWith("Pictures/Bordeaux"))
                assertTrue(it.getString(1).startsWith("Bordeaux_"))
            }
            val bytes = context.contentResolver.openInputStream(saved.uri)!!.use { it.readBytes() }
            assertTrue(decode(bytes).hasGainmap())
        } finally {
            context.contentResolver.delete(saved.uri, null, null)
        }
    }

    @Test fun twelveMegapixelsInAFewSeconds() {
        // Saved at its own size in 4:5: about 25 MP with the bands, so more time than a 1080 file took.
        val src = hdrSource("big.jpg", 4000, 3000)
        val start = System.nanoTime()
        val out = Exporter.encode(context, Uri.fromFile(src), 4000, 3000, ExportSettings())
        val ms = (System.nanoTime() - start) / 1_000_000
        Log.i("BorderExportTest", "12 MP in 4:5 in $ms ms")
        assertTrue(out.verification.ok)
        assertTrue("took $ms ms", ms < 20_000)
    }

    /**
     * A wire two pixels thick across a 3600 x 2700 photo, read at a factor of 3.5 as a carousel slide can be.
     * ImageDecoder's own target size kept every third row, and wires came out dashed (Mark, 2026-12-19). Now every
     * column has the wire.
     */
    @Test fun thinLinesStayWhole() {
        val w = 3600
        val h = 2700
        val photo = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        Canvas(photo).drawLine(0f, 1200f, w.toFloat(), 1290f, Paint().apply { color = Color.BLACK; strokeWidth = 2f; isAntiAlias = false })
        val src = File(context.cacheDir, "wires.jpg").also { f -> f.outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 100, it) } }
        val dw = 1028
        val back = Exporter.decode(context, Uri.fromFile(src), dw, 771)
        val s = dw.toDouble() / w
        val darkest = (4 until dw - 4).map { x ->
            val y = ((1201 + 90.0 * x / dw) * s).roundToInt()
            (y - 4..y + 4).minOf { Color.red(back.getPixel(x, it)) }
        }
        Log.i("BorderExportTest", "wire: darkest ${darkest.min()}, lightest ${darkest.max()}")
        assertTrue("gaps in the wire: ${darkest.count { it >= 200 }} of ${darkest.size}", darkest.all { it < 200 })
    }

    /** [file] with Exif in front, as a camera writes it: date, make, a location and [orientation]. */
    private fun withExif(file: File, orientation: Int): File {
        val stand = File(context.cacheDir, "stand.jpg")
        stand.outputStream().use { Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 50, it) }
        val e = ExifInterface(stand)
        e.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:12:18 10:11:12")
        e.setAttribute(ExifInterface.TAG_MAKE, "OPPO")
        e.setAttribute(ExifInterface.TAG_MODEL, "Find X9 Ultra")
        e.setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
        e.setLatLong(44.84, -0.58)
        e.saveAttributes()
        val standBytes = stand.readBytes()
        val seg = JpegEdit.segments(standBytes)!!.first { it.marker == JpegEdit.APP1 && JpegEdit.startsWith(standBytes, it, "Exif\u0000\u0000") }
        val out = JpegEdit.putExif(file.readBytes(), standBytes.copyOfRange(seg.offset, seg.end))!!
        file.writeBytes(out)
        assertTrue("fixture keeps its gain map", decode(out).hasGainmap())
        return file
    }
}
