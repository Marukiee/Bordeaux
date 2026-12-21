package nl.markmaaktmedia.bordeaux.border

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream

class JpegEditTest {
    /**
     * A file shaped like an Ultra HDR JPEG: JFIF, XMP, MPF, a scan, then a second JPEG behind it. With [skiaExif] the
     * encoder's own small Exif sits in front of the MPF, as Skia writes it; with [exifAfterMpf] behind it.
     */
    private fun ultraHdrLike(little: Boolean, skiaExif: Boolean = false, exifAfterMpf: Boolean = false): ByteArray {
        val gain = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 4, 5, 0xFF.toByte(), 0xD9.toByte())
        fun primary(primaryLength: Int, gainOffset: Int): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
            out.write(JpegEdit.app(JpegEdit.APP0, "JFIF\u0000\u0001\u0001\u0000\u0000\u0001\u0000\u0001\u0000\u0000".toByteArray(Charsets.ISO_8859_1)))
            if (skiaExif) out.write(small)
            out.write(JpegEdit.app(JpegEdit.APP1, "http://ns.adobe.com/xap/1.0/\u0000<x:xmpmeta/>".toByteArray(Charsets.ISO_8859_1)))
            out.write(JpegEdit.app(JpegEdit.APP2, mpf(little, primaryLength, gain.size, gainOffset)))
            if (exifAfterMpf) out.write(small)
            out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0, 2, 9, 9, 9, 0xFF.toByte(), 0xD9.toByte()))
            return out.toByteArray()
        }
        // Lay it out once to learn where the MPF header and the second image land, then write the real numbers.
        val draft = primary(0, 0)
        val tiff = draft.indexOfSequence("MPF\u0000".toByteArray()) + 4
        val real = primary(draft.size, draft.size - tiff)
        return real + gain
    }

    private fun mpf(little: Boolean, primaryLength: Int, gainLength: Int, gainOffset: Int): ByteArray {
        val b = ByteArrayOutputStream()
        fun u16(v: Int) { if (little) { b.write(v and 0xFF); b.write(v shr 8 and 0xFF) } else { b.write(v shr 8 and 0xFF); b.write(v and 0xFF) } }
        fun u32(v: Int) { if (little) { u16(v and 0xFFFF); u16(v ushr 16) } else { u16(v ushr 16); u16(v and 0xFFFF) } }
        b.write("MPF\u0000".toByteArray())
        if (little) b.write(byteArrayOf('I'.code.toByte(), 'I'.code.toByte(), 0x2A, 0)) else b.write(byteArrayOf('M'.code.toByte(), 'M'.code.toByte(), 0, 0x2A))
        u32(8)
        u16(3)
        u16(0xB000); u16(7); u32(4); b.write("0100".toByteArray())
        u16(0xB001); u16(4); u32(1); u32(2)
        u16(0xB002); u16(7); u32(32); u32(8 + 2 + 36 + 4)
        u32(0)
        u32(0x030000); u32(primaryLength); u32(0); u16(0); u16(0)
        u32(0); u32(gainLength); u32(gainOffset); u16(0); u16(0)
        return b.toByteArray()
    }

    private fun ByteArray.indexOfSequence(s: ByteArray): Int = (0..size - s.size).first { i -> s.indices.all { this[i + it] == s[it] } }

    /** The 50-byte Exif Skia writes: only the Exif version. */
    private val small = JpegEdit.app(JpegEdit.APP1, "Exif\u0000\u0000MM\u0000\u002A\u0000\u0000\u0000\u0008".toByteArray(Charsets.ISO_8859_1) + ByteArray(36))
    private val exif = JpegEdit.app(JpegEdit.APP1, "Exif\u0000\u0000MM\u0000\u002A\u0000\u0000\u0000\u0008\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + ByteArray(40))

    @Test fun theFixtureIsRight() {
        for (little in listOf(true, false)) {
            val f = ultraHdrLike(little)
            val images = JpegEdit.mpfImages(f)!!
            val gainStart = images[1].first.toInt()
            assertEquals(0xFF, f[gainStart].toInt() and 0xFF)
            assertEquals(0xD8, f[gainStart + 1].toInt() and 0xFF)
            assertEquals(gainStart.toLong(), images[0].second)
        }
    }

    /** The gain map is where MPF says, MPF's primary length is where it starts, and the bytes there are the gain map. */
    private fun assertGainmapFound(before: ByteArray, after: ByteArray) {
        val images = JpegEdit.mpfImages(after)!!
        val gainStart = images[1].first.toInt()
        assertEquals("primary length follows the edit", gainStart.toLong(), images[0].second)
        assertArrayEquals(before.copyOfRange(before.size - 9, before.size), after.copyOfRange(gainStart, gainStart + 9))
    }

    @Test fun exifGoesAfterJfifAndTheGainMapIsStillFound() {
        for (little in listOf(true, false)) {
            val before = ultraHdrLike(little)
            val after = JpegEdit.putExif(before, exif)
            assertNotNull(after)
            after!!
            val segs = JpegEdit.segments(after)!!
            assertEquals(listOf(JpegEdit.APP0, JpegEdit.APP1, JpegEdit.APP1, JpegEdit.APP2), segs.map { it.marker })
            assertEquals(true, JpegEdit.startsWith(after, segs[1], "Exif\u0000\u0000"))
            assertGainmapFound(before, after)
        }
    }

    @Test fun theEncodersOwnExifIsReplaced() {
        for (little in listOf(true, false)) {
            val before = ultraHdrLike(little, skiaExif = true)
            val after = JpegEdit.putExif(before, exif)!!
            assertEquals(before.size + exif.size - small.size, after.size)
            val exifs = JpegEdit.segments(after)!!.filter { it.marker == JpegEdit.APP1 && JpegEdit.startsWith(after, it, "Exif\u0000\u0000") }
            assertEquals("one Exif, ours", exif.size - 4, exifs.single().payloadLength)
            assertGainmapFound(before, after)
        }
    }

    @Test fun exifBehindTheMpfMovesOnlyTheGainMap() {
        for (little in listOf(true, false)) {
            val before = ultraHdrLike(little, exifAfterMpf = true)
            assertGainmapFound(before, before)
            val after = JpegEdit.putExif(before, exif)!!
            assertGainmapFound(before, after)
        }
    }

    @Test fun replacingTwiceGivesTheSameFile() {
        val once = JpegEdit.putExif(ultraHdrLike(true), exif)!!
        assertArrayEquals(once, JpegEdit.putExif(once, exif))
    }

    @Test fun aPlainJpegGetsExifToo() {
        val plain = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xDA.toByte(), 0, 2, 0xFF.toByte(), 0xD9.toByte())
        val out = JpegEdit.putExif(plain, exif)!!
        assertEquals(plain.size + exif.size, out.size)
        assertEquals(JpegEdit.APP1, JpegEdit.segments(out)!!.single().marker)
    }

    @Test fun notAJpeg() {
        assertNull(JpegEdit.segments(byteArrayOf(1, 2, 3, 4)))
    }

    @Test fun fillBytesUpToTheEndAreNoJpegAndNoCrash() {
        val f = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
        assertNull(JpegEdit.segments(f))
    }

    @Test fun aWildMpfOffsetIsNoCrash() {
        val f = ultraHdrLike(little = false)
        val tiff = f.indexOfSequence("MPF\u0000".toByteArray()) + 4
        // The offset of the first IFD, far beyond the file (as an Int it would be negative).
        for (i in 0..3) f[tiff + 4 + i] = (if (i < 3) 0xFF else 0xF0).toByte()
        assertNull(JpegEdit.mpfImages(f))
        assertNotNull(JpegEdit.putExif(f, exif))
    }
}
