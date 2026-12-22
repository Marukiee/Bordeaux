package nl.markmaaktmedia.bordeaux.border

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** BorderLayout and CarouselLayout over every format, stop, slide count and odd photo sizes. */
class LayoutSweepTest {
    private val sizes = listOf(
        1 to 1, 2 to 3000, 3000 to 2, 7 to 5, 99 to 101, 1080 to 1350, 4000 to 3000, 3000 to 4000, 4096 to 3072,
        8192 to 6144, 16000 to 12000, 16320 to 12240, 12240 to 16320, 20000 to 1000, 1000 to 20000, 30000 to 6000, 7872 to 2912,
    )
    private val fractions = BorderLayout.WIDTH_STOPS.map { it / 100f }

    /** Large enough that rounding to whole and to gain map pixels should not change the shape. */
    private fun normal(w: Int, h: Int) = min(w, h) >= 100

    @Test fun everySinglePlacementIsSane() {
        val problems = ArrayList<String>()
        for ((sw, sh) in sizes) for (f in fractions) for (format in Format.entries) {
            val tag = "$sw x $sh f=$f $format"
            val p = try {
                BorderLayout.place(sw, sh, f, format)
            } catch (e: Throwable) {
                problems += "$tag: threw $e"; continue
            }
            if (p.width <= 0 || p.height <= 0 || p.photoWidth < 1 || p.photoHeight < 1) problems += "$tag: empty $p"
            if (p.photoX < 0 || p.photoY < 0 || p.photoX + p.photoWidth > p.width || p.photoY + p.photoHeight > p.height) problems += "$tag: photo outside canvas $p"
            if (p.window != PixelRect(p.photoX, p.photoY, p.photoX + p.photoWidth, p.photoY + p.photoHeight)) problems += "$tag: window is not the photo"
            if (max(p.width, p.height) > BorderLayout.MAX_EDGE) problems += "$tag: ${p.width}x${p.height} over MAX_EDGE"
            // So a half or quarter gain map is exactly that both ways (BorderLayout.onGrid); without a border it may be odd.
            val grid = BorderLayout.CANVAS_ALIGN
            val onGrid = p.photoX > 0 && p.photoY > 0 && format.keepsHdr
            if (onGrid && (p.width % grid != 0 || p.height % grid != 0)) problems += "$tag: canvas ${p.width}x${p.height} off the grid"
            format.ratio?.let { r ->
                // On the grid the canvas may be up to a step wider than the shape, never taller.
                val wider = if (onGrid) grid + 1.0 else 1.0
                if (normal(p.width, p.height) && (p.width - p.height * r > wider || p.height * r - p.width > 1.0)) problems += "$tag: canvas shape ${p.width}x${p.height}"
            }
            if (!normal(sw, sh) || !normal(p.photoWidth, p.photoHeight)) continue
            // Shape kept within a pixel of rounding.
            val a = sw.toDouble() / sh
            if (abs(p.photoWidth - p.photoHeight * a) > 1.0 + a && abs(p.photoHeight - p.photoWidth / a) > 1.0 + 1 / a) problems += "$tag: shape ${p.photoWidth}x${p.photoHeight}"
            val b = if (format.ratio == null) p.border else BorderLayout.border(f.toDouble(), p.width, p.height)
            if (format.ratio == null) {
                // Equal all round, but for a few pixels more to reach the grid (BorderLayout.onGrid).
                val right = p.width - p.photoX - p.photoWidth
                val bottom = p.height - p.photoY - p.photoHeight
                val least = min(p.photoX, p.photoY)
                if (maxOf(p.photoX, p.photoY, right, bottom) - least > 2 * BorderLayout.ALIGN || abs(p.photoX - right) > BorderLayout.ALIGN || abs(p.photoY - bottom) > BorderLayout.ALIGN) problems += "$tag: border not equal all round $p"
                if (b % BorderLayout.ALIGN != 0) problems += "$tag: border $b not on gain map pixels"
                // b = f of the short side of the result, within half a gain map pixel and the thin-border floor.
                val want = f * min(p.width, p.height)
                if (f > 0 && abs(b - want) > 1.5 * BorderLayout.ALIGN + 1 && !(b == BorderLayout.ALIGN && want < BorderLayout.ALIGN)) problems += "$tag: border $b, want ${"%.1f".format(want)}"
            } else {
                // The photo fits inside the border of the canvas, on every side, on whole gain map pixels. Growing the
                // canvas onto the grid (BorderLayout.onGrid) can move the border it would get by one step.
                val inside = b - BorderLayout.ALIGN
                if (p.photoX < inside || p.photoY < inside || p.width - p.photoX - p.photoWidth < inside || p.height - p.photoY - p.photoHeight < inside) problems += "$tag: photo crosses border $b: $p"
                if (p.photoX % BorderLayout.ALIGN != 0 || p.photoY % BorderLayout.ALIGN != 0) problems += "$tag: photo edge not on gain map pixels $p"
            }
        }
        if (problems.isNotEmpty()) fail("${problems.size} problems:\n" + problems.take(40).joinToString("\n"))
    }

