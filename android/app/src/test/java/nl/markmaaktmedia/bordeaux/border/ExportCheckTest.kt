package nl.markmaaktmedia.bordeaux.border

import android.graphics.Bitmap
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.nio.ByteBuffer

/**
 * Where the check reads the border's gain: in the middle of a wide band, else in a corner. The default 2.5% is 7 gain
 * map pixels, too thin for a band, and was not checked at all before.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExportCheckTest {
    private val fill = 64
    private val photo = 200

    /**
     * A single-channel gain map at a quarter of [p]: [fill] under the border, [photo] under the photo. [noise] is added
     * to the border's outer corner pixel, as JPEG might.
     */
    private fun contents(p: Placement, noise: Int = 0): Bitmap {
        val w = p.width / 4
        val h = p.height / 4
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val bytes = ByteArray(out.rowBytes * h)
        for (y in 0 until h) for (x in 0 until w) {
            val inside = x * 4 in p.window.left until p.window.right && y * 4 in p.window.top until p.window.bottom
            bytes[y * out.rowBytes + x] = (if (inside) photo else fill).toByte()
        }
        bytes[0] = (fill + noise).toByte()
        out.copyPixelsFromBuffer(ByteBuffer.wrap(bytes))
        return out
    }

    @Test fun aWideBandIsReadInItsMiddle() {
        // A landscape photo in 4:5: a deep band above and below.
        val p = Placement(1080, 1352, 28, 336, 1024, 680)
        val sample = assertNotNull(ExportCheck.borderValue(contents(p), p))
        assertArrayEquals(intArrayOf(fill), sample.values)
        assertEquals(3, sample.tolerance)
    }

    @Test fun aSideBandCountsToo() {
        // A portrait photo in 4:5: the top is thin, the sides are wide.
        val p = Placement(1080, 1352, 100, 28, 880, 1296)
        val sample = assertNotNull(ExportCheck.borderValue(contents(p), p))
        assertArrayEquals(intArrayOf(fill), sample.values)
        assertEquals(3, sample.tolerance)
    }

    @Test fun theDefaultBorderIsReadInACorner() {
        // 2.5% of a square photo: 28 px all round, 7 gain map pixels.
        val p = Placement(1080, 1080, 28, 28, 1024, 1024)
        val sample = assertNotNull(ExportCheck.borderValue(contents(p), p))
        assertArrayEquals(intArrayOf(fill), sample.values)
        assertEquals(4, sample.tolerance)
    }

    @Test fun aLandscapeCornerIsReadAsTheMeanOfItsSquare() {
        // 2.5% of a 4:3 photo in its own shape: 20 px, 5 gain map pixels. One pixel 12 off moves the mean of 25 by half.
        val p = Placement(1080, 808, 20, 20, 1040, 768)
        val sample = assertNotNull(ExportCheck.borderValue(contents(p, noise = 12), p))
        assertArrayEquals(intArrayOf(fill), sample.values)
        assertEquals(4, sample.tolerance)
    }

    @Test fun aCornerThinnerThanThreeIsNotRead() {
        val p = Placement(1080, 1080, 8, 8, 1064, 1064)
        assertNull(ExportCheck.borderValue(contents(p), p))
    }

    @Test fun aColourGainMapIsComparedOnBrightness() {
        val meant = intArrayOf(64, 64, 64)
        // JPEG keeps colour at half size: a colourful photo pulls the border's colour about, not its brightness.
        assertEquals(0.0, ExportCheck.mismatch(intArrayOf(74, 59, 64), meant), 0.2)
        // A wrong border is wrong in brightness too.
        assertEquals(10.0, ExportCheck.mismatch(intArrayOf(74, 74, 74), meant), 0.01)
        assertEquals(5.0, ExportCheck.mismatch(intArrayOf(69), intArrayOf(64)), 0.0)
    }

    @Test fun noBorderIsNotRead() {
        val p = Placement(1080, 1080, 0, 0, 1080, 1080)
        assertNull(ExportCheck.borderValue(contents(p), p))
    }

    private fun <T : Any> assertNotNull(value: T?): T {
        assertNotNull("a value", value as Any?)
        return value!!
    }
}
