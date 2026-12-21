package nl.markmaaktmedia.bordeaux.border

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import nl.markmaaktmedia.bordeaux.R
import nl.markmaaktmedia.bordeaux.photo.Gallery
import nl.markmaaktmedia.bordeaux.photo.GalleryFilter
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.max

/**
 * A card to post on Instagram, to find the border brightness whose white matches that of an SDR post there: white
 * patches from 0% down to [LOWEST], each with its number, around a real HDR photo. Square, and the patches run to the
 * top and bottom edge: Instagram's grid shows a square post with its own white above and below, so each patch meets
 * that white straight on (Mark's idea, 2026-12-21).
 *
 * Instagram showed neither a card drawn from nothing nor one with a large full boost patch and a photo strip as HDR,
 * while the same file was HDR in the phone's gallery and exports with a dimmed border were HDR on Instagram. So the
 * card is as much like an export as it can be: mostly photo, no full boost patch. A card drawn from nothing did not show as HDR on Instagram, a photo with a dimmed border
 * did (Mark, 2026-12-21), so the card is made from the newest HDR photo in the Camera folder: its gain map, its
 * settings and its Exif, with the floor lowered as an export lowers it and the HDR strength worked in. A patch's number
 * is then the slider's value.
 */
object TestCard {
    const val WIDTH = 1080
    const val HEIGHT = 1080

    /** A patch: where it is on the card, and its glow. */
    data class Patch(val left: Int, val top: Int, val right: Int, val bottom: Int, val glow: Float)

    /** The lowest patch, and so the floor of the card's map: just over a stop under white on the Oppo. */
    const val LOWEST = -0.44f
    private const val STEP = 4

    /** No photo in the Camera folder has a gain map. */
    class NoHdrPhoto : Exception("no HDR photo in the Camera folder")

    private const val COLUMNS = 6
    private const val GAP = 12
    private const val PATCH_HEIGHT = 180
    /** Between the patches and the photo strip. */
    private const val SPACE = 24
    private const val BACKGROUND = 0xFF6E6E6E.toInt()
    private const val INK = 0xFF4A4A4A.toInt()
    /** The newest photos looked at for a gain map; a camera that shoots HDR has one in nearly every photo. */
    private const val LOOK_AT = 30

    /** Where the photo goes: across the middle, most of the card. */
    val photoArea = PixelRect(0, PATCH_HEIGHT + SPACE, WIDTH, HEIGHT - PATCH_HEIGHT - SPACE)

    /**
     * 0% to [LOWEST] in steps of 4: six along the top edge, six along the bottom edge. Even pixels, as the gain map is
     * often half size.
     */
    fun patches(): List<Patch> {
        val glows = (0 downTo Math.round(LOWEST * 100) step STEP).map { it / 100f }
        val width = (WIDTH - (COLUMNS - 1) * GAP) / COLUMNS / 2 * 2
        val left = (WIDTH - COLUMNS * width - (COLUMNS - 1) * GAP) / 2 / 2 * 2
        return glows.mapIndexed { i, glow ->
            val x = left + (i % COLUMNS) * (width + GAP)
            val y = if (i < COLUMNS) 0 else HEIGHT - PATCH_HEIGHT
            Patch(x, y, x + width, y + PATCH_HEIGHT, glow)
        }
    }

    /** A point in the plain white of [p], away from its number (which is on the photo's side). */
    fun plainPoint(p: Patch): Pair<Int, Int> =
        (p.left + p.right) / 2 to if (p.top == 0) p.top + PATCH_HEIGHT / 4 else p.bottom - PATCH_HEIGHT / 4

    /** A photo of [width] x [height] filling [photoArea], cut to it. */
    fun placement(width: Int, height: Int): Placement {
        val scale = max(photoArea.width.toDouble() / width, photoArea.height.toDouble() / height)
        val w = max(photoArea.width, ceil(width * scale).toInt())
        val h = max(photoArea.height, ceil(height * scale).toInt())
        val x = photoArea.left + (photoArea.width - w) / 2
        val y = photoArea.top + (photoArea.height - h) / 2
        return Placement(WIDTH, HEIGHT, x, y, w, h, window = photoArea)
    }

    /** Makes the card from the newest HDR photo in the Camera folder and saves it to Pictures/Bordeaux. Blocks. */
    fun save(context: Context, strength: Float): Uri {
        for (candidate in Gallery.query(context.contentResolver, GalleryFilter.Camera).take(LOOK_AT)) {
            if (candidate.width <= 0 || candidate.height <= 0) continue
            val p = placement(candidate.width, candidate.height)
            val photo = runCatching { Exporter.decode(context, candidate.uri, p.photoWidth, p.photoHeight) }.getOrNull() ?: continue
            if (!photo.hasGainmap()) {
                photo.recycle()
                continue
            }
            val exif = ExifCopy.segment(context, candidate.uri, WIDTH, HEIGHT, keepLocation = false)
            val bytes = try {
                encode(context, photo, p, strength, exif)
            } finally {
                photo.recycle()
            }
            return Exporter.save(context, bytes, "Bordeaux_testkaart.jpg")
        }
        throw NoHdrPhoto()
    }

