package nl.markmaaktmedia.bordeaux.photo

import kotlin.math.min

/** Photos [start] until [end] side by side, [height] high. A [full] row fills the width exactly. */
data class GalleryRow(val start: Int, val end: Int, val height: Float, val full: Boolean)

/**
 * Rows of photos in their own shape, every row as wide as the screen, like a gallery app's justified grid. Each row
 * takes the number of photos that brings its height closest to the target, so a panorama gets a row of its own and
 * a run of portraits shares one.
 */
object GalleryLayout {
    /** Beyond these a photo is shown cropped: a 10:1 strip would be a line, and a 1:10 one a needle. */
    const val MIN_RATIO = 0.4f
    const val MAX_RATIO = 4f

    fun shownRatio(ratio: Float) = ratio.coerceIn(MIN_RATIO, MAX_RATIO)

    fun rows(ratios: List<Float>, width: Float, target: Float, gap: Float): List<GalleryRow> {
        val rows = ArrayList<GalleryRow>()
        var start = 0
        while (start < ratios.size) {
            var sum = 0f
            var row: GalleryRow? = null
            for (i in start until ratios.size) {
                val ratio = shownRatio(ratios[i])
                sum += ratio
                val height = (width - gap * (i - start)) / sum
                if (height > target) continue
                // Just below the target with this photo, or above it without: whichever is closer.
                row = GalleryRow(start, i + 1, height, true)
                if (i > start) {
                    val without = (width - gap * (i - 1 - start)) / (sum - ratio)
                    if (without - target < target - height) row = GalleryRow(start, i, without, true)
                }
                break
            }
            if (row == null) {
                // The last few: their natural height, not stretched to the edge.
                val height = min(target, (width - gap * (ratios.size - 1 - start)) / sum)
                row = GalleryRow(start, ratios.size, height, false)
            }
            rows += row
            start = row.end
        }
        return rows
    }
}
