package nl.markmaaktmedia.bordeaux.border

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** How a panorama fills its slides. */
enum class SlideFit {
    /** All of the photo shows; what is left over is border. */
    Whole,

    /** The photo fills the space inside the border; the ends (or top and bottom) are cut off. */
    Fill,
}

/** How the slides meet. */
enum class SlideJoin {
    /** One long canvas cut into slides: swiping runs straight through, border only around the whole. */
    Seamless,

    /** Each slide has its own border all round; the panorama continues from one frame into the next. */
    Framed,
}

/** A panorama as a carousel: the size to decode it at, and one [Placement] per slide, in order. */
class Carousel(val photoWidth: Int, val photoHeight: Int, val slides: List<Placement>)

/**
 * Cuts a wide photo into equal Instagram slides. The photo is decoded once at its final size and every slide shows its
 * part of that same bitmap, shifted by a whole slide width: no slide is scaled on its own, so the cuts line up to the
 * pixel, in the gain map too (1080 is a multiple of 4).
 */
object CarouselLayout {
    const val MIN_SLIDES = 2

    /** Instagram's limit for one post. */
    const val MAX_SLIDES = 20

    /** Wider than this (width over height) counts as a panorama and gets the choice. */
    const val PANORAMA_RATIO = 1.6f

    /** What the decoded photo may take: about 256 MB with its gain map. More slides of the same photo are left out. */
    const val MAX_PHOTO_PIXELS = 64_000_000L

    fun isPanorama(width: Int, height: Int): Boolean = width >= height * PANORAMA_RATIO

    /** The most slides this photo can be cut into without decoding it larger than [MAX_PHOTO_PIXELS]. */
    fun maxSlides(width: Int, height: Int, format: Format): Int {
        val (w, _) = BorderLayout.instagramCanvas(format.forSlides.ratio!!)
        // Filling the strip is the largest case: the photo is as wide as all slides together.
        val widest = sqrt(MAX_PHOTO_PIXELS.toDouble() * width / height)
        return (widest / w).toInt().coerceIn(MIN_SLIDES, MAX_SLIDES)
    }

    fun place(sourceWidth: Int, sourceHeight: Int, count: Int, format: Format, fraction: Float, fit: SlideFit, join: SlideJoin): Carousel {
        require(sourceWidth > 0 && sourceHeight > 0)
        val n = count.coerceIn(MIN_SLIDES, MAX_SLIDES)
        val (w, h) = BorderLayout.instagramCanvas(format.forSlides.ratio!!)
        val f = fraction.coerceIn(0f, BorderLayout.MAX_FRACTION).toDouble()
        val b = BorderLayout.border(f, w, h)
        val a = sourceWidth.toDouble() / sourceHeight

        // The space the photo goes into: inside the border of one long strip, or the slides' insides laid end to end.
        val areaWidth = if (join == SlideJoin.Seamless) n * w - 2 * b else n * (w - 2 * b)
        val areaHeight = h - 2 * b
        var (pw, ph) = when (fit) {
            SlideFit.Whole -> BorderLayout.fitInside(a, areaWidth, areaHeight)
            SlideFit.Fill -> BorderLayout.cover(a, areaWidth, areaHeight)
        }
        // Over 30:1 even two filled slides would decode more than the budget: as large as it allows, a bit of border
        // showing above and below. (More slides than the budget allows is [maxSlides]' to prevent, not this.)
        val tooWide = a > areaWidth.toDouble() / areaHeight
        val shrunk = fit == SlideFit.Fill && tooWide && pw.toLong() * ph > MAX_PHOTO_PIXELS
        if (shrunk) {
            val s = sqrt(MAX_PHOTO_PIXELS.toDouble() / (pw.toLong() * ph))
            pw = max(1, floor(pw * s).toInt())
            ph = max(1, floor(ph * s).toInt())
        }
        // A whole number of gain map pixels wide: then a slide (1080) is exactly 270 of them and every seam takes the
        // next column. With a width off by a pixel or two, a column was skipped at a seam now and then.
        if (fit == SlideFit.Fill && !shrunk) {
            pw = BorderLayout.alignUp(pw)
            ph = max(ph, (pw / a).roundToInt())
        } else {
            pw = max(BorderLayout.ALIGN, BorderLayout.alignDown(pw))
            ph = max(1, min(ph, (pw / a).roundToInt()))
        }
        // Centred. When the whole photo shows its edges are border edges, so they go on whole gain map pixels.
        val edges = fit == SlideFit.Whole || shrunk
        val dx = if (edges) BorderLayout.alignDown((areaWidth - pw) / 2) else (areaWidth - pw) / 2
        val dy = if (edges) BorderLayout.alignDown((areaHeight - ph) / 2) else (areaHeight - ph) / 2

        val canvas = PixelRect(0, 0, w, h)
        val slides = (0 until n).map { i ->
            when (join) {
                SlideJoin.Seamless -> {
                    val x = b + dx - i * w
                    val strip = PixelRect(b, b, n * w - b, h - b).shift(-i * w, 0)
                    val photo = PixelRect(x, b + dy, x + pw, b + dy + ph)
                    Placement(w, h, x, b + dy, pw, ph, photo.intersect(strip).intersect(canvas))
                }
                SlideJoin.Framed -> {
                    val x = b + dx - i * (w - 2 * b)
                    val photo = PixelRect(x, b + dy, x + pw, b + dy + ph)
                    Placement(w, h, x, b + dy, pw, ph, photo.intersect(PixelRect(b, b, w - b, h - b)))
                }
            }
        }
        return Carousel(max(1, pw), max(1, ph), slides)
    }
}
