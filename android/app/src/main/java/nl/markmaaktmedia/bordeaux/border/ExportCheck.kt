package nl.markmaaktmedia.bordeaux.border

import android.graphics.Bitmap
import android.graphics.Gainmap
import android.graphics.ImageDecoder
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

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
    /** A corner of border both ways, at least this deep in gain map pixels, for a border too thin for a band. */
    private const val MIN_CORNER = 3
    /**
     * In a thin border the photo shares the corner's JPEG block and one pixel there can be 6 or more off (tried with
     * libjpeg on checkerboards and noise at quality 90). What JPEG moves within a block mostly evens out, so the corner
     * is read as the mean of its whole square of border: that stayed within 1.5, at 3 to 7 pixels deep.
     */
    private const val CORNER_TOLERANCE = 4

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
     * widest band when that is a JPEG block deep; otherwise the mean of the deepest corner's square of border, which is
     * all the default 2.5% leaves (27 px of 1080 is 7 gain map pixels, of a landscape photo's 812 px height 5). Null when
     * there is no border to measure at all.
     */
    fun borderValue(contents: Bitmap, placement: Placement): BorderSample? {
        val sx = contents.width.toDouble() / placement.width
        val sy = contents.height.toDouble() / placement.height
        val w = placement.window
        val cx = contents.width / 2
        val cy = contents.height / 2
        var size = 1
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
                // Whole pixels only: the renderer rounds the photo's edge, so a part pixel may be photo.
                size = floor(corners(top, bottom, left, right).maxOf { it }).toInt()
                if (size < MIN_CORNER) return null
                val deepest = corners(top, bottom, left, right).indexOfFirst { floor(it).toInt() == size }
                Triple(if (deepest % 2 == 0) 0 else contents.width - size, if (deepest < 2) 0 else contents.height - size, CORNER_TOLERANCE)
            }
        }
        val channels = when (contents.config) {
            Bitmap.Config.ALPHA_8 -> 1
            Bitmap.Config.ARGB_8888 -> 3
            else -> return null
        }
        val bpp = if (channels == 1) 1 else 4
        val raw = ByteArray(contents.rowBytes * contents.height)
        contents.copyPixelsToBuffer(ByteBuffer.wrap(raw))
        val x0 = x.coerceIn(0, contents.width - 1)
        val y0 = y.coerceIn(0, contents.height - 1)
        val x1 = min(contents.width, x0 + size)
        val y1 = min(contents.height, y0 + size)
        val sums = LongArray(channels)
        for (py in y0 until y1) for (px in x0 until x1) {
            val p = py * contents.rowBytes + px * bpp
            for (c in 0 until channels) sums[c] += (raw[p + c].toInt() and 0xFF).toLong()
        }
        val count = (x1 - x0).toLong() * (y1 - y0)
        return BorderSample(IntArray(channels) { ((sums[it] + count / 2) / count).toInt() }, tolerance)
    }

    /** How deep each corner's border is, both ways: top left, top right, bottom left, bottom right. */
    private fun corners(top: Double, bottom: Double, left: Double, right: Double) =
        listOf(minOf(top, left), minOf(top, right), minOf(bottom, left), minOf(bottom, right))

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
