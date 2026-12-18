package nl.markmaaktmedia.bordeaux.border

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Where the photo goes on the canvas, in whole pixels. */
data class Placement(val width: Int, val height: Int, val photoX: Int, val photoY: Int, val photoWidth: Int, val photoHeight: Int) {
    val border: Int get() = min(photoX, photoY)
}

/** How large the exported file is. */
enum class ExportSize {
    /** 1080 pixels wide, what Instagram shows: anything larger it scales down itself. */
    Instagram,

    /** As large as the photo, up to [BorderLayout.MAX_EDGE] on the long side. */
    Full,
}

/**
 * The border around a photo in its own aspect ratio: the same width on all four sides, given as a fraction of the
 * short side of the result (0 to 0.2).
 */
object BorderLayout {
    const val INSTAGRAM_WIDTH = 1080
    const val MAX_FRACTION = 0.2f

    /** About 50 MP at 4:3. A larger result costs memory and seconds and no screen or app shows the difference. */
    const val MAX_EDGE = 8192

    /**
     * Gain maps are a whole fraction of the photo (1/1, 1/2 or 1/4). A border that is a multiple of 4 puts the photo's
     * edge on a whole gain map pixel at each of those, so no gain map pixel is half border, half photo.
     */
    const val ALIGN = 4

    fun place(sourceWidth: Int, sourceHeight: Int, fraction: Float, size: ExportSize): Placement {
        require(sourceWidth > 0 && sourceHeight > 0)
        val f = fraction.coerceIn(0f, MAX_FRACTION).toDouble()
        return when (size) {
            ExportSize.Instagram -> instagram(sourceWidth, sourceHeight, f)
            ExportSize.Full -> full(sourceWidth, sourceHeight, f)
        }
    }

    private fun instagram(sw: Int, sh: Int, f: Double): Placement {
        val w = INSTAGRAM_WIDTH
        val a = sw.toDouble() / sh
        // The border is f of the short side of the result. Upright or square, that side is the fixed width; in landscape
        // it is the height, which itself depends on the border: b = f * (photoWidth / a + 2b) with photoWidth = w - 2b.
        val exact = if (sw <= sh) f * w else f * w / (a * (1 - 2 * f) + 2 * f)
        val b = snap(exact, maxBorder = (w - 2) / 2)
        val pw = w - 2 * b
        val ph = max(1, (pw / a).roundToInt())
        return Placement(w, ph + 2 * b, b, b, pw, ph)
    }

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

    private fun snap(exact: Double, maxBorder: Int): Int {
        if (exact <= 0.0) return 0
        val snapped = (exact / ALIGN).roundToInt() * ALIGN
        // A thin border that would round away stays visible.
        return min(maxBorder, if (snapped == 0) ALIGN else snapped)
    }
}
