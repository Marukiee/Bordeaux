package nl.markmaaktmedia.bordeaux.photo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.Gainmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import java.io.File

/**
 * Ultra HDR test photos made in code, so the tests never need a personal photo: an SDR base with a gradient, and a gain map that
 * brightens a "sun" in the middle. Written with Android's own encoder, the same one the app exports with.
 */
object UltraHdrFixtures {

    fun base(width: Int, height: Int, colorSpace: ColorSpace = ColorSpace.get(ColorSpace.Named.DISPLAY_P3)): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888, true, colorSpace)
        val canvas = Canvas(bitmap)
        val paint = Paint().apply {
            shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), Color.rgb(40, 70, 140), Color.rgb(240, 150, 80), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        paint.color = Color.rgb(250, 240, 220)
        canvas.drawCircle(width / 2f, height / 2f, minOf(width, height) / 6f, paint)
        return bitmap
    }

    /**
     * A gain map at 1/[scale] of the base: [background] everywhere, full boost on the sun. The defaults are what phones
     * write (ratioMin 1, so 0 is no boost); [ratioMin] below 1 makes "no boost" a value in the middle, which a test of the
     * border needs to tell it apart from the photo.
     */
    fun gainmap(
        width: Int, height: Int, scale: Int = 4, config: Bitmap.Config = Bitmap.Config.ALPHA_8,
        ratioMin: Float = 1f, ratioMax: Float = 4f, background: Int = 0,
    ): Gainmap {
        val w = (width + scale - 1) / scale
        val h = (height + scale - 1) / scale
        val contents = Bitmap.createBitmap(w, h, config)
        val canvas = Canvas(contents)
        canvas.drawColor(if (config == Bitmap.Config.ALPHA_8) Color.argb(background, 0, 0, 0) else Color.argb(255, background, background, background))
        val paint = Paint().apply { color = Color.WHITE; alpha = 255 }
        canvas.drawCircle(w / 2f, h / 2f, minOf(w, h) / 6f, paint)
        return Gainmap(contents).apply {
            setRatioMin(ratioMin, ratioMin, ratioMin)
            setRatioMax(ratioMax, ratioMax, ratioMax)
            setGamma(1f, 1f, 1f)
            setEpsilonSdr(1f / 64, 1f / 64, 1f / 64)
            setEpsilonHdr(1f / 64, 1f / 64, 1f / 64)
            displayRatioForFullHdr = 4f
            minDisplayRatioForHdrTransition = 1f
        }
    }

    /** Writes an Ultra HDR JPEG of [width] x [height] to [file] and returns it. */
    fun writeUltraHdr(file: File, width: Int, height: Int, quality: Int = 95, gainmap: Gainmap = gainmap(width, height)): File {
        val bitmap = base(width, height)
        bitmap.gainmap = gainmap
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it)) }
        return file
    }

    /** The same picture as a plain JPEG, without a gain map. */
    fun writeSdr(file: File, width: Int, height: Int): File {
        val bitmap = base(width, height)
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
        return file
    }
}
