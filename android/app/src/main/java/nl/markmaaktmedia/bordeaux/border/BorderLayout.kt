package nl.markmaaktmedia.bordeaux.border

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A rectangle in whole pixels; right and bottom are not part of it. */
data class PixelRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val isEmpty: Boolean get() = width <= 0 || height <= 0

    /** What the two have in common; an empty rectangle at this one's corner when that is nothing. */
    fun intersect(o: PixelRect): PixelRect {
        val l = max(left, o.left)
        val t = max(top, o.top)
        return PixelRect(l, t, max(l, min(right, o.right)), max(t, min(bottom, o.bottom)))
    }

    fun shift(dx: Int, dy: Int) = PixelRect(left + dx, top + dy, right + dx, bottom + dy)
}

/**
 * One output file: a canvas of [width] x [height] in the border colour, with the photo drawn at [photoX], [photoY] in
 * [photoWidth] x [photoHeight] (the size it is decoded at). The photo shows only inside [window]; on a carousel slide it
 * runs past the canvas or under the border, and that part stays border.
 */
data class Placement(
    val width: Int,
    val height: Int,
    val photoX: Int,
    val photoY: Int,
    val photoWidth: Int,
    val photoHeight: Int,
    val window: PixelRect = PixelRect(photoX, photoY, photoX + photoWidth, photoY + photoHeight).intersect(PixelRect(0, 0, width, height)),
) {
    /** The narrowest border around a single photo. */
    val border: Int get() = min(window.left, window.top)

    /** How much border is above the photo, everywhere along the top. */
    val topBand: Int get() = if (window.isEmpty) height else window.top
}

/** The shape of the result. [ratio] is width over height; null keeps the photo's own shape. */
enum class Format(val ratio: Float?) {
    Original(null),
    FourFive(4f / 5f),
    ThreeFour(3f / 4f),
    Square(1f),

    /** The brief keeps Stories SDR: saved without the gain map. */
    Story(9f / 16f);

    val keepsHdr: Boolean get() = this != Story

    /** The shapes a carousel can have: Instagram's feed shapes. */
    val forSlides: Format get() = if (this == FourFive || this == ThreeFour || this == Square) this else FourFive
}

/**
 * The border around one photo: the same width on all four sides, given as a fraction of the short side of the result
 * (0 to 0.2). In a fixed [Format] the photo fits inside that border and the rest of the canvas is border too.
 */
object BorderLayout {
    const val INSTAGRAM_WIDTH = 1080
    const val MAX_FRACTION = 0.2f

    /** 2.5%: 27 of 1080 px on each side, the border Mark uses on Instagram (2026-12-19). */
    const val DEFAULT_FRACTION = 0.025f

    /**
     * The places the width slider stops, in percent. Half steps where a border is thin, because there one pixel more
     * shows; whole and larger steps above that, where nobody tells 13 from 14 percent apart.
     */
    val WIDTH_STOPS = floatArrayOf(0f, 0.5f, 1f, 1.5f, 2f, 2.5f, 3f, 3.5f, 4f, 5f, 6f, 7f, 8f, 10f, 12f, 15f, 20f)

    /** The stop nearest to [fraction], for a width saved before the stops were what they are now. */
    fun nearestStop(fraction: Float): Int {
        val percent = fraction * 100
        return WIDTH_STOPS.indices.minBy { abs(WIDTH_STOPS[it] - percent) }
    }

    /** About 50 MP at 4:3. A larger result costs memory and seconds and no screen or app shows the difference. */
    const val MAX_EDGE = 8192

    /**
     * Gain maps are a whole fraction of the photo (1/1, 1/2 or 1/4). A border that is a multiple of 4 puts the photo's
     * edge on a whole gain map pixel at each of those, so no gain map pixel is half border, half photo; a canvas that is
     * one gives a map of exactly that fraction ([onGrid]).
     */
    const val ALIGN = 4

    /** The sides of a canvas with a border: a half gain map decoded at 1/8 is still a whole number of pixels. */
    const val CANVAS_ALIGN = 16

    /**
     * The photo at its own size, up to [MAX_EDGE]. Not 1080 wide for Instagram: posts came out sharper when Instagram
     * scaled a large file down itself than from Bordeaux's 1080 (Mark, 2026-12-21).
     */
    fun place(sourceWidth: Int, sourceHeight: Int, fraction: Float, format: Format = Format.Original): Placement {
        require(sourceWidth > 0 && sourceHeight > 0)
        val f = fraction.coerceIn(0f, MAX_FRACTION).toDouble()
        val ratio = format.ratio ?: return onGrid(full(sourceWidth, sourceHeight, f), null)
        val p = fixedFull(sourceWidth, sourceHeight, f, ratio.toDouble())
        // A Story has no gain map, so it keeps its exact shape.
        return if (format.keepsHdr) onGrid(p, ratio.toDouble()) else p
    }

    /** The canvas of a fixed shape at Instagram's width, for carousel slides: 1080 x 1350 for 4:5. */
    fun instagramCanvas(ratio: Float): Pair<Int, Int> = INSTAGRAM_WIDTH to (INSTAGRAM_WIDTH / ratio).roundToInt()

