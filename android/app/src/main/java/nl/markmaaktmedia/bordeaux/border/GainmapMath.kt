package nl.markmaaktmedia.bordeaux.border

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The gain map arithmetic as Android applies it (android.graphics.Gainmap, "Applying a gainmap manually"):
 * `L = mix(log(ratioMin), log(ratioMax), pow(G, gamma))` and the pixel is multiplied by `exp(L * W)`.
 *
 * Android's gamma is the exponent used when *reading* the map. Skia turns the XMP's `hdrgm:Gamma` into 1 / gamma
 * (SkXmp.cpp, getGainmapInfoHDRGM), so with the Ultra HDR spec's gamma the same value reads `pow(t, gamma)`. With a
 * gamma of 1, which phones write, both are the same number.
 */
object GainmapMath {
    /**
     * The stored value (0 to 1) whose boost is exactly 1: the base shows as it is, at any display headroom. Clamped,
     * so when ratioMin is above 1 this is the smallest boost the map can express.
     */
    fun neutral(ratioMin: Float, ratioMax: Float, gamma: Float): Float {
        val lo = ln(ratioMin.toDouble())
        val hi = ln(ratioMax.toDouble())
        if (!(hi > lo) || !(gamma > 0f)) return 0f
        val t = ((0.0 - lo) / (hi - lo)).coerceIn(0.0, 1.0)
        return t.pow(1.0 / gamma).toFloat()
    }

    /** The boost a stored value gives at full headroom. */
    fun boost(value: Float, ratioMin: Float, ratioMax: Float, gamma: Float): Float {
        val lo = ln(ratioMin.toDouble())
        val hi = ln(ratioMax.toDouble())
        val w = value.toDouble().coerceIn(0.0, 1.0).pow(gamma.toDouble())
        return exp(lo + (hi - lo) * w).toFloat()
    }

    /** As the byte in an 8-bit gain map. */
    fun toByte(value: Float): Int = (value * 255f).roundToInt().coerceIn(0, 255)

    /**
     * The byte closest to no boost at all. Rounding [neutral] is not always that: where the gamma makes the curve steep
     * near the bottom, the next byte up or down can land closer in brightness.
     */
    fun neutralByte(ratioMin: Float, ratioMax: Float, gamma: Float): Int {
        val v = neutral(ratioMin, ratioMax, gamma) * 255f
        return (floor(v).toInt() - 1..ceil(v).toInt() + 1).filter { it in 0..255 }
            .minBy { abs(ln(boost(it / 255f, ratioMin, ratioMax, gamma).toDouble())) }
    }

    /**
     * The byte for a border that glows [glow] (-1 to 1) of the way from no boost to the map's full boost, measured in
     * stops: 0 is [neutralByte], 1 is 255, a half is half as many stops as the brightest part of the photo can get.
     * Below 0 the border is that many stops darker than plain white, as far as [ratioMin] reaches ([ratioMinFor] says how
     * far it has to). Scaling the ratios for the HDR strength ([scaled]) leaves this byte as it is: the glow scales with
     * the photo.
     */
    fun glowByte(ratioMin: Float, ratioMax: Float, gamma: Float, glow: Float): Int {
        if (glow == 0f || glow.isNaN()) return neutralByte(ratioMin, ratioMax, gamma)
        if (glow >= 1f) return 255
        val lo = ln(ratioMin.toDouble())
        val hi = ln(ratioMax.toDouble())
        if (!(hi > lo) || !(gamma > 0f)) return neutralByte(ratioMin, ratioMax, gamma)
        val wanted = glow.coerceAtLeast(-1f) * max(hi, 0.0)
        return (0..255).minBy { abs(ln(boost(it / 255f, ratioMin, ratioMax, gamma).toDouble()) - wanted) }
    }

