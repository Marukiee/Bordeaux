package nl.markmaaktmedia.bordeaux.border

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TestCardLayoutTest {
    @Test fun twelvePatchesFromFullBoostToTheLowestGlow() {
        val patches = TestCard.patches()
        assertEquals(listOf(null, 0f, -0.05f, -0.1f, -0.15f, -0.2f, -0.25f, -0.3f, -0.35f, -0.4f, -0.45f, -0.5f), patches.map { it.glow })
        assertEquals(listOf("HDR", "0%", "-5%", "-50%"), listOf(patches[0], patches[1], patches[2], patches[11]).map { TestCard.label(it.glow) })
    }

    @Test fun eachPatchRunsToTheTopOrBottomEdgeAndTouchesNothing() {
        // Instagram's grid puts its own white above and below a square post: every patch meets it straight on.
        assertEquals(TestCard.WIDTH, TestCard.HEIGHT)
        val patches = TestCard.patches()
        val area = TestCard.photoArea
        assertEquals(6, patches.count { it.top == 0 })
        assertEquals(6, patches.count { it.bottom == TestCard.HEIGHT })
        for (p in patches) {
            assertTrue("$p", p.left >= 0 && p.right <= TestCard.WIDTH)
            assertTrue("$p clear of the photo", p.bottom <= area.top || p.top >= area.bottom)
            // Even, so a half size gain map has the same edges.
            assertTrue("$p", listOf(p.left, p.top, p.right, p.bottom).all { it % 2 == 0 })
            val (x, y) = TestCard.plainPoint(p)
            assertTrue("$p: $x, $y", x in p.left until p.right && y in p.top until p.bottom)
        }
        for (a in patches) for (b in patches) if (a !== b) {
            assertTrue("$a and $b", a.right <= b.left || b.right <= a.left || a.bottom <= b.top || b.bottom <= a.top)
        }
        assertTrue(area.left >= 0 && area.right <= TestCard.WIDTH && !area.isEmpty)
    }

    @Test fun thePhotoFillsItsAreaWhateverItsShape() {
        val area = TestCard.photoArea
        for ((w, h) in listOf(4000 to 3000, 3000 to 4000, 12000 to 2000, 1000 to 1000, 960 to 420, 50 to 7)) {
            val p = TestCard.placement(w, h)
            assertEquals(area, p.window)
            assertTrue("$w x $h: $p", p.photoX <= area.left && p.photoY <= area.top)
            assertTrue("$w x $h: $p", p.photoX + p.photoWidth >= area.right && p.photoY + p.photoHeight >= area.bottom)
            // The shape stays: within a pixel of rounding.
            assertEquals("$w x $h", w.toDouble() / h, p.photoWidth.toDouble() / p.photoHeight, 2.0 * w / h / minOf(p.photoWidth, p.photoHeight) + 1e-9)
        }
    }
}
