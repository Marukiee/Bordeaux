package nl.markmaaktmedia.bordeaux.photo

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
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

    private fun granted(context: Context, permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private val collection: Uri by lazy { MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL) }

    private val projection get() = arrayOf(
        MediaStore.MediaColumns._ID,
        MediaStore.MediaColumns.WIDTH,
        MediaStore.MediaColumns.HEIGHT,
        MediaStore.MediaColumns.ORIENTATION,
        MediaStore.MediaColumns.IS_FAVORITE,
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

    /** Newest first. Blocking: call it off the main thread. */
    fun query(resolver: ContentResolver, filter: GalleryFilter, limit: Int = 0): List<GalleryPhoto> {
        val args = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${MediaStore.MediaColumns.DATE_TAKEN} DESC, ${MediaStore.MediaColumns._ID} DESC")
            when (filter) {
                // The documented filter; favourites are not left out by default, so MATCH_ONLY is what narrows it down.
                GalleryFilter.Favourites -> putInt(MediaStore.QUERY_ARG_MATCH_FAVORITE, MediaStore.MATCH_ONLY)
                GalleryFilter.Camera -> folder(CAMERA_FOLDER)
                GalleryFilter.Keeper -> folder(KEEPER_FOLDER)
                GalleryFilter.All -> Unit
            }
            if (limit > 0) putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
        }
        val photos = ArrayList<GalleryPhoto>()
        resolver.query(collection, projection, args, null)?.use { c ->
            val id = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val w = c.getColumnIndexOrThrow(MediaStore.MediaColumns.WIDTH)
            val h = c.getColumnIndexOrThrow(MediaStore.MediaColumns.HEIGHT)
            val orientation = c.getColumnIndexOrThrow(MediaStore.MediaColumns.ORIENTATION)
            val favourite = c.getColumnIndexOrThrow(MediaStore.MediaColumns.IS_FAVORITE)
            while (c.moveToNext()) {
                val (width, height) = shown(c.getInt(w), c.getInt(h), c.getInt(orientation))
                photos += GalleryPhoto(Uri.withAppendedPath(collection, c.getLong(id).toString()), width, height, c.getInt(favourite) != 0)
            }
        }
        return photos
    }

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
    suspend fun load(uri: Uri, width: Int, height: Int): Bitmap?
}

class MediaThumbs(private val resolver: ContentResolver) : ThumbSource {
    // An eighth of the heap: a screenful of thumbnails and the ones just scrolled past, so going back is instant.
    private val cache = object : LruCache<Uri, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: Uri, value: Bitmap) = value.allocationByteCount
    }
    private val io = Dispatchers.IO.limitedParallelism(4)

    override fun cached(uri: Uri): Bitmap? = cache.get(uri)

    override suspend fun load(uri: Uri, width: Int, height: Int): Bitmap? {
        cache.get(uri)?.let { return it }
        // Scrolled away before it was done: tell MediaProvider to stop instead of finishing work nobody sees.
        val signal = CancellationSignal()
        val handle = currentCoroutineContext()[Job]?.invokeOnCompletion { if (it != null) signal.cancel() }
        return try {
            withContext(io) {
                runCatching { resolver.loadThumbnail(uri, Size(width.coerceAtLeast(64), height.coerceAtLeast(64)), signal) }.getOrNull()
            }?.also { cache.put(uri, it) }
        } finally {
            handle?.dispose()
        }
    }
}
