package nl.markmaaktmedia.bordeaux.photo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a thumbnail from Android is believed: only when it has the photo's own shape. */
class ThumbShapeTest {
    @Test fun theSameShapeRoundedIsBelieved() {
        assertTrue(Thumbs.sameShape(512, 384, 4f / 3))
        // A 6736 x 2489 panorama (Mark's) at 96 px high.
        assertTrue(Thumbs.sameShape(260, 96, 6736f / 2489))
        assertTrue(Thumbs.sameShape(259, 96, 6736f / 2489))
        // A very thin one is a pixel off at most.
        assertTrue(Thumbs.sameShape(1000, 31, 1000f / 30.6f))
    }

    @Test fun anotherShapeIsNot() {
        // Mark's ballet photo on his panorama.
        assertFalse(Thumbs.sameShape(512, 384, 6736f / 2489))
        assertFalse(Thumbs.sameShape(512, 384, 3f / 2))
        assertFalse(Thumbs.sameShape(384, 512, 4f / 3))
        assertFalse(Thumbs.sameShape(512, 288, 4f / 3))
    }

    @Test fun nothingToCompareIsBelieved() {
        assertTrue(Thumbs.sameShape(0, 0, 1.5f))
        assertTrue(Thumbs.sameShape(100, 100, 0f))
    }
}
