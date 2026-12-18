package nl.markmaaktmedia.bordeaux.photo

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.roundToInt

/** A photo the person picked, with what the app needs to know before it touches the pixels. */
data class PickedPhoto(
    val uri: Uri,
    /** Size as Android shows it, so after the EXIF orientation. */
    val width: Int,
    val height: Int,
    val mimeType: String,
    /** True when the decoder found a gain map: an Ultra HDR JPEG, or a HEIF/AVIF with one. */
    val hdr: Boolean,
    /** A small copy for the strip. Keeps the gain map, so the strip shows HDR as well. */
    val thumb: Bitmap?,
) {
    val aspect: Float get() = if (height == 0) 1f else width.toFloat() / height
}

/** The outcome of reading one picked photo. A photo Android cannot decode is reported instead of dropped without a word. */
sealed interface Probe {
    data class Ok(val photo: PickedPhoto) : Probe
    data class Unreadable(val uri: Uri) : Probe
}

object PhotoProbe {
    const val THUMB_EDGE = 480
    const val PREVIEW_EDGE = 2048

    /**
     * Decodes [uri] once at a small size. The size of the original comes from the header, and the gain map from the decode itself:
     * [Bitmap.hasGainmap] is the only test that matches what the export will see. Blocks; call it off the main thread.
     */
    fun probe(resolver: ContentResolver, uri: Uri): Probe = try {
        var width = 0
        var height = 0
        var mime = ""
        val bitmap = decode(resolver, uri, THUMB_EDGE) { w, h, m -> width = w; height = h; mime = m }
        Probe.Ok(PickedPhoto(uri, width, height, mime, bitmap.hasGainmap(), bitmap))
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        Probe.Unreadable(uri)
    } catch (_: OutOfMemoryError) {
        Probe.Unreadable(uri)
    }

    /** The photo with its long edge at most [edge], with the gain map. Null when it cannot be read. Blocks. */
    fun preview(resolver: ContentResolver, uri: Uri, edge: Int = PREVIEW_EDGE): Bitmap? = try {
        decode(resolver, uri, edge) { _, _, _ -> }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }

    private fun decode(resolver: ContentResolver, uri: Uri, edge: Int, header: (Int, Int, String) -> Unit): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            header(info.size.width, info.size.height, info.mimeType)
            // Software, so the pixels and the gain map can be read later; a hardware bitmap draws the same but cannot be copied from.
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val (w, h) = fitInside(info.size.width, info.size.height, edge)
            if (w < info.size.width) decoder.setTargetSize(w, h)
        }

    /** Scales [width] x [height] down so the long edge is at most [edge]; never up. */
    fun fitInside(width: Int, height: Int, edge: Int): Pair<Int, Int> {
        val long = max(width, height)
        if (long <= edge || long == 0) return width to height
        val scale = edge.toDouble() / long
        return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
    }
}
