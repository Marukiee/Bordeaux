package nl.markmaaktmedia.bordeaux.border

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max

/** The gain map arithmetic on metadata phones do not usually write. */
class GainmapMathEdgeTest {
    private val mins = listOf(0.125f, 0.5f, 0.9f, 1f, 1.5f, 2f)
    private val maxs = listOf(0.5f, 1f, 1.01f, 2f, 8f, 64f)
    private val gammas = listOf(0.25f, 0.5f, 1f, 2.2f, 4f)

    @Test fun neverNaNOrOutOfRange() {
        val problems = ArrayList<String>()
        for (lo in mins) for (hi in maxs) for (g in gammas) for (glow in listOf(-1f, 0f, 0.02f, 0.5f, 0.98f, 1f, 2f)) {
            val n = GainmapMath.neutral(lo, hi, g)
            if (n.isNaN() || n !in 0f..1f) problems += "neutral($lo,$hi,$g) = $n"
            val b = GainmapMath.glowByte(lo, hi, g, glow)
            if (b !in 0..255) problems += "glowByte($lo,$hi,$g,$glow) = $b"
        }
        if (problems.isNotEmpty()) fail(problems.joinToString("\n"))
    }

    @Test fun equalRatiosMeanNoBoostAnywhere() {
        for (r in listOf(0.5f, 1f, 2f)) for (g in gammas) {
            val b = GainmapMath.neutralByte(r, r, g)
            assertTrue(b in 0..255)
            assertEquals(r, GainmapMath.boost(b / 255f, r, r, g), 1e-5f)
            assertEquals(255, GainmapMath.glowByte(r, r, g, 1f))
        }
    }

    @Test fun theNeutralByteIsTheBestForEveryGamma() {
        val problems = ArrayList<String>()
        for (lo in mins) for (hi in maxs) for (g in gammas) {
            if (hi <= lo) continue
            val b = GainmapMath.neutralByte(lo, hi, g)
            val err = { x: Int -> abs(ln(GainmapMath.boost(x / 255f, lo, hi, g).toDouble())) }
            val best = (0..255).minBy(err)
            if (err(b) > err(best) + 1e-9) problems += "min $lo max $hi gamma $g: $b, best $best"
        }
        if (problems.isNotEmpty()) fail(problems.joinToString("\n"))
    }

    @Test fun moreGlowNeverGivesLessForAnyMetadata() {
        val problems = ArrayList<String>()
        for (lo in mins) for (hi in maxs) for (g in gammas) {
            val bytes = (0..100).map { GainmapMath.glowByte(lo, hi, g, it / 100f) }
            if (bytes != bytes.sorted()) problems += "min $lo max $hi gamma $g: $bytes"
            if (bytes.first() != GainmapMath.neutralByte(lo, hi, g)) problems += "min $lo max $hi gamma $g: glow 0 is not neutral"
        }
        if (problems.isNotEmpty()) fail(problems.take(10).joinToString("\n"))
    }

    @Test fun aGlowIsItsShareOfTheStopsForEveryGamma() {
        // "a half is half as many stops as the brightest part of the photo can get", within one byte of the map.
        for (lo in listOf(0.5f, 1f)) for (hi in listOf(2f, 8f, 16f)) for (g in gammas) for (glow in listOf(0.1f, 0.25f, 0.5f, 0.9f)) {
            val b = GainmapMath.glowByte(lo, hi, g, glow)
            val stops = ln(GainmapMath.boost(b / 255f, lo, hi, g).toDouble())
            val want = glow * ln(hi.toDouble())
            val step = (0..254).maxOf { ln(GainmapMath.boost((it + 1) / 255f, lo, hi, g).toDouble()) - ln(GainmapMath.boost(it / 255f, lo, hi, g).toDouble()) }
            assertTrue("min $lo max $hi gamma $g glow $glow: $stops vs $want", abs(stops - want) <= step / 2 + 1e-6 || abs(stops - want) <= 0.02)
        }
    }

    @Test fun aMapThatOnlyDarkensKeepsTheBorderAtTheTop() {
        // ratioMax under 1: no byte brightens; the closest to "as it is" is the top.
        assertEquals(255, GainmapMath.neutralByte(0.25f, 0.5f, 1f))
        for (glow in listOf(0f, 0.3f, 1f)) assertEquals(255, GainmapMath.glowByte(0.25f, 0.5f, 1f, glow))
    }

    @Test fun aMapThatOnlyBrightensStartsAtTheBottom() {
        assertEquals(0, GainmapMath.neutralByte(1.5f, 8f, 1f))
        assertEquals(0, GainmapMath.glowByte(1.5f, 8f, 1f, 0f))
    }

    @Test fun strengthEnds() {
        for (r in listOf(0.25f, 1f, 4f, 16f)) {
            assertEquals(1f, GainmapMath.scaled(r, 0f), 0f)
            assertEquals(r, GainmapMath.scaled(r, 1f), 0f)
            assertEquals(1f, GainmapMath.scaled(r, -0.5f), 0f)
            assertEquals(r, GainmapMath.scaled(r, 3f), 0f)
        }
        assertEquals(0.01f, GainmapMath.scaledEpsilonHdr(0.01f, 0.05f, -1f), 1e-7f)
        assertEquals(0.05f, GainmapMath.scaledEpsilonHdr(0.01f, 0.05f, 2f), 1e-7f)
    }

    @Test fun strengthKeepsTheNeutralByteNeutralForEveryGamma() {
        // CLAUDE.md: the neutral byte does not change with the strength.
        for (lo in listOf(0.5f, 0.8f)) for (hi in listOf(2f, 8f)) for (g in gammas) for (s in listOf(0.1f, 0.5f, 0.9f)) {
            val b = GainmapMath.neutralByte(lo, hi, g)
            val boost = GainmapMath.boost(b / 255f, GainmapMath.scaled(lo, s), GainmapMath.scaled(hi, s), g)
            val unscaled = GainmapMath.boost(b / 255f, lo, hi, g)
            // Scaling the stops scales the error of the byte too: never worse than before.
            assertTrue("min $lo max $hi gamma $g s $s: $boost", abs(ln(boost.toDouble())) <= abs(ln(unscaled.toDouble())) + 1e-6)
        }
    }

    @Test fun fillIsEachChannelOnItsOwn() {
        val lo = floatArrayOf(0.5f, 1f, 0.8f)
        val hi = floatArrayOf(8f, 4f, 2f)
        val g = floatArrayOf(1f, 2.2f, 0.5f)
        for (glow in listOf(0f, 0.37f, 1f)) {
            val fill = GainmapMath.fill(lo, hi, g, glow)
            for (c in 0..2) assertEquals(GainmapMath.glowByte(lo[c], hi[c], g[c], glow), fill[c])
        }
    }

    @Test fun boostAtTheEndsIsTheRatios() {
        for (lo in mins) for (hi in maxs) for (g in gammas) {
            assertEquals(lo, GainmapMath.boost(0f, lo, hi, g), lo * 1e-5f)
            assertEquals(hi, GainmapMath.boost(1f, lo, hi, g), hi * 1e-5f)
            assertEquals(max(lo, 0f), GainmapMath.boost(-1f, lo, hi, g), lo * 1e-5f)
        }
    }
}
