package nl.markmaaktmedia.bordeaux.data

import android.graphics.Color
import android.net.Uri
import nl.markmaaktmedia.bordeaux.border.BorderLook
import nl.markmaaktmedia.bordeaux.border.ExportSettings
import nl.markmaaktmedia.bordeaux.border.ExportSize
import nl.markmaaktmedia.bordeaux.border.Format
import nl.markmaaktmedia.bordeaux.border.SlideFit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** A photo keeps its tick until something that changes its file changes, and what was set survives a restart. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhotoEditsTest {
    @get:Rule val folder = TemporaryFolder()

    private val d = ExportSettings()

    private fun savedWith(edit: PhotoEdit, defaults: ExportSettings = d) =
        edit.copy(saved = ExportMark.of(edit.applyTo(defaults), edit.slides, edit.hdr))

    @Test fun savedAsItWouldBeSavedNowHasItsTick() {
        val e = savedWith(PhotoEdit(strength = 0.6f, hdr = true))
        assertTrue(e.isSaved(d))
    }

    @Test fun changingThePhotoTakesTheTickAway() {
        val e = savedWith(PhotoEdit(strength = 0.6f, hdr = true))
        assertFalse(e.copy(strength = 0.7f).isSaved(d))
        assertFalse(e.copy(glow = 0.5f).isSaved(d))
        assertFalse(e.copy(slides = 2).isSaved(d))
    }

    @Test fun changingADefaultTakesTheTickAway() {
        val e = savedWith(PhotoEdit(hdr = true))
        assertFalse(e.isSaved(d.copy(fraction = 0.03f)))
        assertFalse(e.isSaved(d.copy(look = d.look.copy(color = Color.BLACK))))
        assertFalse(e.isSaved(d.copy(format = Format.Square)))
        assertFalse(e.isSaved(d.copy(quality = 98)))
        assertFalse(e.isSaved(d.copy(hdrStrength = 0.5f)))
        assertFalse(e.isSaved(d.copy(gridSdr = !d.gridSdr)))
        // A default the photo has its own value for changes nothing for it.
        assertTrue(savedWith(PhotoEdit(strength = 0.6f, hdr = true)).isSaved(d.copy(hdrStrength = 0.5f)))
    }

    @Test fun whatMakesNoDifferenceToTheFileKeepsTheTick() {
        // HDR of a photo without a gain map, and the slide settings of a single photo.
        val sdr = savedWith(PhotoEdit(hdr = false))
        assertTrue(sdr.isSaved(d.copy(hdrStrength = 0.4f, look = d.look.copy(glow = 1f))))
        assertTrue(sdr.isSaved(d.copy(fit = SlideFit.Fill)))
        assertTrue(sdr.isSaved(d.copy(gridSdr = !d.gridSdr)))
        // The size of a single photo does not apply to carousel slides.
        val carousel = savedWith(PhotoEdit(slides = 3, hdr = true))
        assertTrue(carousel.isSaved(d.copy(size = ExportSize.Full)))
        assertFalse(carousel.isSaved(d.copy(fit = SlideFit.Fill)))
        // At 0% no gain map is written, so the glow no longer matters.
        val off = savedWith(PhotoEdit(strength = 0f, hdr = true))
        assertTrue(off.isSaved(d.copy(look = d.look.copy(glow = 0.6f))))
    }

    @Test fun neverSavedHasNoTick() {
        assertFalse(PhotoEdit(strength = 0.5f).isSaved(d))
    }

    @Test fun theStoreKeepsEveryPhotosEdit() {
        val file = File(folder.root, "edits.json")
        val a = Uri.parse("content://media/external/images/media/1")
        val b = Uri.parse("content://media/picker/0/com.android.providers.media.photopicker/media/1000042")
        val edits = mapOf(
            a to savedWith(PhotoEdit(strength = 0.6f, glow = 0.24f, hdr = true), d.copy(look = BorderLook(glow = 0.1f))),
            b to PhotoEdit(slides = 4),
        )
        PhotoEditStore(file).save(edits)
        val back = PhotoEditStore(file).load()
        assertEquals(edits, back)
        assertTrue(back.getValue(a).isSaved(d.copy(look = BorderLook(glow = 0.1f))))
    }

    @Test fun noFileOrABrokenOneIsNoEdits() {
        val file = File(folder.root, "edits.json")
        assertTrue(PhotoEditStore(file).load().isEmpty())
        file.writeText("{ not json")
        assertTrue(PhotoEditStore(file).load().isEmpty())
    }

    @Test fun theMarkNamesItsVersion() {
        assertTrue(ExportMark.of(d, 0, true).startsWith("v1;"))
        assertNotEquals(ExportMark.of(d, 0, true), ExportMark.of(d, 2, true))
    }

    /** Waits up to two seconds for [done]; the holder reads and writes on a background thread. */
    private fun waitFor(what: String, done: () -> Boolean) {
        val until = System.currentTimeMillis() + 2000
        while (!done()) {
            check(System.currentTimeMillis() < until) { "timed out: $what" }
            Thread.sleep(10)
        }
    }

    @Test fun oneHolderReadsTheFileAndWritesWhatChanged() {
        val file = File(folder.root, "edits.json")
        val a = Uri.parse("content://media/external/images/media/1")
        val b = Uri.parse("content://media/external/images/media/2")
        val shared = Uri.parse("content://app.immich.provider/cache/3")
        PhotoEditStore(file).save(mapOf(a to PhotoEdit(slides = 3)))
        val scope = CoroutineScope(SupervisorJob())
        try {
            val holder = PhotoEdits(PhotoEditStore(file), scope)
            waitFor("file read") { a in holder.edits.value }
            holder.update { it.edited(b) { e -> e.copy(strength = 0.5f) }.edited(shared) { e -> e.copy(glow = 1f) } }
            holder.flush()
            waitFor("written") { b in PhotoEditStore(file).load() }
            val back = PhotoEditStore(file).load()
            assertEquals(3, back.getValue(a).slides)
            // A shared photo keeps its edit while the app runs, but its URI is not worth keeping in the file.
            assertNull(back[shared])
            assertEquals(1f, holder.edits.value.getValue(shared).glow)
        } finally {
            scope.cancel()
        }
    }
}
