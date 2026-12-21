package nl.markmaaktmedia.bordeaux.photo

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import nl.markmaaktmedia.bordeaux.border.Resample
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A photo on the phone, with [width] and [height] turned the way it is shown. */
data class GalleryPhoto(val uri: Uri, val width: Int, val height: Int, val favourite: Boolean) {
    /** Width over height; square for a photo Android has not measured yet. */
    val ratio: Float get() = if (width > 0 && height > 0) width.toFloat() / height else 1f
}

/** In the order of the tabs: everything first (Mark, 2026-12-19), then favourites, the camera and Keeper's output. */
enum class GalleryFilter { All, Favourites, Camera, Keeper }

/** How much of the phone's photos Bordeaux may see: none, the ones the person chose (Android 14+), or all of them. */
enum class GalleryAccess { None, Some, All }

/**
 * The phone's own photos through MediaStore, so they can be shown in their real shape and favourites can be found.
 * The system Photo Picker shows neither. Needs READ_MEDIA_IMAGES (or a partial grant); Bordeaux's own saved photos
 * are always visible.
 */
object Gallery {
    /**
     * What to ask Android for, as the partial-access guide asks it: with USER_SELECTED Android offers "Select photos"
     * and asking again lets the person change that selection. ACCESS_MEDIA_LOCATION keeps the GPS in the Exif that
     * Bordeaux copies; without it Android hands over the photo with the location taken out.
     */
    val permissions = arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        Manifest.permission.ACCESS_MEDIA_LOCATION,
    )

    fun access(context: Context): GalleryAccess = when {
        granted(context, Manifest.permission.READ_MEDIA_IMAGES) -> GalleryAccess.All
        granted(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> GalleryAccess.Some
        else -> GalleryAccess.None
    }

    /** Android hands over the original bytes, GPS included; without it the location is taken out of every photo. */
    fun locationAllowed(context: Context): Boolean = granted(context, Manifest.permission.ACCESS_MEDIA_LOCATION)

    private fun granted(context: Context, permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private val collection: Uri by lazy { MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL) }

    private val projection get() = arrayOf(
        MediaStore.MediaColumns._ID,
        MediaStore.MediaColumns.WIDTH,
        MediaStore.MediaColumns.HEIGHT,
        MediaStore.MediaColumns.ORIENTATION,
        MediaStore.MediaColumns.IS_FAVORITE,
        MediaStore.MediaColumns.DATE_TAKEN,
        MediaStore.MediaColumns.DATE_MODIFIED,
    )

    val CAMERA_FOLDER = "${Environment.DIRECTORY_DCIM}/Camera/"

    /**
     * Where Mark's other app Keeper puts the photos he chose at the end of a day (its default, `Pictures/Keeper/`;
     * Keeper's own setting can move it and Bordeaux cannot see that). Names end in -HDR or -SDR.
     */
    const val KEEPER_FOLDER = "Pictures/Keeper/"

    private fun Bundle.folder(path: String) {
        putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?")
        putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf("$path%"))
    }

    /**
     * Newest first. Blocking: call it off the main thread. Sorted here, not by MediaStore: a photo without an Exif date
     * (a download, a picture from a chat app) has no DATE_TAKEN, and sorted on that alone it sinks below years of
     * camera photos. Such a photo counts by when its file was last written.
     */
    fun query(resolver: ContentResolver, filter: GalleryFilter): List<GalleryPhoto> {
        val args = Bundle().apply {
            when (filter) {
                // The documented filter; favourites are not left out by default, so MATCH_ONLY is what narrows it down.
                GalleryFilter.Favourites -> putInt(MediaStore.QUERY_ARG_MATCH_FAVORITE, MediaStore.MATCH_ONLY)
                GalleryFilter.Camera -> folder(CAMERA_FOLDER)
                GalleryFilter.Keeper -> folder(KEEPER_FOLDER)
                GalleryFilter.All -> Unit
            }
        }
        val photos = ArrayList<Dated>()
        resolver.query(collection, projection, args, null)?.use { c ->
            val id = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val w = c.getColumnIndexOrThrow(MediaStore.MediaColumns.WIDTH)
            val h = c.getColumnIndexOrThrow(MediaStore.MediaColumns.HEIGHT)
            val orientation = c.getColumnIndexOrThrow(MediaStore.MediaColumns.ORIENTATION)
            val favourite = c.getColumnIndexOrThrow(MediaStore.MediaColumns.IS_FAVORITE)
            val taken = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_TAKEN)
            val modified = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
            while (c.moveToNext()) {
                val (width, height) = shown(c.getInt(w), c.getInt(h), c.getInt(orientation))
                val key = c.getLong(id)
                // DATE_TAKEN is in milliseconds, DATE_MODIFIED in seconds.
                val date = if (c.isNull(taken)) c.getLong(modified) * 1000 else c.getLong(taken)
                photos += Dated(GalleryPhoto(Uri.withAppendedPath(collection, key.toString()), width, height, c.getInt(favourite) != 0), date, key)
            }
        }
        return newestFirst(photos)
    }

    /** A photo with what it is sorted on. */
    internal class Dated(val photo: GalleryPhoto, val date: Long, val id: Long)

    /** By date, the newest first; on the same date the one added last first. */
    internal fun newestFirst(photos: List<Dated>): List<GalleryPhoto> =
        photos.sortedWith(compareByDescending<Dated> { it.date }.thenByDescending { it.id }).map { it.photo }

    /**
     * WIDTH and HEIGHT are indexed from the stored image and ORIENTATION separately from the Exif, so a portrait photo
     * from a camera that writes it sideways has to be turned here. GalleryTest checks this on a real MediaStore.
     */
    internal fun shown(width: Int, height: Int, orientation: Int): Pair<Int, Int> =
        if (orientation == 90 || orientation == 270) height to width else width to height

    /**
     * The URI to read the photo's Exif from: the original bytes when Android allows that, so the location is still in
     * them. Anything else (no permission, a Photo Picker or shared URI) reads the plain one.
     */
    fun original(context: Context, uri: Uri): Uri? =
        if (uri.authority == MediaStore.AUTHORITY && granted(context, Manifest.permission.ACCESS_MEDIA_LOCATION)) {
            runCatching { MediaStore.setRequireOriginal(uri) }.getOrNull()
        } else {
            null
        }
}