    /** The card as an Ultra HDR JPEG with [exif], read back to make sure the gain map is in it (without the Exif if that lost it). */
    fun encode(context: Context, photo: Bitmap, placement: Placement, strength: Float, exif: ByteArray?): ByteArray {
        val card = render(context, photo, placement, strength)
        val plain = ByteArrayOutputStream().use {
            check(card.compress(Bitmap.CompressFormat.JPEG, 95, it)) { "JPEG encoder failed" }
            it.toByteArray()
        }
        card.recycle()
        val withExif = exif?.let { JpegEdit.putExif(plain, it) }
        if (withExif != null && hdr(withExif)) return withExif
        check(hdr(plain)) { "the test card lost its gain map" }
        return plain
    }

    private fun hdr(jpeg: ByteArray): Boolean = runCatching {
        val back = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(jpeg))) { d, _, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        back.hasGainmap().also { back.recycle() }
    }.getOrDefault(false)

    /**
     * [photo] must have [placement]'s photo size and a gain map. Everything is drawn first and the gain map goes on
     * last, a new one: on a phone the card lost its gain map when the patches were drawn on after it.
     */
    fun render(context: Context, photo: Bitmap, placement: Placement, strength: Float): Bitmap {
        val source = requireNotNull(photo.gainmap) { "the photo has no gain map" }
        val patches = patches()

        val card = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888, false, BorderRenderer.outputSpace(photo.colorSpace))
        card.eraseColor(Color.pack(BACKGROUND))
        val canvas = Canvas(card)
        val window = placement.window
        canvas.save()
        canvas.clipRect(window.left, window.top, window.right, window.bottom)
        canvas.drawBitmap(
            photo, null,
            Rect(placement.photoX, placement.photoY, placement.photoX + placement.photoWidth, placement.photoY + placement.photoHeight),
            Paint(Paint.FILTER_BITMAP_FLAG),
        )
        canvas.restore()
        val white = Paint().apply { color = Color.WHITE }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK
            textSize = 46f
            runCatching { typeface = context.resources.getFont(R.font.gflex_variable) }
            fontVariationSettings = "'ROND' 100, 'wght' 600"
        }
        for (p in patches) {
            canvas.drawRect(p.left.toFloat(), p.top.toFloat(), p.right.toFloat(), p.bottom.toFloat(), white)
            // The number on the photo's side, so the white along the card's edge is plain.
            val y = if (p.top == 0) p.bottom - 24f else p.top + 24f + text.textSize * 0.75f
            canvas.drawText(label(p.glow), p.left + 16f, y, text)
        }

        // The photo's own map, on a floor as low as the lowest patch; the rest filled in here.
        val photoMap = requireNotNull(BorderRenderer.gainmap(source, photo, placement, LOWEST)) { "the photo's gain map could not be read" }
        val min = source.ratioMin
        val maxes = source.ratioMax
        val gamma = source.gamma
        fun bytes(glow: Float): IntArray = IntArray(3) { c ->
            GainmapMath.glowByte(GainmapMath.ratioMinFor(min[c], maxes[c], LOWEST), maxes[c], gamma[c], glow)
        }
        val background = bytes(0f)
        val patchBytes = patches.map { bytes(it.glow) }

        val contents = photoMap.gainmapContents.let { it.copy(it.config ?: Bitmap.Config.ARGB_8888, true) }
        val single = contents.config == Bitmap.Config.ALPHA_8
        val bpp = if (single) 1 else 4
        val raw = ByteArray(contents.rowBytes * contents.height).also { contents.copyPixelsToBuffer(ByteBuffer.wrap(it)) }
        val sx = contents.width.toDouble() / WIDTH
        val sy = contents.height.toDouble() / HEIGHT
        for (y in 0 until contents.height) {
            val cy = ((y + 0.5) / sy).toInt()
            for (x in 0 until contents.width) {
                val cx = ((x + 0.5) / sx).toInt()
                if (cx in window.left until window.right && cy in window.top until window.bottom) continue
                val i = patches.indexOfFirst { cx in it.left until it.right && cy in it.top until it.bottom }
                val value = if (i >= 0) patchBytes[i] else background
                val at = y * contents.rowBytes + x * bpp
                if (single) raw[at] = value[0].toByte()
                else { raw[at] = value[0].toByte(); raw[at + 1] = value[1].toByte(); raw[at + 2] = value[2].toByte() }
            }
        }
        contents.copyPixelsFromBuffer(ByteBuffer.wrap(raw))
        card.gainmap = BorderRenderer.withStrength(BorderRenderer.copyMetadata(photoMap, contents), strength)
        return card
    }

    fun label(glow: Float): String = "${Math.round(glow * 100)}%"
}
