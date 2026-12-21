package nl.markmaaktmedia.bordeaux.photo

import android.content.ContentUris
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import nl.markmaaktmedia.bordeaux.border.JpegEdit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer

/**
 * The gallery against a real MediaStore, with photos this test puts there itself (an app always sees its own). This is
 * where the documentation leaves gaps: whether WIDTH and HEIGHT are turned, and what the favourite filter returns.
 */
@RunWith(AndroidJUnit4::class)
class GalleryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver
    private val made = ArrayList<Uri>()

    @After fun cleanUp() {
        made.forEach { runCatching { resolver.delete(it, null, null) } }
    }

    private fun insert(
        name: String,
        width: Int,
        height: Int,
        folder: String = "Pictures/BordeauxTest",
        orientation: Int = ExifInterface.ORIENTATION_NORMAL,
        favourite: Boolean = false,
        bytes: ByteArray? = null,
    ): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$name-${System.nanoTime()}.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)!!
        made += uri
        val file = File(context.cacheDir, "gallery-$name.jpg")
        if (bytes != null) file.writeBytes(bytes) else file.outputStream().use { out ->
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }.compress(Bitmap.CompressFormat.JPEG, 80, out)
        }
        if (orientation != ExifInterface.ORIENTATION_NORMAL) {
            ExifInterface(file).apply { setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString()); saveAttributes() }
        }
        resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        if (favourite) {
            val changed = resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_FAVORITE, 1) }, null, null)
            assertEquals("marking $name as favourite", 1, changed)
        }
        return uri
    }

    /** By id: the gallery reads from the "external" volume, the insert went to "external_primary". */
    private fun find(filter: GalleryFilter, uri: Uri): GalleryPhoto? {
        val id = ContentUris.parseId(uri)
        // Android measures the file after IS_PENDING goes to 0; give that a moment.
        repeat(50) {
            val photo = Gallery.query(resolver, filter).firstOrNull { ContentUris.parseId(it.uri) == id }
            if (photo != null && photo.width > 0) return photo
            Thread.sleep(100)
        }
        return Gallery.query(resolver, filter).firstOrNull { ContentUris.parseId(it.uri) == id }
    }

    private fun jpeg(width: Int, height: Int, colour: Int): ByteArray = ByteArrayOutputStream().also {
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(colour) }.compress(Bitmap.CompressFormat.JPEG, 85, it)
    }.toByteArray()

    /** An Exif APP1 segment whose thumbnail (IFD1) is [thumb]: what a file carries when an app copied another photo's Exif. */
    private fun exifWithThumbnail(thumb: ByteArray): ByteArray {
        val tiff = ByteBuffer.allocate(68 + thumb.size)
        tiff.put("MM".toByteArray()).putShort(42).putInt(8)
        // IFD0 at 8: the orientation only, then IFD1 at 26.
        tiff.putShort(1).putShort(0x0112).putShort(3).putInt(1).putShort(1).putShort(0).putInt(26)
        // IFD1 at 26: a JPEG thumbnail at 68.
        tiff.putShort(3)
        tiff.putShort(0x0103).putShort(3).putInt(1).putShort(6).putShort(0)
        tiff.putShort(0x0201).putShort(4).putInt(1).putInt(68)
        tiff.putShort(0x0202).putShort(4).putInt(1).putInt(thumb.size)
        tiff.putInt(0)
        tiff.put(thumb)
        val body = "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + tiff.array()
        return byteArrayOf(0xFF.toByte(), 0xE1.toByte(), ((body.size + 2) shr 8).toByte(), (body.size + 2).toByte()) + body
    }

    @Test fun aThumbnailOfAnotherPhotoIsNotShown() {
        // A red panorama that carries a blue 4:3 thumbnail in its Exif.
        val panorama = JpegEdit.putExif(jpeg(1500, 500, Color.RED), exifWithThumbnail(jpeg(480, 360, Color.BLUE)))!!
        val uri = insert("panorama", 1500, 500, bytes = panorama)
        need(find(GalleryFilter.All, uri), "panorama in the gallery")
        val android = runCatching { resolver.loadThumbnail(uri, Size(300, 100), null) }.getOrNull()
        Log.i("GalleryTest", "Android's thumbnail: ${android?.width}x${android?.height}, colour ${android?.getPixel((android.width) / 2, android.height / 2)?.let { Integer.toHexString(it) }}")

        val thumb = need(runBlocking { MediaThumbs(resolver).load(uri, 300, 100, 3f) }, "thumbnail")
        assertTrue("shape ${thumb.width}x${thumb.height}", Thumbs.sameShape(thumb.width, thumb.height, 3f))
        val centre = thumb.getPixel(thumb.width / 2, thumb.height / 2)
        assertTrue("red, not ${Integer.toHexString(centre)}", Color.red(centre) > 200 && Color.blue(centre) < 60)
    }

    @Test fun theFallbackReadsThePhotoItself() {
        // Whatever Android's thumbnail is: the way around it gives the photo in its own shape and colour.
        val panorama = JpegEdit.putExif(jpeg(1500, 500, Color.RED), exifWithThumbnail(jpeg(480, 360, Color.BLUE)))!!
        val uri = insert("fallback", 1500, 500, bytes = panorama)
        val own = MediaThumbs(resolver).own(uri, 100)
        assertEquals(100, own.height)
        assertEquals(300, own.width)
        assertFalse("no gain map", own.hasGainmap())
        val centre = own.getPixel(150, 50)
        assertTrue("red, not ${Integer.toHexString(centre)}", Color.red(centre) > 200 && Color.blue(centre) < 60)
    }

    @Test fun aPhotoIsShownInItsOwnShape() {
        val uri = insert("plain", 400, 300)
        val photo = need(find(GalleryFilter.All, uri), "plain photo")
        assertEquals(400, photo.width)
        assertEquals(300, photo.height)
    }

    @Test fun aSidewaysPhotoIsShownUpright() {
        // Stored 400 x 300 with "turn 90 degrees" in the Exif, as phones write portraits.
        val uri = insert("sideways", 400, 300, orientation = ExifInterface.ORIENTATION_ROTATE_90)
        val photo = need(find(GalleryFilter.All, uri), "sideways photo")
        assertEquals("width", 300, photo.width)
        assertEquals("height", 400, photo.height)
    }

    @Test fun favouritesAreOnlyTheFavourites() {
        val liked = insert("liked", 320, 240, favourite = true)
        val other = insert("other", 320, 240)
        assertTrue(need(find(GalleryFilter.Favourites, liked), "favourite in Favourites").favourite)
        assertNull(find(GalleryFilter.Favourites, other))
        assertFalse(need(find(GalleryFilter.All, other), "other in All").favourite)
    }

    @Test fun cameraIsTheCameraFolder() {
        val camera = insert("camera", 320, 240, folder = "DCIM/Camera")
        val elsewhere = insert("elsewhere", 320, 240)
        need(find(GalleryFilter.Camera, camera), "camera photo in Camera")
        assertNull(find(GalleryFilter.Camera, elsewhere))
    }

    @Test fun keeperIsKeepersFolder() {
        val kept = insert("kept-HDR", 320, 240, folder = Gallery.KEEPER_FOLDER)
        val elsewhere = insert("not-kept", 320, 240)
        need(find(GalleryFilter.Keeper, kept), "Keeper photo in Keeper")
        assertNull(find(GalleryFilter.Keeper, elsewhere))
    }

    @Test fun newestFirst() {
        val older = insert("older", 320, 240)
        val newer = insert("newer", 320, 240)
        need(find(GalleryFilter.All, newer), "newer photo")
        val ids = Gallery.query(resolver, GalleryFilter.All).map { ContentUris.parseId(it.uri) }
        assertTrue(ids.indexOf(ContentUris.parseId(newer)) < ids.indexOf(ContentUris.parseId(older)))
    }

    /** Found, or the test stops here and says what was missing. */
    private fun <T : Any> need(value: T?, what: String): T {
        assertNotNull(what, value)
        return value!!
    }
}
