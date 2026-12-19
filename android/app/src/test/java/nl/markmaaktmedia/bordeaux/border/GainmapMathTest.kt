package nl.markmaaktmedia.bordeaux.border

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GainmapMathTest {
    @Test fun ratioMinOfOneIsNeutralAtZero() {
        // What phones write: no darkening, so a gain of 1 is the bottom of the map.
        assertEquals(0f, GainmapMath.neutral(1f, 4f, 1f), 0f)
        assertEquals(1f, GainmapMath.boost(0f, 1f, 4f, 1f), 1e-6f)
    }

    @Test fun neutralGivesNoBoostWhenTheMapCanDarken() {
        // ratioMin 1/2, ratioMax 8: log2 runs from -1 to 3, so a gain of 1 sits at a quarter.
        val v = GainmapMath.neutral(0.5f, 8f, 1f)
        assertEquals(0.25f, v, 1e-6f)
        assertEquals(1f, GainmapMath.boost(v, 0.5f, 8f, 1f), 1e-5f)
        assertEquals(64, GainmapMath.toByte(v))
    }

    @Test fun gammaIsAppliedTheWayAndroidReadsIt() {
        // Android: L = mix(log min, log max, pow(G, gamma)). So the neutral G is t to the power 1 / gamma.
        val gamma = 2f
        val v = GainmapMath.neutral(0.5f, 8f, gamma)
        assertEquals(0.5f, v, 1e-6f)
        assertEquals(1f, GainmapMath.boost(v, 0.5f, 8f, gamma), 1e-5f)
    }

    @Test fun theNeutralByteIsTheBestAnEightBitMapCanDo() {
        for (min in listOf(0.25f, 0.5f, 0.8f, 1f)) for (max in listOf(2f, 4f, 16f)) for (g in listOf(0.5f, 1f, 2.2f)) {
            val b = GainmapMath.neutralByte(min, max, g)
            val err = { x: Int -> kotlin.math.abs(kotlin.math.ln(GainmapMath.boost(x / 255f, min, max, g).toDouble())) }
            for (other in 0..255) assertTrue("min $min max $max gamma $g: $other beats $b", err(b) <= err(other) + 1e-9)
        }
    }

    @Test fun withGammaOneTheBorderIsWithinOnePercent() {
        // What phones write. One step of an 8-bit map spans log2(max/min)/255 stops, so a hundredth or less here.
        for (min in listOf(0.5f, 0.8f, 1f)) for (max in listOf(2f, 4f, 8f)) {
            val b = GainmapMath.neutralByte(min, max, 1f)
            assertEquals("min $min max $max", 1f, GainmapMath.boost(b / 255f, min, max, 1f), 0.01f)
        }
    }

    @Test fun ratioMinAboveOneClampsToTheSmallestBoost() {
        assertEquals(0f, GainmapMath.neutral(1.5f, 4f, 1f), 0f)
    }

    @Test fun brokenMetadataGivesZeroNotNaN() {
        assertEquals(0f, GainmapMath.neutral(2f, 2f, 1f), 0f)
        assertEquals(0f, GainmapMath.neutral(1f, 4f, 0f), 0f)
    }

    @Test fun aFullGlowFillsTheTop() {
        val fill = GainmapMath.fill(floatArrayOf(0.5f, 0.5f, 0.5f), floatArrayOf(8f, 8f, 8f), floatArrayOf(1f, 1f, 1f), glow = 1f)
        assertEquals(listOf(255, 255, 255), fill.toList())
        assertEquals(8f, GainmapMath.boost(1f, 0.5f, 8f, 1f), 1e-5f)
    }

    @Test fun eachChannelGetsItsOwnValue() {
        val fill = GainmapMath.fill(floatArrayOf(1f, 0.5f, 0.25f), floatArrayOf(4f, 8f, 8f), floatArrayOf(1f, 1f, 1f), glow = 0f)
        assertEquals(listOf(0, 64, 102), fill.toList())
    }

    @Test fun noGlowIsTheNeutralByte() {
        for (min in listOf(0.5f, 1f)) for (max in listOf(2f, 8f)) for (gamma in listOf(1f, 0.6f)) {
            assertEquals(GainmapMath.neutralByte(min, max, gamma), GainmapMath.glowByte(min, max, gamma, 0f))
        }
    }

    @Test fun halfAGlowIsHalfTheStops() {
        // ratioMax 8 is 3 stops; half of that is 1.5 stops, a boost of 2.83.
        val b = GainmapMath.glowByte(0.5f, 8f, 1f, 0.5f)
        assertEquals(Math.pow(8.0, 0.5).toFloat(), GainmapMath.boost(b / 255f, 0.5f, 8f, 1f), 0.03f)
    }

    @Test fun moreGlowNeverGivesLess() {
        val bytes = (0..50).map { GainmapMath.glowByte(0.5f, 8f, 0.8f, it / 50f) }
        assertEquals(bytes.sorted(), bytes)
        assertEquals(255, bytes.last())
    }

    @Test fun theStrengthScalesEveryGainInStops() {
        // Half the strength: half the stops, so ratioMax 8 (3 stops) becomes 2.83 and ratioMin 1/2 becomes 0.71.
        assertEquals(2.828f, GainmapMath.scaled(8f, 0.5f), 0.001f)
        assertEquals(0.7071f, GainmapMath.scaled(0.5f, 0.5f), 0.001f)
        assertEquals(1f, GainmapMath.scaled(8f, 0f), 0f)
        assertEquals(8f, GainmapMath.scaled(8f, 1f), 0f)
    }

    @Test fun theStrengthLeavesTheBorderBytesAlone() {
        // The neutral byte and a glow byte mean the same on the scaled ratios: still no boost, still half the stops.
        val neutral = GainmapMath.neutralByte(0.5f, 8f, 1f)
        val glow = GainmapMath.glowByte(0.5f, 8f, 1f, 0.5f)
        val min = GainmapMath.scaled(0.5f, 0.4f)
        val max = GainmapMath.scaled(8f, 0.4f)
        assertEquals(1f, GainmapMath.boost(neutral / 255f, min, max, 1f), 0.01f)
        assertEquals(Math.pow(max.toDouble(), 0.5).toFloat(), GainmapMath.boost(glow / 255f, min, max, 1f), 0.02f)
    }

    @Test fun theHdrOffsetMovesToTheSdrOne() {
        assertEquals(0.01f, GainmapMath.scaledEpsilonHdr(0.01f, 0.03f, 0f), 1e-6f)
        assertEquals(0.02f, GainmapMath.scaledEpsilonHdr(0.01f, 0.03f, 0.5f), 1e-6f)
        assertEquals(1f / 64, GainmapMath.scaledEpsilonHdr(1f / 64, 1f / 64, 0.3f), 1e-6f)
    }
}
