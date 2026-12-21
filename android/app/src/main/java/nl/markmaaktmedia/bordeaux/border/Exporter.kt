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

/**
 * Everything an export needs to know besides the photo. The defaults are the Instagram preset: 1080 wide, 4:5,
 * quality 95. [fit] and [join] are for panoramas cut into a carousel.
 */
data class ExportSettings(
    val fraction: Float = BorderLayout.DEFAULT_FRACTION,
    /** How much of the photo's HDR is kept (0 to 1), in stops. Set per photo; this is the default. */
    val hdrStrength: Float = 1f,
    val look: BorderLook = BorderLook(),
    val size: ExportSize = ExportSize.Instagram,
    val quality: Int = 95,
    /** On by default. The Photo Picker often hands over the photo without a location anyway. */
    val keepLocation: Boolean = true,
    /**
     * The gain map's floor a stop and a bit under white ([GainmapMath.GRID_FLOOR_STOPS]), so Instagram shows the post
     * as SDR in the profile grid and HDR when opened. On in the app ([nl.markmaaktmedia.bordeaux.data.BordeauxPrefs]);
     * off here, so a test sees the photo's own floor unless it asks.
     */
    val gridSdr: Boolean = false,
    val format: Format = Format.FourFive,
    val fit: SlideFit = SlideFit.Whole,
    val join: SlideJoin = SlideJoin.Seamless,
)

/** What one photo becomes: the size to decode it at, and one placement per file. */
class Plan(val photoWidth: Int, val photoHeight: Int, val outputs: List<Placement>) {
    val isCarousel: Boolean get() = outputs.size > 1
}

/** One finished JPEG, checked, not yet saved. */
class Encoded(val bytes: ByteArray, val placement: Placement, val verification: Verification, val exif: Boolean)

/** One saved file. [slide] counts from 1 in a carousel and is 0 for a single photo. */
data class Exported(val uri: Uri, val name: String, val verification: Verification, val exif: Boolean, val slide: Int = 0)

/**
 * One photo from picked to saved: decode at the final size, border, encode as (Ultra HDR) JPEG, add Exif, read it back
 * to check, and only then into the gallery. Everything here blocks; run it off the main thread.
 */
object Exporter {
    const val FOLDER = "Pictures/Bordeaux"

    /** One photo as one file, or as [slides] carousel slides when that is 2 or more. */
    fun plan(sourceWidth: Int, sourceHeight: Int, settings: ExportSettings, slides: Int = 0): Plan {
        if (slides >= CarouselLayout.MIN_SLIDES) {
            val c = CarouselLayout.place(sourceWidth, sourceHeight, slides, settings.format, settings.fraction, settings.fit, settings.join)
            return Plan(c.photoWidth, c.photoHeight, c.slides)
        }
        val p = BorderLayout.place(sourceWidth, sourceHeight, settings.fraction, settings.size, settings.format)
        return Plan(p.photoWidth, p.photoHeight, listOf(p))
    }

    fun encode(context: Context, source: Uri, sourceWidth: Int, sourceHeight: Int, settings: ExportSettings): Encoded =
        encodeAll(context, source, sourceWidth, sourceHeight, settings).single()

    /** Every file of one photo, each read back and checked. The photo is decoded once, for all slides. */
    fun encodeAll(context: Context, source: Uri, sourceWidth: Int, sourceHeight: Int, settings: ExportSettings, slides: Int = 0): List<Encoded> {
        val plan = plan(sourceWidth, sourceHeight, settings, slides)
        // A Story is saved without HDR (see Format.Story); slides are always feed shapes. A strength of 0 is no HDR at all.
        val sdr = (!plan.isCarousel && !settings.format.keepsHdr) || settings.hdrStrength <= 0f
        val look = if (sdr) settings.look.copy(keepHdr = false) else settings.look
        val photo = decode(context, source, plan.photoWidth, plan.photoHeight)
        try {
            val sourceGainmap = photo.gainmap?.takeIf { photo.hasGainmap() && look.keepHdr }
            val lowest = if (settings.gridSdr) GainmapMath.gridFloor(settings.hdrStrength) else 1f
            val fill = sourceGainmap?.let { GainmapMath.fill(it.ratioMin, it.ratioMax, it.gamma, look.glow, lowest) }
            val first = plan.outputs.first()
            // Every slide has the same size, so one Exif serves them all.
            val exif = ExifCopy.segment(context, source, first.width, first.height, settings.keepLocation)
            return plan.outputs.map { placement -> encodeOne(photo, placement, look, settings.hdrStrength, lowest, settings.quality, exif, fill) }
        } finally {
            photo.recycle()
        }
    }

    private fun encodeOne(photo: Bitmap, placement: Placement, look: BorderLook, strength: Float, lowest: Float, quality: Int, exif: ByteArray?, fill: IntArray?): Encoded {
        val bordered = BorderRenderer.render(photo, placement, look, strength, lowest)
        val expected = bordered.gainmap?.takeIf { bordered.hasGainmap() }?.let { GainmapMeta.of(it) }
        val plain = ByteArrayOutputStream(placement.width * placement.height / 4).use {
            check(bordered.compress(Bitmap.CompressFormat.JPEG, quality, it)) { "JPEG encoder failed" }
            it.toByteArray()
        }
        bordered.recycle()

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

    /**
     * Encodes and saves to Pictures/Bordeaux: one file, or the slides numbered in order (_01, _02, ...), which is also
     * the order the share sheet hands them to Instagram. Nothing is saved when any file cannot be read back at all.
     */
    fun export(context: Context, source: Uri, sourceWidth: Int, sourceHeight: Int, settings: ExportSettings, slides: Int = 0): List<Exported> {
        val encoded = encodeAll(context, source, sourceWidth, sourceHeight, settings, slides)
        check(encoded.none { Problem.Unreadable in it.verification.problems }) { "the result could not be read back" }
        val base = fileName(context, source).removeSuffix(".jpg")
        val saved = ArrayList<Exported>()
        try {
            encoded.forEachIndexed { i, e ->
                val slide = if (encoded.size > 1) i + 1 else 0
                val name = if (slide > 0) "${base}_%02d.jpg".format(Locale.ROOT, slide) else "$base.jpg"
                saved += Exported(save(context, e.bytes, name), name, e.verification, e.exif, slide)
            }
        } catch (e: Throwable) {
            // Half a carousel is worse than none: take back what was saved. Out of memory too, not only exceptions.
            saved.forEach { runCatching { context.contentResolver.delete(it.uri, null, null) } }
            throw e
        }
        return saved
    }

    /**
     * The photo at exactly [width] x [height], upright, with its gain map, in its own colour space. Not with
     * ImageDecoder's target size: that skips pixels and breaks thin lines (see [Resample]).
     */
    fun decode(context: Context, source: Uri, width: Int, height: Int): Bitmap =
        Resample.to(Resample.decode(ImageDecoder.createSource(context.contentResolver, source), width, height), width, height)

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
        } catch (e: Throwable) {
            // No hidden half-written photo left behind, also when memory ran out.
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return uri
    }
}
