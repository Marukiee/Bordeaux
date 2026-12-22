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
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * What the border looks like. [color] is an sRGB ARGB int. [glow] ([MIN_GLOW] to 1) is how bright the border is on an
 * HDR screen: 0 is plain white, exactly what SDR screens show; 1 is as bright as the brightest part of the photo; below
 * 0 darker than plain white ([GainmapMath.ratioMinFor]). Instagram leaves out that last part: opened, an HDR post's
 * white is brighter than an SDR post's whatever the map says under white (Mark, 2026-12-21).
 */
data class BorderLook(val color: Int = Color.WHITE, val keepHdr: Boolean = true, val glow: Float = 0f) {
    companion object {
        /** Half the photo's stops under plain white: a stop and a bit on the Oppo. */
        const val MIN_GLOW = -0.5f
    }
}

/**
 * Puts the border around a photo, the gain map included.
 *
 * The base image is the border colour with the photo on it. The gain map gets the same layout at its own scale: under
 * the border the value for the chosen glow ([GainmapMath.glowByte]; with none, the value that leaves the base as it
 * is), under the photo its own gain map. A value picked by chance would make the border glow or turn grey on an HDR
 * screen. The HDR strength goes into the ratios, not the pixels ([withStrength]).
 * The pixels of the gain map are copied as bytes, never drawn: drawing converts colours and blends, and that would
 * change values that are not colours at all.
 */
object BorderRenderer {
    /**
     * [photo] must already have [placement]'s photo size; decode it at that size. Only the part inside the placement's
     * window is drawn, so one decoded panorama serves every slide of a carousel.
     */
    fun render(photo: Bitmap, placement: Placement, look: BorderLook, strength: Float = 1f, lowest: Float = 1f): Bitmap {
        val space = outputSpace(photo.colorSpace)
        val base = Bitmap.createBitmap(placement.width, placement.height, Bitmap.Config.ARGB_8888, false, space)
        // In the photo's own colour space, so white is white in Display P3 as well.
        base.eraseColor(Color.pack(look.color))
        val window = placement.window
        if (!window.isEmpty) {
            val canvas = Canvas(base)
            canvas.clipRect(window.left, window.top, window.right, window.bottom)
            canvas.drawBitmap(
                photo, null,
                Rect(placement.photoX, placement.photoY, placement.photoX + placement.photoWidth, placement.photoY + placement.photoHeight),
                Paint(Paint.FILTER_BITMAP_FLAG),
            )
        }
        val gainmap = photo.gainmap
        if (look.keepHdr && photo.hasGainmap() && gainmap != null) {
            gainmap(gainmap, photo, placement, look.glow, lowest)?.let { base.gainmap = withStrength(it, strength) }
        }
        return base
    }

