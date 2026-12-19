package nl.markmaaktmedia.bordeaux.border

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.min

class BorderLayoutTest {
    private fun check(p: Placement) {
        assertEquals(p.width, p.photoX * 2 + p.photoWidth)
        assertEquals(p.height, p.photoY * 2 + p.photoHeight)
        assertEquals("same border on all sides", p.photoX, p.photoY)
        assertEquals("border on whole gain map pixels", 0, p.border % BorderLayout.ALIGN)
    }

    @Test fun instagramIs1080WideForEveryShape() {
        for ((w, h) in listOf(4000 to 3000, 3000 to 4000, 3000 to 3000, 8192 to 2048, 1000 to 1500)) {
            for (f in listOf(0f, 0.03f, 0.1f, 0.2f)) {
                val p = BorderLayout.place(w, h, f, ExportSize.Instagram)
                check(p)
                assertEquals(1080, p.width)
                // The photo keeps its shape, within a pixel of rounding.
                assertEquals(w.toDouble() / h, p.photoWidth.toDouble() / p.photoHeight, 2.0 / p.photoHeight * (w.toDouble() / h))
            }
        }
    }

    @Test fun borderIsTheFractionOfTheShortSide() {
        for ((w, h) in listOf(4000 to 3000, 3000 to 4000, 6000 to 2000)) {
            val p = BorderLayout.place(w, h, 0.1f, ExportSize.Instagram)
            val short = min(p.width, p.height)
            assertTrue("$w x $h: border ${p.border} of $short", abs(p.border - 0.1 * short) <= BorderLayout.ALIGN / 2.0 + 0.5)
        }
    }

    @Test fun noBorderIsThePhotoAlone() {
        val p = BorderLayout.place(4000, 3000, 0f, ExportSize.Full)
        assertEquals(Placement(4000, 3000, 0, 0, 4000, 3000), p)
    }

    @Test fun fullKeepsThePhotoAtItsSizeWhenItFits() {
        val p = BorderLayout.place(4000, 3000, 0.05f, ExportSize.Full)
        check(p)
        assertEquals(4000, p.photoWidth)
        assertEquals(3000, p.photoHeight)
    }

    @Test fun fullNeverPassesTheMaximum() {
        // 200 MP from the Find X9 Ultra, and a long panorama.
        for ((w, h) in listOf(16320 to 12240, 12240 to 16320, 30000 to 6000)) for (f in listOf(0f, 0.1f, 0.2f)) {
            val p = BorderLayout.place(w, h, f, ExportSize.Full)
            check(p)
            assertTrue("$w x $h at $f: ${p.width} x ${p.height}", maxOf(p.width, p.height) <= BorderLayout.MAX_EDGE)
            assertTrue(maxOf(p.width, p.height) > BorderLayout.MAX_EDGE - 16)
            assertEquals(w.toDouble() / h, p.photoWidth.toDouble() / p.photoHeight, 0.01 * w / h)
        }
    }

    @Test fun aThinBorderDoesNotRoundAway() {
        val p = BorderLayout.place(4000, 3000, 0.001f, ExportSize.Instagram)
        assertEquals(BorderLayout.ALIGN, p.border)
    }

    @Test fun fractionIsCappedAtTwentyPercent() {
        assertEquals(BorderLayout.place(3000, 4000, 0.2f, ExportSize.Instagram), BorderLayout.place(3000, 4000, 0.9f, ExportSize.Instagram))
    }

    @Test fun fixedFormatsHaveInstagramsSizes() {
        val sizes = mapOf(Format.FourFive to (1080 to 1350), Format.ThreeFour to (1080 to 1440), Format.Square to (1080 to 1080), Format.Story to (1080 to 1920))
        for ((format, size) in sizes) for ((w, h) in listOf(4000 to 3000, 3000 to 4000, 7872 to 2912, 1000 to 3000)) for (f in listOf(0f, 0.05f, 0.2f)) {
            val p = BorderLayout.place(w, h, f, ExportSize.Instagram, format)
            assertEquals("$format", size, p.width to p.height)
            val b = BorderLayout.border(f.toDouble(), p.width, p.height)
            // The photo fits inside the border, touches it on at least one side, and keeps its shape.
            assertTrue(p.photoX >= b && p.photoY >= b)
            assertTrue(p.photoX + p.photoWidth <= p.width - b && p.photoY + p.photoHeight <= p.height - b)
            assertTrue(p.photoWidth == p.width - 2 * b || p.photoHeight == p.height - 2 * b)
            assertEquals(w.toDouble() / h, p.photoWidth.toDouble() / p.photoHeight, 2.0 / minOf(p.photoWidth, p.photoHeight) * (w.toDouble() / h) + 0.01)
            assertEquals("photo edges on whole gain map pixels", 0, p.photoX % BorderLayout.ALIGN)
            assertEquals(0, p.photoY % BorderLayout.ALIGN)
        }
    }

    @Test fun aLandscapePhotoIn45GetsBandsAboveAndBelow() {
        val p = BorderLayout.place(4000, 3000, 0.05f, ExportSize.Instagram, Format.FourFive)
        assertEquals(1080, p.width)
        assertEquals(1350, p.height)
        assertEquals("5% of 1080 is 54, on whole gain map pixels 56", 56, p.border)
        assertTrue(p.topBand > 200)
    }

    @Test fun fixedFormatsAtFullSizeKeepThePixels() {
        for (format in listOf(Format.FourFive, Format.ThreeFour, Format.Square, Format.Story)) for ((w, h) in listOf(4000 to 3000, 3000 to 4000)) {
            val p = BorderLayout.place(w, h, 0.05f, ExportSize.Full, format)
            assertEquals(w, p.photoWidth)
            assertEquals(h, p.photoHeight)
            assertEquals("$format $w x $h", format.ratio!!.toDouble(), p.width.toDouble() / p.height, 0.002)
            val b = BorderLayout.border(0.05, p.width, p.height)
            assertTrue(p.photoX >= b && p.photoY >= b && p.photoX + w <= p.width - b && p.photoY + h <= p.height - b)
        }
    }

    @Test fun fixedFormatsAtFullSizeStayUnderTheMaximum() {
        for (format in listOf(Format.FourFive, Format.Story)) {
            val p = BorderLayout.place(16320, 12240, 0.1f, ExportSize.Full, format)
            assertTrue("${p.width} x ${p.height}", maxOf(p.width, p.height) <= BorderLayout.MAX_EDGE)
            assertTrue(maxOf(p.width, p.height) > BorderLayout.MAX_EDGE * 0.98)
        }
    }

    @Test fun theWindowIsThePhotoForASinglePhoto() {
        val p = BorderLayout.place(4000, 3000, 0.1f, ExportSize.Instagram, Format.Square)
        assertEquals(PixelRect(p.photoX, p.photoY, p.photoX + p.photoWidth, p.photoY + p.photoHeight), p.window)
    }

    @Test fun theDefaultIsTheBorderOfMarksOwnPosts() {
        // His example: a 3:2 photo in a 1080 square with 27 px on each side; the grid of 4 makes that 28.
        val p = BorderLayout.place(6000, 4000, BorderLayout.DEFAULT_FRACTION, ExportSize.Instagram, Format.Square)
        assertEquals(1080, p.width)
        assertEquals(28, p.window.left)
        assertEquals(1080 - 28, p.window.right)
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
