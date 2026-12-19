package nl.markmaaktmedia.bordeaux.border

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.max

/**
 * Making a photo smaller without breaking thin lines.
 *
 * ImageDecoder's target size skips whole rows and columns when the factor is not 2, 4 or 8: only those does libjpeg
 * scale in the DCT, which averages; for the rest Skia's SkSampledCodec keeps every n-th pixel. A 50 MP photo to
 * 1080 wide is a factor of 7, so power lines came out dashed (Mark, 2026-12-19). Bordeaux decodes at the nearest of
 * those sizes and scales the rest itself, averaging (see [scale]). The gain map goes the same way, so it stays aligned
 * with the photo.
 */
object Resample {
    /** The decode before the last step may take this much (320 MB); beyond it the decode is smaller and scaled up a little. */
    const val MAX_DECODE_PIXELS = 80_000_000L

    /** The last step goes through twice the result's size up to this (192 MB); a carousel of many slides is drawn in one go. */
    private const val MAX_DOUBLE_PIXELS = 48_000_000L

    /** The sample sizes libjpeg does in the DCT. */
    private val NATIVE = intArrayOf(8, 4, 2)

    /**
     * The sample size to decode a [width] x [height] photo at, for a result of [targetWidth] x [targetHeight]: for a
     * JPEG the largest the decoder does itself that leaves the photo at least that large. Other formats have no such
     * sizes (anything above 1 skips pixels), so for them it is only ever above 1 to stay within [maxPixels].
     */
    fun sampleSize(width: Int, height: Int, targetWidth: Int, targetHeight: Int, jpeg: Boolean, maxPixels: Long = MAX_DECODE_PIXELS): Int {
        fun pixels(n: Int) = (width / n).toLong() * (height / n)
        fun fits(n: Int) = width / n >= targetWidth && height / n >= targetHeight
        if (jpeg) {
            val n = NATIVE.firstOrNull { fits(it) } ?: 1
            // Too large to hold next to the result: one step smaller, scaled up a little afterwards.
            return (listOf(n) + NATIVE.filter { it > n }.sorted()).firstOrNull { pixels(it) <= maxPixels } ?: NATIVE.first()
        }
        var n = 1
        while (pixels(n) > maxPixels && n < 64) n++
        return n
    }

    /**
     * Decodes [source] at the sample size above for [width] x [height], or for the size [sampleFor] works out from the
     * photo's own, ready for [to]. [header] hears the photo's size and type first.
     */
    fun decode(
        source: ImageDecoder.Source,
        width: Int,
        height: Int,
        sampleFor: ((Int, Int) -> Pair<Int, Int>)? = null,
        header: (Int, Int, String) -> Unit = { _, _, _ -> },
    ): Bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        header(info.size.width, info.size.height, info.mimeType)
        // Software, so the pixels and the gain map can be read later; a hardware bitmap draws the same but cannot be copied from.
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val (w, h) = sampleFor?.invoke(info.size.width, info.size.height) ?: (width to height)
        val n = sampleSize(info.size.width, info.size.height, w, h, info.mimeType == "image/jpeg")
        if (n > 1) decoder.setTargetSampleSize(n)
    }

    /**
     * [bitmap] at exactly [width] x [height], its gain map scaled by the same factor. Returns [bitmap] itself when it
     * already has that size; otherwise a new bitmap, and [bitmap] is recycled.
     */
    fun to(bitmap: Bitmap, width: Int, height: Int): Bitmap {
        if (bitmap.width == width && bitmap.height == height) return bitmap
        val out = scale(bitmap, width, height)
        val gainmap = bitmap.gainmap?.takeIf { bitmap.hasGainmap() }
        if (gainmap != null) {
            val contents = gainmap.gainmapContents
            // The same share of the photo as before: the decoder often gives a quarter.
            val gw = max(1, Math.round(contents.width.toDouble() * width / bitmap.width).toInt())
            val gh = max(1, Math.round(contents.height.toDouble() * height / bitmap.height).toInt())
            // A copy also when the size stays, so recycling [bitmap] cannot take the gain map with it.
            val scaled = if (gw == contents.width && gh == contents.height) contents.copy(contents.config ?: Bitmap.Config.ARGB_8888, false) else scale(contents, gw, gh)
            out.gainmap = BorderRenderer.copyMetadata(gainmap, scaled)
        }
        bitmap.recycle()
        return out
    }

    /**
     * [src] at [width] x [height] in a new bitmap of the same kind. At exactly half, bilinear samples between four
     * pixels, so each halving is a 2 x 2 average; it halves while that still leaves the photo at least as large. What
     * is left is a factor under 2, where bilinear alone can still fall between the pixels of a thin line and make it
     * beaded, so that step is a bilinear enlargement to twice the size and one more halving. Only the base is drawn;
     * a gain map is left behind (see [to]).
     */
    internal fun scale(src: Bitmap, width: Int, height: Int): Bitmap {
        var current = src
        fun step(w: Int, h: Int) {
            val next = draw(current, w, h)
            if (current !== src) current.recycle()
            current = next
        }
        while (current.width / 2 >= width && current.height / 2 >= height) step(current.width / 2, current.height / 2)
        val larger = current.width > width || current.height > height
        if (larger && 4L * width * height <= MAX_DOUBLE_PIXELS) step(width * 2, height * 2)
        if (current.width != width || current.height != height || current === src) step(width, height)
        return current
    }

    private fun draw(src: Bitmap, width: Int, height: Int): Bitmap {
        // Same kind and colour space as the source, so drawing converts nothing: gain map values are not colours.
        val out = when (val config = src.config) {
            Bitmap.Config.ALPHA_8 -> Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8)
            null, Bitmap.Config.HARDWARE -> Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888, src.hasAlpha(), src.colorSpace ?: ColorSpace.get(ColorSpace.Named.SRGB))
            else -> Bitmap.createBitmap(width, height, config, src.hasAlpha(), src.colorSpace ?: ColorSpace.get(ColorSpace.Named.SRGB))
        }
        Canvas(out).drawBitmap(src, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }
}
