package nl.markmaaktmedia.bordeaux.border

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.random.Random

/** JpegEdit on broken, odd and unusual files. Its contract: null for what it cannot read, never an exception. */
class JpegEditEdgeTest {
    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private val soi = b(0xFF, 0xD8)
    private val scan = b(0xFF, 0xDA, 0, 2, 9, 9, 9, 0xFF, 0xD9)
    private val exif = JpegEdit.app(JpegEdit.APP1, "Exif\u0000\u0000MM\u0000\u002A\u0000\u0000\u0000\u0008".toByteArray(Charsets.ISO_8859_1) + ByteArray(60))
    private val small = JpegEdit.app(JpegEdit.APP1, "Exif\u0000\u0000MM\u0000\u002A\u0000\u0000\u0000\u0008".toByteArray(Charsets.ISO_8859_1) + ByteArray(20))
    private val xmp = JpegEdit.app(JpegEdit.APP1, "http://ns.adobe.com/xap/1.0/\u0000<x:xmpmeta/>".toByteArray(Charsets.ISO_8859_1))
    private val icc = JpegEdit.app(JpegEdit.APP2, "ICC_PROFILE\u0000\u0001\u0001".toByteArray(Charsets.ISO_8859_1) + ByteArray(30))

    /** A JPEG with [images] - 1 extra images behind the primary, MPF describing them all. */
    private fun withMpf(little: Boolean, images: Int, before: List<ByteArray>, after: List<ByteArray>, ifdOffset: Long = 8, countBytes: Long? = null): ByteArray {
        val extras = (1 until images).map { i -> b(0xFF, 0xD8, i, i, i, 0xFF, 0xD9) }
        fun primary(primaryLength: Int, offsets: List<Int>): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(soi)
            before.forEach { out.write(it) }
            out.write(JpegEdit.app(JpegEdit.APP2, mpf(little, primaryLength, extras.map { it.size }, offsets, ifdOffset, countBytes)))
            after.forEach { out.write(it) }
            out.write(scan)
            return out.toByteArray()
        }
        val draft = primary(0, extras.map { 0 })
        val tiff = indexOf(draft, "MPF\u0000".toByteArray()) + 4
        var at = draft.size
        val offsets = extras.map { e -> (at - tiff).also { at += e.size } }
        return extras.fold(primary(draft.size, offsets)) { acc, e -> acc + e }
    }

    private fun mpf(little: Boolean, primaryLength: Int, lengths: List<Int>, offsets: List<Int>, ifdOffset: Long, countBytes: Long?): ByteArray {
        val o = ByteArrayOutputStream()
        fun u16(v: Int) { if (little) { o.write(v and 0xFF); o.write(v shr 8 and 0xFF) } else { o.write(v shr 8 and 0xFF); o.write(v and 0xFF) } }
        fun u32(v: Long) { val x = v.toInt(); if (little) { u16(x and 0xFFFF); u16(x ushr 16) } else { u16(x ushr 16); u16(x and 0xFFFF) } }
        val n = lengths.size + 1
        o.write("MPF\u0000".toByteArray())
        if (little) o.write(b('I'.code, 'I'.code, 0x2A, 0)) else o.write(b('M'.code, 'M'.code, 0, 0x2A))
        u32(ifdOffset)
        u16(3)
        u16(0xB000); u16(7); u32(4); o.write("0100".toByteArray())
        u16(0xB001); u16(4); u32(1); u32(n.toLong())
        u16(0xB002); u16(7); u32(countBytes ?: (16L * n)); u32(8 + 2 + 36 + 4L)
        u32(0)
        u32(0x030000); u32(primaryLength.toLong()); u32(0); u16(0); u16(0)
        for (i in lengths.indices) { u32(0); u32(lengths[i].toLong()); u32(offsets[i].toLong()); u16(0); u16(0) }
        return o.toByteArray()
    }

    private fun indexOf(a: ByteArray, s: ByteArray) = (0..a.size - s.size).first { i -> s.indices.all { a[i + it] == s[it] } }

    /** Every image MPF lists starts with SOI, the primary length is where the second starts, and the bytes are the same. */
    private fun assertImagesFound(before: ByteArray, after: ByteArray) {
        val was = JpegEdit.mpfImages(before)!!
        val now = JpegEdit.mpfImages(after)!!
        assertEquals(was.size, now.size)
        assertEquals(now[1].first, now[0].second)
        for (i in 1 until now.size) {
            val s0 = was[i].first.toInt()
            val s1 = now[i].first.toInt()
            assertArrayEquals("image $i", before.copyOfRange(s0, s0 + was[i].second.toInt()), after.copyOfRange(s1, s1 + now[i].second.toInt()))
        }
    }

    @Test fun garbageNeverThrows() {
        val rnd = Random(7)
        val problems = ArrayList<String>()
        val inputs = ArrayList<ByteArray>()
        inputs += ByteArray(0)
        inputs += soi
        inputs += b(0xFF, 0xD8, 0xFF)
        inputs += b(0xFF, 0xD8, 0xFF, 0xE1)
        inputs += b(0xFF, 0xD8, 0xFF, 0xE1, 0x00)
        inputs += b(0xFF, 0xD8, 0xFF, 0xE1, 0x00, 0x10, 1, 2)
        inputs += b(0xFF, 0xD8, 0xFF, 0xE1, 0x00, 0x01)
        inputs += b(0xFF, 0xD8, 0xFF, 0xFF, 0xFF, 0xFF)
        inputs += b(0xFF, 0xD8, 0xFF, 0xFF, 0xFF, 0xE1)
        inputs += b(0xFF, 0xD8, 0xFF, 0xFF, 0xE1, 0x00)
        inputs += "GIF89a not a jpeg".toByteArray()
        repeat(2000) { inputs += soi + ByteArray(rnd.nextInt(0, 40)) { (if (rnd.nextInt(3) == 0) 0xFF else rnd.nextInt(256)).toByte() } }
        // A real-looking file cut at every length.
        val full = withMpf(true, 2, listOf(JpegEdit.app(JpegEdit.APP0, ByteArray(14)), small), emptyList())
        for (n in 0..full.size) inputs += full.copyOf(n)
        for (input in inputs) {
            for ((name, call) in listOf<Pair<String, (ByteArray) -> Any?>>(
                "segments" to { JpegEdit.segments(it) },
                "mpfImages" to { JpegEdit.mpfImages(it) },
                "putExif" to { JpegEdit.putExif(it, exif) },
            )) {
                try {
                    call(input)
                } catch (e: Throwable) {
                    val site = e.stackTrace.firstOrNull { it.className.contains("JpegEdit") }?.let { "${it.methodName}:${it.lineNumber}" }
                    problems += "$name(${input.joinToString(" ") { "%02X".format(it) }.take(60)}...) threw ${e.javaClass.simpleName} at $site"
                }
            }
        }
        if (problems.isNotEmpty()) fail("${problems.size} throws, e.g.:\n" + problems.distinctBy { it.substringAfter(" at ") }.take(10).joinToString("\n"))
    }

    @Test fun aRealLookingFileCutAtEveryLengthNeverThrows() {
        for (little in listOf(true, false)) {
            val full = withMpf(little, 3, listOf(JpegEdit.app(JpegEdit.APP0, ByteArray(14)), small, xmp), listOf(icc))
            for (n in 0..full.size) {
                val cut = full.copyOf(n)
                JpegEdit.segments(cut)
                JpegEdit.mpfImages(cut)
                JpegEdit.putExif(cut, exif)
            }
        }
    }

    @Test fun fillBytesAtTheEndOfATruncatedFile() {
        // FF D8, then nothing but fill bytes: not a JPEG we can read.
        assertNull(JpegEdit.segments(b(0xFF, 0xD8, 0xFF, 0xFF, 0xFF, 0xFF)))
    }

    @Test fun anMpfWithAnIfdOffsetPastTwoGigabytesIsNotReadable() {
        val f = withMpf(true, 2, listOf(small), emptyList(), ifdOffset = 0x80000000L)
        assertNull(JpegEdit.mpfImages(f))
        assertNotNull(JpegEdit.putExif(f, exif)) // no MPF to keep right: Exif goes in, file as it would be without MPF
    }

    @Test fun anMpfWithAHugeEntryCountIsNotReadable() {
        val f = withMpf(false, 2, listOf(small), emptyList(), countBytes = 0xFFFFFFF0L)
        assertNull(JpegEdit.mpfImages(f))
    }

    @Test fun threeImagesAllMoveWithAnExifBehindTheMpf() {
        for (little in listOf(true, false)) {
            val before = withMpf(little, 3, listOf(JpegEdit.app(JpegEdit.APP0, ByteArray(14))), listOf(small))
            val after = JpegEdit.putExif(before, exif)
            assertNotNull(after)
            assertImagesFound(before, after!!)
        }
    }

    @Test fun threeImagesWithAnExifInFront() {
        for (little in listOf(true, false)) {
            val before = withMpf(little, 3, listOf(small, xmp), emptyList())
            assertImagesFound(before, JpegEdit.putExif(before, exif)!!)
        }
    }

    @Test fun noApp0NoExifButIccAndMpf() {
        // Exif goes right after SOI, in front of ICC and MPF: the MPF header moves with the gain map.
        for (little in listOf(true, false)) {
            val before = withMpf(little, 2, listOf(icc, xmp), emptyList())
            val after = JpegEdit.putExif(before, exif)!!
            assertEquals(JpegEdit.APP1, JpegEdit.segments(after)!!.first().marker)
            assertImagesFound(before, after)
        }
    }

    @Test fun anXmpApp1InFrontOfTheExifIsLeftAlone() {
        val before = withMpf(true, 2, listOf(JpegEdit.app(JpegEdit.APP0, ByteArray(14)), xmp, small), emptyList())
        val after = JpegEdit.putExif(before, exif)!!
        val app1 = JpegEdit.segments(after)!!.filter { it.marker == JpegEdit.APP1 }
        assertEquals(2, app1.size)
        assertEquals(true, JpegEdit.startsWith(after, app1[0], "http://ns.adobe.com/xap/1.0/"))
        assertEquals(exif.size - 4, app1[1].payloadLength)
        assertImagesFound(before, after)
    }

    @Test fun twoExifSegmentsOnlyTheFirstIsReplaced() {
        val before = withMpf(true, 2, listOf(small, small), emptyList())
        val after = JpegEdit.putExif(before, exif)!!
        val exifs = JpegEdit.segments(after)!!.filter { it.marker == JpegEdit.APP1 && JpegEdit.startsWith(after, it, "Exif\u0000\u0000") }
        assertTrue("an Exif is still there", exifs.isNotEmpty())
        assertImagesFound(before, after)
    }

    @Test fun aShrinkingExifKeepsTheGainMap() {
        // The new Exif smaller than the old one: delta is negative.
        val big = JpegEdit.app(JpegEdit.APP1, "Exif\u0000\u0000MM\u0000\u002A\u0000\u0000\u0000\u0008".toByteArray(Charsets.ISO_8859_1) + ByteArray(5000))
        for (little in listOf(true, false)) for (exifFirst in listOf(true, false)) {
            val before = if (exifFirst) withMpf(little, 2, listOf(big), emptyList()) else withMpf(little, 2, emptyList(), listOf(big))
            val after = JpegEdit.putExif(before, small)!!
            assertEquals(before.size - big.size + small.size, after.size)
            assertImagesFound(before, after)
        }
    }

    @Test fun theLargestSegmentFits() {
        val max = JpegEdit.app(JpegEdit.APP1, "Exif\u0000\u0000".toByteArray() + ByteArray(65533 - 6))
        assertEquals(65537, max.size)
        val before = withMpf(true, 2, listOf(small), emptyList())
        assertImagesFound(before, JpegEdit.putExif(before, max)!!)
        try {
            JpegEdit.app(JpegEdit.APP1, ByteArray(65534)); fail("a segment over 64 KB must be refused")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test fun restartAndStandaloneMarkersBeforeTheScanAreSkipped() {
        val f = soi + b(0xFF, 0x01) + b(0xFF, 0xD3) + small + scan
        val segs = JpegEdit.segments(f)!!
        assertEquals(listOf(JpegEdit.APP1), segs.map { it.marker })
    }
}