    /**
     * The ratioMin a border [glow] below 0 needs, and no higher than [lowest] (1 is no limit; see [gridFloor]). A phone's
     * map starts at no boost (the Oppo's: 0 to 2.3 stops) and cannot go lower: its floor moves down to where the border
     * has to be, and the photo's values move with it ([remap]). Otherwise the map's own.
     */
    fun ratioMinFor(ratioMin: Float, ratioMax: Float, glow: Float, lowest: Float = 1f): Float {
        if (!(ratioMin > 0f)) return ratioMin
        var floor = ratioMin.toDouble()
        if (glow < 0f && ratioMax > 1f) floor = min(floor, exp(glow.coerceAtLeast(-1f) * ln(ratioMax.toDouble())))
        if (lowest > 0f && ratioMax > ratioMin) floor = min(floor, lowest.toDouble())
        return floor.toFloat()
    }

    /**
     * How far under plain white the saved map's floor goes for "Grid without HDR", in stops. Instagram shows a post as
     * plain SDR in the profile grid once its map reaches a stop or more under white, and HDR when opened (Mark,
     * 2026-12-21: borders at -44% and -50%, about a stop, did that; -20%, half a stop, stayed HDR). A quarter stop more
     * for room. Nothing in the file has to use it: the floor alone is the signal, the photo keeps its boost ([remap]).
     */
    const val GRID_FLOOR_STOPS = -1.25

    /**
     * The [lowest] for [ratioMinFor] that puts the saved file's floor at [GRID_FLOOR_STOPS] once [strength] is worked in
     * ([scaled]). Below about 8% the floor stops at 16 stops before scaling: a map that wide gets coarse, and a photo
     * with that little HDR looks like SDR anyway. 1 (no limit) at 0.
     */
    fun gridFloor(strength: Float): Float {
        if (!(strength > 0f)) return 1f
        val stops = (GRID_FLOOR_STOPS / strength.coerceAtMost(1f)).coerceAtLeast(-16.0)
        return 2.0.pow(stops).toFloat()
    }

    /**
     * For every byte of a map read with [ratioMin], the byte that gives the same boost read with the lower [newMin], so
     * the photo looks as before. A step gets a little coarser (half the stops more range on the Oppo's 2.3 is 0.013
     * instead of 0.009 stops a step), far below what shows. Nothing changes when [newMin] is not lower.
     */
    fun remap(ratioMin: Float, ratioMax: Float, gamma: Float, newMin: Float): IntArray {
        val lo = ln(ratioMin.toDouble())
        val hi = ln(ratioMax.toDouble())
        val to = ln(newMin.toDouble())
        if (!(newMin < ratioMin) || !(newMin > 0f) || !(hi > lo) || !(gamma > 0f)) return IntArray(256) { it }
        return IntArray(256) { b ->
            val l = lo + (hi - lo) * (b / 255.0).pow(gamma.toDouble())
            val v = ((l - to) / (hi - to)).coerceIn(0.0, 1.0).pow(1.0 / gamma) * 255
            (floor(v).toInt()..ceil(v).toInt()).filter { it in 0..255 }
                .minBy { abs(ln(boost(it / 255f, newMin, ratioMax, gamma).toDouble()) - l) }
        }
    }

    /** The border byte for each of r, g and b, read with the ratioMin it needs ([ratioMinFor]). */
    fun fill(ratioMin: FloatArray, ratioMax: FloatArray, gamma: FloatArray, glow: Float, lowest: Float = 1f): IntArray =
        IntArray(3) { c -> glowByte(ratioMinFor(ratioMin[c], ratioMax[c], glow, lowest), ratioMax[c], gamma[c], glow) }

    /**
     * A ratio with the HDR strength [strength] (0 to 1) worked in: every gain, in stops, times the strength, as Keeper
     * does it. 1 leaves the photo as the camera made it, 0 turns the gain map off.
     */
    fun scaled(ratio: Float, strength: Float): Float = ratio.toDouble().pow(strength.coerceIn(0f, 1f).toDouble()).toFloat()

    /** The HDR offset moves towards the SDR one with the strength, so 0 is exactly the SDR picture. Equal offsets, as phones write, stay. */
    fun scaledEpsilonHdr(epsilonSdr: Float, epsilonHdr: Float, strength: Float): Float =
        epsilonSdr + strength.coerceIn(0f, 1f) * (epsilonHdr - epsilonSdr)
}