/** Small versions of gallery photos, from Android's own thumbnail cache, kept while there is room. */
interface ThumbSource {
    fun cached(uri: Uri): Bitmap?

    /** [ratio] is the photo's own width over height when known: a thumbnail of another shape is then not believed. */
    suspend fun load(uri: Uri, width: Int, height: Int, ratio: Float? = null): Bitmap?
}

object Thumbs {
    /**
     * Whether a [width] x [height] thumbnail has the shape of a photo of [ratio]. Rounded to whole pixels, so a thin
     * side may be a pixel off; a thumbnail of another photo is off by far more (4:3 against 3:2 is 12%).
     */
    fun sameShape(width: Int, height: Int, ratio: Float): Boolean {
        if (width <= 0 || height <= 0 || ratio <= 0f) return true
        return abs(ln(width.toDouble() / height / ratio)) <= 1.5 / min(width, height) + 0.03
    }
}

class MediaThumbs(private val resolver: ContentResolver) : ThumbSource {
    // An eighth of the heap: a screenful of thumbnails and the ones just scrolled past, so going back is instant.
    private val cache = object : LruCache<Uri, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: Uri, value: Bitmap) = value.allocationByteCount
    }
    private val io = Dispatchers.IO.limitedParallelism(4)

    override fun cached(uri: Uri): Bitmap? = cache.get(uri)

    override suspend fun load(uri: Uri, width: Int, height: Int, ratio: Float?): Bitmap? {
        cache.get(uri)?.let { return it }
        // Scrolled away before it was done: tell MediaProvider to stop instead of finishing work nobody sees.
        val signal = CancellationSignal()
        val handle = currentCoroutineContext()[Job]?.invokeOnCompletion { if (it != null) signal.cancel() }
        return try {
            withContext(io) {
                val thumb = runCatching { resolver.loadThumbnail(uri, Size(width.coerceAtLeast(64), height.coerceAtLeast(64)), signal) }.getOrNull()
                // Android's thumbnail can be of another photo (Mark, 2026-12-21: a ballet photo on a panorama): an old
                // one left in its cache, or one that a file carries in its Exif and that some app copied from elsewhere.
                // The shape gives it away, and then the photo itself is read.
                if (thumb == null || ratio == null || Thumbs.sameShape(thumb.width, thumb.height, ratio)) thumb
                else runCatching { own(uri, height.coerceAtLeast(64)) }.getOrNull() ?: thumb
            }?.also { cache.put(uri, it) }
        } finally {
            handle?.dispose()
        }
    }

    /** The photo itself at [height], without its gain map. Through [Resample]: never setTargetSize (see CLAUDE.md). */
    internal fun own(uri: Uri, height: Int): Bitmap {
        val decoded = Resample.decode(ImageDecoder.createSource(resolver, uri), height, height, sampleFor = { w, h ->
            // As wide as its shape asks at this height, so the sample size leaves enough both ways.
            max(1, (height.toDouble() * w / h).roundToInt()) to height
        })
        decoded.gainmap = null
        if (decoded.height <= height) return decoded
        return Resample.scale(decoded, max(1, (height.toDouble() * decoded.width / decoded.height).roundToInt()), height).also { decoded.recycle() }
    }
}
