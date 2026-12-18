package nl.markmaaktmedia.bordeaux.border

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.Gainmap
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/** What the border looks like. [color] is an sRGB ARGB int. */
data class BorderLook(val color: Int = Color.WHITE, val keepHdr: Boolean = true, val brightBorder: Boolean = false)

/**
 * Puts the border around a photo, the gain map included.
 *
 * The base image is the border colour with the photo on it. The gain map gets the same layout at its own scale: the
 * value that leaves the base as it is ([GainmapMath.neutralByte]) under the border, the photo's own gain map under the
 * photo. Without that the border would glow (a gain of more than 1) or turn grey (less than 1) on an HDR screen.
 * The pixels of the gain map are copied as bytes, never drawn: drawing converts colours and blends, and that would
 * change values that are not colours at all.
 */
object BorderRenderer {
    /** [photo] must already have the size of [placement]'s photo; decode it at that size. */
    fun render(photo: Bitmap, placement: Placement, look: BorderLook): Bitmap {
        val space = outputSpace(photo.colorSpace)
        val base = Bitmap.createBitmap(placement.width, placement.height, Bitmap.Config.ARGB_8888, false, space)
        // In the photo's own colour space, so white is white in Display P3 as well.
        base.eraseColor(Color.pack(look.color))
        Canvas(base).drawBitmap(
            photo, null,
            Rect(placement.photoX, placement.photoY, placement.photoX + placement.photoWidth, placement.photoY + placement.photoHeight),
            Paint(Paint.FILTER_BITMAP_FLAG),
        )
        val gainmap = photo.gainmap
        if (look.keepHdr && photo.hasGainmap() && gainmap != null) {
            gainmap(gainmap, photo, placement, look.brightBorder)?.let { base.gainmap = it }
        }
        return base
    }

    private fun gainmap(source: Gainmap, photo: Bitmap, placement: Placement, bright: Boolean): Gainmap? {
        var contents = source.gainmapContents
        val single = contents.config == Bitmap.Config.ALPHA_8
        if (!single && contents.config != Bitmap.Config.ARGB_8888) contents = contents.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        val sx = contents.width.toDouble() / photo.width
        val sy = contents.height.toDouble() / photo.height
        val width = max(1, (placement.width * sx).roundToInt())
        val height = max(1, (placement.height * sy).roundToInt())
        val x = (placement.photoX * sx).roundToInt()
        val y = (placement.photoY * sy).roundToInt()
        val pw = max(1, (placement.photoWidth * sx).roundToInt())
        val ph = max(1, (placement.photoHeight * sy).roundToInt())
        // The photo was decoded at its final size, so its gain map already has the size it needs here. Should it be a
        // pixel off from rounding, scale it; that is filtering of one pixel, not a colour conversion.
        if (contents.width != pw || contents.height != ph) contents = Bitmap.createScaledBitmap(contents, pw, ph, true)
        val fx = minOf(pw, width - x)
        val fy = minOf(ph, height - y)
        if (fx <= 0 || fy <= 0) return null

        val fill = GainmapMath.fill(source.ratioMin, source.ratioMax, source.gamma, bright)
        val out = if (single) Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8)
            else Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888, false, contents.colorSpace ?: ColorSpace.get(ColorSpace.Named.SRGB))
        val bpp = if (single) 1 else 4
        val dst = ByteArray(out.rowBytes * height)
        // The border: every pixel the neutral value (RGBA order in memory for ARGB_8888).
        for (row in 0 until height) {
            val start = row * out.rowBytes
            if (single) dst.fill(fill[0].toByte(), start, start + width)
            else for (i in 0 until width) {
                val p = start + i * 4
                dst[p] = fill[0].toByte(); dst[p + 1] = fill[1].toByte(); dst[p + 2] = fill[2].toByte(); dst[p + 3] = 0xFF.toByte()
            }
        }
        // The photo: its own gain map, row by row.
        val src = ByteArray(contents.rowBytes * contents.height)
        contents.copyPixelsToBuffer(ByteBuffer.wrap(src))
        for (row in 0 until fy) {
            System.arraycopy(src, row * contents.rowBytes, dst, (y + row) * out.rowBytes + x * bpp, fx * bpp)
        }
        out.copyPixelsFromBuffer(ByteBuffer.wrap(dst))
        return copyMetadata(source, out)
    }

    /**
     * The colour space of the result: the photo's own when an 8-bit JPEG can carry it (sRGB, Display P3 and the like).
     * A 10-bit HDR decode (HLG, PQ, linear) has no 8-bit form, so that becomes Display P3, the gamut the phone shoots in.
     */
    fun outputSpace(space: ColorSpace?): ColorSpace {
        val keep = setOf(ColorSpace.Named.SRGB, ColorSpace.Named.DISPLAY_P3, ColorSpace.Named.ADOBE_RGB, ColorSpace.Named.DCI_P3)
        return keep.map { ColorSpace.get(it) }.firstOrNull { it == space } ?: ColorSpace.get(ColorSpace.Named.DISPLAY_P3)
    }

    /** A gain map with [contents] and every setting of [source]: ratios, gamma, epsilons, display ratios, and on newer phones direction and primaries. */
    fun copyMetadata(source: Gainmap, contents: Bitmap): Gainmap {
        // Android 15 copies everything itself, also what later versions add.
        if (Build.VERSION.SDK_INT >= 35) return Gainmap(source, contents)
        return Gainmap(contents).apply {
            source.ratioMin.let { setRatioMin(it[0], it[1], it[2]) }
            source.ratioMax.let { setRatioMax(it[0], it[1], it[2]) }
            source.gamma.let { setGamma(it[0], it[1], it[2]) }
            source.epsilonSdr.let { setEpsilonSdr(it[0], it[1], it[2]) }
            source.epsilonHdr.let { setEpsilonHdr(it[0], it[1], it[2]) }
            displayRatioForFullHdr = source.displayRatioForFullHdr
            minDisplayRatioForHdrTransition = source.minDisplayRatioForHdrTransition
        }
    }
}
