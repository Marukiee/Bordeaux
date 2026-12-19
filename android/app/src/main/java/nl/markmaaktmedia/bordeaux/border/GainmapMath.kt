package nl.markmaaktmedia.bordeaux.border

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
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
     * The byte for a border that glows [glow] (0 to 1) of the way from no boost to the map's full boost, measured in
     * stops: 0 is [neutralByte], 1 is 255, a half is half as many stops as the brightest part of the photo can get.
     * Scaling the ratios for the HDR strength ([scaled]) leaves this byte as it is: the glow scales with the photo.
     */
    fun glowByte(ratioMin: Float, ratioMax: Float, gamma: Float, glow: Float): Int {
        if (glow <= 0f) return neutralByte(ratioMin, ratioMax, gamma)
        if (glow >= 1f) return 255
        val lo = ln(ratioMin.toDouble())
        val hi = ln(ratioMax.toDouble())
        if (!(hi > lo) || !(gamma > 0f)) return neutralByte(ratioMin, ratioMax, gamma)
        val wanted = glow * max(hi, 0.0)
        return (0..255).minBy { abs(ln(boost(it / 255f, ratioMin, ratioMax, gamma).toDouble()) - wanted) }
    }

    /** The border byte for each of r, g and b. */
    fun fill(ratioMin: FloatArray, ratioMax: FloatArray, gamma: FloatArray, glow: Float): IntArray =
        IntArray(3) { c -> glowByte(ratioMin[c], ratioMax[c], gamma[c], glow) }

    /**
     * A ratio with the HDR strength [strength] (0 to 1) worked in: every gain, in stops, times the strength, as Keeper
     * does it. 1 leaves the photo as the camera made it, 0 turns the gain map off.
     */
    fun scaled(ratio: Float, strength: Float): Float = ratio.toDouble().pow(strength.coerceIn(0f, 1f).toDouble()).toFloat()

    /** The HDR offset moves towards the SDR one with the strength, so 0 is exactly the SDR picture. Equal offsets, as phones write, stay. */
    fun scaledEpsilonHdr(epsilonSdr: Float, epsilonHdr: Float, strength: Float): Float =
        epsilonSdr + strength.coerceIn(0f, 1f) * (epsilonHdr - epsilonSdr)
}