    @Test fun fullNeverPassesMaxEdgeAndStaysClose() {
        for ((sw, sh) in listOf(16000 to 12000, 16320 to 12240, 12240 to 16320, 30000 to 6000, 20000 to 1000)) for (f in fractions) {
            val p = BorderLayout.place(sw, sh, f)
            assertTrue("$sw x $sh f=$f ${p.width}x${p.height}", max(p.width, p.height) in BorderLayout.MAX_EDGE - 16..BorderLayout.MAX_EDGE)
        }
    }

    /** JPEG stops at 65535 px: a tall strip is at most MAX_EDGE long, in its own shape. */
    @Test fun aTallStripStaysWithinMaxEdge() {
        val p = BorderLayout.place(1000, 60000, BorderLayout.DEFAULT_FRACTION, Format.Original)
        assertTrue("${p.width} x ${p.height}", p.height <= BorderLayout.MAX_EDGE)
        assertEquals(60.0, p.photoHeight.toDouble() / p.photoWidth, 1.0)
    }

    // ---------------------------------------------------------------- carousel

    private val panoramas = listOf(1600 to 1000, 7872 to 2912, 12000 to 2000, 20000 to 1000, 4000 to 3000, 3000 to 4000, 2 to 3000, 1 to 1)

    @Test fun everyCarouselTilesExactly() {
        val problems = ArrayList<String>()
        for ((sw, sh) in panoramas) for (format in Format.entries) for (n in CarouselLayout.MIN_SLIDES..CarouselLayout.MAX_SLIDES)
            for (f in fractions) for (fit in SlideFit.entries) for (join in SlideJoin.entries) {
                val tag = "$sw x $sh $format n=$n f=$f $fit $join"
                val c = try {
                    CarouselLayout.place(sw, sh, n, format, f, fit, join)
                } catch (e: Throwable) {
                    problems += "$tag: threw $e"; continue
                }
                val (w, h) = BorderLayout.instagramCanvas(format.forSlides.ratio!!)
                val b = BorderLayout.border(f.toDouble(), w, h)
                val pw = c.photoWidth
                val ph = c.photoHeight
                if (c.slides.size != n) problems += "$tag: ${c.slides.size} slides"
                c.slides.forEach { if (it.width != w || it.height != h) problems += "$tag: slide ${it.width}x${it.height}" }
                c.slides.forEach { if (it.photoWidth != pw || it.photoHeight != ph) problems += "$tag: slide photo size differs" }
                val shift = if (join == SlideJoin.Seamless) w else w - 2 * b
                if (shift % BorderLayout.ALIGN != 0) problems += "$tag: slide shift $shift not on gain map pixels"
                c.slides.forEachIndexed { i, s ->
                    if (s.photoX != c.slides[0].photoX - i * shift) problems += "$tag: slide $i photoX ${s.photoX}"
                    if (s.photoY != c.slides[0].photoY) problems += "$tag: slide $i photoY"
                    val inner = if (join == SlideJoin.Seamless) PixelRect(0, b, w, h - b) else PixelRect(b, b, w - b, h - b)
                    if (!s.window.isEmpty && s.window.intersect(inner) != s.window) problems += "$tag: slide $i window ${s.window} outside $inner"
                }
                if (fit == SlideFit.Whole && (c.slides[0].photoX % BorderLayout.ALIGN != 0 || c.slides[0].photoY % BorderLayout.ALIGN != 0)) problems += "$tag: whole photo edge off the gain map grid"
                if (join == SlideJoin.Seamless) {
                    if (c.slides.first().window.let { !it.isEmpty && it.left < b }) problems += "$tag: no outer border left"
                    if (c.slides.last().window.let { !it.isEmpty && it.right > w - b }) problems += "$tag: no outer border right"
                }
                // What every slide shows, in the decoded photo's own columns: one run, no gap, no column twice.
                val runs = c.slides.map { s -> s.window }.mapIndexed { i, win -> i to win }.filter { !it.second.isEmpty }
                    .map { (i, win) -> (win.left - c.slides[i].photoX) to (win.right - c.slides[i].photoX) }
                for (k in 1 until runs.size) if (runs[k].first != runs[k - 1].second) problems += "$tag: columns ${runs[k - 1]} then ${runs[k]}"
                val shown = runs.sumOf { it.second - it.first }
                val rows = c.slides.map { it.window }.filter { !it.isEmpty }.map { it.top to it.bottom }.distinct()
                if (rows.size > 1) problems += "$tag: slides show different rows $rows"
                when (fit) {
                    SlideFit.Whole -> {
                        if (runs.firstOrNull()?.first != 0 || runs.lastOrNull()?.second != pw) problems += "$tag: whole photo not all shown: $runs of $pw"
                        if (rows.singleOrNull()?.let { it.second - it.first } != ph) problems += "$tag: rows $rows of $ph"
                    }
                    SlideFit.Fill -> {
                        val area = if (join == SlideJoin.Seamless) n * w - 2 * b else n * (w - 2 * b)
                        if (shown != area) problems += "$tag: fill shows $shown of $area columns"
                        if (rows.singleOrNull() != (b to h - b)) problems += "$tag: fill rows $rows, want ${b to h - b}"
                    }
                }
                if (normal(sw, sh) && normal(pw, ph)) {
                    val a = sw.toDouble() / sh
                    if (abs(pw - ph * a) > 1.0 + a && abs(ph - pw / a) > 1.0 + 1 / a) problems += "$tag: shape ${pw}x$ph vs $a"
                }
            }
        if (problems.isNotEmpty()) fail("${problems.size} problems:\n" + problems.take(40).joinToString("\n"))
    }

