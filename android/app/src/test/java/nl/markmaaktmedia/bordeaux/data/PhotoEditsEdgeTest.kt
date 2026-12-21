package nl.markmaaktmedia.bordeaux.data

import android.graphics.Color
import android.net.Uri
import nl.markmaaktmedia.bordeaux.PhotosState
import nl.markmaaktmedia.bordeaux.border.BorderLook
import nl.markmaaktmedia.bordeaux.border.ExportSettings
import nl.markmaaktmedia.bordeaux.border.ExportSize
import nl.markmaaktmedia.bordeaux.border.Exporter
import nl.markmaaktmedia.bordeaux.border.Format
import nl.markmaaktmedia.bordeaux.border.SlideFit
import nl.markmaaktmedia.bordeaux.border.SlideJoin
import nl.markmaaktmedia.bordeaux.photo.GalleryPhoto
import nl.markmaaktmedia.bordeaux.photo.PickedPhoto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** The store on odd files and uris, the tick against what the exporter really writes, and PhotosState. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhotoEditsEdgeTest {
    @get:Rule val folder = TemporaryFolder()
    private val d = ExportSettings()
    private fun file() = File(folder.root, "edits.json")

    // ------------------------------------------------------------ store

    @Test fun anEmptyOrHalfFileIsNoEdits() {
        for (text in listOf("", "{}", "{\"version\":1}", "{\"photos\":[]}", "null", "[]", "{\"photos\":{")) {
            file().writeText(text)
            assertTrue(text, PhotoEditStore(file()).load().isEmpty())
        }
    }

    @Test fun oneBrokenEntryCostsOnlyThatEntry() {
        file().writeText(
            """{"version":1,"photos":{
              "content://media/external/images/media/1":{"strength":0.5,"saved":"v1;x","hdr":true},
              "content://media/external/images/media/2":"broken",
              "content://media/external/images/media/3":{"slides":3}}}""",
        )
        val back = PhotoEditStore(file()).load()
        assertEquals(2, back.size)
    }

    @Test fun oddUrisRoundTrip() {
        val uris = listOf(
            "content://media/external/images/media/1",
            "content://com.example.provider/root/Foto's%20van%20Mark/IMG 0001 (1).jpg",
            "content://media/external/images/media/12?requireOriginal=1",
            "content://com.oppo.gallery/photo#fragment",
            "file:///storage/emulated/0/DCIM/Camera/IMG_20261218_174201.jpg",
            "content://x/" + "é€😀\"\\/".repeat(3),
            "content://x/" + "a".repeat(5000),
        ).map { Uri.parse(it) }
        val edits = uris.mapIndexed { i, u -> u to PhotoEdit(strength = i / 10f, glow = 0.02f * i, slides = if (i % 2 == 0) 0 else i + 1, saved = "v1;$i", hdr = i % 3 == 0) }.toMap()
        PhotoEditStore(file()).save(edits)
        assertEquals(edits, PhotoEditStore(file()).load())
    }

    @Test fun emptyEditsAreNotWrittenAndHdrAloneIsEmpty() {
        val a = Uri.parse("content://media/external/images/media/1")
        val b = Uri.parse("content://media/external/images/media/2")
        PhotoEditStore(file()).save(mapOf(a to PhotoEdit(), b to PhotoEdit(hdr = true)))
        assertTrue(PhotoEditStore(file()).load().isEmpty())
        assertFalse(file().readText().contains("media/1"))
    }

    @Test fun floatsSurviveTheRoundTripExactly() {
        val a = Uri.parse("content://media/external/images/media/1")
        // Every slider step of 2%: the tick compares the text of the float, so it must come back as the same float.
        for (i in 0..50) {
            val v = i * 0.02f
            val e = PhotoEdit(strength = v, glow = v, saved = ExportMark.of(PhotoEdit(strength = v, glow = v).applyTo(d), 0, true), hdr = true)
            PhotoEditStore(file()).save(mapOf(a to e))
            val back = PhotoEditStore(file()).load().getValue(a)
            assertEquals(e, back)
            assertTrue("$v keeps its tick", back.isSaved(d))
        }
    }

    @Test fun aNaNStrengthDoesNotBlockSavingTheRest() {
        val a = Uri.parse("content://media/external/images/media/1")
        val b = Uri.parse("content://media/external/images/media/2")
        PhotoEditStore(file()).save(mapOf(a to PhotoEdit(strength = Float.NaN), b to PhotoEdit(slides = 3)))
        // The NaN is left out (JSON has none), and with it the only thing a had; b is kept.
        assertEquals(mapOf(b to PhotoEdit(slides = 3)), PhotoEditStore(file()).load())
    }

    @Test fun aStoreWrittenTwiceKeepsOnlyTheLast() {
        val a = Uri.parse("content://media/external/images/media/1")
        PhotoEditStore(file()).save(mapOf(a to PhotoEdit(slides = 4)))
        PhotoEditStore(file()).save(emptyMap())
        assertTrue(PhotoEditStore(file()).load().isEmpty())
    }

    // ------------------------------------------------------------ the tick against what the exporter writes

    /** Whether the exporter writes a gain map, with the same test as Exporter.encodeAll. */
    private fun writesHdr(s: ExportSettings, slides: Int, hdr: Boolean): Boolean {
        val carousel = Exporter.plan(7872, 2912, s, slides).isCarousel
        val sdr = (!carousel && !s.format.keepsHdr) || s.hdrStrength <= 0f
        return hdr && s.look.keepHdr && !sdr
    }

    @Test fun theMarkChangesExactlyWhenTheFileDoes() {
        val variants = listOf<(ExportSettings) -> ExportSettings>(
            { it }, { it.copy(fraction = 0.05f) }, { it.copy(hdrStrength = 0.5f) }, { it.copy(hdrStrength = 0f) },
            { it.copy(look = it.look.copy(glow = 0.4f)) }, { it.copy(look = it.look.copy(keepHdr = false)) },
            { it.copy(look = it.look.copy(color = Color.BLACK)) }, { it.copy(size = ExportSize.Full) }, { it.copy(quality = 98) },
            { it.copy(keepLocation = false) }, { it.copy(format = Format.Story) }, { it.copy(format = Format.Original) },
            { it.copy(format = Format.Square) }, { it.copy(fit = SlideFit.Fill) }, { it.copy(join = SlideJoin.Framed) },
        )
        val problems = ArrayList<String>()
        for (slides in listOf(0, 1, 2, 3)) for (hdr in listOf(true, false)) for (base in listOf(d, d.copy(format = Format.Story), d.copy(hdrStrength = 0f))) {
            for ((i, v) in variants.withIndex()) {
                val s = v(base)
                val sameMark = ExportMark.of(base, slides, hdr) == ExportMark.of(s, slides, hdr)
                // What the file depends on, as the exporter uses it.
                val carousel = slides >= 2
                val p0 = Exporter.plan(7872, 2912, base, slides).outputs
                val p1 = Exporter.plan(7872, 2912, s, slides).outputs
                val h0 = writesHdr(base, slides, hdr)
                val h1 = writesHdr(s, slides, hdr)
                val sameFile = p0 == p1 && h0 == h1 && base.look.color == s.look.color && base.quality == s.quality &&
                    base.keepLocation == s.keepLocation && (!h0 || (base.hdrStrength == s.hdrStrength && base.look.glow == s.look.glow)) &&
                    (carousel || base.format.keepsHdr == s.format.keepsHdr || !hdr)
                if (sameMark && !sameFile) problems += "slides=$slides hdr=$hdr base=${base.format}/${base.hdrStrength} variant $i: same mark, different file"
            }
        }
        if (problems.isNotEmpty()) fail(problems.joinToString("\n"))
    }

    @Test fun theTickAfterSavingFollowsTheDefaults() {
        // As MainViewModel.run writes it: the job's settings for the photo, then isSaved against the defaults.
        val a = Uri.parse("content://media/external/images/media/1")
        val photo = PickedPhoto(a, 4000, 3000, "image/jpeg", hdr = true, thumb = null)
        var s = PhotosState(chosen = listOf(a), batch = true, editing = true, at = a).read(a, photo).edited(a) { it.copy(strength = 0.6f) }
        val job = s.job(s.photos, d)
        val mark = ExportMark.of(job.settingsOf(a), job.slides[a] ?: 0, photo.hdr)
        s = s.edited(a) { it.copy(saved = mark, hdr = photo.hdr) }
        assertTrue(s.edits.getValue(a).isSaved(d))
        // The default strength changes: this photo has its own, so the tick stays.
        assertTrue(s.edits.getValue(a).isSaved(d.copy(hdrStrength = 0.3f)))
        // Its own strength put back to what the default now is: a different file from what was saved.
        assertFalse(s.edited(a) { it.copy(strength = null) }.edits.getValue(a).isSaved(d.copy(hdrStrength = 0.3f)))
        // Its own value cleared while the default equals what was saved: the same file, the tick stays.
        assertTrue(s.edited(a) { it.copy(strength = null) }.edits.getValue(a).isSaved(d.copy(hdrStrength = 0.6f)))
        // Cut into slides: a different file.
        assertFalse(s.edited(a) { it.copy(slides = 2) }.edits.getValue(a).isSaved(d))
    }

    // ------------------------------------------------------------ PhotosState

    private val u = (1..5).map { Uri.parse("content://media/external/images/media/$it") }
    private fun picked(uri: Uri) = PickedPhoto(uri, 4000, 3000, "image/jpeg", hdr = true, thumb = null)

    @Test fun anUnreadablePhotoOnScreenMakesWayForTheNextLikeRemovingDoes() {
        val s = PhotosState(chosen = u.take(4), batch = true, editing = true, at = u[2])
        val removed = s.without(u[2]).at
        val unreadable = s.read(u[2], null).at
        assertEquals(removed, unreadable)
    }

    @Test fun takingOutAPhotoThatIsNotChosenChangesNothing() {
        val s = PhotosState(chosen = u.take(2), batch = true, editing = true, at = u[0])
        assertTrue(s === s.without(u[4]))
    }

    @Test fun takingOutTheLastOneOnScreenOutsideABatchKeepsTheEditorOpen() {
        val tab = u.map { GalleryPhoto(it, 4000, 3000, false) }
        val s = PhotosState(editing = true, folder = tab, at = u[1], chosen = listOf(u[1]))
        val t = s.without(u[1])
        assertTrue(t.editing)
        assertEquals(u[1], t.at)
        assertEquals(tab.map { it.uri }, t.strip)
    }

    @Test fun takingOutEveryPhotoOneByOneNeverLeavesTheScreenOnAGhost() {
        var s = PhotosState(chosen = u, batch = true, editing = true, at = u[0])
        u.forEach { s = s.read(it, picked(it)) }
        for (k in u.indices.reversed()) {
            s = s.without(s.at!!)
            if (s.chosen.isEmpty()) {
                assertFalse(s.editing)
                assertNull(s.at)
            } else {
                assertTrue("at ${s.at} in ${s.chosen}", s.at in s.chosen)
            }
        }
    }

    @Test fun anEditThatEndsEmptyGoesAndOneThatStaysDoesNot() {
        val a = u[0]
        var s = PhotosState().edited(a) { it.copy(slides = 3) }
        assertEquals(3, s.slidesOf(a))
        s = s.edited(a) { it.copy(slides = 0) }
        assertTrue(s.edits.isEmpty())
        s = s.edited(a) { it.copy(saved = "v1;x", hdr = true) }.edited(a) { it.copy(saved = null) }
        // Only hdr left: counts as empty and goes.
        assertTrue(s.edits.isEmpty())
    }

    @Test fun settingsForNullOrUneditedIsTheDefaults() {
        val s = PhotosState()
        assertEquals(d, s.settingsFor(null, d))
        assertEquals(d, s.settingsFor(u[0], d))
        val withGlow = s.edited(u[0]) { it.copy(glow = 0.3f) }
        assertEquals(0.3f, withGlow.settingsFor(u[0], d).look.glow)
        assertEquals(d.hdrStrength, withGlow.settingsFor(u[0], d).hdrStrength)
        assertEquals(BorderLook(glow = 0.3f), withGlow.settingsFor(u[0], d).look)
    }
}
