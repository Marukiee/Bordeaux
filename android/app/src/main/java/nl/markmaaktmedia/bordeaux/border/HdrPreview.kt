package nl.markmaaktmedia.bordeaux.border

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Gainmap

/**
 * The preview's HDR, made the way the export makes it: the strength in the gain map's ratios
 * ([BorderRenderer.withStrength]) and the border's gain from [GainmapMath.glowByte]. Each call gives a new bitmap, so
 * the screen draws it again; the pixels are copied, the gain map is shared, so a slider can follow without waiting.
 */
object HdrPreview {
    /** [base] with its gain map at [strength], or without one at 0. [base] itself is left alone. */
    fun photo(base: Bitmap, strength: Float): Bitmap {
        val source = base.gainmap?.takeIf { base.hasGainmap() }
        val out = base.copy(base.config ?: Bitmap.Config.ARGB_8888, false) ?: return base
        out.gainmap = if (source == null || strength <= 0f) null
            else BorderRenderer.withStrength(BorderRenderer.copyMetadata(source, source.gainmapContents), strength)
        return out
    }

    /**
     * A small patch of the border colour carrying the border's gain, to stretch over the whole frame under the photo.
     * Null when the border has no glow either way: then the plain colour is already what an HDR screen shows.
     */
    fun border(colour: Int, source: Gainmap, glow: Float, strength: Float): Bitmap? {
        if (glow == 0f || glow.isNaN() || strength <= 0f) return null
        val fill = GainmapMath.fill(source.ratioMin, source.ratioMax, source.gamma, glow)
        val base = Bitmap.createBitmap(PATCH, PATCH, Bitmap.Config.ARGB_8888)
        base.eraseColor(colour)
        // Stored as bytes, not as a colour: the patch is sRGB, so eraseColor writes these numbers as they are.
        val contents = Bitmap.createBitmap(PATCH, PATCH, Bitmap.Config.ARGB_8888)
        contents.eraseColor(Color.argb(255, fill[0], fill[1], fill[2]))
        base.gainmap = BorderRenderer.withStrength(BorderRenderer.withFloor(BorderRenderer.copyMetadata(source, contents), glow), strength)
        return base
    }

    private const val PATCH = 4
}
