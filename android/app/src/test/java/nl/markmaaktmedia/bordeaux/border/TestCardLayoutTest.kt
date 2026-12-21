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

    @Test fun patchesStayInsideWhatTheGridShowsAndDoNotTouch() {
        val patches = TestCard.patches()
        // The grid shows a 4:5 post as 3:4: 1012 of the 1080 px across.
        val cut = (TestCard.WIDTH - TestCard.HEIGHT * 3 / 4) / 2
        for (p in patches) {
            assertTrue("$p", p.left >= cut && p.right <= TestCard.WIDTH - cut && p.top >= 0 && p.bottom <= TestCard.HEIGHT)
            // Even, so the half size gain map has the same edges.
            assertTrue("$p", listOf(p.left, p.top, p.right, p.bottom).all { it % 2 == 0 })
        }
        for (a in patches) for (b in patches) if (a !== b) {
            assertTrue("$a and $b", a.right <= b.left || b.right <= a.left || a.bottom <= b.top || b.bottom <= a.top)
        }
    }
}
