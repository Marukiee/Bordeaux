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

    /** A single-channel gain map at a quarter of [p]: [fill] under the border, [photo] under the photo. */
    private fun contents(p: Placement): Bitmap {
        val w = p.width / 4
        val h = p.height / 4
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val bytes = ByteArray(out.rowBytes * h)
        for (y in 0 until h) for (x in 0 until w) {
            val inside = x * 4 in p.window.left until p.window.right && y * 4 in p.window.top until p.window.bottom
            bytes[y * out.rowBytes + x] = (if (inside) photo else fill).toByte()
        }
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
        // 2.5% in the photo's own shape: 28 px all round, 7 gain map pixels.
        val p = Placement(1080, 812, 28, 28, 1024, 756)
        val sample = assertNotNull(ExportCheck.borderValue(contents(p), p))
        assertArrayEquals(intArrayOf(fill), sample.values)
        assertEquals(6, sample.tolerance)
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
