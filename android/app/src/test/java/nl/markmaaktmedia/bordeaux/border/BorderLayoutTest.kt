package nl.markmaaktmedia.bordeaux.border

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.min

class BorderLayoutTest {
    private fun check(p: Placement) {
        // The same border all round, but for a few pixels more to put the canvas on the grid (BorderLayout.onGrid).
        assertTrue("$p", abs(p.width - (p.photoX * 2 + p.photoWidth)) <= BorderLayout.ALIGN)
        assertTrue("$p", abs(p.height - (p.photoY * 2 + p.photoHeight)) <= BorderLayout.ALIGN)
        if (p.photoX > 0 && p.photoY > 0) {
            assertEquals("canvas on the grid", 0, p.width % BorderLayout.CANVAS_ALIGN)
            assertEquals(0, p.height % BorderLayout.CANVAS_ALIGN)
        }
        assertTrue("same border on all sides: $p", abs(p.photoX - p.photoY) <= 2 * BorderLayout.ALIGN)
        assertEquals("border on whole gain map pixels", 0, p.border % BorderLayout.ALIGN)
    }

    @Test fun borderIsTheFractionOfTheShortSide() {
        for ((w, h) in listOf(4000 to 3000, 3000 to 4000, 6000 to 2000)) {
            val p = BorderLayout.place(w, h, 0.1f)
            val short = min(p.width, p.height)
            // Within half a gain map pixel, and up to one more for the grid.
            assertTrue("$w x $h: border ${p.border} of $short", abs(p.border - 0.1 * short) <= 1.5 * BorderLayout.ALIGN + 0.5)
        }
    }

    @Test fun noBorderIsThePhotoAlone() {
        val p = BorderLayout.place(4000, 3000, 0f)
        assertEquals(Placement(4000, 3000, 0, 0, 4000, 3000), p)
    }

    @Test fun fullKeepsThePhotoAtItsSizeWhenItFits() {
        val p = BorderLayout.place(4000, 3000, 0.05f)
        check(p)
        assertEquals(4000, p.photoWidth)
        assertEquals(3000, p.photoHeight)
    }

    @Test fun fullNeverPassesTheMaximum() {
        // 200 MP from the Find X9 Ultra, and a long panorama.
        for ((w, h) in listOf(16320 to 12240, 12240 to 16320, 30000 to 6000)) for (f in listOf(0f, 0.1f, 0.2f)) {
            val p = BorderLayout.place(w, h, f)
            check(p)
            assertTrue("$w x $h at $f: ${p.width} x ${p.height}", maxOf(p.width, p.height) <= BorderLayout.MAX_EDGE)
            assertTrue(maxOf(p.width, p.height) > BorderLayout.MAX_EDGE - 16)
            assertEquals(w.toDouble() / h, p.photoWidth.toDouble() / p.photoHeight, 0.01 * w / h)
        }
    }

    @Test fun aThinBorderDoesNotRoundAway() {
        val p = BorderLayout.place(4000, 3000, 0.001f)
        assertEquals(BorderLayout.ALIGN, p.border)
    }

    @Test fun fractionIsCappedAtTwentyPercent() {
        assertEquals(BorderLayout.place(3000, 4000, 0.2f), BorderLayout.place(3000, 4000, 0.9f))
    }

    @Test fun aLandscapePhotoIn45GetsBandsAboveAndBelow() {
        val p = BorderLayout.place(4000, 3000, 0.05f, Format.FourFive)
        assertEquals(0.8, p.width.toDouble() / p.height, 0.002)
        assertEquals(4000, p.photoWidth)
        assertTrue("${p.topBand} above, ${p.border} at the sides", p.topBand > 4 * p.border)
    }

    @Test fun fixedFormatsAtFullSizeKeepThePixels() {
        for (format in listOf(Format.FourFive, Format.ThreeFour, Format.Square, Format.Story)) for ((w, h) in listOf(4000 to 3000, 3000 to 4000)) {
            val p = BorderLayout.place(w, h, 0.05f, format)
            assertEquals(w, p.photoWidth)
            assertEquals(h, p.photoHeight)
            // On the grid never taller than the shape and at most a step wider; a Story (no gain map) within a pixel.
            val slack = if (format.keepsHdr) -1e-6..BorderLayout.CANVAS_ALIGN.toDouble() else -1.0..1.0
            assertTrue("$format $w x $h: ${p.width} x ${p.height}", p.width - p.height * format.ratio!! in slack)
            val b = BorderLayout.border(0.05, p.width, p.height) - BorderLayout.ALIGN
            assertTrue(p.photoX >= b && p.photoY >= b && p.photoX + w <= p.width - b && p.photoY + h <= p.height - b)
        }
    }

    @Test fun aFourFiveCanvasOnTheGridIsExactlyFourFive() {
        // 2112 x 2640 is on the grid and exactly 4:5; 0.8f once made it 2128 wide.
        val p = BorderLayout.place(2000, 1500, BorderLayout.DEFAULT_FRACTION, Format.FourFive)
        assertEquals("$p", p.width * 5, p.height * 4)
        assertEquals(0, p.width % BorderLayout.CANVAS_ALIGN)
    }

    @Test fun fixedFormatsAtFullSizeStayUnderTheMaximum() {
        for (format in listOf(Format.FourFive, Format.Story)) {
            val p = BorderLayout.place(16320, 12240, 0.1f, format)
            assertTrue("${p.width} x ${p.height}", maxOf(p.width, p.height) <= BorderLayout.MAX_EDGE)
            assertTrue(maxOf(p.width, p.height) > BorderLayout.MAX_EDGE * 0.98)
        }
    }

    @Test fun theWindowIsThePhotoForASinglePhoto() {
        val p = BorderLayout.place(4000, 3000, 0.1f, Format.Square)
        assertEquals(PixelRect(p.photoX, p.photoY, p.photoX + p.photoWidth, p.photoY + p.photoHeight), p.window)
    }

    @Test fun theDefaultIsTheBorderOfMarksOwnPosts() {
        // His example: a 3:2 photo in a 1080 square with 27 px on each side, once Instagram has scaled it to 1080.
        val p = BorderLayout.place(6000, 4000, BorderLayout.DEFAULT_FRACTION, Format.Square)
        assertEquals(p.width, p.height)
        assertEquals(27.0, p.window.left * 1080.0 / p.width, 1.0)
        // Centred on whole gain map pixels: the other side can be a few pixels wider, under one at 1080.
        assertEquals(27.0, (p.width - p.window.right) * 1080.0 / p.width, 1.0)
    }

    @Test fun theSliderStopsAtHalfPercentsWhereABorderIsThin() {
        assertEquals(2.5f, BorderLayout.WIDTH_STOPS[BorderLayout.nearestStop(BorderLayout.DEFAULT_FRACTION)])
        assertEquals(0, BorderLayout.nearestStop(0f))
        assertEquals(BorderLayout.WIDTH_STOPS.lastIndex, BorderLayout.nearestStop(BorderLayout.MAX_FRACTION))
        // A width saved by an older version lands on the nearest stop.
        assertEquals(12f, BorderLayout.WIDTH_STOPS[BorderLayout.nearestStop(0.13f)])
        assertEquals(BorderLayout.MAX_FRACTION * 100, BorderLayout.WIDTH_STOPS.last())
    }

}
