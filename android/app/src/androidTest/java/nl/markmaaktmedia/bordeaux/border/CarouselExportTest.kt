package nl.markmaaktmedia.bordeaux.border

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import nl.markmaaktmedia.bordeaux.photo.UltraHdrFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs

/** Formats and panoramas cut into slides, end to end on a real Android, gain map included. */
@RunWith(AndroidJUnit4::class)
class CarouselExportTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    // As in BorderExportTest: ratioMin 1/2 and ratioMax 8 make "no boost" 64; the photo's gain map is 140, its sun 255.
    private val neutral = 64
    private fun hdrSource(name: String, width: Int, height: Int): File = UltraHdrFixtures.writeUltraHdr(
        File(context.cacheDir, name), width, height,
        gainmap = UltraHdrFixtures.gainmap(width, height, ratioMin = 0.5f, ratioMax = 8f, background = 140),
    )

    private fun decode(bytes: ByteArray): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { d, _, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }

    private fun gainAt(bitmap: Bitmap, x: Int, y: Int): Int {
        val g = bitmap.gainmap!!.gainmapContents
        val gx = (x.toLong() * g.width / bitmap.width).toInt().coerceIn(0, g.width - 1)
        val gy = (y.toLong() * g.height / bitmap.height).toInt().coerceIn(0, g.height - 1)
        val raw = ByteArray(g.rowBytes * g.height)
        g.copyPixelsToBuffer(ByteBuffer.wrap(raw))
        val bpp = if (g.config == Bitmap.Config.ALPHA_8) 1 else 4
        return raw[gy * g.rowBytes + gx * bpp].toInt() and 0xFF
    }

    /** The largest difference of the three channels, 0 to 255. */
    private fun distance(a: Int, b: Int): Int = maxOf(
        abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)),
    )

    @Test fun aFeedFormatHasItsShapeWithANeutralBand() {
        val src = hdrSource("format.jpg", 2000, 1500)
        val out = Exporter.encode(context, Uri.fromFile(src), 2000, 1500, ExportSettings(format = Format.FourFive))
        assertTrue("problems: ${out.verification.problems}", out.verification.hdrOk)
        assertTrue(out.verification.borderChecked)
        val w = out.verification.width
        val h = out.verification.height
        assertEquals(0.8, w.toDouble() / h, 0.002)
        assertEquals("at its own size", 2000, out.placement.photoWidth)
        val back = decode(out.bytes)
        assertEquals(neutral.toDouble(), gainAt(back, w / 2, out.placement.topBand / 2).toDouble(), 3.0)
        assertTrue("sun in the middle", gainAt(back, w / 2, h / 2) > 240)
    }

    @Test fun aStoryIsSdr() {
        val src = hdrSource("story.jpg", 2000, 1500)
        val out = Exporter.encode(context, Uri.fromFile(src), 2000, 1500, ExportSettings(format = Format.Story))
        assertTrue(out.verification.ok)
        assertFalse(out.verification.hdrExpected)
        assertEquals(9.0 / 16, out.verification.width.toDouble() / out.verification.height, 0.002)
        assertFalse(decode(out.bytes).hasGainmap())
    }

    @Test fun seamlessSlidesJoinWithoutASeam() {
        val src = hdrSource("pano.jpg", 3600, 1200)
        val settings = ExportSettings(fraction = 0.05f, format = Format.FourFive, fit = SlideFit.Fill, join = SlideJoin.Seamless)
        val start = System.nanoTime()
        val slides = Exporter.encodeAll(context, Uri.fromFile(src), 3600, 1200, settings, slides = 3)
        Log.i("CarouselExportTest", "3 slides in ${(System.nanoTime() - start) / 1_000_000} ms")
        assertEquals(3, slides.size)
        slides.forEachIndexed { i, s ->
            assertTrue("slide $i: ${s.verification.problems}", s.verification.hdrOk)
            assertTrue("slide $i border measured", s.verification.borderChecked)
            assertEquals(1080 to 1350, s.verification.width to s.verification.height)
        }
        val back = slides.map { decode(it.bytes) }
        val y = 675
        for (i in 0 until 2) {
            val left = back[i].getPixel(1079, y)
            val right = back[i + 1].getPixel(0, y)
            assertTrue("cut $i: colours ${Integer.toHexString(left)} and ${Integer.toHexString(right)}", distance(left, right) <= 10)
            // Both sides of the cut are photo in the gain map as well: the photo's 140, not the border's 64.
            assertEquals(140.0, gainAt(back[i], 1079, y - 300).toDouble(), 6.0)
            assertEquals(140.0, gainAt(back[i + 1], 0, y - 300).toDouble(), 6.0)
        }
        // Far apart in the gradient is far apart in colour, so the check above means something.
        assertTrue(distance(back[0].getPixel(1079, y), back[2].getPixel(0, y)) > 20)
        assertTrue("the sun is in the middle slide", gainAt(back[1], 540, y) > 240)
        assertEquals("outer border is neutral", neutral.toDouble(), gainAt(back[0], 10, y).toDouble(), 3.0)
    }

    @Test fun framedSlidesHaveTheirOwnBorder() {
        val src = hdrSource("framed.jpg", 3600, 1200)
        val settings = ExportSettings(fraction = 0.1f, format = Format.Square, fit = SlideFit.Fill, join = SlideJoin.Framed)
        val slides = Exporter.encodeAll(context, Uri.fromFile(src), 3600, 1200, settings, slides = 3)
        val b = slides[1].placement.window.left
        slides.forEach { assertTrue(it.verification.problems.toString(), it.verification.hdrOk) }
        val middle = decode(slides[1].bytes)
        for (x in listOf(b / 2, 1080 - b / 2)) {
            assertEquals("gain map at $x", neutral.toDouble(), gainAt(middle, x, 540).toDouble(), 3.0)
            assertTrue("white at $x", distance(middle.getPixel(x, 540), Color.WHITE) <= 3)
        }
    }

    @Test fun aCarouselIsSavedInOrder() {
        val src = hdrSource("order.jpg", 3600, 1200)
        val saved = Exporter.export(context, Uri.fromFile(src), 3600, 1200, ExportSettings(), slides = 3)
        try {
            assertEquals(listOf(1, 2, 3), saved.map { it.slide })
            val prefix = saved[0].name.removeSuffix("_01.jpg")
            assertTrue(prefix.startsWith("Bordeaux_"))
            assertEquals(listOf("_01.jpg", "_02.jpg", "_03.jpg").map { prefix + it }, saved.map { it.name })
            saved.forEach { s ->
                context.contentResolver.query(s.uri, arrayOf(MediaStore.Images.Media.RELATIVE_PATH), null, null, null)!!.use {
                    assertTrue(it.moveToFirst())
                    assertTrue(it.getString(0).startsWith("Pictures/Bordeaux"))
                }
            }
        } finally {
            saved.forEach { context.contentResolver.delete(it.uri, null, null) }
        }
    }

    @Test fun sixSlidesOfAWidePanoramaInAFewSeconds() {
        val src = hdrSource("wide.jpg", 8000, 1600)
        val start = System.nanoTime()
        val slides = Exporter.encodeAll(context, Uri.fromFile(src), 8000, 1600, ExportSettings(), slides = 6)
        val ms = (System.nanoTime() - start) / 1_000_000
        Log.i("CarouselExportTest", "6 slides of 8000 x 1600 in $ms ms")
        assertTrue(slides.all { it.verification.ok })
        assertTrue("took $ms ms", ms < 20_000)
    }
}
