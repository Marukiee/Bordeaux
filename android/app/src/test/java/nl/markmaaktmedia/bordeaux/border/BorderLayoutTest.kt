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
}
