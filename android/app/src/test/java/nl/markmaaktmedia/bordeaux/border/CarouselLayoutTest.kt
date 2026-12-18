package nl.markmaaktmedia.bordeaux.border

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarouselLayoutTest {
    private val pano = 7872 to 2912

    @Test fun aPanoramaIsOneAndAPhotoIsNot() {
        assertTrue(CarouselLayout.isPanorama(7872, 2912))
        assertTrue(CarouselLayout.isPanorama(1600, 1000))
        assertFalse(CarouselLayout.isPanorama(4000, 3000))
        assertFalse(CarouselLayout.isPanorama(3000, 4000))
    }

    @Test fun suggestedSlidesFollowTheWidth() {
        assertEquals(3, CarouselLayout.suggested(pano.first, pano.second, Format.FourFive))
        assertEquals(3, CarouselLayout.suggested(pano.first, pano.second, Format.Square))
        assertEquals(2, CarouselLayout.suggested(1600, 1000, Format.Square))
        assertEquals(6, CarouselLayout.suggested(6000, 1250, Format.FourFive))
        // Original and Story are not carousel shapes; slides fall back to 4:5.
        assertEquals(CarouselLayout.suggested(pano.first, pano.second, Format.FourFive), CarouselLayout.suggested(pano.first, pano.second, Format.Original))
    }

    @Test fun theDecodedPhotoStaysWithinBounds() {
        for ((w, h) in listOf(1600 to 1000, 7872 to 2912, 20000 to 2000)) for (format in listOf(Format.FourFive, Format.Square)) {
            val max = CarouselLayout.maxSlides(w, h, format)
            assertTrue(max in CarouselLayout.MIN_SLIDES..CarouselLayout.MAX_SLIDES)
            for (fit in SlideFit.entries) for (join in SlideJoin.entries) {
                val c = CarouselLayout.place(w, h, max, format, 0.05f, fit, join)
                assertTrue("$w x $h $format $fit $join: ${c.photoWidth} x ${c.photoHeight}", c.photoWidth.toLong() * c.photoHeight <= CarouselLayout.MAX_PHOTO_PIXELS * 1.01)
            }
        }
    }

    @Test fun everySlideHasTheSameSize() {
        for (format in listOf(Format.FourFive, Format.ThreeFour, Format.Square)) {
            val c = CarouselLayout.place(pano.first, pano.second, 4, format, 0.05f, SlideFit.Whole, SlideJoin.Seamless)
            assertEquals(4, c.slides.size)
            val (w, h) = BorderLayout.instagramCanvas(format.ratio!!)
            c.slides.forEach { assertEquals(w to h, it.width to it.height) }
        }
    }

    @Test fun seamlessSlidesAreOneStripCutInPieces() {
        for (fit in SlideFit.entries) {
            val c = CarouselLayout.place(pano.first, pano.second, 3, Format.FourFive, 0.05f, fit, SlideJoin.Seamless)
            val w = c.slides[0].width
            c.slides.forEachIndexed { i, s ->
                assertEquals("each slide is the photo shifted by whole slides", c.slides[0].photoX - i * w, s.photoX)
                assertEquals(c.slides[0].photoY, s.photoY)
                assertTrue(s.window.left >= 0 && s.window.right <= w)
            }
            // Inner cuts have no border: the photo runs to the edge and on into the next slide.
            for (i in 0 until c.slides.size - 1) {
                assertEquals("$fit slide $i right edge", w, c.slides[i].window.right)
                assertEquals("$fit slide ${i + 1} left edge", 0, c.slides[i + 1].window.left)
            }
            // The outer ends do.
            assertTrue(c.slides.first().window.left >= 56)
            assertTrue(c.slides.last().window.right <= w - 56)
        }
    }

    @Test fun wholeShowsAllOfThePhoto() {
        val c = CarouselLayout.place(pano.first, pano.second, 3, Format.FourFive, 0.05f, SlideFit.Whole, SlideJoin.Seamless)
        val shown = c.slides.sumOf { it.window.width }
        assertEquals(c.photoWidth, shown)
        c.slides.forEach { assertEquals(c.photoHeight, it.window.height) }
        assertEquals(pano.first.toDouble() / pano.second, c.photoWidth.toDouble() / c.photoHeight, 0.01)
    }

    @Test fun fillLeavesOnlyTheBorder() {
        val c = CarouselLayout.place(pano.first, pano.second, 4, Format.FourFive, 0.05f, SlideFit.Fill, SlideJoin.Seamless)
        val b = BorderLayout.border(0.05, 1080, 1350)
        c.slides.forEach {
            assertEquals(b, it.window.top)
            assertEquals(1350 - b, it.window.bottom)
        }
        assertEquals(b, c.slides.first().window.left)
        assertEquals(1080 - b, c.slides.last().window.right)
        assertTrue("the photo is cut, not squeezed", c.photoHeight > 1350 - 2 * b || c.photoWidth > 4 * 1080 - 2 * b)
    }

    @Test fun framedSlidesEachHaveTheirBorder() {
        val c = CarouselLayout.place(pano.first, pano.second, 3, Format.FourFive, 0.1f, SlideFit.Fill, SlideJoin.Framed)
        val b = BorderLayout.border(0.1, 1080, 1350)
        val inner = 1080 - 2 * b
        c.slides.forEachIndexed { i, s ->
            assertEquals(PixelRect(b, b, 1080 - b, 1350 - b), s.window)
            assertEquals("the panorama continues where the last frame ended", c.slides[0].photoX - i * inner, s.photoX)
        }
    }

    @Test fun noBorderSeamlessIsThePanoramaAlone() {
        val c = CarouselLayout.place(pano.first, pano.second, 3, Format.FourFive, 0f, SlideFit.Fill, SlideJoin.Seamless)
        c.slides.forEach { assertEquals(PixelRect(0, 0, 1080, 1350), it.window) }
    }
}
