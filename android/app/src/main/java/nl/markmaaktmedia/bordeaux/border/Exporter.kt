package nl.markmaaktmedia.bordeaux.border

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Everything an export needs to know besides the photo. */
data class ExportSettings(
    val fraction: Float = 0.05f,
    val look: BorderLook = BorderLook(),
    val size: ExportSize = ExportSize.Instagram,
    val quality: Int = 95,
    /** On by default. The Photo Picker often hands over the photo without a location anyway. */
    val keepLocation: Boolean = true,
)

/** One finished JPEG, checked, not yet saved. */
class Encoded(val bytes: ByteArray, val placement: Placement, val verification: Verification, val exif: Boolean)

/** One saved photo. */
data class Exported(val uri: Uri, val name: String, val verification: Verification, val exif: Boolean)

/**
 * One photo from picked to saved: decode at the final size, border, encode as (Ultra HDR) JPEG, add Exif, read it back
 * to check, and only then into the gallery. Everything here blocks; run it off the main thread.
 */
object Exporter {
    const val FOLDER = "Pictures/Bordeaux"

    fun encode(context: Context, source: Uri, sourceWidth: Int, sourceHeight: Int, settings: ExportSettings): Encoded {
        val placement = BorderLayout.place(sourceWidth, sourceHeight, settings.fraction, settings.size)
        val photo = decode(context, source, placement.photoWidth, placement.photoHeight)
        val sourceGainmap = photo.gainmap?.takeIf { photo.hasGainmap() && settings.look.keepHdr }
        val fill = sourceGainmap?.let { GainmapMath.fill(it.ratioMin, it.ratioMax, it.gamma, settings.look.brightBorder) }
        val bordered = BorderRenderer.render(photo, placement, settings.look)
        photo.recycle()
        val expected = bordered.gainmap?.takeIf { bordered.hasGainmap() }?.let { GainmapMeta.of(it) }

        val plain = ByteArrayOutputStream(placement.width * placement.height / 4).use {
            check(bordered.compress(Bitmap.CompressFormat.JPEG, settings.quality, it)) { "JPEG encoder failed" }
            it.toByteArray()
        }
        bordered.recycle()

        val exif = ExifCopy.segment(context, source, placement.width, placement.height, settings.keepLocation)
        val withExif = exif?.let { JpegEdit.putExif(plain, it) }
        if (withExif != null) {
            val checked = ExportCheck.verify(withExif, placement, expected, fill)
            if (checked.ok) return Encoded(withExif, placement, checked, exif = true)
            // Something in the Exif upset a reader. The gain map matters more than the date, so try without.
            val bare = ExportCheck.verify(plain, placement, expected, fill)
            return if (bare.ok) Encoded(plain, placement, bare, exif = false) else Encoded(withExif, placement, checked, exif = true)
        }
        return Encoded(plain, placement, ExportCheck.verify(plain, placement, expected, fill), exif = false)
    }

    /** Encodes and saves to Pictures/Bordeaux. A file that cannot be read back at all is not saved. */
    fun export(context: Context, source: Uri, sourceWidth: Int, sourceHeight: Int, settings: ExportSettings): Exported {
        val encoded = encode(context, source, sourceWidth, sourceHeight, settings)
        check(Problem.Unreadable !in encoded.verification.problems) { "the result could not be read back" }
        val name = fileName(context, source)
        val uri = save(context, encoded.bytes, name)
        return Exported(uri, name, encoded.verification, encoded.exif)
    }

    /** The photo at exactly [width] x [height], upright, with its gain map, in its own colour space. */
    fun decode(context: Context, source: Uri, width: Int, height: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, source)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            if (info.size.width != width || info.size.height != height) decoder.setTargetSize(width, height)
        }

    /** "Bordeaux_" and the original's name, so the two sit together when sorted by name. */
    fun fileName(context: Context, source: Uri): String {
        val original = try {
            context.contentResolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
        val base = original?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
            ?: SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date())
        return "Bordeaux_$base.jpg"
    }

    /** Writes [bytes] as a new photo; hidden from other apps until it is complete. MediaStore adds a number if the name is taken. */
    fun save(context: Context, bytes: ByteArray, name: String): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, FOLDER)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: error("MediaStore did not make a new photo")
        try {
            resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("cannot write the new photo")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }
}