    @Test fun theDecodeBudgetHoldsUpToMaxSlides() {
        val problems = ArrayList<String>()
        for ((sw, sh) in (panoramas + listOf(30000 to 1000, 40000 to 1000, 60000 to 1000)).filter { CarouselLayout.isPanorama(it.first, it.second) }) for (format in Format.entries) {
            val max = CarouselLayout.maxSlides(sw, sh, format)
            for (n in CarouselLayout.MIN_SLIDES..max) for (f in fractions) for (fit in SlideFit.entries) for (join in SlideJoin.entries) {
                val c = CarouselLayout.place(sw, sh, n, format, f, fit, join)
                val px = c.photoWidth.toLong() * c.photoHeight
                if (px > CarouselLayout.MAX_PHOTO_PIXELS * 1.01) problems += "$sw x $sh $format n=$n f=$f $fit $join: ${c.photoWidth} x ${c.photoHeight} = ${px / 1_000_000} MP"
            }
        }
        if (problems.isNotEmpty()) fail("${problems.size} over budget, e.g.:\n" + problems.take(10).joinToString("\n"))
    }

    @Test fun maxSlidesIsWithinLimits() {
        for ((sw, sh) in panoramas + listOf(100000 to 10)) for (format in Format.entries) {
            assertTrue(CarouselLayout.maxSlides(sw, sh, format) in CarouselLayout.MIN_SLIDES..CarouselLayout.MAX_SLIDES)
        }
    }

    @Test fun slideCountsOutsideTheRangeAreClamped() {
        assertEquals(2, CarouselLayout.place(7872, 2912, 0, Format.FourFive, 0.025f, SlideFit.Whole, SlideJoin.Seamless).slides.size)
        assertEquals(20, CarouselLayout.place(7872, 2912, 99, Format.FourFive, 0.025f, SlideFit.Whole, SlideJoin.Seamless).slides.size)
    }

    @Test fun nearestStopRoundTripsEveryStop() {
        BorderLayout.WIDTH_STOPS.forEachIndexed { i, s -> assertEquals(i, BorderLayout.nearestStop(s / 100f)) }
        assertEquals(0, BorderLayout.nearestStop(-1f))
        assertEquals(BorderLayout.WIDTH_STOPS.lastIndex, BorderLayout.nearestStop(5f))
    }
}
