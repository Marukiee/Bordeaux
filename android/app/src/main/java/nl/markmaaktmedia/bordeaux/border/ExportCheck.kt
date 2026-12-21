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
    /** One JPEG block (8 px) of border at least: in a thinner band the photo's edge rings into the sample. */
    private const val MIN_SAMPLE_BAND = 8
    /**
     * A corner of border both ways, at least this deep in gain map pixels, for a border too thin for a band. From 6 the
     * photo has at most 4 of the 64 pixels of the corner's JPEG block, too few to ring far.
     */
    private const val MIN_CORNER = 6
    /** In a corner the photo shares the JPEG block, so it may ring in a little more. */
    private const val CORNER_TOLERANCE = 6

    /**
     * Decodes [jpeg] and compares it with what was meant: the size of [placement], the settings of [expected] (null when
     * no gain map was meant) and, when the border is wide enough to measure, [borderFill] in the border ([borderValue]).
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
                    val sample = borderValue(gainmap.gainmapContents, placement)
                    if (sample != null) {
                        borderChecked = true
                        if (mismatch(sample.values, borderFill) > sample.tolerance) problems += Problem.BorderNotNeutral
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
     * How far [value] is from [expected]. A gain map with three channels is stored as JPEG colour, which keeps colour at
     * half size: a colourful photo then rings into the border's colour well past its 8 px block (a test with a
     * magenta and green map at quality 90 was off by more than 6). Brightness is kept at full size, and the weighted
     * sum of R, G and B is exactly that brightness again, so the colour error drops out of it.
     */
    internal fun mismatch(value: IntArray, expected: IntArray): Double =
        if (value.size == 1) abs(value[0] - expected[0]).toDouble() else abs(luma(value) - luma(expected))

    private fun luma(v: IntArray): Double = 0.299 * v[0] + 0.587 * v[1] + 0.114 * v[2]

    /** A gain map value read from the border, per channel, and how far JPEG may have moved it there. */
    class BorderSample(val values: IntArray, val tolerance: Int)

    /**
     * The stored gain map value in the border, per channel (one value for a single-channel map). In the middle of the
     * widest band when that is a JPEG block deep; otherwise in the outer pixel of the deepest corner, which the default
     * 2.5% leaves (27 px is 7 gain map pixels). Null when there is no border to measure at all.
     */
    fun borderValue(contents: Bitmap, placement: Placement): BorderSample? {
        val sx = contents.width.toDouble() / placement.width
        val sy = contents.height.toDouble() / placement.height
        val w = placement.window
        val cx = contents.width / 2
        val cy = contents.height / 2
        val (x, y, tolerance) = if (w.isEmpty) {
            Triple(cx, cy, BORDER_TOLERANCE)
        } else {
            val top = w.top * sy
            val bottom = (placement.height - w.bottom) * sy
            val left = w.left * sx
            val right = (placement.width - w.right) * sx
            // Each band runs the whole width or height, so its middle is border.
            val bands = listOf(
                Triple(top, cx, (w.top / 2.0 * sy).toInt()),
                Triple(bottom, cx, ((w.bottom + placement.height) / 2.0 * sy).toInt()),
                Triple(left, (w.left / 2.0 * sx).toInt(), cy),
                Triple(right, ((w.right + placement.width) / 2.0 * sx).toInt(), cy),
            )
            val band = bands.maxBy { it.first }
            if (band.first >= MIN_SAMPLE_BAND) {
                Triple(band.second, band.third, BORDER_TOLERANCE)
            } else {
                val corners = listOf(
                    Triple(minOf(top, left), 0, 0),
                    Triple(minOf(top, right), contents.width - 1, 0),
                    Triple(minOf(bottom, left), 0, contents.height - 1),
                    Triple(minOf(bottom, right), contents.width - 1, contents.height - 1),
                )
                val corner = corners.maxBy { it.first }
                if (corner.first < MIN_CORNER) return null
                Triple(corner.second, corner.third, CORNER_TOLERANCE)
            }
        }
        val px = x.coerceIn(0, contents.width - 1)
        val py = y.coerceIn(0, contents.height - 1)
        val raw = ByteArray(contents.rowBytes * contents.height)
        contents.copyPixelsToBuffer(ByteBuffer.wrap(raw))
        val values = when (contents.config) {
            Bitmap.Config.ALPHA_8 -> intArrayOf(raw[py * contents.rowBytes + px].toInt() and 0xFF)
            Bitmap.Config.ARGB_8888 -> {
                val p = py * contents.rowBytes + px * 4
                intArrayOf(raw[p].toInt() and 0xFF, raw[p + 1].toInt() and 0xFF, raw[p + 2].toInt() and 0xFF)
            }
            else -> return null
        }
        return BorderSample(values, tolerance)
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
