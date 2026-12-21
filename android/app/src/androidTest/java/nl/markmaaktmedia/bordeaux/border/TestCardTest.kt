package nl.markmaaktmedia.bordeaux.border

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import nl.markmaaktmedia.bordeaux.photo.UltraHdrFixtures
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer

/** The Instagram test card: an Ultra HDR file made from a camera photo, whose patches carry the boosts their numbers say. */
@RunWith(AndroidJUnit4::class)
class TestCardTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver
    private val made = ArrayList<Uri>()
    private val max = 4.9f

    @After fun cleanUp() {
        made.forEach { runCatching { resolver.delete(it, null, null) } }
    }

    private fun decode(bytes: ByteArray): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { d, _, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }

    private fun gainAt(b: Bitmap, x: Int, y: Int): Int {
        val g = b.gainmap!!.gainmapContents
        val raw = ByteArray(g.rowBytes * g.height).also { g.copyPixelsToBuffer(ByteBuffer.wrap(it)) }
        val gx = x * g.width / b.width
        val gy = y * g.height / b.height
        val bpp = if (g.config == Bitmap.Config.ALPHA_8) 1 else 4
        return raw[gy * g.rowBytes + gx * bpp].toInt() and 0xFF
    }

    /** As the Oppo writes it: 0 to 2.3 stops. */
    private fun camera(name: String, w: Int = 2000, h: Int = 1500): File = UltraHdrFixtures.writeUltraHdr(
        File(context.cacheDir, name), w, h,
        gainmap = UltraHdrFixtures.gainmap(w, h, config = Bitmap.Config.ARGB_8888, ratioMin = 1f, ratioMax = max, background = 140),
    )

    private fun card(strength: Float): Pair<Bitmap, Placement> {
        val p = TestCard.placement(2000, 1500)
        val photo = Exporter.decode(context, Uri.fromFile(camera("card.jpg")), p.photoWidth, p.photoHeight)
        return decode(TestCard.encode(context, photo, p, strength, exif = null)) to p
    }

    private fun boost(b: Bitmap, x: Int, y: Int): Float {
        val g = b.gainmap!!
        return GainmapMath.boost(gainAt(b, x, y) / 255f, g.ratioMin[0], g.ratioMax[0], g.gamma[0])
    }

    @Test fun eachPatchHasTheBoostOfItsNumber() {
        val (back, _) = card(1f)
        assertEquals(TestCard.WIDTH to TestCard.HEIGHT, back.width to back.height)
        assertEquals(max, back.gainmap!!.ratioMax[0], 0.05f)
        val patches = TestCard.patches()
        assertEquals("full boost, then 0% to -50%", 12, patches.size)
        for (p in patches) {
            // Plain white, away from the number.
            val (x, y) = TestCard.plainPoint(p)
            val c = back.getPixel(x, y)
            assertTrue("white base under ${TestCard.label(p.glow)}", listOf(c shr 16, c shr 8, c).all { (it and 0xFF) >= 250 })
            val wanted = if (p.glow == null) max else Math.pow(max.toDouble(), p.glow.toDouble()).toFloat()
            assertEquals("boost of ${TestCard.label(p.glow)}", wanted, boost(back, x, y), wanted * 0.04f)
        }
    }

    @Test fun theWhiteRunsToTheEdgeOfTheCard() {
        val (back, _) = card(1f)
        for (p in TestCard.patches().filter { it.glow == -0.2f || it.glow == -0.4f }) {
            val (x, _) = TestCard.plainPoint(p)
            val edge = if (p.top == 0) 0 else back.height - 1
            val c = back.getPixel(x, edge)
            assertTrue("white at the edge under ${TestCard.label(p.glow)}", listOf(c shr 16, c shr 8, c).all { (it and 0xFF) >= 250 })
            val wanted = Math.pow(max.toDouble(), p.glow!!.toDouble()).toFloat()
            assertEquals("boost at the edge under ${TestCard.label(p.glow)}", wanted, boost(back, x, edge), wanted * 0.05f)
        }
    }

    @Test fun thePhotoKeepsItsOwnBoost() {
        val (back, _) = card(1f)
        val area = TestCard.photoArea
        // Near the corner of the photo: the fixture's map is 140 there, outside its bright circle.
        val wanted = GainmapMath.boost(140 / 255f, 1f, max, 1f)
        assertEquals(wanted, boost(back, area.left + 20, area.top + 20), 0.06f)
    }

    @Test fun theStrengthScalesTheCardLikeAnExport() {
        val (back, _) = card(0.5f)
        val p = TestCard.patches().first { it.glow == -0.4f }
        val (x, y) = TestCard.plainPoint(p)
        val boost = boost(back, x, y)
        assertEquals(Math.pow(max.toDouble(), -0.2).toFloat(), boost, 0.03f)
    }

    @Test fun theCardIsMadeFromTheNewestCameraPhotoWithAGainMap() {
        fun insert(name: String, file: File): Uri {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "$name-${System.nanoTime()}.jpg")
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/Camera")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)!!
            made += uri
            resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return uri
        }
        insert("hdr", camera("camera-hdr.jpg"))
        // Newer, without a gain map: passed over.
        val sdr = File(context.cacheDir, "camera-sdr.jpg")
        sdr.outputStream().use { Bitmap.createBitmap(2000, 1500, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        insert("sdr", sdr)

        val saved = TestCard.save(context, 1f)
        made += saved
        val back = resolver.openInputStream(saved)!!.use { decode(it.readBytes()) }
        assertTrue(back.hasGainmap())
        // The middle of the photo area is the fixture's light circle, not the grey photo.
        val c = back.getPixel((TestCard.photoArea.left + TestCard.photoArea.right) / 2, (TestCard.photoArea.top + TestCard.photoArea.bottom) / 2)
        assertTrue("photo middle ${Integer.toHexString(c)}", (c shr 16 and 0xFF) > 220 && (c and 0xFF) > 180)
    }
}