    /**
     * The gain map [render] puts on the result: the photo's own under the window, the glow's value around it. Its floor
     * is no higher than [lowest] ([GainmapMath.gridFloor]), before the strength.
     */
    private fun gainmap(source: Gainmap, photo: Bitmap, placement: Placement, glow: Float, lowest: Float): Gainmap? {
        var contents = source.gainmapContents
        val single = contents.config == Bitmap.Config.ALPHA_8
        if (!single && contents.config != Bitmap.Config.ARGB_8888) contents = contents.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        // The decoder gave the gain map at the photo's scale (a half on the Oppo); the result gets the same scale. When
        // that is a whole fraction, one factor for both ways and the map exactly that fraction of the canvas: rounding
        // each side on its own could leave it a row short, which a viewer shows as a grey line ([BorderLayout.onGrid]).
        val fx = photo.width.toDouble() / contents.width
        val fy = photo.height.toDouble() / contents.height
        val k = fx.roundToInt()
        val whole = k >= 1 && abs(fx - k) < 0.01 * k && abs(fy - k) < 0.01 * k
        val sx = if (whole) 1.0 / k else 1 / fx
        val sy = if (whole) 1.0 / k else 1 / fy
        val width = max(1, if (whole) (placement.width + k - 1) / k else (placement.width * sx).roundToInt())
        val height = max(1, if (whole) (placement.height + k - 1) / k else (placement.height * sy).roundToInt())
        val x = (placement.photoX * sx).roundToInt()
        val y = (placement.photoY * sy).roundToInt()
        val window = placement.window
        val left = (window.left * sx).roundToInt().coerceIn(0, width)
        val right = (window.right * sx).roundToInt().coerceIn(0, width)
        val top = (window.top * sy).roundToInt().coerceIn(0, height)
        val bottom = (window.bottom * sy).roundToInt().coerceIn(0, height)

        val fill = GainmapMath.fill(source.ratioMin, source.ratioMax, source.gamma, glow, lowest)
        // A border under plain white or the grid's floor can need a lower floor than the photo's map has; its values then move with it.
        val sourceMin = source.ratioMin
        val sourceMax = source.ratioMax
        val sourceGamma = source.gamma
        val luts = Array(3) { c -> GainmapMath.remap(sourceMin[c], sourceMax[c], sourceGamma[c], GainmapMath.ratioMinFor(sourceMin[c], sourceMax[c], glow, lowest)) }
        val moved = luts.any { lut -> lut.indices.any { lut[it] != it } }
        val out = if (single) Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8)
            else Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888, false, contents.colorSpace ?: ColorSpace.get(ColorSpace.Named.SRGB))
        val bpp = if (single) 1 else 4
        val dst = ByteArray(out.rowBytes * height)
        // The border: every pixel the same value (RGBA order in memory for ARGB_8888).
        for (row in 0 until height) {
            val start = row * out.rowBytes
            if (single) dst.fill(fill[0].toByte(), start, start + width)
            else for (i in 0 until width) {
                val p = start + i * 4
                dst[p] = fill[0].toByte(); dst[p + 1] = fill[1].toByte(); dst[p + 2] = fill[2].toByte(); dst[p + 3] = 0xFF.toByte()
            }
        }
        // The photo: its own gain map, row by row, only inside the window.
        val src = ByteArray(contents.rowBytes * contents.height)
        contents.copyPixelsToBuffer(ByteBuffer.wrap(src))
        val from = max(left, x)
        val to = minOf(right, x + contents.width)
        if (to > from) for (row in top until bottom) {
            val srcRow = row - y
            if (srcRow !in 0 until contents.height) continue
            val s = srcRow * contents.rowBytes + (from - x) * bpp
            val d = row * out.rowBytes + from * bpp
            val n = (to - from) * bpp
            if (!moved) System.arraycopy(src, s, dst, d, n)
            else for (i in 0 until n) {
                val channel = if (single) 0 else i % 4
                dst[d + i] = if (channel == 3) src[s + i] else luts[channel][src[s + i].toInt() and 0xFF].toByte()
            }
        }
        out.copyPixelsFromBuffer(ByteBuffer.wrap(dst))
        return withFloor(copyMetadata(source, out), glow, lowest)
    }

    /**
     * The colour space of the result: the photo's own when an 8-bit JPEG can carry it (sRGB, Display P3 and the like).
     * A 10-bit HDR decode (HLG, PQ, linear) has no 8-bit form, so that becomes Display P3, the gamut the phone shoots in.
     */
    fun outputSpace(space: ColorSpace?): ColorSpace {
        val keep = setOf(ColorSpace.Named.SRGB, ColorSpace.Named.DISPLAY_P3, ColorSpace.Named.ADOBE_RGB, ColorSpace.Named.DCI_P3)
        return keep.map { ColorSpace.get(it) }.firstOrNull { it == space } ?: ColorSpace.get(ColorSpace.Named.DISPLAY_P3)
    }

    /**
     * [target] with the HDR strength [strength] worked into its own ratios and HDR offset; call it once. The display
     * ratios stay, so a screen weighs the map as before and shows exactly [strength] times the stops of the original.
     */
    fun withStrength(target: Gainmap, strength: Float): Gainmap {
        if (strength >= 1f) return target
        val min = target.ratioMin
        val max = target.ratioMax
        val sdr = target.epsilonSdr
        val hdr = target.epsilonHdr
        target.setRatioMin(GainmapMath.scaled(min[0], strength), GainmapMath.scaled(min[1], strength), GainmapMath.scaled(min[2], strength))
        target.setRatioMax(GainmapMath.scaled(max[0], strength), GainmapMath.scaled(max[1], strength), GainmapMath.scaled(max[2], strength))
        target.setEpsilonHdr(
            GainmapMath.scaledEpsilonHdr(sdr[0], hdr[0], strength),
            GainmapMath.scaledEpsilonHdr(sdr[1], hdr[1], strength),
            GainmapMath.scaledEpsilonHdr(sdr[2], hdr[2], strength),
        )
        return target
    }

    /** [target] with its ratioMin as low as a border [glow] below 0 or [lowest] needs ([GainmapMath.ratioMinFor]); else as it is. */
    fun withFloor(target: Gainmap, glow: Float, lowest: Float = 1f): Gainmap {
        val min = target.ratioMin
        val max = target.ratioMax
        val floor = FloatArray(3) { GainmapMath.ratioMinFor(min[it], max[it], glow, lowest) }
        if (!floor.contentEquals(min)) target.setRatioMin(floor[0], floor[1], floor[2])
        return target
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
