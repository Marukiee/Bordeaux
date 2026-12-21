package nl.markmaaktmedia.bordeaux.border

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import nl.markmaaktmedia.bordeaux.photo.Gallery
import java.io.File

/**
 * The Exif for an exported photo: when, where and with what it was taken, never more than that. Date, camera, lens and
 * exposure come along, the location unless "Remove location" is on. The orientation is "normal", because the decoder
 * already turned the pixels upright, and the size is the new one. Thumbnails and the maker note stay behind: they
 * describe the original file.
 *
 * ExifInterface writes into a tiny stand-in JPEG and the finished segment is taken from there, so it never rewrites
 * the Ultra HDR file itself (which it does not know how to keep whole).
 */
object ExifCopy {
    private val camera = listOf(
        ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
        ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL,
        ExifInterface.TAG_LENS_MAKE, ExifInterface.TAG_LENS_MODEL, ExifInterface.TAG_LENS_SPECIFICATION,
        ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_APERTURE_VALUE, ExifInterface.TAG_MAX_APERTURE_VALUE,
        ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_SHUTTER_SPEED_VALUE, ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
        ExifInterface.TAG_EXPOSURE_PROGRAM, ExifInterface.TAG_EXPOSURE_MODE,
        ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_SENSITIVITY_TYPE,
        ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
        ExifInterface.TAG_METERING_MODE, ExifInterface.TAG_FLASH, ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_LIGHT_SOURCE,
        ExifInterface.TAG_SCENE_CAPTURE_TYPE, ExifInterface.TAG_DIGITAL_ZOOM_RATIO,
        ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT,
    )

    private val location = listOf(
        ExifInterface.TAG_GPS_VERSION_ID,
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
        ExifInterface.TAG_GPS_SPEED, ExifInterface.TAG_GPS_SPEED_REF,
        ExifInterface.TAG_GPS_PROCESSING_METHOD, ExifInterface.TAG_GPS_H_POSITIONING_ERROR, ExifInterface.TAG_GPS_MAP_DATUM,
    )

    private fun read(context: Context, uri: Uri?): ExifInterface? =
        uri?.let { runCatching { context.contentResolver.openInputStream(it)?.use { s -> ExifInterface(s) } }.getOrNull() }

    /** The whole APP1 segment, or null when the source has nothing to copy or cannot be read. Blocks. */
    fun segment(context: Context, source: Uri, width: Int, height: Int, keepLocation: Boolean): ByteArray? {
        val tags = try {
            val exif = read(context, Gallery.original(context, source)) ?: read(context, source) ?: return null
            (camera + if (keepLocation) location else emptyList()).mapNotNull { tag -> exif.getAttribute(tag)?.let { tag to it } }
                // ExifInterface fills in LightSource 0 ("unknown") on every file it reads: that is not the photo's own.
                .filterNot { (tag, value) -> tag == ExifInterface.TAG_LIGHT_SOURCE && value == "0" }
        } catch (_: Exception) {
            return null
        }
        if (tags.isEmpty()) return null
        val stand = File.createTempFile("exif", ".jpg", context.cacheDir)
        return try {
            val tiny = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
            stand.outputStream().use { tiny.compress(Bitmap.CompressFormat.JPEG, 50, it) }
            tiny.recycle()
            val out = ExifInterface(stand)
            tags.forEach { (tag, value) -> out.setAttribute(tag, value) }
            out.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            out.setAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION, width.toString())
            out.setAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION, height.toString())
            out.setAttribute(ExifInterface.TAG_SOFTWARE, "Bordeaux")
            out.saveAttributes()
            val bytes = stand.readBytes()
            val seg = JpegEdit.segments(bytes)?.firstOrNull { it.marker == JpegEdit.APP1 && JpegEdit.startsWith(bytes, it, "Exif\u0000\u0000") }
            seg?.let { bytes.copyOfRange(it.offset, it.end) }
        } catch (_: Exception) {
            null
        } finally {
            stand.delete()
        }
    }
}
