package nl.markmaaktmedia.bordeaux.photo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryLayoutTest {
    private val width = 400f
    private val target = 120f
    private val gap = 3f

    private fun widthOf(row: GalleryRow, ratios: List<Float>) =
        (row.start until row.end).sumOf { (GalleryLayout.shownRatio(ratios[it]) * row.height).toDouble() } + gap * (row.end - row.start - 1)

    @Test fun fullRowsFillTheWidthExactly() {
        val ratios = listOf(1.5f, 0.75f, 1f, 1.33f, 0.56f, 2.7f, 1.5f, 1.5f, 0.8f, 1.78f, 1f, 0.75f)
        val rows = GalleryLayout.rows(ratios, width, target, gap)
        rows.filter { it.full }.forEach { assertEquals(width.toDouble(), widthOf(it, ratios), 0.01) }
        assertEquals(ratios.size, rows.last().end)
        rows.zipWithNext().forEach { (a, b) -> assertEquals(a.end, b.start) }
    }

    @Test fun rowsStayNearTheTargetHeight() {
        val ratios = List(60) { listOf(1.5f, 0.75f, 1f, 1.33f, 0.56f)[it % 5] }
        GalleryLayout.rows(ratios, width, target, gap).filter { it.full }.forEach {
            assertTrue("row ${it.start}..${it.end} is ${it.height}", it.height in target * 0.6f..target * 1.5f)
        }
    }

    @Test fun aWidePanoramaGetsARowOfItsOwn() {
        val ratios = listOf(1.5f, 1.5f, 3.6f, 1.5f, 1.5f)
        val rows = GalleryLayout.rows(ratios, width, target, gap)
        val panorama = rows.first { 2 in it.start until it.end }
        assertEquals(2, panorama.start)
        assertEquals(3, panorama.end)
        assertEquals(width / 3.6f, panorama.height, 0.01f)
    }

    @Test fun theLastRowIsNotStretched() {
        val rows = GalleryLayout.rows(listOf(1f), width, target, gap)
        assertEquals(1, rows.size)
        assertFalse(rows[0].full)
        assertEquals(target, rows[0].height, 0.001f)
    }

    @Test fun extremeShapesAreShownCropped() {
        val rows = GalleryLayout.rows(listOf(12f), width, target, gap)
        assertEquals(width / GalleryLayout.MAX_RATIO, rows[0].height, 0.01f)
    }

    @Test fun nothingGivesNoRows() {
        assertTrue(GalleryLayout.rows(emptyList(), width, target, gap).isEmpty())
    }

    @Test fun aSidewaysPhotoIsTurned() {
        assertEquals(3000 to 4000, Gallery.shown(4000, 3000, 90))
        assertEquals(3000 to 4000, Gallery.shown(4000, 3000, 270))
        assertEquals(4000 to 3000, Gallery.shown(4000, 3000, 180))
        assertEquals(4000 to 3000, Gallery.shown(4000, 3000, 0))
    }
}
