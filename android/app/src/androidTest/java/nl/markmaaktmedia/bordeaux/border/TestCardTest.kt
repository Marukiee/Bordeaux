package nl.markmaaktmedia.bordeaux.border

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer

/** The Instagram test card: an Ultra HDR file whose patches carry the boosts their numbers say. */
@RunWith(AndroidJUnit4::class)
class TestCardTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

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

    @Test fun eachPatchHasTheBoostOfItsNumber() {
        val back = decode(TestCard.encode(context, 1f))
        assertEquals(TestCard.WIDTH to TestCard.HEIGHT, back.width to back.height)
        assertTrue(back.hasGainmap())
        val g = back.gainmap!!
        assertEquals(TestCard.OPPO_MAX, g.ratioMax[0], 0.05f)
        val patches = TestCard.patches()
        assertEquals("full boost, then 0% to -50%", 12, patches.size)
        for (p in patches) {
            // The upper middle of the patch: plain white, away from the number and the edges.
            val x = (p.left + p.right) / 2
            val y = p.top + (p.bottom - p.top) / 3
            val c = back.getPixel(x, y)
            assertTrue("white base under ${TestCard.label(p.glow)}", listOf(c shr 16, c shr 8, c).all { (it and 0xFF) >= 250 })
            val boost = GainmapMath.boost(gainAt(back, x, y) / 255f, g.ratioMin[0], g.ratioMax[0], g.gamma[0])
            val wanted = if (p.glow == null) TestCard.OPPO_MAX else Math.pow(TestCard.OPPO_MAX.toDouble(), p.glow.toDouble()).toFloat()
            assertEquals("boost of ${TestCard.label(p.glow)}", wanted, boost, wanted * 0.04f)
        }
    }

    @Test fun theStrengthScalesTheCardLikeAnExport() {
        val back = decode(TestCard.encode(context, 0.5f))
        val g = back.gainmap!!
        val p = TestCard.patches().first { it.glow == -0.4f }
        val x = (p.left + p.right) / 2
        val y = p.top + (p.bottom - p.top) / 3
        val boost = GainmapMath.boost(gainAt(back, x, y) / 255f, g.ratioMin[0], g.ratioMax[0], g.gamma[0])
        assertEquals(Math.pow(TestCard.OPPO_MAX.toDouble(), -0.2).toFloat(), boost, 0.03f)
    }
}
