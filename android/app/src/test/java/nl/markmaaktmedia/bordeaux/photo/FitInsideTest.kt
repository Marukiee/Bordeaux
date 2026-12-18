package nl.markmaaktmedia.bordeaux.photo

import org.junit.Assert.assertEquals
import org.junit.Test

class FitInsideTest {
    @Test
    fun scalesTheLongEdgeDown() {
        assertEquals(480 to 360, PhotoProbe.fitInside(4000, 3000, 480))
        assertEquals(360 to 480, PhotoProbe.fitInside(3000, 4000, 480))
    }

    @Test
    fun neverScalesUp() {
        assertEquals(300 to 200, PhotoProbe.fitInside(300, 200, 480))
    }

    @Test
    fun aVeryThinPanoramaKeepsAtLeastOnePixel() {
        assertEquals(480 to 1, PhotoProbe.fitInside(100_000, 100, 480))
    }
}
