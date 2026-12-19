package nl.markmaaktmedia.bordeaux.border

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Thin lines stay whole lines: decoded at a size libjpeg averages to, the rest averaged too, never skipped. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ResampleTest {
    @Test fun aJpegIsDecodedAtTheNearestSizeLibjpegAveragesTo() {
        // 50 MP and 200 MP to Instagram's 1026 x 770 photo: a quarter and an eighth, never the 7 or 15 that skip pixels.
        assertEquals(4, Resample.sampleSize(8192, 6144, 1026, 770, jpeg = true))
        assertEquals(8, Resample.sampleSize(16320, 12240, 1026, 770, jpeg = true))
        assertEquals(2, Resample.sampleSize(4000, 3000, 1026, 770, jpeg = true))
        // Under twice the size: whole, and only Bordeaux scales.
        assertEquals(1, Resample.sampleSize(2000, 1500, 1026, 770, jpeg = true))
        // Never smaller than asked: 8192 / 8 is 1024, two short of 1026.
        assertEquals(4, Resample.sampleSize(8192, 6144, 1026, 768, jpeg = true))
    }

    @Test fun aHugeDecodeStaysWithinBounds() {
        // A 200 MP photo for a very large carousel: whole would be 800 MB, half is enough.
        assertEquals(2, Resample.sampleSize(16320, 12240, 10000, 7500, jpeg = true))
    }

    @Test fun otherFormatsAreOnlyDecodedSmallerToFit() {
        assertEquals(1, Resample.sampleSize(8192, 6144, 1026, 770, jpeg = false))
        assertEquals(2, Resample.sampleSize(16320, 12240, 1026, 770, jpeg = false))
    }

    @Test fun aThinLineStaysWholeAtAnEighth() {
        val src = Bitmap.createBitmap(800, 800, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        for (i in 0 until 800) src.setPixel(i, i, Color.BLACK)
        val out = Resample.scale(src, 100, 100)
        assertEquals(100, out.width)
        // Every column has the line, equally faint: one pixel in eight, so about an eighth darker. Skipping would leave gaps.
        val darkest = (0 until 100).map { x -> (0 until 100).minOf { y -> Color.red(out.getPixel(x, y)) } }
        assertTrue("gaps: $darkest", darkest.all { it < 240 })
        assertTrue("uneven: $darkest", darkest.max() - darkest.min() < 16)
    }

    @Test fun aThinLineStaysEvenAtAnOddFactor() {
        // 700 to 100: halved twice to 175, and the last factor of 1.75 is where plain bilinear makes a line beaded.
        val src = Bitmap.createBitmap(700, 700, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        for (i in 0 until 700) src.setPixel(i, i, Color.BLACK)
        val out = Resample.scale(src, 100, 100)
        val darkest = (2 until 98).map { x -> (0 until 100).minOf { y -> Color.red(out.getPixel(x, y)) } }
        assertTrue("gaps: $darkest", darkest.all { it < 245 })
        assertTrue("uneven: $darkest", darkest.max() - darkest.min() < 20)
    }

    @Test fun aGainMapKeepsItsValues() {
        val src = Bitmap.createBitmap(400, 300, Bitmap.Config.ALPHA_8).apply { eraseColor(Color.argb(140, 0, 0, 0)) }
        val out = Resample.scale(src, 97, 73)
        assertEquals(Bitmap.Config.ALPHA_8, out.config)
        assertEquals(140, Color.alpha(out.getPixel(48, 36)))
    }
}
