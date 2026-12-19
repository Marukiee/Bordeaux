package nl.markmaaktmedia.bordeaux.border

import android.graphics.Bitmap
import android.graphics.Gainmap
import android.graphics.ImageDecoder
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max

/** What can be wrong with an exported file. [BorderNotNeutral]: the border's gain is not the one chosen (plain or glowing). */
enum class Problem { Unreadable, WrongSize, GainmapLost, MetadataChanged, BorderNotNeutral }

/**
 * The result of reading an export back the way any app would. [hdrExpected] says whether it should carry a gain map;
 * [problems] is empty when everything that was checked is right. [xmp] and [iso] say which gain map metadata the
 * encoder wrote (Ultra HDR's XMP, and the ISO 21496-1 block newer Android versions add).
 */
data class Verification(
    val hdrExpected: Boolean,
    val problems: List<Problem>,
    val width: Int,
    val height: Int,
    val hasGainmap: Boolean,
    val borderChecked: Boolean,
    val xmp: Boolean,
    val iso: Boolean,
) {
    val ok: Boolean get() = problems.isEmpty()
    /** The HDR check mark: a gain map, with the settings meant, and a border with the gain meant. */
    val hdrOk: Boolean get() = hdrExpected && ok
}

/** The settings of a gain map as plain values, so they outlive the bitmaps they came from. */
data class GainmapMeta(
    val ratioMin: List<Float>,
    val ratioMax: List<Float>,
    val gamma: List<Float>,
    val epsilonSdr: List<Float>,
    val epsilonHdr: List<Float>,
    val displayRatioForFullHdr: Float,
    val minDisplayRatioForHdrTransition: Float,
) {
    companion object {
        fun of(g: Gainmap) = GainmapMeta(
            g.ratioMin.toList(), g.ratioMax.toList(), g.gamma.toList(), g.epsilonSdr.toList(), g.epsilonHdr.toList(),
            g.displayRatioForFullHdr, g.minDisplayRatioForHdrTransition,
        )
    }
}

object ExportCheck {
    private const val TOLERANCE = 0.01f
    /** JPEG keeps a flat area within a step or two; more than this is a wrong value, not compression. */
    private const val BORDER_TOLERANCE = 3
    private const val MIN_SAMPLE_BAND = 8

    /**
     * Decodes [jpeg] and compares it with what was meant: the size of [placement], the settings of [expected] (null when
     * no gain map was meant) and, when the border is wide enough to measure, [borderFill] in the middle of the top border.
     */
    fun verify(jpeg: ByteArray, placement: Placement, expected: GainmapMeta?, borderFill: IntArray?): Verification {
        val xmp = contains(jpeg, "http://ns.adobe.com/hdr-gain-map/1.0/")
        val iso = contains(jpeg, "urn:iso:std:iso:ts:21496:-1")
        var width = 0
        var height = 0
        val bitmap = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(jpeg))) { decoder, info, _ ->
                width = info.size.width
                height = info.size.height
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                // A smaller copy is enough to see the gain map and its values, and much quicker at full size.
                decoder.setTargetSampleSize(max(1, max(width, height) / 2048))
            }
        } catch (_: Exception) {
            return Verification(expected != null, listOf(Problem.Unreadable), 0, 0, false, false, xmp, iso)
        }
        val problems = ArrayList<Problem>()
        if (width != placement.width || height != placement.height) problems += Problem.WrongSize
        val gainmap = bitmap.gainmap
        var borderChecked = false
        if (expected != null) {
            if (!bitmap.hasGainmap() || gainmap == null) {
                problems += Problem.GainmapLost
            } else {
                if (!sameMetadata(expected, GainmapMeta.of(gainmap))) problems += Problem.MetadataChanged
                if (borderFill != null) {
                    val value = borderValue(gainmap.gainmapContents, placement)
                    if (value != null) {
                        borderChecked = true
                        if (value.indices.any { abs(value[it] - borderFill[it]) > BORDER_TOLERANCE }) problems += Problem.BorderNotNeutral
                    }
                }
            }
        }
        val has = bitmap.hasGainmap()
        bitmap.recycle()
        return Verification(expected != null, problems, width, height, has, borderChecked, xmp, iso)
    }

    /** Ratios, gamma, epsilons and display ratios, each within a percent (the file stores them as text or fractions). */
    fun sameMetadata(a: GainmapMeta, b: GainmapMeta): Boolean {
        fun close(x: Float, y: Float) = abs(x - y) <= TOLERANCE * max(1f, max(abs(x), abs(y)))
        fun close(x: List<Float>, y: List<Float>) = x.size == y.size && x.indices.all { close(x[it], y[it]) }
        return close(a.ratioMin, b.ratioMin) && close(a.ratioMax, b.ratioMax) && close(a.gamma, b.gamma) &&
            close(a.epsilonSdr, b.epsilonSdr) && close(a.epsilonHdr, b.epsilonHdr) &&
            close(a.displayRatioForFullHdr, b.displayRatioForFullHdr) &&
            close(a.minDisplayRatioForHdrTransition, b.minDisplayRatioForHdrTransition)
    }

    /**
     * The stored gain map value in the middle of the top border, per channel (one value for a single-channel map). Null
     * when the border is less than three gain map pixels high: then there is no middle to measure.
     */
    fun borderValue(contents: Bitmap, placement: Placement): IntArray? {
        val sy = contents.height.toDouble() / placement.height
        // One JPEG block (8 px) of border at least: in a thinner band the photo's edge rings into the sample.
        if (placement.topBand * sy < MIN_SAMPLE_BAND) return null
        val x = (contents.width / 2).coerceIn(0, contents.width - 1)
        val y = (placement.topBand / 2.0 * sy).toInt().coerceIn(0, contents.height - 1)
        val raw = ByteArray(contents.rowBytes * contents.height)
        contents.copyPixelsToBuffer(ByteBuffer.wrap(raw))
        return when (contents.config) {
            Bitmap.Config.ALPHA_8 -> intArrayOf(raw[y * contents.rowBytes + x].toInt() and 0xFF)
            Bitmap.Config.ARGB_8888 -> {
                val p = y * contents.rowBytes + x * 4
                intArrayOf(raw[p].toInt() and 0xFF, raw[p + 1].toInt() and 0xFF, raw[p + 2].toInt() and 0xFF)
            }
            else -> null
        }
    }

    private fun contains(bytes: ByteArray, text: String): Boolean {
        val needle = text.toByteArray(Charsets.US_ASCII)
        val first = needle[0]
        var i = 0
        val last = bytes.size - needle.size
        while (i <= last) {
            if (bytes[i] == first) {
                var k = 1
                while (k < needle.size && bytes[i + k] == needle[k]) k++
                if (k == needle.size) return true
            }
            i++
        }
        return false
    }
}
