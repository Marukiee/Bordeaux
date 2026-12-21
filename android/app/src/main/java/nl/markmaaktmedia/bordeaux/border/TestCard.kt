package nl.markmaaktmedia.bordeaux.border

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.Gainmap
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.net.Uri
import nl.markmaaktmedia.bordeaux.R
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.pow

/**
 * A card to post on Instagram, to find the border brightness whose white matches that of an SDR post there: white
 * patches from 0% down to [BorderLook.MIN_GLOW], each with its number, and one at the full boost so it is HDR the way a
 * photo with highlights is. The gain map is the Oppo's (0 to 2.3 stops, gamma 1, no offsets, three channels at half
 * size), lowered as an export lowers it, with the HDR strength worked in, so a patch's number is the slider's value.
 */
object TestCard {
    const val WIDTH = 1080
    const val HEIGHT = 1350

    /** The Oppo's top boost (Keeper, fase0/RAPPORT.md: 2.30 stops). */
    val OPPO_MAX = 2f.pow(2.3f)

    /** A patch: where it is on the card, and its glow; null is the full boost. */
    data class Patch(val left: Int, val top: Int, val right: Int, val bottom: Int, val glow: Float?)

    private const val COLUMNS = 3
    private const val ROWS = 4
    // Away from the edges: Instagram's grid shows a 4:5 post as 3:4 and cuts 34 px off each side.
    private const val MARGIN = 60
    private const val GAP = 24
    private const val BACKGROUND = 0xFF6E6E6E.toInt()
    private const val INK = 0xFF4A4A4A.toInt()

    /** The full boost first, then 0% to -50% in steps of 5. Even pixels, so the half size gain map lines up. */
    fun patches(): List<Patch> {
        val glows = listOf<Float?>(null) + (0 downTo (BorderLook.MIN_GLOW * 100).toInt() step 5).map { it / 100f }
        val width = (WIDTH - 2 * MARGIN - (COLUMNS - 1) * GAP) / COLUMNS / 2 * 2
        val height = (HEIGHT - 2 * MARGIN - (ROWS - 1) * GAP) / ROWS / 2 * 2
        return glows.mapIndexed { i, glow ->
            val x = MARGIN + (i % COLUMNS) * (width + GAP)
            val y = MARGIN + (i / COLUMNS) * (height + GAP)
            Patch(x, y, x + width, y + height, glow)
        }
    }

    /** The card as an Ultra HDR JPEG, read back to make sure the gain map is in it. */
    fun encode(context: Context, strength: Float): ByteArray {
        val card = render(context, strength)
        val bytes = ByteArrayOutputStream().use {
            check(card.compress(Bitmap.CompressFormat.JPEG, 95, it)) { "JPEG encoder failed" }
            it.toByteArray()
        }
        card.recycle()
        val back = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { d, _, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val hdr = back.hasGainmap()
        back.recycle()
        check(hdr) { "the test card lost its gain map" }
        return bytes
    }

    fun save(context: Context, strength: Float): Uri = Exporter.save(context, encode(context, strength), "Bordeaux_testkaart.jpg")

    fun render(context: Context, strength: Float): Bitmap {
        val patches = patches()
        val base = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888, false, ColorSpace.get(ColorSpace.Named.DISPLAY_P3))
        base.eraseColor(BACKGROUND)
        val canvas = Canvas(base)
        val white = Paint().apply { color = Color.WHITE }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK
            textSize = 64f
            runCatching { typeface = context.resources.getFont(R.font.gflex_variable) }
            fontVariationSettings = "'ROND' 100, 'wght' 600"
        }
        for (p in patches) {
            canvas.drawRect(p.left.toFloat(), p.top.toFloat(), p.right.toFloat(), p.bottom.toFloat(), white)
            // The number low in the patch, so most of it is plain white to compare.
            canvas.drawText(label(p.glow), p.left + 28f, p.bottom - 32f, text)
        }

        val floor = GainmapMath.ratioMinFor(1f, OPPO_MAX, BorderLook.MIN_GLOW)
        val neutral = GainmapMath.neutralByte(floor, OPPO_MAX, 1f)
        val w = WIDTH / 2
        val h = HEIGHT / 2
        val contents = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        // Bytes, not drawn colours: drawing would convert them (see BorderRenderer).
        val bytes = ByteArray(contents.rowBytes * h)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * contents.rowBytes + x * 4
            bytes[i] = neutral.toByte(); bytes[i + 1] = neutral.toByte(); bytes[i + 2] = neutral.toByte(); bytes[i + 3] = 0xFF.toByte()
        }
        for (p in patches) {
            val value = (p.glow?.let { GainmapMath.glowByte(floor, OPPO_MAX, 1f, it) } ?: 255).toByte()
            for (y in p.top / 2 until p.bottom / 2) for (x in p.left / 2 until p.right / 2) {
                val i = y * contents.rowBytes + x * 4
                bytes[i] = value; bytes[i + 1] = value; bytes[i + 2] = value
            }
        }
        contents.copyPixelsFromBuffer(ByteBuffer.wrap(bytes))
        base.gainmap = BorderRenderer.withStrength(
            Gainmap(contents).apply {
                setRatioMin(floor, floor, floor)
                setRatioMax(OPPO_MAX, OPPO_MAX, OPPO_MAX)
                setGamma(1f, 1f, 1f)
                setEpsilonSdr(0f, 0f, 0f)
                setEpsilonHdr(0f, 0f, 0f)
                displayRatioForFullHdr = OPPO_MAX
                minDisplayRatioForHdrTransition = 1f
            },
            strength,
        )
        return base
    }

    fun label(glow: Float?): String = if (glow == null) "HDR" else "${Math.round(glow * 100)}%"
}