    private fun full(sw: Int, sh: Int, f: Double): Placement {
        val ratio = max(sw, sh).toDouble() / min(sw, sh)
        // The long side of the result is the photo's long side times this (border = f of the result's short side).
        val factor = 1 + 2 * f / (ratio * (1 - 2 * f))
        var long = min(max(sw, sh), floor(MAX_EDGE / factor).toInt())
        while (true) {
            val short = max(1, (long / ratio).roundToInt())
            val pw = if (sw >= sh) long else short
            val ph = if (sw >= sh) short else long
            val b = snap(f * min(pw, ph) / (1 - 2 * f), maxBorder = MAX_EDGE)
            // Snapping the border to whole gain map pixels can push it a pixel or two over.
            if (long + 2 * b <= MAX_EDGE || long <= 1) return Placement(pw + 2 * b, ph + 2 * b, b, b, pw, ph)
            long--
        }
    }

    /** The photo at its own size (up to [MAX_EDGE] for the whole), in the smallest canvas of shape [r] that holds it. */
    private fun fixedFull(sw: Int, sh: Int, f: Double, r: Double): Placement {
        var scale = 1.0
        while (true) {
            val pw = max(1, (sw * scale).roundToInt())
            val ph = max(1, (sh * scale).roundToInt())
            // Border b = f of the canvas's short side; the photo must fit inside it: pw <= w - 2b, ph <= h - 2b.
            var w: Int
            var h: Int
            if (r <= 1) {
                w = ceil(max(pw / (1 - 2 * f), ph / (1 / r - 2 * f))).toInt()
                h = (w / r).roundToInt()
            } else {
                h = ceil(max(ph / (1 - 2 * f), pw / (r - 2 * f))).toInt()
                w = (h * r).roundToInt()
            }
            val b = border(f, w, h)
            // Snapping the border can take a pixel or two; grow the canvas to match, keeping its shape.
            if (pw + 2 * b > w || ph + 2 * b > h) {
                w = max(w, pw + 2 * b)
                h = max(h, ph + 2 * b)
                if (w.toDouble() / h > r) h = ceil(w / r).toInt() else w = ceil(h * r).toInt()
            }
            if (max(w, h) <= MAX_EDGE) return inCanvas(pw, ph, w, h, b, exact = true)
            scale *= MAX_EDGE.toDouble() / max(w, h) * 0.999
        }
    }

    /**
     * [p] on a canvas whose sides are whole multiples of [CANVAS_ALIGN], so a gain map at a half or a quarter has
     * exactly half or a quarter as many pixels both ways, also when a gallery decodes it at 1/2, 1/4 or 1/8 or in
     * tiles. Otherwise a decoder can round the photo up and its map down and leave the last row of the map empty: byte
     * 0, which under the grid floor ([GainmapMath.gridFloor]) is a stop and a quarter under white, a grey line along
     * the bottom in the Oppo gallery (Mark, 2026-12-22). The extra pixels go to the border, shared out on whole gain
     * map pixels: no side more than two of those wider than another, opposite sides within one. Without a border on
     * some side (0%) it stays as it is.
     */
    private fun onGrid(p: Placement, r: Double?): Placement {
        if (p.photoX <= 0 || p.photoY <= 0) return p
        var w = alignUp(p.width, CANVAS_ALIGN)
        val h = alignUp(p.height, CANVAS_ALIGN)
        // A fixed shape never gets taller than itself: Instagram cuts a post taller than 4:5. The slack is for the shape
        // as a Float: 0.8f is a hair over 0.8, and 2640 x 0.8f made a 2112 x 2640 canvas grow to 2128.
        if (r != null && w < h * r - 0.01) w = alignUp(ceil(h * r - 0.01).toInt(), CANVAS_ALIGN)
        if (w == p.width && h == p.height) return p
        // Half the room on each side, to the nearest gain map pixel.
        fun centre(room: Int) = (room + ALIGN) / (2 * ALIGN) * ALIGN
        return Placement(w, h, centre(w - p.photoWidth), centre(h - p.photoHeight), p.photoWidth, p.photoHeight)
    }

    /**
     * The photo as large as fits inside the border of a [w] x [h] canvas, centred. With [exact] it is already at its
     * final size. Its edges land on whole gain map pixels; that can leave one side up to three pixels wider.
     */
    private fun inCanvas(sw: Int, sh: Int, w: Int, h: Int, b: Int, exact: Boolean = false): Placement {
        val (pw, ph) = if (exact) sw to sh else fitInside(sw.toDouble() / sh, w - 2 * b, h - 2 * b)
        return Placement(w, h, alignDown((w - pw) / 2), alignDown((h - ph) / 2), pw, ph)
    }

    /** The border for fraction [f] of the short side of a [w] x [h] canvas, on whole gain map pixels. */
    internal fun border(f: Double, w: Int, h: Int): Int = snap(f * min(w, h), maxBorder = (min(w, h) - 2) / 2)

    /** The largest size of shape [a] (width over height) inside [w] x [h]. */
    internal fun fitInside(a: Double, w: Int, h: Int): Pair<Int, Int> =
        if (a >= w.toDouble() / h) w to max(1, (w / a).roundToInt()) else max(1, (h * a).roundToInt()) to h

    /** The smallest size of shape [a] that covers [w] x [h]. */
    internal fun cover(a: Double, w: Int, h: Int): Pair<Int, Int> =
        if (a >= w.toDouble() / h) max(1, (h * a).roundToInt()) to h else w to max(1, (w / a).roundToInt())

    internal fun alignDown(v: Int): Int = v / ALIGN * ALIGN

    internal fun alignUp(v: Int, step: Int = ALIGN): Int = (v + step - 1) / step * step

    private fun snap(exact: Double, maxBorder: Int): Int {
        if (exact <= 0.0) return 0
        val snapped = (exact / ALIGN).roundToInt() * ALIGN
        // A thin border that would round away stays visible.
        return min(maxBorder, if (snapped == 0) ALIGN else snapped)
    }
}
